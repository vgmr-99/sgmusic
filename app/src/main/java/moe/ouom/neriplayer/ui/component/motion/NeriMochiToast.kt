package moe.ouom.neriplayer.ui.component.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.MochiUndoToastDefaults
import ui.feice.mochi.basic.rememberMochiToastState

/**
 * 应用级顶部胶囊提示的全局入口。由 [NeriMochiToastHost] 在根界面挂载后生效；
 * 未挂载时返回 false，调用方可回退到原有反馈通道。
 */
internal object NeriMochiToasts {
    private val undoScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var hostState: MochiToastState? = null

    fun attach(state: MochiToastState) {
        hostState = state
    }

    fun detach(state: MochiToastState) {
        if (hostState === state) hostState = null
    }

    fun show(
        title: String,
        subtitle: String? = null,
        durationMillis: Long = 2200L
    ): Boolean {
        val state = hostState ?: return false
        state.show(title = title, subtitle = subtitle, durationMillis = durationMillis)
        return true
    }

    fun showUndo(
        title: String,
        actionLabel: String,
        durationMillis: Long = MochiUndoToastDefaults.DurationMillis,
        onUndo: suspend () -> Unit
    ): Boolean {
        val state = hostState ?: return false
        state.showUndo(
            title = title,
            actionLabel = actionLabel,
            durationMillis = durationMillis
        ) {
            undoScope.launch { runCatching { onUndo() } }
        }
        return true
    }
}

@Composable
internal fun NeriMochiToastHost() {
    val state = rememberMochiToastState()
    DisposableEffect(state) {
        NeriMochiToasts.attach(state)
        onDispose { NeriMochiToasts.detach(state) }
    }
    MochiToastHost(state)
}
