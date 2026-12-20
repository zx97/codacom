package dev.codacom.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.annotation.StringRes
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.codacom.BuildConfig
import dev.codacom.api.ApiException
import dev.codacom.api.EventEnvelope
import dev.codacom.api.FormInfo
import dev.codacom.api.Message
import dev.codacom.api.OpenCodeClient
import dev.codacom.api.PermissionRequest
import dev.codacom.api.ServerInfo
import dev.codacom.api.SessionInfo
import dev.codacom.data.AuthMode
import dev.codacom.data.Profile
import dev.codacom.data.ProfileDraft
import dev.codacom.data.ProfileSecrets
import dev.codacom.data.ValidationError
import dev.codacom.data.ProfileStore
import dev.codacom.data.UpdateInfo
import dev.codacom.data.Updates
import dev.codacom.R
import dev.codacom.notif.Notifier
import dev.codacom.ssh.Discovery
import dev.codacom.ssh.SshException
import dev.codacom.ssh.SshFailure
import dev.codacom.ssh.SshTunnel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayOutputStream
import java.io.File

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val profile: Profile, val step: String) : ConnectionState
    data class Connected(val profile: Profile, val info: ServerInfo, val localPort: Int) : ConnectionState
    data class Failed(val profile: Profile, val message: String, val detail: String?) : ConnectionState
}

data class Notice(val message: String, val isError: Boolean = false, val id: Long = System.nanoTime())

