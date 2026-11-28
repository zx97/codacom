package dev.codacom.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ServerInfo(
    val version: String = "",
    val pid: Int = 0,
    val hostname: String = "",
    val urls: List<String> = emptyList(),
)

@Serializable
data class ModelRef(
    val id: String = "",
    val providerID: String = "",
    val variant: String? = null,
) {
    val label: String get() = if (providerID.isBlank()) id else "$providerID/$id"
}

@Serializable
data class SessionTime(
    val created: Long = 0,
    val updated: Long = 0,
    val busy: Long? = null,
    val idle: Long? = null,
    val archived: Long? = null,
    val viewed: Long? = null,
)

@Serializable
data class Location(val directory: String = "")

@Serializable
data class SessionInfo(
    val id: String,
    val parentID: String? = null,
    val projectID: String? = null,
    val agent: String? = null,
    val model: ModelRef? = null,
    val title: String? = null,
    val outcome: String? = null,
    val time: SessionTime = SessionTime(),
    val location: Location? = null,
) {
    val directory: String get() = location?.directory.orEmpty()
    val displayTitle: String get() = title?.takeIf { it.isNotBlank() } ?: id
}

@Serializable
data class SessionsResponse(val data: List<SessionInfo> = emptyList())

@Serializable
data class ActiveSessions(val data: Map<String, JsonElement> = emptyMap())

@Serializable
data class MessageTime(
    val created: Long = 0,
    val streamed: Long? = null,
    val completed: Long? = null,
)

@Serializable
data class ToolState(
    val status: String = "",
    val input: JsonElement? = null,
    val content: List<JsonElement>? = null,
    val error: JsonElement? = null,
    val metadata: JsonElement? = null,
)

@Serializable
data class Part(
    val type: String = "",
    val text: String? = null,
    val id: String? = null,
    val name: String? = null,
    val executed: Boolean? = null,
    val state: ToolState? = null,
)

@Serializable
data class ShellOutput(
    val output: String = "",
    val size: Int = 0,
    val truncated: Boolean = false,
)

@Serializable
data class Message(
    val id: String,
    val type: String = "unknown",
    val time: MessageTime = MessageTime(),
    /** Present on `user` messages. */
    val text: String? = null,
    /** Present on `assistant` messages. */
    val content: List<Part> = emptyList(),
    val agent: String? = null,
    val model: ModelRef? = null,
    val command: String? = null,
    val status: String? = null,
    val output: ShellOutput? = null,
    val files: List<MessageAttachment> = emptyList(),
    val outcome: String? = null,
    @SerialName("shellID") val shellID: String? = null,
)

@Serializable
data class MessageAttachment(
    val name: String? = null,
    val mime: String? = null,
    /** Base64 payload of a stored attachment (images are inline). */
    val data: String? = null,
    val uri: String? = null,
)

@Serializable
data class MessageCursor(val previous: String? = null, val next: String? = null)

@Serializable
data class MessagesResponse(
    val data: List<Message> = emptyList(),
    val cursor: MessageCursor? = null,
)

@Serializable
data class PermissionRequest(
    val id: String,
    val sessionID: String = "",
    val action: String = "",
    val resources: List<String> = emptyList(),
    val message: String? = null,
)

@Serializable
data class PermissionList(val data: List<PermissionRequest> = emptyList())

@Serializable
data class EventEnvelope(
    val id: String = "",
    val type: String = "",
    val created: Long? = null,
    val data: JsonElement? = null,
)

// ----------------------------------------------------------------- forms

@Serializable
data class FormInfo(
    val id: String = "",
    val sessionID: String = "",
    val title: String = "",
    val fields: List<FormField> = emptyList(),
)

@Serializable
data class FormField(
    val key: String = "",
    val type: String = "string",
    val title: String? = null,
    val description: String? = null,
    val required: Boolean = false,
    val hidden: Boolean = false,
    val options: List<FormOption> = emptyList(),
    val default: JsonElement? = null,
    val placeholder: String? = null,
    val custom: Boolean = false,
    val url: String? = null,
    val minItems: Int? = null,
    val maxItems: Int? = null,
    @SerialName("when") val conditions: List<FormCondition> = emptyList(),
)

@Serializable
data class FormOption(
    val value: String = "",
    val label: String = "",
    val description: String? = null,
)

@Serializable
data class FormCondition(
    val key: String = "",
    val op: String = "eq",
    val value: JsonElement? = null,
)

@Serializable
data class FormList(val data: List<FormInfo> = emptyList())

// ------------------------------------------------------------ filesystem

@Serializable
data class FileSystemEntry(
    val path: String = "",
    val type: String = "",
)

@Serializable
data class FileSystemListing(
    val data: List<FileSystemEntry> = emptyList(),
    val location: Location? = null,
)

@Serializable
data class SessionEnvelope(val data: SessionInfo)
