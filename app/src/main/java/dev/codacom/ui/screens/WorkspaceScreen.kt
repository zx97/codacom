package dev.codacom.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import dev.codacom.api.FormInfo
import dev.codacom.R
import dev.codacom.ui.decodeImageUri
import dev.codacom.ui.saveToGallery
import dev.codacom.api.PermissionRequest
import dev.codacom.api.SessionInfo
import dev.codacom.ui.AppViewModel
import dev.codacom.ui.ConnectionState
import dev.codacom.ui.DirBrowser
import dev.codacom.ui.UiState
import dev.codacom.ui.components.AboutDialog
import dev.codacom.ui.components.FormCard
import dev.codacom.ui.components.MessageList
import dev.codacom.ui.shortPath
import dev.codacom.ui.timeAgo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(vm: AppViewModel, state: UiState, snackbar: SnackbarHostState) {
    val connected = state.connection as? ConnectionState.Connected ?: return
    var menuOpen by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showFontSize by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(connected.profile.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${connected.info.hostname.ifBlank { connected.profile.host }} · opencode ${connected.info.version}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_refresh))
                    }
                    IconButton(onClick = { vm.openPicker() }) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.open_session))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.menu))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.forget_host_key)) },
                                onClick = {
                                    menuOpen = false
                                    vm.forgetHostKey()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.update_check)) },
                                onClick = {
                                    menuOpen = false
                                    vm.checkForUpdates(manual = true)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.font_size)) },
                                onClick = {
                                    menuOpen = false
                                    showFontSize = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.resize_photos)) },
                                trailingIcon = {
                                    if (state.resizePhotos) {
                                        Icon(Icons.Default.Check, contentDescription = null)
                                    }
                                },
                                onClick = { vm.setResizePhotos(!state.resizePhotos) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_about)) },
                                onClick = {
                                    menuOpen = false
                                    showAbout = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_disconnect)) },
                                onClick = {
                                    menuOpen = false
                                    vm.disconnect()
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            if (state.reconnecting) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LinearProgressIndicator(Modifier.width(80.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.reconnecting),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SessionTabs(state, vm)
            HorizontalDivider()
            val session = state.session(state.selected)
            if (session == null) {
                EmptyWorkspace(onOpenPicker = { vm.openPicker() }, onCreate = { vm.openBrowser() })
            } else {
                SessionPane(
                    state = state,
                    session = session,
                    running = session.id in state.activeIds,
                    onSend = vm::send,
                    onInterrupt = vm::interrupt,
                    onReply = vm::replyPermission,
                    onFormReply = vm::replyForm,
                    onLoadOlder = vm::loadOlder,
                )
            }
        }
    }

    state.browser?.let { browser ->
        DirectoryBrowser(
            browser = browser,
            onUp = vm::browseUp,
            onOpen = vm::browseTo,
            onCreate = vm::createSessionHere,
            onClose = vm::closeBrowser,
        )
    }

    if (showAbout) {
        AboutDialog { showAbout = false }
    }
    if (showFontSize) {
        FontSizeDialog(
            current = state.fontScale,
            onSelect = { scale ->
                vm.setFontScale(scale)
                showFontSize = false
            },
            onDismiss = { showFontSize = false },
        )
    }

    if (state.pickerOpen) {
        SessionPicker(
            state = state,
            onSelect = vm::openSession,
            onNewSession = { vm.openBrowser() },
            onClose = vm::closePicker,
        )
    }
}

