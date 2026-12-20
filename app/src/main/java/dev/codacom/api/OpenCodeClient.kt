package dev.codacom.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.Closeable
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Server or transport error. API messages come from the server and stay as-is;
 * [detail] carries a client-side cause the UI can translate by [status] 0.
 */
class ApiException(val status: Int, message: String, val detail: String? = null) : Exception(message)

/**
 * Thin client over the OpenCode V2 HTTP API, reached through the SSH tunnel.
 *
 * The API is scoped by location: requests that act on a session send the session's
 * directory in `x-opencode-directory`, exactly like the official client does.
 */
class OpenCodeClient(baseUrl: String, private val password: String) : Closeable {

    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val auth = Credentials.basic("opencode", password)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val streamHttp = http.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val healthHttp = http.newBuilder()
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var eventCall: Call? = null

    suspend fun info(): ServerInfo = get("/api/info", ServerInfo.serializer())

    suspend fun sessions(limit: Int = 60): List<SessionInfo> {
        val response = get(
            "/api/session",
            SessionsResponse.serializer(),
            query = mapOf("limit" to limit.toString(), "order" to "desc", "parentID" to "null"),
        )
        return response.data.filter { it.parentID == null }
    }

    suspend fun activeSessionIds(): Set<String> =
        get("/api/session/active", ActiveSessions.serializer()).data.keys

    data class MessagesPage(val messages: List<Message>, val nextCursor: String?)

    /**
     * Newest page when [cursor] is null; otherwise the older page that follows
     * [cursor] (the API exposes the older direction as `cursor.next`).
     */
    suspend fun messages(
        sessionID: String,
        directory: String?,
        limit: Int = 40,
        cursor: String? = null,
    ): MessagesPage {
        val query = if (cursor != null) {
            mapOf("cursor" to cursor)
        } else {
            mapOf("limit" to limit.toString(), "order" to "desc")
        }
        val response = get(
            "/api/session/$sessionID/message",
            MessagesResponse.serializer(),
            query = query,
            directory = directory,
        )
        return MessagesPage(response.data.reversed(), response.cursor?.next)
    }

    /** Attachment reference understood by the prompt endpoint (server-side path). */
    data class PromptFile(val uri: String, val name: String? = null)

    suspend fun prompt(
        sessionID: String,
        directory: String?,
        text: String,
        files: List<PromptFile> = emptyList(),
        /** "queue" waits for the current turn, "steer" interrupts it at the next model call. */
        delivery: String? = null,
    ) {
        val body = buildJsonObject {
            put("text", text)
            delivery?.let { put("delivery", it) }
            if (files.isNotEmpty()) {
                putJsonArray("files") {
                    files.forEach { file ->
                        addJsonObject {
                            put("uri", file.uri)
                            file.name?.let { put("name", it) }
                        }
                    }
                }
            }
        }
        post("/api/session/$sessionID/prompt", body, directory = directory)
    }

    suspend fun interrupt(sessionID: String, directory: String?) {
        post("/api/session/$sessionID/interrupt", null, directory = directory)
    }

    suspend fun permissionRequests(directory: String): List<PermissionRequest> =
        get(
            "/api/permission/request",
            PermissionList.serializer(),
            query = mapOf("location[directory]" to directory),
        ).data

    suspend fun replyPermission(sessionID: String, requestID: String, directory: String?, decision: String) {
        post(
            "/api/session/$sessionID/permission/$requestID/reply",
            buildJsonObject { put("decision", decision) },
            directory = directory,
        )
    }

    // ------------------------------------------------------------ forms

    suspend fun forms(sessionID: String, directory: String?): List<FormInfo> =
        get("/api/session/$sessionID/form", FormList.serializer(), directory = directory).data

    suspend fun replyForm(sessionID: String, formID: String, directory: String?, answer: JsonObject) {
        post(
            "/api/session/$sessionID/form/$formID/reply",
            buildJsonObject { put("answer", answer) },
            directory = directory,
        )
    }

    // ------------------------------------------------------ sessions / fs

    suspend fun createSession(directory: String, title: String? = null): SessionInfo {
        val body = buildJsonObject {
            putJsonObject("location") { put("directory", directory) }
            if (!title.isNullOrBlank()) put("title", title)
        }
        return postFor("/api/session", body, SessionEnvelope.serializer(), directory = null).data
    }

    suspend fun location(): Location = get("/api/location", Location.serializer())

