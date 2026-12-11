package dev.codacom.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.codacom.BuildConfig
import dev.codacom.R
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

    val context = LocalContext.current
    state.update?.let { update ->
        AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text(stringResource(R.string.update_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.update_body,
                        update.version,
                        BuildConfig.VERSION_NAME,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.url)))
                    }
                    vm.dismissUpdate()
                }) { Text(stringResource(R.string.update_open)) }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissUpdate() }) {
                    Text(stringResource(R.string.update_later))
                }
            },
        )
    }

    when (state.connection) {
        is ConnectionState.Connected -> WorkspaceScreen(vm, state, snackbar)
        else -> ConnectScreen(vm, state, snackbar)
    }
}
