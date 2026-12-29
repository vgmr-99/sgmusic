package moe.ouom.neriplayer.ui.screen.tab.settings.backup

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import moe.ouom.neriplayer.data.settings.generated.AutoSettingsRepository
import moe.ouom.neriplayer.ui.screen.tab.settings.component.backup.SettingsBackupRestoreSection
import moe.ouom.neriplayer.ui.screen.tab.settings.page.SettingsPage
import moe.ouom.neriplayer.ui.screen.tab.settings.state.collectAsStateWithLifecycleCompat
import moe.ouom.neriplayer.ui.viewmodel.BackupRestoreUiState
import moe.ouom.neriplayer.ui.viewmodel.BackupRestoreViewModel
import moe.ouom.neriplayer.ui.viewmodel.ConfigTransferUiState
import moe.ouom.neriplayer.ui.viewmodel.ConfigTransferViewModel

private class BackupSafResultHandler(
    private val context: Context,
    private val playlists: BackupRestoreViewModel,
    private val config: ConfigTransferViewModel
) {
    fun onExportPlaylist(uri: Uri?) {
        if (uri == null) return
        playlists.initialize(context)
        playlists.exportPlaylists(uri)
    }

    fun onImportPlaylist(uri: Uri?) {
        if (uri == null) return
        playlists.initialize(context)
        playlists.importPlaylists(uri)
    }

    fun onImportM3uPlaylist(uri: Uri?) {
        if (uri == null) return
        playlists.initialize(context)
        playlists.importPlaylistFromM3u(uri)
    }

    var pendingCsvPlaylistId: Long? = null

    fun onExportCsvPlaylist(uri: Uri?) {
        val playlistId = pendingCsvPlaylistId
        pendingCsvPlaylistId = null
        if (uri == null || playlistId == null) return
        playlists.initialize(context)
        playlists.exportPlaylistAsCsv(uri, playlistId)
    }

    fun onImportCsvPlaylist(uri: Uri?) {
        if (uri == null) return
        playlists.initialize(context)
        playlists.importPlaylistFromCsv(uri)
    }

    fun onExportConfig(uri: Uri?) {
        if (uri == null) {
            config.cancelExportSelection()
            return
        }
        config.initialize(context)
        config.exportConfig(uri)
    }

    fun onImportConfig(uri: Uri?) {
        if (uri == null) return
        config.initialize(context)
        config.importConfig(uri)
    }
}

internal fun recreateSettingsActivity(context: Context) {
    (context as? Activity)?.recreate()
}

internal class BackupImportRecreateAction(
    private val required: Boolean,
    private val context: Context,
    private val onBeforeLanguageRestart: () -> Unit,
    private val onConsumeRequest: () -> Unit,
    private val onRecreateActivity: (Context) -> Unit
) {
    val effect: suspend CoroutineScope.() -> Unit = { applyIfRequired() }

    fun applyIfRequired() {
        if (!required) return
        onBeforeLanguageRestart()
        onConsumeRequest()
        onRecreateActivity(context)
    }
}

