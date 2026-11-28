package dev.codacom.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.codacom.R
import dev.codacom.data.AuthMode
import dev.codacom.data.Profile
import dev.codacom.data.ProfileDraft
import dev.codacom.ui.AppViewModel
import dev.codacom.ui.ConnectionState
import dev.codacom.ui.UiState
import dev.codacom.ui.components.AboutDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(vm: AppViewModel, state: UiState, snackbar: SnackbarHostState) {
    var showAbout by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showAbout = true }) {
                        Icon(Icons.Default.Info, contentDescription = stringResource(R.string.action_about))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { vm.editProfile(null) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.host_title)) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ConnectionBanner(state.connection, vm)
            if (state.profiles.isEmpty()) {
                EmptyHosts(Modifier.weight(1f))
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.profiles, key = { it.id }) { profile ->
                        HostCard(
                            profile = profile,
                            busy = state.connection is ConnectionState.Connecting &&
                                (state.connection as ConnectionState.Connecting).profile.id == profile.id,
                            onConnect = { vm.connect(profile) },
                            onEdit = { vm.editProfile(profile.id) },
                            onDelete = { vm.deleteProfile(profile) },
                        )
                    }
                }
            }
        }
    }
    state.draft?.let { draft -> ProfileEditor(draft, vm) }
    if (showAbout) {
        AboutDialog { showAbout = false }
    }
}

@Composable
private fun ConnectionBanner(connection: ConnectionState, vm: AppViewModel) {
    when (connection) {
        is ConnectionState.Connecting -> Card(
            modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(connection.profile.target, style = MaterialTheme.typography.titleSmall)
                    Text(connection.step, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { vm.disconnect() }) { Text(stringResource(R.string.action_cancel)) }
            }
        }

        is ConnectionState.Failed -> FailureCard(connection, vm)

        else -> {}
    }
}

@Composable
private fun FailureCard(failure: ConnectionState.Failed, vm: AppViewModel) {
    var showDetail by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.connection_failed), style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(8.dp))
            Text(failure.message, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.reconnect() }) { Text(stringResource(R.string.action_retry)) }
                OutlinedButton(onClick = { vm.editProfile(failure.profile.id) }) { Text(stringResource(R.string.action_edit)) }
                TextButton(onClick = { showDetail = !showDetail }) {
                    Text(stringResource(if (showDetail) R.string.action_detail_hide else R.string.action_detail_show))
                }
            }
            if (showDetail) {
                Spacer(Modifier.height(8.dp))
                Text(
                    failure.detail.orEmpty().take(4000),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
    }
}

@Composable
private fun EmptyHosts(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(40.dp))
            Text(stringResource(R.string.hosts_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.hosts_empty_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HostCard(
    profile: Profile,
    busy: Boolean,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Card(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(profile.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    profile.target,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = onEdit,
                        label = {
                            Text(
                                stringResource(if (profile.authMode == AuthMode.PRIVATE_KEY) R.string.chip_private_key else R.string.chip_password),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                    if (profile.remotePort > 0) {
                        AssistChip(
                            onClick = onEdit,
                            label = { Text(stringResource(R.string.chip_remote_port, profile.remotePort), style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
            if (busy) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onConnect) { Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.action_connect)) }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit)) }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete)) }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.host_delete_title)) },
            text = { Text(stringResource(R.string.host_delete_message, profile.displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileEditor(draft: ProfileDraft, vm: AppViewModel) {
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val keyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importKey)
    }

    Dialog(
        onDismissRequest = { vm.dismissDraft() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(if (draft.id.isBlank()) R.string.host_new else R.string.host_edit),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { vm.dismissDraft() }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                    }
                }
                HorizontalDivider()
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = { value -> vm.updateDraft { it.copy(name = value) } },
                        label = { Text(stringResource(R.string.field_name_optional)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draft.host,
                        onValueChange = { value -> vm.updateDraft { it.copy(host = value) } },
                        label = { Text(stringResource(R.string.field_host)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = draft.user,
                            onValueChange = { value -> vm.updateDraft { it.copy(user = value) } },
                            label = { Text(stringResource(R.string.field_user)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = draft.port,
                            onValueChange = { value -> vm.updateDraft { it.copy(port = value.filter(Char::isDigit)) } },
                            label = { Text(stringResource(R.string.field_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(110.dp),
                        )
                    }

                    Text(stringResource(R.string.auth_title), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChipFor(
                            selected = draft.authMode == AuthMode.PASSWORD,
                            label = stringResource(R.string.auth_password),
                            onClick = { vm.updateDraft { it.copy(authMode = AuthMode.PASSWORD) } },
                        )
                        FilterChipFor(
                            selected = draft.authMode == AuthMode.PRIVATE_KEY,
                            label = stringResource(R.string.auth_private_key),
                            onClick = { vm.updateDraft { it.copy(authMode = AuthMode.PRIVATE_KEY) } },
                        )
                    }

                    if (draft.authMode == AuthMode.PASSWORD) {
                        OutlinedTextField(
                            value = draft.password,
                            onValueChange = { value -> vm.updateDraft { it.copy(password = value) } },
                            label = { Text(stringResource(R.string.field_ssh_password)) },
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = stringResource(R.string.show_password),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // A key is either imported in this draft or already stored
                            // for the profile; never show its internal file name.
                            val hasKey = draft.keyFileName != null || draft.keyPem.isNotBlank()
                            OutlinedButton(onClick = { keyPicker.launch(arrayOf("*/*")) }) {
                                Text(stringResource(if (hasKey) R.string.key_replace else R.string.key_import))
                            }
                            Text(
                                stringResource(if (hasKey) R.string.key_stored else R.string.key_none),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                        OutlinedTextField(
                            value = draft.keyPassphrase,
                            onValueChange = { value -> vm.updateDraft { it.copy(keyPassphrase = value) } },
                            label = { Text(stringResource(R.string.field_key_passphrase)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    HorizontalDivider()
                    Text(stringResource(R.string.opencode_service), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.opencode_port_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = draft.remotePort,
                            onValueChange = { value -> vm.updateDraft { it.copy(remotePort = value.filter(Char::isDigit)) } },
                            label = { Text(stringResource(R.string.field_opencode_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(160.dp),
                        )
                        OutlinedTextField(
                            value = draft.opencodePassword,
                            onValueChange = { value -> vm.updateDraft { it.copy(opencodePassword = value) } },
                            label = { Text(stringResource(R.string.field_opencode_password)) },
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.password_auto)) },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { vm.dismissDraft() }) { Text(stringResource(R.string.action_cancel)) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { vm.saveDraft() }) { Text(stringResource(R.string.action_save)) }
                }
            }
        }
    }
}

@Composable
private fun FilterChipFor(selected: Boolean, label: String, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.heightIn(min = 36.dp),
    )
}