@Composable
private fun FontSizeDialog(current: Float, onSelect: (Float) -> Unit, onDismiss: () -> Unit) {
    val options = listOf(
        0.85f to R.string.font_small,
        1f to R.string.font_normal,
        1.15f to R.string.font_large,
        1.3f to R.string.font_larger,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.font_size)) },
        text = {
            Column {
                options.forEach { (scale, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(scale) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = kotlin.math.abs(current - scale) < 0.01f, onClick = { onSelect(scale) })
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(label))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionTabs(state: UiState, vm: AppViewModel) {
    if (state.tabs.isEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.no_open_tab),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.openPicker() }) { Text(stringResource(R.string.choose_session)) }
        }
        return
    }
    val selectedIndex = state.tabs.indexOf(state.selected).coerceAtLeast(0)
    var editing by remember { mutableStateOf<String?>(null) }
    ScrollableTabRow(selectedTabIndex = selectedIndex, edgePadding = 4.dp) {
        state.tabs.forEach { id ->
            val session = state.session(id)
            val selected = id == state.selected
            val tint = tabColor(state.tabColors[id])
            Tab(
                selected = selected,
                // Long press opens the rename/colour dialog; the click is handled
                // by the combinedClickable modifier so both gestures live together.
                onClick = {},
                modifier = Modifier.combinedClickable(
                    onClick = { vm.selectTab(id) },
                    onLongClick = { editing = id },
                ),
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    tint ?: if (id in state.activeIds) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                                ),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            session?.displayTitle?.take(26) ?: id,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = tint ?: Color.Unspecified,
                        )
                        if (selected) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.close_tab),
                                modifier = Modifier.size(15.dp).clickable { vm.closeTab(id) },
                            )
                        }
                    }
                },
            )
        }
        Tab(
            selected = false,
            onClick = { vm.openPicker() },
            text = { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.open_session), modifier = Modifier.size(18.dp)) },
        )
    }
    editing?.let { id ->
        val session = state.session(id)
        TabEditDialog(
            initialTitle = session?.displayTitle ?: id,
            initialColor = state.tabColors[id],
            onSave = { title, color ->
                if (session != null && title != session.displayTitle) vm.renameSession(id, title)
                if (color != state.tabColors[id]) vm.setTabColor(id, color)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

/** Palette offered in the tab dialog. */
private val TAB_COLORS = listOf(
    "#3B82F6", // blue
    "#22C55E", // green
    "#F59E0B", // amber
    "#EF4444", // red
    "#A855F7", // purple
    "#14B8A6", // teal
    "#EC4899", // pink
    "#64748B", // slate
)

private fun tabColor(hex: String?): Color? =
    hex?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }

@Composable
private fun TabEditDialog(
    initialTitle: String,
    initialColor: String?,
    onSave: (String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var color by remember { mutableStateOf(initialColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tab_rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.tab_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.tab_color), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // "No colour" option
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { color = null },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (color == null) Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        else Text("–", style = MaterialTheme.typography.labelSmall)
                    }
                    TAB_COLORS.forEach { hex ->
                        val selected = color == hex
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(tabColor(hex) ?: Color.Unspecified)
                                .clickable { color = hex },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title.trim(), color) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun SessionPane(
    state: UiState,
    session: SessionInfo,
    running: Boolean,
    onSend: (String, Uri?) -> Unit,
    onInterrupt: () -> Unit,
    onReply: (PermissionRequest, String) -> Unit,
    onFormReply: (FormInfo, kotlinx.serialization.json.JsonObject) -> Unit,
    onLoadOlder: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(session.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                shortPath(session.directory),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                session.agent,
                session.model?.label,
                if (running) stringResource(R.string.session_running) else null,
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val messages = state.messages[session.id].orEmpty()
        Box(Modifier.weight(1f)) {
            if (messages.isEmpty()) {
                EmptyConversation(running)
            } else {
                MessageList(
                    messages = messages,
                    running = running,
                    sessionId = session.id,
                    activity = state.activity,
                    hasOlder = session.id in state.hasOlder,
                    onLoadOlder = onLoadOlder,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        state.forms[session.id].orEmpty().forEach { form ->
            FormCard(form) { answer -> onFormReply(form, answer) }
        }
        state.permissions[session.id].orEmpty().forEach { request ->
            PermissionCard(request, onReply)
        }
        Composer(
            sessionId = session.id,
            running = running,
            sending = state.sending,
            onSend = onSend,
            onInterrupt = onInterrupt,
        )
    }
}

@Composable
private fun PermissionCard(request: PermissionRequest, onReply: (PermissionRequest, String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.permission_requested), style = MaterialTheme.typography.titleSmall)
            Text(request.action, style = MaterialTheme.typography.bodySmall)
            if (request.resources.isNotEmpty()) {
                Text(
                    request.resources.joinToString("\n").take(600),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onReply(request, "once") }) { Text(stringResource(R.string.permission_once)) }
                TextButton(onClick = { onReply(request, "always") }) { Text(stringResource(R.string.permission_always)) }
                TextButton(onClick = { onReply(request, "reject") }) { Text(stringResource(R.string.permission_reject)) }
            }
        }
    }
}

@Composable
private fun Composer(
    sessionId: String,
    running: Boolean,
    sending: Boolean,
    onSend: (String, Uri?) -> Unit,
    onInterrupt: () -> Unit,
) {
    var text by rememberSaveable(sessionId) { mutableStateOf("") }
    var photo by remember(sessionId) { mutableStateOf<Uri?>(null) }
    var pendingUri by remember(sessionId) { mutableStateOf<Uri?>(null) }
    var pendingFile by remember(sessionId) { mutableStateOf<File?>(null) }
    var attachError by remember(sessionId) { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    // The camera writes to a cache file (many OEM camera apps ignore MediaStore
    // URIs); on success the file is copied into Pictures/codacom so it shows up
    // in the gallery, and the cache copy is removed.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val target = pendingUri
        pendingUri = null
        if (target == null) return@rememberLauncherForActivityResult
        if (ok) {
            val temp = pendingFile
            pendingFile = null
            val saved = temp?.let { saveToGallery(context, it) }
            temp?.delete()
            if (saved != null) {
                photo = saved
                attachError = null
            } else {
                attachError = context.getString(R.string.image_unreadable)
            }
        } else {
            pendingFile?.delete()
            pendingFile = null
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            photo = uri
            attachError = null
        }
    }

    fun capture() {
        val dir = File(context.cacheDir, "images").apply { mkdirs() }
        val file = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            attachError = context.getString(R.string.file_share_unavailable)
            return
        }
        pendingFile = file
        pendingUri = uri
        runCatching { camera.launch(uri) }.onFailure {
            pendingFile?.delete()
            pendingFile = null
            pendingUri = null
            attachError = context.getString(R.string.no_camera_app)
        }
    }

    // Android 9 and older need WRITE_EXTERNAL_STORAGE to create the gallery file.
    val storagePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            capture()
        } else {
            attachError = context.getString(R.string.file_share_unavailable)
        }
    }

    fun captureOrRequest() {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            capture()
        }
    }

    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            photo?.let { uri ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    UriThumb(uri, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.photo_ready),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { photo = null }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.remove_photo))
                    }
                }
            }
            attachError?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = { captureOrRequest() }, enabled = !sending) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = stringResource(R.string.take_photo))
                }
                IconButton(onClick = { gallery.launch("image/*") }, enabled = !sending) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = stringResource(R.string.choose_image))
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(stringResource(R.string.message_hint)) },
                    modifier = Modifier.weight(1f),
                    maxLines = 6,
                    shape = RoundedCornerShape(20.dp),
                )
                Spacer(Modifier.width(4.dp))
                // Interrupt stays available, but a message can still be sent: the
                // API queues it until the current turn finishes.
                if (running) {
                    IconButton(onClick = onInterrupt) {
                        Icon(
                            Icons.Default.Stop,
                            contentDescription = stringResource(R.string.action_interrupt),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (sending) {
                    IconButton(onClick = {}, enabled = false) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                } else {
                    IconButton(
                        onClick = {
                            val value = text
                            val picture = photo
                            text = ""
                            photo = null
                            onSend(value, picture)
                        },
                        enabled = text.isNotBlank() || photo != null,
                    ) {
                        Icon(Icons.Default.Send, contentDescription = stringResource(R.string.action_send))
                    }
                }
            }
        }
    }
}

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun UriThumb(uri: Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.Default) { decodeImageUri(context, uri, 256) }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun EmptyConversation(running: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            if (running) stringResource(R.string.waiting_first_message) else stringResource(R.string.no_messages),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyWorkspace(onOpenPicker: () -> Unit, onCreate: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.no_open_sessions), style = MaterialTheme.typography.titleMedium)
            Button(onClick = onOpenPicker) { Text(stringResource(R.string.choose_session)) }
            TextButton(onClick = onCreate) { Text(stringResource(R.string.new_session)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionPicker(
    state: UiState,
    onSelect: (String) -> Unit,
    onNewSession: () -> Unit,
    onClose: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
        Column(Modifier.fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.sessions_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onNewSession) { Text(stringResource(R.string.new_session)) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.filter_sessions)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            val sessions = state.sessions
                .filter { it.parentID == null }
                .filter {
                    query.isBlank() ||
                        it.displayTitle.contains(query, ignoreCase = true) ||
                        it.directory.contains(query, ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<SessionInfo> { it.id in state.activeIds }
                        .thenByDescending { it.time.updated },
                )
            if (sessions.isEmpty()) {
                Text(
                    stringResource(R.string.no_sessions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(sessions, key = { it.id }) { session ->
                        SessionRow(
                            session = session,
                            running = session.id in state.activeIds,
                            opened = session.id in state.tabs,
                            onClick = { onSelect(session.id) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SessionRow(session: SessionInfo, running: Boolean, opened: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (running) MaterialTheme.colorScheme.primary else Color.Transparent),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                session.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    shortPath(session.directory),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    timeAgo(LocalContext.current, session.time.updated),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (opened) {
            Text(
                stringResource(R.string.tab_open),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