internal class SettingsBackupTransferController(
    val playlistState: BackupRestoreUiState,
    val configState: ConfigTransferUiState,
    private val context: Context,
    private val playlists: BackupRestoreViewModel,
    private val config: ConfigTransferViewModel,
    private val launchPlaylistExport: (String) -> Unit,
    private val launchPlaylistImport: () -> Unit,
    private val launchM3uPlaylistImport: () -> Unit,
    private val launchCsvPlaylistImport: () -> Unit,
    private val requestCsvExportPicker: () -> Unit,
    private val launchConfigImport: () -> Unit
) {
    fun exportPlaylists() {
        if (playlistState.isExporting) return
        playlists.initialize(context)
        launchPlaylistExport(playlists.generateBackupFileName())
    }

    fun importPlaylists() {
        if (!playlistState.isImporting) launchPlaylistImport()
    }

    fun importM3uPlaylist() {
        if (!playlistState.isImporting) launchM3uPlaylistImport()
    }

    fun exportCsvPlaylist() {
        if (playlistState.isExporting) return
        playlists.initialize(context)
        playlists.loadCsvPlaylists(context)
        requestCsvExportPicker()
    }

    fun importCsvPlaylist() {
        if (!playlistState.isImporting) launchCsvPlaylistImport()
    }

    fun exportConfig() {
        if (configState.isExporting) return
        config.initialize(context)
        config.requestExportOptions()
    }

    fun importConfig() {
        if (!configState.isImporting) launchConfigImport()
    }

    fun clearPlaylistExportStatus() = playlists.clearExportStatus()
    fun clearPlaylistImportStatus() = playlists.clearImportStatus()
    fun clearConfigExportStatus() = config.clearExportStatus()
    fun clearConfigImportStatus() = config.clearImportStatus()

    fun observePlaylistCount(context: Context) = playlists.observePlaylistCount(context)
    fun consumeImportRecreateRequest() = config.consumeImportRecreateRequest()
}

@Composable
internal fun rememberSettingsBackupTransferController(
    onBeforeLanguageRestart: () -> Unit
): SettingsBackupTransferController {
    val context = LocalContext.current
    val playlists: BackupRestoreViewModel = viewModel()
    val config: ConfigTransferViewModel = viewModel()
    val playlistState by playlists.uiState.collectAsStateWithLifecycleCompat()
    val configState by config.uiState.collectAsStateWithLifecycleCompat()
    if (configState.requiresAuthStorageConfirmation) {
        SettingsConfigImportStorageWarning(
            onConfirm = config::confirmAuthStorageImport,
            onDismiss = config::cancelAuthStorageImport
        )
    }
    if (configState.requiresConfigPassword) {
        SettingsConfigImportPasswordDialog(
            isPasswordInvalid = configState.isConfigPasswordInvalid,
            onConfirm = config::confirmImportPassword,
            onDismiss = config::cancelAuthStorageImport
        )
    }
    val handler = BackupSafResultHandler(context, playlists, config)
    val exportPlaylist = rememberLauncherForActivityResult(
        contract = CreateDocument("application/json"),
        onResult = handler::onExportPlaylist
    )
    val importPlaylist = rememberLauncherForActivityResult(
        contract = OpenDocument(),
        onResult = handler::onImportPlaylist
    )
    val importM3uPlaylist = rememberLauncherForActivityResult(
        contract = OpenDocument(),
        onResult = handler::onImportM3uPlaylist
    )
    val exportCsvPlaylist = rememberLauncherForActivityResult(
        contract = CreateDocument("text/csv"),
        onResult = handler::onExportCsvPlaylist
    )
    val importCsvPlaylist = rememberLauncherForActivityResult(
        contract = OpenDocument(),
        onResult = handler::onImportCsvPlaylist
    )
    var showCsvExportPicker by remember { mutableStateOf(false) }
    if (showCsvExportPicker) {
        SettingsCsvPlaylistPickerDialog(
            playlists = playlistState.csvPlaylists,
            onSelect = { playlist ->
                showCsvExportPicker = false
                handler.pendingCsvPlaylistId = playlist.id
                playlists.initialize(context)
                exportCsvPlaylist.launch(playlists.generateCsvFileName(playlist.name))
            },
            onDismiss = { showCsvExportPicker = false }
        )
    }
    val exportConfig = rememberLauncherForActivityResult(
        contract = CreateDocument("application/json"),
        onResult = handler::onExportConfig
    )
    val importConfig = rememberLauncherForActivityResult(
        contract = OpenDocument(),
        onResult = handler::onImportConfig
    )
    if (configState.showExportOptions) {
        SettingsConfigExportOptionsDialog(
            onConfirm = { includeLoginState, password ->
                if (config.prepareExport(includeLoginState, password)) {
                    exportConfig.launch(config.generateConfigFileName())
                }
            },
            onDismiss = config::cancelExportSelection
        )
    }
    val controller = SettingsBackupTransferController(
        playlistState = playlistState,
        configState = configState,
        context = context,
        playlists = playlists,
        config = config,
        launchPlaylistExport = { exportPlaylist.launch(it) },
        launchPlaylistImport = { importPlaylist.launch(arrayOf("*/*")) },
        launchM3uPlaylistImport = { importM3uPlaylist.launch(arrayOf("*/*")) },
        launchCsvPlaylistImport = { importCsvPlaylist.launch(arrayOf("*/*")) },
        requestCsvExportPicker = { showCsvExportPicker = true },
        launchConfigImport = { importConfig.launch(arrayOf("*/*")) }
    )
    val recreateAction = BackupImportRecreateAction(
        required = configState.importRequiresActivityRecreate,
        context = context,
        onBeforeLanguageRestart = onBeforeLanguageRestart,
        onConsumeRequest = controller::consumeImportRecreateRequest,
        onRecreateActivity = ::recreateSettingsActivity
    )
    LaunchedEffect(configState.importRequiresActivityRecreate, block = recreateAction.effect)
    return controller
}

