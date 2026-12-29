package moe.ouom.neriplayer.core.device

import android.content.Context
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.settings.SettingsRepository

data class DiscoveredDevice(
    val name: String,
    val host: String,
    val tcpPort: Int
)

data class DeviceLinkUiState(
    val serverEnabled: Boolean = false,
    val pairingCode: String? = null,
    val pairedPeerName: String? = null,
    val discovering: Boolean = false,
    val discovered: List<DiscoveredDevice> = emptyList(),
    val connectedName: String? = null,
    val remoteState: DeviceLinkProtocol.PlaybackState? = null,
    val error: String? = null
)

/**
 * 设备关联 MVP 管理器：局域网发现 + 配对码 + 令牌遥控。
 *
 * 范围刻意收窄：同一时间一台对端、只在设置页开启期间运行
 * （不做后台常驻服务），遥控播放/暂停/上下首/音量，同步三个
 * 播放偏好开关。令牌存本机 SharedPreferences，解除配对即清除。
 */
object DeviceLinkManager {
    private const val PREFS = "device_link"
    private const val KEY_SERVER_TOKEN = "server_token"
    private const val KEY_SERVER_PEER = "server_peer_name"
    private const val KEY_CLIENT_TOKEN = "client_token"
    private const val KEY_CLIENT_HOST = "client_host"
    private const val KEY_CLIENT_PORT = "client_port"
    private const val KEY_CLIENT_NAME = "client_peer_name"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DeviceLinkUiState())
    val state: StateFlow<DeviceLinkUiState> = _state

    private var appContext: Context? = null
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var broadcastJob: Job? = null
    private var clientSocket: Socket? = null
    private var clientWriter: BufferedWriter? = null
    private var pairingSession: PairingSession? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun deviceName(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "sgmusic"

    fun refreshPaired(context: Context) {
        appContext = context.applicationContext
        val name = prefs(context).getString(KEY_SERVER_PEER, null)
            ?: prefs(context).getString(KEY_CLIENT_NAME, null)
        _state.value = _state.value.copy(pairedPeerName = name)
    }

    // ---- 被遥控端 ----

    fun startServer(context: Context) {
        if (_state.value.serverEnabled) return
        appContext = context.applicationContext
        val code = DeviceLinkProtocol.generatePairingCode()
        pairingSession = PairingSession(code, System.currentTimeMillis())
        acquireMulticastLock(context)
        serverJob = scope.launch {
            runCatching {
                val socket = ServerSocket(0)
                serverSocket = socket
                _state.value = _state.value.copy(
                    serverEnabled = true, pairingCode = code, error = null
                )
                startBroadcast(socket.localPort)
                while (isActive) {
                    val client = socket.accept()
                    handleServerClient(context.applicationContext, client)
                }
            }.onFailure {
                if (_state.value.serverEnabled) {
                    _state.value = _state.value.copy(error = "server_failed")
                }
            }
            _state.value = _state.value.copy(serverEnabled = false, pairingCode = null)
        }
    }

    fun stopServer() {
        broadcastJob?.cancel()
        serverJob?.cancel()
        runCatching { serverSocket?.close() }
        serverSocket = null
        pairingSession = null
        releaseMulticastLock()
        _state.value = _state.value.copy(serverEnabled = false, pairingCode = null)
    }

    private fun startBroadcast(tcpPort: Int) {
        broadcastJob?.cancel()
        broadcastJob = scope.launch {
            val payload = DeviceLinkProtocol.encodeDiscovery(deviceName(), tcpPort)
                .toByteArray(Charsets.UTF_8)
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val target = InetAddress.getByName("255.255.255.255")
                while (isActive) {
                    runCatching {
                        socket.send(
                            DatagramPacket(
                                payload, payload.size, target,
                                DeviceLinkProtocol.DISCOVERY_PORT
                            )
                        )
                    }
                    delay(2_000L)
                }
            }
        }
    }

    private suspend fun handleServerClient(context: Context, client: Socket) {
        client.use { socket ->
            val reader = BufferedReader(
                InputStreamReader(socket.getInputStream(), Charsets.UTF_8)
            )
            val writer = BufferedWriter(
                OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
            )
            fun send(message: DeviceLinkProtocol.Message) {
                writer.write(DeviceLinkProtocol.encode(message))
                writer.newLine()
                writer.flush()
            }
            val first = reader.readLine()?.let { DeviceLinkProtocol.decode(it) } ?: return
            val peerName = authenticateServerSide(context, first, ::send) ?: return
            _state.value = _state.value.copy(connectedName = peerName, error = null)
            send(DeviceLinkProtocol.Message.Ok)
            send(DeviceLinkProtocol.Message.SettingsSync(readSyncableSettings(context)))
            val stateJob = scope.launch {
                while (isActive) {
                    runCatching { send(currentPlaybackState(context)) }
                        .onFailure { return@launch }
                    delay(1_000L)
                }
            }
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    val message = DeviceLinkProtocol.decode(line) ?: continue
                    applyRemoteMessage(context, message)
                    runCatching { send(currentPlaybackState(context)) }
                }
            } finally {
                stateJob.cancel()
                _state.value = _state.value.copy(connectedName = null)
            }
        }
    }

    private fun authenticateServerSide(
        context: Context,
        first: DeviceLinkProtocol.Message,
        send: (DeviceLinkProtocol.Message) -> Unit
    ): String? = when (first) {
        is DeviceLinkProtocol.Message.PairRequest -> {
            val session = pairingSession
            if (session != null && session.tryPair(first.code, System.currentTimeMillis())) {
                val token = DeviceLinkProtocol.generateToken()
                prefs(context).edit()
                    .putString(KEY_SERVER_TOKEN, token)
                    .putString(KEY_SERVER_PEER, first.deviceName)
                    .apply()
                _state.value = _state.value.copy(
                    pairedPeerName = first.deviceName, pairingCode = null
                )
                send(DeviceLinkProtocol.Message.PairAccepted(token, deviceName()))
                first.deviceName
            } else {
                send(DeviceLinkProtocol.Message.Error("bad_code"))
                null
            }
        }
        is DeviceLinkProtocol.Message.Auth -> {
            val expected = prefs(context).getString(KEY_SERVER_TOKEN, null)
            if (expected != null &&
                DeviceLinkProtocol.secretsEqual(first.token, expected)
            ) {
                first.deviceName
            } else {
                send(DeviceLinkProtocol.Message.Error("bad_token"))
                null
            }
        }
        else -> {
            send(DeviceLinkProtocol.Message.Error("unauthorized"))
            null
        }
    }

    // ---- 遥控端 ----

    fun discover(context: Context) {
        appContext = context.applicationContext
        acquireMulticastLock(context)
        _state.value = _state.value.copy(discovering = true, discovered = emptyList())
        scope.launch {
            val found = linkedMapOf<String, DiscoveredDevice>()
            runCatching {
                DatagramSocket(DeviceLinkProtocol.DISCOVERY_PORT).use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 3_500
                    val buffer = ByteArray(512)
                    val deadline = System.currentTimeMillis() + 3_500L
                    while (System.currentTimeMillis() < deadline) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        runCatching { socket.receive(packet) }.getOrElse { break }
                        val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val discovery = DeviceLinkProtocol.decodeDiscovery(raw) ?: continue
                        val host = packet.address.hostAddress ?: continue
                        found["$host:${discovery.tcpPort}"] = DiscoveredDevice(
                            name = discovery.deviceName,
                            host = host,
                            tcpPort = discovery.tcpPort
                        )
                        _state.value = _state.value.copy(
                            discovered = found.values.toList()
                        )
                    }
                }
            }
            _state.value = _state.value.copy(discovering = false)
            if (!_state.value.serverEnabled) releaseMulticastLock()
        }
    }

    fun connect(context: Context, device: DiscoveredDevice, pairingCode: String?) {
        appContext = context.applicationContext
        disconnectClient()
        scope.launch {
            runCatching {
                val socket = Socket(device.host, device.tcpPort)
                clientSocket = socket
                val reader = BufferedReader(
                    InputStreamReader(socket.getInputStream(), Charsets.UTF_8)
                )
                val writer = BufferedWriter(
                    OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
                )
                clientWriter = writer
                fun send(message: DeviceLinkProtocol.Message) {
                    writer.write(DeviceLinkProtocol.encode(message))
                    writer.newLine()
                    writer.flush()
                }
                val storedToken = prefs(context).getString(KEY_CLIENT_TOKEN, null)
                if (pairingCode.isNullOrBlank() && storedToken != null) {
                    send(DeviceLinkProtocol.Message.Auth(storedToken, deviceName()))
                } else {
                    send(
                        DeviceLinkProtocol.Message.PairRequest(
                            pairingCode.orEmpty(), deviceName()
                        )
                    )
                    val reply = reader.readLine()
                        ?.let { DeviceLinkProtocol.decode(it) }
                    when (reply) {
                        is DeviceLinkProtocol.Message.PairAccepted -> {
                            prefs(context).edit()
                                .putString(KEY_CLIENT_TOKEN, reply.token)
                                .putString(KEY_CLIENT_HOST, device.host)
                                .putInt(KEY_CLIENT_PORT, device.tcpPort)
                                .putString(KEY_CLIENT_NAME, reply.deviceName)
                                .apply()
                            _state.value = _state.value.copy(
                                pairedPeerName = reply.deviceName
                            )
                        }
                        else -> {
                            _state.value = _state.value.copy(error = "bad_code")
                            disconnectClient()
                            return@launch
                        }
                    }
                }
                _state.value = _state.value.copy(
                    connectedName = device.name, error = null
                )
                while (true) {
                    val line = reader.readLine() ?: break
                    when (val message = DeviceLinkProtocol.decode(line)) {
                        is DeviceLinkProtocol.Message.State ->
                            _state.value = _state.value.copy(remoteState = message.state)
                        is DeviceLinkProtocol.Message.SettingsSync ->
                            applySettingsSync(context, message.values)
                        is DeviceLinkProtocol.Message.Error ->
                            _state.value = _state.value.copy(error = message.reason)
                        else -> Unit
                    }
                }
            }.onFailure {
                _state.value = _state.value.copy(error = "connect_failed")
            }
            _state.value = _state.value.copy(connectedName = null, remoteState = null)
        }
    }

    fun disconnectClient() {
        runCatching { clientSocket?.close() }
        clientSocket = null
        clientWriter = null
        _state.value = _state.value.copy(connectedName = null, remoteState = null)
    }

    fun sendCommand(command: DeviceLinkProtocol.Command) = sendToPeer(
        DeviceLinkProtocol.Message.RemoteCommand(command)
    )

    fun sendVolume(percent: Int) = sendToPeer(
        DeviceLinkProtocol.Message.VolumeSet(percent)
    )

    fun syncSettingsToPeer(context: Context) {
        scope.launch {
            sendToPeer(
                DeviceLinkProtocol.Message.SettingsSync(readSyncableSettings(context))
            )
        }
    }

    private fun sendToPeer(message: DeviceLinkProtocol.Message) {
        val writer = clientWriter ?: return
        scope.launch {
            runCatching {
                synchronized(writer) {
                    writer.write(DeviceLinkProtocol.encode(message))
                    writer.newLine()
                    writer.flush()
                }
            }
        }
    }

    fun unpair(context: Context) {
        disconnectClient()
        stopServer()
        prefs(context).edit().clear().apply()
        _state.value = DeviceLinkUiState()
    }

    // ---- 播放与设置应用 ----

    private suspend fun applyRemoteMessage(
        context: Context,
        message: DeviceLinkProtocol.Message
    ) {
        when (message) {
            is DeviceLinkProtocol.Message.RemoteCommand ->
                withContext(Dispatchers.Main) {
                    when (message.command) {
                        DeviceLinkProtocol.Command.PLAY -> PlayerManager.play()
                        DeviceLinkProtocol.Command.PAUSE -> PlayerManager.pause()
                        DeviceLinkProtocol.Command.TOGGLE -> PlayerManager.togglePlayPause()
                        DeviceLinkProtocol.Command.NEXT -> PlayerManager.next()
                        DeviceLinkProtocol.Command.PREVIOUS -> PlayerManager.previous()
                        DeviceLinkProtocol.Command.VOLUME_UP ->
                            adjustVolume(context, stepUp = true)
                        DeviceLinkProtocol.Command.VOLUME_DOWN ->
                            adjustVolume(context, stepUp = false)
                    }
                }
            is DeviceLinkProtocol.Message.VolumeSet -> setVolumePercent(
                context, message.percent
            )
            is DeviceLinkProtocol.Message.SettingsSync ->
                applySettingsSync(context, message.values)
            else -> Unit
        }
    }

    private fun currentPlaybackState(
        context: Context
    ): DeviceLinkProtocol.Message.State {
        val song = PlayerManager.currentSongFlow.value
        return DeviceLinkProtocol.Message.State(
            DeviceLinkProtocol.PlaybackState(
                isPlaying = PlayerManager.isPlayingFlow.value,
                title = song?.name.orEmpty(),
                artist = song?.artist.orEmpty(),
                positionMs = PlayerManager.playbackPositionFlow.value,
                durationMs = song?.durationMs ?: 0L,
                volumePercent = volumePercent(context)
            )
        )
    }

    private fun audioManager(context: Context): AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun volumePercent(context: Context): Int {
        val manager = audioManager(context)
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0
        return manager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    private fun setVolumePercent(context: Context, percent: Int) {
        val manager = audioManager(context)
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        manager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            (max * percent.coerceIn(0, 100) / 100).coerceIn(0, max),
            0
        )
    }

    private fun adjustVolume(context: Context, stepUp: Boolean) {
        audioManager(context).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (stepUp) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            0
        )
    }

    private suspend fun readSyncableSettings(context: Context): Map<String, Boolean> {
        val repo = SettingsRepository(context)
        return mapOf(
            "playback_fade_in" to repo.playbackFadeInFlow.first(),
            "playback_crossfade_next" to repo.playbackCrossfadeNextFlow.first(),
            "playback_silence_skip" to repo.playbackSilenceSkipFlow.first()
        )
    }

    private suspend fun applySettingsSync(
        context: Context,
        values: Map<String, Boolean>
    ) {
        val repo = SettingsRepository(context)
        values["playback_fade_in"]?.let { repo.setPlaybackFadeIn(it) }
        values["playback_crossfade_next"]?.let { repo.setPlaybackCrossfadeNext(it) }
        values["playback_silence_skip"]?.let { repo.setPlaybackSilenceSkip(it) }
    }

    private fun acquireMulticastLock(context: Context) {
        if (multicastLock?.isHeld == true) return
        val wifi = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        multicastLock = wifi.createMulticastLock("sgmusic-device-link").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun releaseMulticastLock() {
        runCatching { multicastLock?.release() }
        multicastLock = null
    }
}
