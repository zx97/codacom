package dev.codacom.ui

import android.content.Context
import dev.codacom.R
import dev.codacom.api.Part
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun timeAgo(context: Context, millis: Long): String {
    if (millis <= 0) return ""
    val diff = (System.currentTimeMillis() - millis).coerceAtLeast(0)
    return when {
        diff < 60_000 -> context.getString(R.string.time_just_now)
        diff < 3_600_000 -> context.getString(R.string.time_minutes_ago, diff / 60_000)
        diff < 86_400_000 -> context.getString(R.string.time_hours_ago, diff / 3_600_000)
        diff < 7L * 86_400_000 -> context.getString(R.string.time_days_ago, diff / 86_400_000)
        else -> SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date(millis))
    }
}

fun shortPath(path: String, keep: Int = 2): String {
    if (path.isBlank()) return ""
    val home = System.getProperty("user.home").orEmpty()
    val trimmed = if (home.isNotEmpty() && path.startsWith(home)) "~" + path.removePrefix(home) else path
    val parts = trimmed.split('/').filter { it.isNotEmpty() }
    if (parts.size <= keep) return trimmed
    return "…/" + parts.takeLast(keep).joinToString("/")
}

private val SUMMARY_KEYS = listOf("command", "filePath", "path", "pattern", "query", "url", "description", "prompt", "name")

/** Short, human readable rendering of a tool call input. */
fun toolSummary(part: Part): String {
    val input = part.state?.input ?: return ""
    val text = when (input) {
        is JsonObject -> SUMMARY_KEYS.firstNotNullOfOrNull { key ->
            (input[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        } ?: input.entries.firstOrNull()?.let { (_, value) -> (value as? JsonPrimitive)?.contentOrNull }
        is JsonPrimitive -> input.contentOrNull
        else -> input.toString()
    } ?: ""
    return text.replace('\n', ' ').trim().take(140)
}

/** Extracts the textual output of a finished tool call. */
fun toolOutput(part: Part): String {
    val content = part.state?.content ?: return ""
    val texts = content.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        (obj["text"] as? JsonPrimitive)?.contentOrNull
    }
    if (texts.isNotEmpty()) return texts.joinToString("\n")
    val error = part.state?.error ?: return ""
    return error.toString()
}

/** Base64 payloads of the images a tool returned (e.g. `read` on a picture). */
fun toolImages(part: Part): List<String> {
    val content = part.state?.content ?: return emptyList()
    return content.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        if ((obj["type"] as? JsonPrimitive)?.contentOrNull != "file") return@mapNotNull null
        val uri = (obj["uri"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        if (!uri.startsWith("data:image/")) return@mapNotNull null
        uri.substringAfter("base64,", "").takeIf { it.isNotBlank() }
    }
}

/** Resolves [path] against [base] and removes `.` / `..` segments. */
fun resolvePath(base: String, path: String): String {
    val combined = if (path.startsWith("/")) path else "$base/$path"
    val parts = ArrayDeque<String>()
    for (segment in combined.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeLast()
            else -> parts.addLast(segment)
        }
    }
    return "/" + parts.joinToString("/")
}

fun parentPath(path: String): String {
    val trimmed = path.trimEnd('/')
    if (trimmed.isEmpty() || trimmed == "/") return "/"
    val parent = trimmed.substringBeforeLast('/')
    return parent.ifEmpty { "/" }
}