@Composable
internal fun ObserveSettingsBackupPlaylistCount(
    page: SettingsPage?,
    context: Context,
    controller: SettingsBackupTransferController
) {
    LaunchedEffect(page, context) {
        if (page == SettingsPage.Backup) controller.observePlaylistCount(context)
    }
}

internal class SettingsBackupRemoteDialogPort(
    val showGitHubConfigDialog: Boolean,
    val showWebDavConfigDialog: Boolean,
    val onOpenGitHubConfig: () -> Unit,
    val onOpenClearGitHubConfig: () -> Unit,
    val onOpenWebDavConfig: () -> Unit,
    val onOpenClearWebDavConfig: () -> Unit
)

internal fun LazyListScope.settingsBackupPageItems(
    controller: SettingsBackupTransferController,
    repository: AutoSettingsRepository,
    scope: CoroutineScope,
    remoteDialogs: SettingsBackupRemoteDialogPort,
    highlightTargetId: String?,
    highlightPulse: Int,
    onHighlightFinished: (() -> Unit)?
) {
    for (cardIndex in 0..4) {
        item(key = "${SettingsPage.Backup.name}:card:$cardIndex") {
            SettingsBackupRestoreSection(
                expanded = true,
                arrowRotation = 0f,
                onExpandedChange = {},
                showHeader = false,
                currentPlaylistCount = controller.playlistState.currentPlaylistCount,
                backupRestoreUiState = controller.playlistState,
                configTransferUiState = controller.configState,
                onExportClick = controller::exportPlaylists,
                onImportClick = controller::importPlaylists,
                onImportM3uClick = controller::importM3uPlaylist,
                onExportCsvClick = controller::exportCsvPlaylist,
                onImportCsvClick = controller::importCsvPlaylist,
                onExportConfigClick = controller::exportConfig,
                onImportConfigClick = controller::importConfig,
                onClearExportStatus = controller::clearPlaylistExportStatus,
                onClearImportStatus = controller::clearPlaylistImportStatus,
                onClearConfigExportStatus = controller::clearConfigExportStatus,
                onClearConfigImportStatus = controller::clearConfigImportStatus,
                autoSettingsRepository = repository,
                scope = scope,
                showGitHubConfigDialog = remoteDialogs.showGitHubConfigDialog,
                showWebDavConfigDialog = remoteDialogs.showWebDavConfigDialog,
                onOpenGitHubConfig = remoteDialogs.onOpenGitHubConfig,
                onOpenClearGitHubConfig = remoteDialogs.onOpenClearGitHubConfig,
                onOpenWebDavConfig = remoteDialogs.onOpenWebDavConfig,
                onOpenClearWebDavConfig = remoteDialogs.onOpenClearWebDavConfig,
                cardIndex = cardIndex,
                highlightTargetId = highlightTargetId,
                highlightPulse = highlightPulse,
                onHighlightFinished = onHighlightFinished
            )
        }
    }
}