/** Directory picker state while creating a new session. */
data class DirBrowser(
    val path: String,
    val entries: List<String> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

data class UiState(
    val profiles: List<Profile> = emptyList(),
    val draft: ProfileDraft? = null,
    val connection: ConnectionState = ConnectionState.Disconnected,
    val sessions: List<SessionInfo> = emptyList(),
    val activeIds: Set<String> = emptySet(),
    val tabs: List<String> = emptyList(),
    val selected: String? = null,
    val messages: Map<String, List<Message>> = emptyMap(),
    /** Sessions that still have older messages to load. */
    val hasOlder: Set<String> = emptySet(),
    val permissions: Map<String, List<PermissionRequest>> = emptyMap(),
    val forms: Map<String, List<FormInfo>> = emptyMap(),
    val pickerOpen: Boolean = false,
    val browser: DirBrowser? = null,
    val reconnecting: Boolean = false,
    /** Live activity of the selected session ("Thinking…", "Tool: …"). */
    val activity: String? = null,
    /** True while a message (and its attachment) is being uploaded. */
    val sending: Boolean = false,
    /** When false (default) photos are sent untouched; true restores the 1024 px downscale. */
    val resizePhotos: Boolean = false,
    /** Text scale chosen in the menu: 1.0 is the system size. */
    val fontScale: Float = 1f,
    /** Set when a newer release exists; the UI shows a dialog. */
    val update: UpdateInfo? = null,
    /** Tab colours of the connected profile: session id -> "#RRGGBB". */
    val tabColors: Map<String, String> = emptyMap(),
    val notice: Notice? = null,
) {
    val connectedProfile: Profile? get() = (connection as? ConnectionState.Connected)?.profile
    fun session(id: String?): SessionInfo? = sessions.firstOrNull { it.id == id }
    val rootSessions: List<SessionInfo> get() = sessions.filter { it.parentID == null }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    /** Translated string from resources, for the notices and connection steps. */
    private fun str(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private val store = ProfileStore(app)
    private val notifier = Notifier(app)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var tunnel: SshTunnel? = null
    private var api: OpenCodeClient? = null
    private var connectJob: Job? = null
    private var eventJob: Job? = null
    private var refreshJob: Job? = null
    private var attentionJob: Job? = null
    private val signals = Channel<String?>(Channel.CONFLATED)
    private var appVisible = false
    private val olderCursors = HashMap<String, String?>()
    private var pendingSessionId: String? = null

    init {
        val profiles = store.list()
        _state.update {
            it.copy(
                profiles = profiles,
                resizePhotos = store.resizePhotos,
                fontScale = store.fontScale,
            )
        }
        // Resume the previous workspace after the process was killed, so a
        // session is never "lost" just because Android reclaimed the app.
        val last = store.lastProfileId()?.let { id -> profiles.firstOrNull { it.id == id } }
        if (last != null && store.readTabs(last.id).tabs.isNotEmpty()) {
            connect(last)
        }
        checkForUpdates()
    }

    // ---------------------------------------------------------------- profiles

    fun editProfile(profileId: String?) {
        val existing = profileId?.let { store.get(it) }
        val secrets = existing?.let { store.secrets(it.id) } ?: ProfileSecrets()
        val draft = if (existing == null) {
            ProfileDraft()
        } else {
            ProfileDraft(
                id = existing.id,
                name = existing.name,
                host = existing.host,
                port = existing.port.toString(),
                user = existing.user,
                authMode = existing.authMode,
                password = secrets.sshPassword,
                keyFileName = existing.keyFileName,
                keyPassphrase = secrets.keyPassphrase,
                remotePort = existing.remotePort.toString(),
                opencodePassword = secrets.opencodePassword,
                hasStoredSecrets = true,
            )
        }
        _state.update { it.copy(draft = draft) }
    }

    fun updateDraft(transform: (ProfileDraft) -> ProfileDraft) {
        _state.update { state -> state.copy(draft = state.draft?.let(transform)) }
    }

    fun dismissDraft() = _state.update { it.copy(draft = null) }

    fun importKey(uri: Uri) {
        viewModelScope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                _state.update { it.copy(notice = Notice(str(R.string.error_read_key), isError = true)) }
            } else {
                updateDraft { it.copy(keyPem = text) }
            }
        }
    }

    fun clearImportedKey() = updateDraft { it.copy(keyPem = "", keyFileName = null) }

    fun saveDraft() {
        val draft = _state.value.draft ?: return
        val problem = draft.validate()
        if (problem != null) {
            val message = when (problem) {
                ValidationError.HOST_MISSING -> R.string.validation_host_missing
                ValidationError.USER_MISSING -> R.string.validation_user_missing
                ValidationError.SSH_PORT -> R.string.validation_ssh_port
                ValidationError.OPENCODE_PORT -> R.string.validation_opencode_port
                ValidationError.PASSWORD_MISSING -> R.string.validation_password_missing
                ValidationError.KEY_MISSING -> R.string.validation_key_missing
            }
            _state.update { it.copy(notice = Notice(str(message), isError = true)) }
            return
        }
        var profile = draft.toProfile()
        val previous = profile.id.takeIf { it.isNotBlank() }?.let { store.secrets(it) } ?: ProfileSecrets()
        profile = store.save(profile)

        var keyFileName = profile.keyFileName ?: previous.keyFileName
        if (draft.authMode == AuthMode.PRIVATE_KEY && draft.keyPem.isNotBlank()) {
            keyFileName = store.importKey(profile.id, draft.keyPem)
            profile = store.save(profile.copy(keyFileName = keyFileName))
        }
        if (draft.authMode == AuthMode.PASSWORD) {
            keyFileName = null
            profile = store.save(profile.copy(keyFileName = null))
        }

        store.saveSecrets(
            profile.id,
            ProfileSecrets(
                sshPassword = draft.password.ifBlank { previous.sshPassword },
                keyFileName = keyFileName,
                keyPassphrase = draft.keyPassphrase.ifBlank { previous.keyPassphrase },
                opencodePassword = draft.opencodePassword,
            ),
        )
        _state.update {
            it.copy(
                profiles = store.list(),
                draft = null,
                notice = Notice(str(R.string.notice_host_saved, profile.displayName)),
            )
        }
    }

    fun deleteProfile(profile: Profile) {
        if (_state.value.connectedProfile?.id == profile.id) disconnect()
        store.delete(profile)
        store.forgetHostKey(profile.hostKeyId)
        _state.update {
            it.copy(
                profiles = store.list(),
                notice = Notice(str(R.string.notice_host_deleted, profile.displayName)),
            )
        }
    }

    // -------------------------------------------------------------- connection

    fun connect(profile: Profile, resetUi: Boolean = true) {
        connectJob?.cancel()
        teardown()
        val secrets = store.secrets(profile.id)
        val keyFile = store.keyFile(profile.id)
        connectJob = viewModelScope.launch {
            _state.update { state ->
                if (resetUi) {
                    state.copy(
                        connection = ConnectionState.Connecting(profile, str(R.string.connecting_ssh, profile.target)),
                        messages = emptyMap(),
                        permissions = emptyMap(),
                        forms = emptyMap(),
                        tabs = emptyList(),
                        selected = null,
                        sessions = emptyList(),
                        activeIds = emptySet(),
                        pickerOpen = false,
                        browser = null,
                        reconnecting = false,
                    )
                } else {
                    // Keep the current Connected state so the workspace stays on screen;
                    // only the small "reconnecting" banner changes.
                    state.copy(reconnecting = true, pickerOpen = false, browser = null)
                }
            }
            val ssh = SshTunnel(
                profile = profile,
                secrets = secrets,
                keyFile = keyFile,
                knownHostKey = store.knownHostKey(profile.hostKeyId),
                rememberHostKey = { fingerprint -> store.rememberHostKey(profile.hostKeyId, fingerprint) },
            )
            try {
                withContext(Dispatchers.IO) { ssh.connect() }
                if (resetUi) {
                    _state.update {
                        it.copy(connection = ConnectionState.Connecting(profile, str(R.string.connecting_service)))
                    }
                }
                val endpoint = withContext(Dispatchers.IO) { Discovery.resolve(ssh, profile, secrets) }
                if (resetUi) {
                    _state.update {
                        it.copy(connection = ConnectionState.Connecting(profile, str(R.string.connecting_tunnel)))
                    }
                }
                val localPort = withContext(Dispatchers.IO) { ssh.forward("127.0.0.1", endpoint.port) }
                val client = OpenCodeClient("http://127.0.0.1:$localPort", endpoint.password)
                val info = withContext(Dispatchers.IO) { client.info() }
                val sessions = withContext(Dispatchers.IO) { client.sessions() }
                val active = withContext(Dispatchers.IO) { client.activeSessionIds() }

                tunnel = ssh
                api = client

                val activeTabs = sessions
                    .filter { it.id in active }
                    .sortedByDescending { it.time.updated }
                    .map { it.id }
                val saved = store.readTabs(profile.id)
                val savedTabs = saved.tabs.filter { id -> sessions.any { it.id == id } }
                val initialTabs = (savedTabs + activeTabs).distinct().take(6)
                val initialSelected = saved.selected?.takeIf { it in initialTabs } ?: initialTabs.firstOrNull()

                _state.update { state ->
                    val tabs = if (resetUi) {
                        initialTabs
                    } else {
                        val kept = state.tabs.filter { id -> sessions.any { it.id == id } }
                        kept.ifEmpty { initialTabs }
                    }
                    val selected = if (resetUi) {
                        initialSelected
                    } else {
                        state.selected?.takeIf { it in tabs } ?: tabs.firstOrNull()
                    }
                    state.copy(
                        connection = ConnectionState.Connected(profile, info, localPort),
                        sessions = sessions,
                        activeIds = active,
                        tabs = tabs,
                        selected = selected,
                        reconnecting = false,
                        tabColors = store.tabColors(profile.id),
                        notice = Notice(
                            if (resetUi) str(
                                R.string.connected_to,
                                info.hostname.ifBlank { profile.host },
                                info.version,
                            )
                            else str(R.string.reconnected_to, info.hostname.ifBlank { profile.host }),
                        ),
                    )
                }
                store.setLastProfile(profile.id)
                persistTabs()
                selectedOrFirst()?.let { id -> loadMessages(id, force = true) }
                loadAttention()
                openPendingSession()
                startStreams()
            } catch (e: CancellationException) {
                ssh.close()
                throw e
            } catch (e: Exception) {
                ssh.close()
                val message = when (e) {
                    is ApiException -> str(R.string.error_api_refused, e.message.orEmpty())
                    is SshException -> sshMessage(e)
                    else -> e.message ?: e.javaClass.simpleName
                }
                _state.update {
                    it.copy(
                        connection = ConnectionState.Failed(profile, message, e.stackTraceToString()),
                        reconnecting = false,
                    )
                }
            }
        }
    }

    fun reconnect() {
        val profile = (_state.value.connection as? ConnectionState.Failed)?.profile
            ?: _state.value.connectedProfile
        if (profile != null) connect(store.get(profile.id) ?: profile, resetUi = _state.value.tabs.isEmpty())
    }

    fun disconnect() {
        connectJob?.cancel()
        _state.value.connectedProfile?.let { store.clearTabs(it.id) }
        teardown()
        _state.update {
            it.copy(
                connection = ConnectionState.Disconnected,
                sessions = emptyList(),
                activeIds = emptySet(),
                tabs = emptyList(),
                selected = null,
                messages = emptyMap(),
                permissions = emptyMap(),
                forms = emptyMap(),
                pickerOpen = false,
                browser = null,
                reconnecting = false,
            )
        }
    }

    private fun teardown() {
        eventJob?.cancel()
        refreshJob?.cancel()
        attentionJob?.cancel()
        eventJob = null
        refreshJob = null
        attentionJob = null
        runCatching { api?.close() }
        runCatching { tunnel?.close() }
        api = null
        tunnel = null
    }

    /** Called from the activity lifecycle: revalidate the tunnel when coming back. */
    fun onAppVisible(visible: Boolean) {
        appVisible = visible
        if (!visible) return
        notifier.cancelAll()
        _state.value.selected?.let { notifier.cancelFor(it) }
        val connected = _state.value.connection as? ConnectionState.Connected ?: return
        if (_state.value.reconnecting || connectJob?.isActive == true) return
        viewModelScope.launch {
            val alive = withContext(Dispatchers.IO) {
                tunnel?.isOpen() == true && (api?.ping() ?: false)
            }
            if (!alive) {
                _state.update { it.copy(reconnecting = true) }
                connect(connected.profile, resetUi = _state.value.tabs.isEmpty())
            } else {
                refresh()
            }
        }
    }

    /** Entry point for a notification tap. */
    fun handleSessionIntent(sessionId: String) {
        pendingSessionId = sessionId
        openPendingSession()
    }

    private fun openPendingSession() {
        val id = pendingSessionId ?: return
        if (_state.value.connection !is ConnectionState.Connected) return
        if (_state.value.session(id) == null) return
        pendingSessionId = null
        openSession(id)
    }

    // ------------------------------------------------------------------- tabs

    fun openPicker() = _state.update { it.copy(pickerOpen = true) }
    fun closePicker() = _state.update { it.copy(pickerOpen = false) }

    fun openSession(sessionId: String) {
        _state.update { state ->
            val tabs = if (sessionId in state.tabs) state.tabs else state.tabs + sessionId
            state.copy(tabs = tabs, selected = sessionId, pickerOpen = false)
        }
        persistTabs()
        notifier.cancelFor(sessionId)
        loadMessages(sessionId, force = true)
        loadAttention()
    }

    fun selectTab(sessionId: String) {
        notifier.cancelFor(sessionId)
        _state.update { it.copy(selected = sessionId) }
        persistTabs()
        loadMessages(sessionId)
        loadAttention()
    }

    fun closeTab(sessionId: String) {
        _state.update { state ->
            val tabs = state.tabs - sessionId
            val selected = if (state.selected == sessionId) tabs.lastOrNull() else state.selected
            state.copy(
                tabs = tabs,
                selected = selected,
                messages = state.messages - sessionId,
                permissions = state.permissions - sessionId,
                forms = state.forms - sessionId,
            )
        }
        persistTabs()
    }

    // ------------------------------------------------------- session creation

    fun openBrowser(startPath: String? = null) {
        val known = startPath
            ?: _state.value.session(_state.value.selected)?.directory
            ?: _state.value.rootSessions.firstOrNull()?.directory
        if (!known.isNullOrBlank()) {
            _state.update { it.copy(browser = DirBrowser(path = known), pickerOpen = false) }
            loadBrowser(known)
            return
        }
        val client = api ?: return
        viewModelScope.launch {
            val default = runCatching {
                withContext(Dispatchers.IO) { client.location().directory }
            }.getOrNull()
            if (default.isNullOrBlank()) {
                _state.update { it.copy(notice = Notice(str(R.string.error_no_directory), isError = true)) }
            } else {
                _state.update { it.copy(browser = DirBrowser(path = default), pickerOpen = false) }
                loadBrowser(default)
            }
        }
    }

    fun browseTo(path: String) = loadBrowser(path)

    fun browseUp() {
        _state.value.browser?.let { loadBrowser(parentPath(it.path)) }
    }

    fun closeBrowser() = _state.update { it.copy(browser = null) }

    private fun loadBrowser(path: String) {
        val client = api ?: return
        viewModelScope.launch {
            _state.update { it.copy(browser = (it.browser ?: DirBrowser(path)).copy(path = path, loading = true, error = null)) }
            runCatching { withContext(Dispatchers.IO) { client.listDirectory(path) } }
                .onSuccess { listing ->
                    val base = listing.location?.directory ?: path
                    val directories = listing.data
                        .filter { it.type == "directory" }
                        .map { resolvePath(base, it.path.trimEnd('/')) }
                        .distinct()
                        .sorted()
                    _state.update {
                        it.copy(browser = it.browser?.copy(path = path, entries = directories, loading = false, error = null))
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    _state.update { it.copy(browser = it.browser?.copy(loading = false, error = humanError(e))) }
                }
        }
    }

    fun createSessionHere() {
        val path = _state.value.browser?.path ?: return
        val client = api ?: return
        _state.update { it.copy(browser = it.browser?.copy(loading = true, error = null)) }
        viewModelScope.launch {
            try {
                val created = withContext(Dispatchers.IO) { client.createSession(path) }
                _state.update { state ->
                    state.copy(
                        browser = null,
                        sessions = (state.sessions + created).distinctBy { it.id }.sortedByDescending { it.time.updated },
                        tabs = state.tabs + created.id,
                        selected = created.id,
                        pickerOpen = false,
                        notice = Notice(str(R.string.notice_session_created, shortPath(path))),
                    )
                }
                persistTabs()
                notifier.cancelFor(created.id)
                loadMessages(created.id, force = true)
                refresh()
            } catch (e: Exception) {
                _state.update { it.copy(browser = it.browser?.copy(loading = false, error = humanError(e))) }
            }
        }
    }

    /** Photos are sent untouched by default; this restores the 1024 px downscale. */
    fun setResizePhotos(enabled: Boolean) {
        store.resizePhotos = enabled
        _state.update { it.copy(resizePhotos = enabled) }
    }

    /** Asks GitHub for the latest release; silent unless the user asked for it. */
    fun checkForUpdates(manual: Boolean = false) {
        viewModelScope.launch {
            val latest = Updates.latest()
            if (latest == null) {
                if (manual) {
                    _state.update { it.copy(notice = Notice(str(R.string.update_none, BuildConfig.VERSION_NAME), isError = true)) }
                }
                return@launch
            }
            if (Updates.isNewer(latest.version, BuildConfig.VERSION_NAME)) {
                _state.update { it.copy(update = latest) }
            } else if (manual) {
                _state.update { it.copy(notice = Notice(str(R.string.update_none, BuildConfig.VERSION_NAME))) }
            }
        }
    }

    fun dismissUpdate() = _state.update { it.copy(update = null) }

    /** Applies a text scale to the whole UI (1.0 = system size). */
    fun setFontScale(scale: Float) {
        store.fontScale = scale
        _state.update { it.copy(fontScale = store.fontScale) }
    }

    // ------------------------------------------------------------------- chat

    fun send(text: String, photo: Uri? = null) {
        val message = text.trim()
        if (message.isEmpty() && photo == null) return
        val sessionId = _state.value.selected ?: return
        val client = api ?: run {
            _state.update { it.copy(notice = Notice(str(R.string.error_busy), isError = true)) }
            return
        }
        val ssh = tunnel
        if (photo != null && ssh == null) {
            _state.update { it.copy(notice = Notice(str(R.string.error_busy_photo), isError = true)) }
            return
        }
        val directory = _state.value.session(sessionId)?.directory
        viewModelScope.launch {
            _state.update { it.copy(sending = true) }
            try {
                val files = if (photo != null && ssh != null) {
                    val prepared = withContext(Dispatchers.IO) { preparePhoto(photo) }
                    val remotePath = withContext(Dispatchers.IO) { ssh.upload(prepared.first, prepared.second) }
                    listOf(OpenCodeClient.PromptFile(uri = "file://$remotePath", name = prepared.first))
                } else {
                    emptyList()
                }
                // While the agent works, queue the message instead of refusing it.
                val delivery = if (sessionId in _state.value.activeIds) "queue" else null
                withContext(Dispatchers.IO) {
                    client.prompt(sessionId, directory, message, files, delivery)
                }
                loadMessages(sessionId, force = true)
            } catch (e: Exception) {
                _state.update { it.copy(notice = Notice(humanError(e), isError = true)) }
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    /**
     * Returns the bytes to upload. By default the original file is sent as-is;
     * with the "resize" option enabled the image is downscaled to 1024 px,
     * rotated according to EXIF and re-encoded as JPEG q78.
     */
    private fun preparePhoto(uri: Uri): Pair<String, ByteArray> {
        val name = "photo-${System.currentTimeMillis()}.jpg"
        val context = getApplication<Application>()
        val raw = readImageBytes(context, uri) ?: return name to ByteArray(0)
        if (!store.resizePhotos) return name to raw

        val bitmap = decodeImageUri(context, uri, MAX_IMAGE_DIM) ?: return name to raw
        val rotation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }?.let { exif ->
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        val oriented = if (rotation != 0f) {
            Bitmap.createBitmap(
                bitmap,
                0,
                0,
                bitmap.width,
                bitmap.height,
                Matrix().apply { postRotate(rotation) },
                true,
            ).also { bitmap.recycle() }
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        oriented.compress(Bitmap.CompressFormat.JPEG, 78, out)
        oriented.recycle()
        return name to out.toByteArray()
    }

    fun interrupt() {
        val sessionId = _state.value.selected ?: return
        val client = api ?: run {
            _state.update { it.copy(notice = Notice(str(R.string.error_busy), isError = true)) }
            return
        }
        val directory = _state.value.session(sessionId)?.directory
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { client.interrupt(sessionId, directory) }
            } catch (e: Exception) {
                _state.update { it.copy(notice = Notice(humanError(e), isError = true)) }
            }
        }
    }

    fun replyPermission(request: PermissionRequest, decision: String) {
        val client = api ?: return
        val directory = _state.value.session(request.sessionID)?.directory
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.replyPermission(request.sessionID, request.id, directory, decision)
                }
                loadAttention(request.sessionID)
            } catch (e: Exception) {
                _state.update { it.copy(notice = Notice(humanError(e), isError = true)) }
            }
        }
    }

    fun replyForm(form: FormInfo, answer: JsonObject) {
        val client = api ?: return
        val directory = _state.value.session(form.sessionID)?.directory
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { client.replyForm(form.sessionID, form.id, directory, answer) }
                loadAttention(form.sessionID)
            } catch (e: Exception) {
                _state.update { it.copy(notice = Notice(humanError(e), isError = true)) }
            }
        }
    }

    fun refresh() {
        signals.trySend(_state.value.selected)
    }

    /** Loads the next older page of the selected session. */
    fun loadOlder() {
        val sessionId = _state.value.selected ?: return
        val client = api ?: return
        val cursor = olderCursors[sessionId] ?: return
        val directory = _state.value.session(sessionId)?.directory
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { client.messages(sessionId, directory, cursor = cursor) }
            }.onSuccess { page ->
                olderCursors[sessionId] = page.nextCursor
                _state.update { state ->
                    val merged = mergeMessages(state.messages[sessionId].orEmpty(), page.messages)
                    state.copy(
                        messages = state.messages + (sessionId to merged),
                        hasOlder = if (page.nextCursor != null) state.hasOlder + sessionId
                                   else state.hasOlder - sessionId,
                    )
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = Notice(humanError(e), isError = true)) }
            }
        }
    }

    fun forgetHostKey() {
        val profile = _state.value.connectedProfile ?: return
        store.forgetHostKey(profile.hostKeyId)
        _state.update {
            it.copy(notice = Notice(str(R.string.notice_host_key_forgotten)))
        }
    }

    fun consumeNotice(id: Long) {
        _state.update { if (it.notice?.id == id) it.copy(notice = null) else it }
    }

    // ----------------------------------------------------------------- streams

    private fun startStreams() {
        eventJob = viewModelScope.launch {
            var failures = 0
            while (isActive) {
                val client = api ?: break
                try {
                    client.events().collect { event ->
                        failures = 0
                        handleEvent(event)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (api == null) break
                    failures++
                    if (failures >= 3) {
                        val profile = _state.value.connectedProfile ?: break
                        if (appVisible && !_state.value.reconnecting && connectJob?.isActive != true) {
                            _state.update { it.copy(reconnecting = true) }
                            val resetUi = _state.value.tabs.isEmpty()
                            viewModelScope.launch { connect(profile, resetUi) }
                        }
                        break
                    }
                    delay(2_000)
                }
            }
        }
        refreshJob = viewModelScope.launch {
            for (signal in signals) {
                if (api == null) break
                delay(600)
                while (signals.tryReceive().isSuccess) { /* coalesce bursts */ }
                refreshFromServer(signal ?: _state.value.selected)
            }
        }
    }

    private fun handleEvent(event: EventEnvelope) {
        val data = event.data as? JsonObject
        val sessionId = data?.text("sessionID")
            ?: (data?.get("form") as? JsonObject)?.text("sessionID")
            ?: (data?.get("request") as? JsonObject)?.text("sessionID")
        val activity: String? = when {
            event.type.startsWith("session.reasoning.") -> str(R.string.activity_thinking)
            event.type.startsWith("session.text.") -> str(R.string.activity_answer)
            event.type == "session.tool.called" || event.type.startsWith("session.tool.input.") ->
                (data?.get("name") as? JsonPrimitive)?.contentOrNull
                    ?.let { str(R.string.activity_tool, it) } ?: str(R.string.activity_tool_generic)
            event.type == "session.step.started" -> str(R.string.activity_step)
            event.type.startsWith("session.compaction.") -> str(R.string.activity_compacting)
            event.type == "session.retry.scheduled" -> str(R.string.activity_retry)
            event.type == "session.execution.succeeded" ||
                event.type == "session.execution.failed" ||
                event.type == "session.execution.interrupted" ||
                event.type == "session.idle" -> ""
            else -> null
        }
        if (activity != null && (sessionId == null || sessionId == _state.value.selected)) {
            _state.update { it.copy(activity = activity.ifEmpty { null }) }
        }

        when (event.type) {
            "session.execution.succeeded" ->
                notifyTurn(sessionId, str(R.string.notification_turn_done))
            "session.execution.failed" ->
                notifyTurn(sessionId, str(R.string.notification_turn_failed))
            "session.execution.interrupted" ->
                notifyTurn(sessionId, str(R.string.notification_turn_interrupted))
            "permission.asked" -> notifyAttention(
                sessionId,
                str(R.string.notification_permission_title),
                (data?.get("request") as? JsonObject)?.text("action")
                    ?: str(R.string.notification_permission_body),
            )
            "form.created" -> notifyAttention(
                sessionId,
                str(R.string.notification_form_title),
                (data?.get("form") as? JsonObject)?.text("title")
                    ?: str(R.string.notification_form_body),
            )
        }
        signals.trySend(sessionId)
    }

    private fun notifyTurn(sessionId: String?, title: String) {
        val id = sessionId ?: return
        val session = _state.value.session(id) ?: return
        if (session.parentID != null) return
        if (appVisible && _state.value.selected == id) return
        notifier.turnFinished(id, session.displayTitle, title)
    }

    private fun notifyAttention(sessionId: String?, title: String, text: String) {
        val id = sessionId ?: return
        val session = _state.value.session(id) ?: return
        if (session.parentID != null) return
        if (appVisible && _state.value.selected == id) return
        notifier.needsAttention(id, title, "$text · ${session.displayTitle}")
    }

    private suspend fun refreshFromServer(focus: String?) {
        val client = api ?: return
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val sessions = client.sessions()
                val active = client.activeSessionIds()
                sessions to active
            }
        }
        result.onSuccess { (sessions, active) ->
            _state.update { state ->
                val known = sessions.associateBy { it.id }
                val missingTabs = state.tabs.filter { it !in known }.mapNotNull { id -> state.session(id) }
                val merged = (sessions + missingTabs).distinctBy { it.id }.sortedByDescending { it.time.updated }
                val tabs = state.tabs.filter { id -> merged.any { it.id == id } }
                state.copy(
                    sessions = merged,
                    activeIds = active,
                    tabs = tabs,
                    selected = state.selected?.takeIf { it in tabs } ?: tabs.lastOrNull(),
                )
            }
            persistTabs()
            openPendingSession()
        }.onFailure { e ->
            if (e is CancellationException) throw e
            _state.update { it.copy(notice = Notice(humanError(e), isError = true)) }
        }
        (focus ?: _state.value.selected)?.let { loadMessages(it) }
        loadAttention()
    }

    private fun selectedOrFirst(): String? = _state.value.selected ?: _state.value.tabs.firstOrNull()

    /** Remembers the open tabs of the connected profile for the next launch. */
    /** Renames the session on the server (all clients see it). */
    fun renameSession(sessionId: String, title: String) {
        val client = api ?: return
        val clean = title.trim()
        if (clean.isEmpty()) return
        val directory = _state.value.session(sessionId)?.directory
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { client.renameSession(sessionId, clean, directory) }
            }.onSuccess {
                _state.update { st ->
                    st.copy(sessions = st.sessions.map { if (it.id == sessionId) it.copy(title = clean) else it })
                }
            }.onFailure { e ->
                _state.update { st -> st.copy(notice = Notice(humanError(e), isError = true)) }
            }
        }
    }

    /** Stores a tab colour (null clears it) for the connected profile. */
    fun setTabColor(sessionId: String, color: String?) {
        val profileId = _state.value.connectedProfile?.id ?: return
        store.setTabColor(profileId, sessionId, color)
        _state.update { it.copy(tabColors = store.tabColors(profileId)) }
    }

    private fun persistTabs() {
        val state = _state.value
        val profileId = state.connectedProfile?.id ?: return
        store.saveTabs(profileId, state.tabs, state.selected)
    }

    private fun loadMessages(sessionId: String, force: Boolean = false) {
        val client = api ?: return
        val state = _state.value
        if (!force && state.selected != sessionId && sessionId !in state.tabs) return
        val directory = state.session(sessionId)?.directory
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { client.messages(sessionId, directory) }
            }.onSuccess { page ->
                if (olderCursors[sessionId] == null) olderCursors[sessionId] = page.nextCursor
                _state.update { state ->
                    val merged = mergeMessages(state.messages[sessionId].orEmpty(), page.messages)
                    state.copy(
                        messages = state.messages + (sessionId to merged),
                        hasOlder = if (olderCursors[sessionId] != null) state.hasOlder + sessionId
                                   else state.hasOlder - sessionId,
                    )
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = Notice(humanError(e), isError = true)) }
            }
        }
    }

    private fun loadAttention(sessionId: String? = _state.value.selected) {
        val client = api ?: return
        val id = sessionId ?: return
        val directory = _state.value.session(id)?.directory ?: return
        attentionJob?.cancel()
        attentionJob = viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    client.permissionRequests(directory) to client.forms(id, directory)
                }
            }.onSuccess { (requests, forms) ->
                _state.update {
                    it.copy(
                        permissions = requests.groupBy { request -> request.sessionID },
                        forms = it.forms + (id to forms),
                    )
                }
            }
        }
    }

    /** Keeps already-loaded older pages when a live refresh replaces the tail. */
    private fun mergeMessages(old: List<Message>, fresh: List<Message>): List<Message> {
        if (old.isEmpty()) return fresh
        val byId = LinkedHashMap<String, Message>()
        for (message in old) byId[message.id] = message
        for (message in fresh) byId[message.id] = message
        return byId.values.sortedBy { it.time.created }
    }

    /** Maps a transport failure to a translated message, detail included. */
    private fun sshMessage(e: SshException): String {
        val res = when (e.failure) {
            SshFailure.SESSION_REFUSED -> R.string.error_ssh_session_refused
            SshFailure.NOT_CONNECTED -> R.string.error_ssh_not_connected
            SshFailure.UPLOAD_REFUSED -> R.string.error_ssh_upload_refused
            SshFailure.UPLOAD_NO_PATH -> R.string.error_ssh_upload_no_path
            SshFailure.KEY_MISSING -> R.string.error_ssh_key_missing
            SshFailure.KEY_UNUSABLE -> R.string.error_ssh_key_unusable
            SshFailure.HOST_KEY_MISMATCH -> R.string.error_ssh_host_key_mismatch
            SshFailure.AUTH_REJECTED -> R.string.error_ssh_auth
            SshFailure.TIMEOUT -> R.string.error_ssh_timeout
            SshFailure.CONNECTION_REFUSED -> R.string.error_ssh_refused
            SshFailure.UNKNOWN_HOST -> R.string.error_ssh_unknown_host
            SshFailure.NETWORK_UNREACHABLE -> R.string.error_ssh_network
            SshFailure.SERVICE_PORT_AND_PASSWORD -> R.string.error_service_missing_both
            SshFailure.SERVICE_PORT -> R.string.error_service_missing_port
            SshFailure.SERVICE_PASSWORD -> R.string.error_service_missing_password
            SshFailure.GENERIC -> R.string.error_ssh_generic
        }
        val isService = e.failure == SshFailure.SERVICE_PORT_AND_PASSWORD ||
            e.failure == SshFailure.SERVICE_PORT ||
            e.failure == SshFailure.SERVICE_PASSWORD
        if (isService) {
            // Discovery failures carry the remote command output as extra detail.
            val base = str(res)
            return if (e.args.isEmpty()) base else base + str(R.string.error_detail, e.args[0])
        }
        return if (e.args.isEmpty()) str(res) else str(res, *e.args.toTypedArray())
    }

    private fun humanError(e: Throwable): String = when (e) {
        is ApiException ->
            if (e.status == 0 && e.detail != null) str(R.string.error_stream_interrupted, e.detail)
            else e.message ?: str(R.string.error_http, e.status)
        else -> e.message ?: e.javaClass.simpleName
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private const val MAX_IMAGE_DIM = 1024