    suspend fun deleteSession(sessionID: String, directory: String?) {
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url("/api/session/$sessionID"))
                .header("Authorization", auth)
                .apply { if (!directory.isNullOrBlank()) header("x-opencode-directory", encodeDirectory(directory)) }
                .delete()
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ApiException(response.code, apiMessage(response.code, response.body?.string().orEmpty()))
                }
            }
        }
    }

    suspend fun listDirectory(path: String): FileSystemListing =
        get("/api/fs/list", FileSystemListing.serializer(), query = mapOf("path" to path))

    /**
     * Cheap liveness probe used before showing a stale workshop.
     * Uses a client with a hard call timeout so a dead tunnel fails fast.
     */
    suspend fun ping(): Boolean = runCatching {
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url("/api/info"))
                .header("Authorization", auth)
                .get()
                .build()
            healthHttp.newCall(request).execute().use { it.isSuccessful }
        }
    }.getOrDefault(false)

    /** Live server events; the caller re-reads state when one arrives. */
    fun events(): Flow<EventEnvelope> = flow {
        val request = Request.Builder()
            .url(url("/api/event"))
            .header("Authorization", auth)
            .header("Accept", "text/event-stream")
            .build()
        val call = streamHttp.newCall(request)
        eventCall = call
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw ApiException(response.code, apiMessage(response))
                }
                val source = response.body?.source() ?: return@use
                val parser = SseParser()
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    for (payload in parser.feed(line)) {
                        val event = runCatching {
                            json.decodeFromString(EventEnvelope.serializer(), payload)
                        }.getOrNull()
                        if (event != null) emit(event)
                    }
                }
            }
        } catch (e: IOException) {
            if (call.isCanceled()) return@flow
            throw ApiException(0, "SSE stream interrupted", e.message)
        } finally {
            if (eventCall === call) eventCall = null
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        eventCall?.cancel()
        eventCall = null
        runCatching { http.connectionPool.evictAll() }
    }

    private suspend fun <T> get(
        path: String,
        serializer: DeserializationStrategy<T>,
        query: Map<String, String> = emptyMap(),
        directory: String? = null,
    ): T = withContext(Dispatchers.IO) {
        val builder = url(path, query).newBuilder()
        val request = Request.Builder()
            .url(builder.build())
            .header("Authorization", auth)
            .header("Accept", "application/json")
            .apply { if (!directory.isNullOrBlank()) header("x-opencode-directory", encodeDirectory(directory)) }
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, apiMessage(response.code, body))
            json.decodeFromString(serializer, body)
        }
    }

    private suspend fun post(path: String, body: JsonElement?, directory: String?): String =
        withContext(Dispatchers.IO) {
            val payload = body?.toString().orEmpty().toRequestBody(JSON)
            val request = Request.Builder()
                .url(url(path))
                .header("Authorization", auth)
                .header("Accept", "application/json")
                .apply { if (!directory.isNullOrBlank()) header("x-opencode-directory", encodeDirectory(directory)) }
                .post(payload)
                .build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw ApiException(response.code, apiMessage(response.code, text))
                text
            }
        }

    private suspend fun patch(path: String, body: JsonElement?, directory: String?): String =
        withContext(Dispatchers.IO) {
            val payload = body?.toString().orEmpty().toRequestBody(JSON)
            val request = Request.Builder()
                .url(url(path))
                .header("Authorization", auth)
                .header("Accept", "application/json")
                .apply { if (!directory.isNullOrBlank()) header("x-opencode-directory", encodeDirectory(directory)) }
                .patch(payload)
                .build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw ApiException(response.code, apiMessage(response.code, text))
                text
            }
        }

    /** Renames the session on the server, so every client and the TUI see it. */
    suspend fun renameSession(sessionID: String, title: String, directory: String?) {
        patch("/api/session/$sessionID", buildJsonObject { put("title", title) }, directory)
    }

    private suspend fun <T> postFor(
        path: String,
        body: JsonElement?,
        serializer: DeserializationStrategy<T>,
        directory: String?,
    ): T = withContext(Dispatchers.IO) {
        val payload = body?.toString().orEmpty().toRequestBody(JSON)
        val request = Request.Builder()
            .url(url(path))
            .header("Authorization", auth)
            .header("Accept", "application/json")
            .apply { if (!directory.isNullOrBlank()) header("x-opencode-directory", encodeDirectory(directory)) }
            .post(payload)
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, apiMessage(response.code, text))
            json.decodeFromString(serializer, text)
        }
    }

    private fun url(path: String, query: Map<String, String> = emptyMap()): HttpUrl {
        val builder = base.newBuilder()
        path.trim('/').split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun encodeDirectory(directory: String): String =
        URLEncoder.encode(directory, "UTF-8").replace("+", "%20")

    private fun apiMessage(response: Response): String = apiMessage(response.code, response.body?.string().orEmpty())

    private fun apiMessage(code: Int, body: String): String {
        val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull()
        val message = (parsed as? kotlinx.serialization.json.JsonObject)
            ?.get("message")
            ?.let { runCatching { (it as kotlinx.serialization.json.JsonPrimitive).content }.getOrNull() }
        return when {
            !message.isNullOrBlank() -> "$message (HTTP $code)"
            body.isNotBlank() -> "HTTP $code : ${body.take(300)}"
            else -> "HTTP $code"
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
