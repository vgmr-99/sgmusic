package moe.ouom.neriplayer.core.device

import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceLinkProtocolTest {

    @Test
    fun `discovery round trip and rejects foreign packets`() {
        val raw = DeviceLinkProtocol.encodeDiscovery("微光的手机|Pro", 47001)
        val decoded = DeviceLinkProtocol.decodeDiscovery(raw)
        assertEquals("微光的手机|Pro", decoded?.deviceName)
        assertEquals(47001, decoded?.tcpPort)
        assertNull(DeviceLinkProtocol.decodeDiscovery("OTHER|name|47001"))
        assertNull(DeviceLinkProtocol.decodeDiscovery("SGMUSIC-DEVICE-V1|name|99999"))
        assertNull(DeviceLinkProtocol.decodeDiscovery("garbage"))
    }

    @Test
    fun `messages round trip including special characters`() {
        val messages = listOf(
            DeviceLinkProtocol.Message.PairRequest("123456", "Phone|A"),
            DeviceLinkProtocol.Message.PairAccepted("ab12", "Phone B"),
            DeviceLinkProtocol.Message.Auth("token", "Phone C"),
            DeviceLinkProtocol.Message.RemoteCommand(DeviceLinkProtocol.Command.NEXT),
            DeviceLinkProtocol.Message.VolumeSet(55),
            DeviceLinkProtocol.Message.State(
                DeviceLinkProtocol.PlaybackState(true, "歌|名", "歌手;X", 12_000, 240_000, 70)
            ),
            DeviceLinkProtocol.Message.Error("bad_code"),
            DeviceLinkProtocol.Message.Ok
        )
        for (message in messages) {
            assertEquals(message, DeviceLinkProtocol.decode(DeviceLinkProtocol.encode(message)))
        }
    }

    @Test
    fun `settings sync only carries allowlisted keys`() {
        val encoded = DeviceLinkProtocol.encode(
            DeviceLinkProtocol.Message.SettingsSync(
                mapOf(
                    "playback_fade_in" to true,
                    "playback_silence_skip" to false,
                    "download_directory_uri" to true,
                    "media_cache_directory" to true
                )
            )
        )
        val decoded = DeviceLinkProtocol.decode(encoded)
            as DeviceLinkProtocol.Message.SettingsSync
        assertEquals(
            mapOf("playback_fade_in" to true, "playback_silence_skip" to false),
            decoded.values
        )
        // 对端伪造的非白名单键同样被丢弃
        val forged = DeviceLinkProtocol.decode("SETTINGS|download_directory_uri%3D1")
            as DeviceLinkProtocol.Message.SettingsSync
        assertTrue(forged.values.isEmpty())
    }

    @Test
    fun `malformed input decodes to null`() {
        assertNull(DeviceLinkProtocol.decode(""))
        assertNull(DeviceLinkProtocol.decode("CMD|EXPLODE"))
        assertNull(DeviceLinkProtocol.decode("STATE|1|only"))
        assertNull(DeviceLinkProtocol.decode("PAIR|123"))
        assertEquals(
            DeviceLinkProtocol.Message.VolumeSet(100),
            DeviceLinkProtocol.decode("VOLUME|999")
        )
    }

    @Test
    fun `pairing code expires and locks after too many attempts`() {
        val session = PairingSession("123456", issuedAtMs = 1_000L)
        assertFalse(session.tryPair("000000", nowMs = 2_000L))
        assertTrue(session.tryPair("123456", nowMs = 3_000L))
        // 成功一次即失效
        assertFalse(session.tryPair("123456", nowMs = 4_000L))

        val expired = PairingSession("123456", issuedAtMs = 0L)
        assertFalse(
            expired.tryPair("123456", nowMs = DeviceLinkProtocol.PAIRING_CODE_TTL_MS + 1)
        )

        val locked = PairingSession("123456", issuedAtMs = 0L)
        repeat(DeviceLinkProtocol.PAIRING_MAX_ATTEMPTS) {
            assertFalse(locked.tryPair("999999", nowMs = 1_000L))
        }
        assertFalse(locked.tryPair("123456", nowMs = 1_000L))
    }

    @Test
    fun `generated codes and tokens have expected shape`() {
        val random = SecureRandom(byteArrayOf(1, 2, 3, 4))
        val code = DeviceLinkProtocol.generatePairingCode(random)
        assertEquals(DeviceLinkProtocol.PAIRING_CODE_LENGTH, code.length)
        assertTrue(code.all { it.isDigit() })
        val token = DeviceLinkProtocol.generateToken(random)
        assertEquals(DeviceLinkProtocol.TOKEN_BYTES * 2, token.length)
        assertTrue(token.all { it in '0'..'9' || it in 'a'..'f' })
        assertTrue(DeviceLinkProtocol.secretsEqual(token, token))
        assertFalse(DeviceLinkProtocol.secretsEqual(token, token.dropLast(1) + "0"))
    }
}
