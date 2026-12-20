package dev.codacom.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@kotlinx.serialization.Serializable
data class TabsState(
    val tabs: List<String> = emptyList(),
    val selected: String? = null,
)

/**
 * Persists the host list, the per-host secrets and the pinned SSH host keys.
 */
class ProfileStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("codacom", Context.MODE_PRIVATE)
    private val secrets = SecretStore(appContext)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val keysDir: File
        get() = File(appContext.filesDir, "keys").apply { if (!exists()) mkdirs() }

    fun list(): List<Profile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<Profile>>(raw) }.getOrDefault(emptyList())
    }

    fun get(id: String): Profile? = list().firstOrNull { it.id == id }

    fun lastProfileId(): String? = prefs.getString(KEY_LAST_PROFILE, null)

    fun setLastProfile(profileId: String) {
        prefs.edit().putString(KEY_LAST_PROFILE, profileId).apply()
    }

    /** Open tabs of a profile, restored on the next launch. */
    fun readTabs(profileId: String): TabsState {
        val raw = prefs.getString("$KEY_TABS_PREFIX$profileId", null) ?: return TabsState()
        return runCatching { json.decodeFromString<TabsState>(raw) }.getOrDefault(TabsState())
    }

    fun saveTabs(profileId: String, tabs: List<String>, selected: String?) {
        prefs.edit()
            .putString("$KEY_TABS_PREFIX$profileId", json.encodeToString(TabsState(tabs = tabs, selected = selected)))
            .apply()
    }

    fun clearTabs(profileId: String) {
        prefs.edit().remove("$KEY_TABS_PREFIX$profileId").apply()
    }

    fun save(profile: Profile): Profile {
        val withId = if (profile.id.isBlank()) profile.copy(id = UUID.randomUUID().toString()) else profile
        val profiles = list().toMutableList()
        val index = profiles.indexOfFirst { it.id == withId.id }
        if (index >= 0) profiles[index] = withId else profiles.add(withId)
        prefs.edit()
            .putString(KEY_PROFILES, json.encodeToString(profiles))
            .putString(KEY_LAST_PROFILE, withId.id)
            .apply()
        return withId
    }

    fun delete(profile: Profile) {
        val profiles = list().filterNot { it.id == profile.id }
        prefs.edit().putString(KEY_PROFILES, json.encodeToString(profiles)).apply()
        secrets.delete(profile.id)
        keyFile(profile.id)?.delete()
        if (lastProfileId() == profile.id) {
            prefs.edit().putString(KEY_LAST_PROFILE, profiles.firstOrNull()?.id.orEmpty()).apply()
        }
    }

    /** Send photos untouched by default; the option restores the old 1024 px downscale. */
    var resizePhotos: Boolean
        get() = prefs.getBoolean(KEY_RESIZE_PHOTOS, false)
        set(value) {
            prefs.edit().putBoolean(KEY_RESIZE_PHOTOS, value).apply()
        }

    /** Per-profile, per-session tab colours (session id -> "#RRGGBB"). */
    fun tabColors(profileId: String): Map<String, String> {
        val raw = prefs.getString("$KEY_TABCOLORS_PREFIX$profileId", null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    fun setTabColor(profileId: String, sessionId: String, color: String?) {
        val colors = tabColors(profileId).toMutableMap()
        if (color == null) colors.remove(sessionId) else colors[sessionId] = color
        prefs.edit()
            .putString("$KEY_TABCOLORS_PREFIX$profileId", json.encodeToString(colors))
            .apply()
    }

    /** UI scale applied to every text: 1.0 is the system size. */
    var fontScale: Float
        get() = prefs.getFloat(KEY_FONT_SCALE, 1f).coerceIn(0.85f, 1.5f)
        set(value) {
            prefs.edit().putFloat(KEY_FONT_SCALE, value.coerceIn(0.85f, 1.5f)).apply()
        }

    fun secrets(profileId: String): ProfileSecrets = secrets.get(profileId)

    fun saveSecrets(profileId: String, value: ProfileSecrets) = secrets.put(profileId, value)

    /** Writes the PEM key into app-private storage and returns the file name. */
    fun importKey(profileId: String, pem: String): String {
        val name = "$profileId.pem"
        val file = File(keysDir, name)
        file.writeText(pem.trim() + "\n")
        makePrivate(file)
        return name
    }

    fun keyFile(profileId: String): File? {
        val file = File(keysDir, "$profileId.pem")
        return file.takeIf { it.isFile }
    }

    fun knownHostKey(id: String): String? = prefs.getString("$KEY_HOSTKEY_PREFIX$id", null)

    fun rememberHostKey(id: String, fingerprint: String) {
        prefs.edit().putString("$KEY_HOSTKEY_PREFIX$id", fingerprint).apply()
    }

    fun forgetHostKey(id: String) {
        prefs.edit().remove("$KEY_HOSTKEY_PREFIX$id").apply()
    }

    private fun makePrivate(file: File) {
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
    }

    private companion object {
        const val KEY_PROFILES = "profiles"
        const val KEY_LAST_PROFILE = "last-profile"
        const val KEY_HOSTKEY_PREFIX = "hostkey:"
        const val KEY_TABS_PREFIX = "tabs:"
        const val KEY_RESIZE_PHOTOS = "resize-photos"
        const val KEY_FONT_SCALE = "font-scale"
        const val KEY_TABCOLORS_PREFIX = "tabcolors:"
    }
}
