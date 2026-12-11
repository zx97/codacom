package dev.codacom.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** A newer release published on GitHub. */
data class UpdateInfo(val version: String, val url: String)

/**
 * Checks the latest GitHub release. No account, no telemetry: one anonymous
 * GET to the public releases API, only when the app starts or the user asks.
 */
object Updates {

    private const val LATEST_URL =
        "https://api.github.com/repos/zx97/codacom/releases/latest"

    private val client by lazy { OkHttpClient() }
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun latest(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(LATEST_URL)
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                val objectBody = json.parseToJsonElement(body) as? JsonObject ?: return@use null
                val tag = objectBody["tag_name"]?.jsonPrimitive?.contentOrNull
                    ?.removePrefix("v")?.trim().orEmpty()
                val url = objectBody["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (tag.isBlank() || url.isBlank()) null else UpdateInfo(tag, url)
            }
        }.getOrNull()
    }

    /** True when [latest] is strictly newer than [current] (dotted numeric versions). */
    fun isNewer(latest: String, current: String): Boolean {
        val a = numbers(latest)
        val b = numbers(current)
        for (index in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrElse(index) { 0 }
            val right = b.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    private fun numbers(version: String): List<Int> =
        version.split('.', '-', '+')
            .mapNotNull { part -> part.takeWhile(Char::isDigit).toIntOrNull() }
}
