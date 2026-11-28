package dev.codacom.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.codacom.ui.screens.ConnectScreen
import dev.codacom.ui.screens.WorkspaceScreen

@Composable
fun CodacomApp(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val notice = state.notice
    val view = LocalView.current

    // Keep the screen on while a workspace is displayed: on aggressive Android
    // builds the tunnel dies as soon as the display sleeps.
    val keepAwake = state.tabs.isNotEmpty() &&
        (state.connection is ConnectionState.Connected || state.reconnecting)
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbar.showSnackbar(notice.message)
            vm.consumeNotice(notice.id)
        }
    }

    when (state.connection) {
        is ConnectionState.Connected -> WorkspaceScreen(vm, state, snackbar)
        else -> ConnectScreen(vm, state, snackbar)
    }
}
