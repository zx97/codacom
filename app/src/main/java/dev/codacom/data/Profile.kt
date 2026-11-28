package dev.codacom.data

import kotlinx.serialization.Serializable

enum class AuthMode {
    PASSWORD,
    PRIVATE_KEY,
}

/**
 * A saved SSH target. Secrets are deliberately absent: they live in [SecretStore].
 */
@Serializable
data class Profile(
    val id: String = "",
    val name: String = "",
    val host: String = "",
    val port: Int = 22,
    val user: String = "",
    val authMode: AuthMode = AuthMode.PASSWORD,
    /** Name of the imported private key file inside the app's private storage. */
    val keyFileName: String? = null,
    /** 0 means "discover from the remote opencode service". */
    val remotePort: Int = 0,
) {
    val displayName: String get() = name.ifBlank { host }
    val target: String get() = "$user@$host:$port"
    val hostKeyId: String get() = "$user@$host:$port"
}

/** Non-persistable view of a profile used by the editor form. */
data class ProfileDraft(
    val id: String = "",
    val name: String = "",
    val host: String = "",
    val port: String = "22",
    val user: String = "",
    val authMode: AuthMode = AuthMode.PASSWORD,
    val password: String = "",
    val keyFileName: String? = null,
    val keyPem: String = "",
    val keyPassphrase: String = "",
    val remotePort: String = "0",
    val opencodePassword: String = "",
    val hasStoredSecrets: Boolean = false,
) {
    fun toProfile(): Profile = Profile(
        id = id,
        name = name.trim(),
        host = host.trim(),
        port = port.trim().toIntOrNull()?.coerceIn(1, 65535) ?: 22,
        user = user.trim(),
        authMode = authMode,
        keyFileName = keyFileName,
        remotePort = remotePort.trim().toIntOrNull()?.coerceIn(0, 65535) ?: 0,
    )

    /**
     * Structural validation only: the data layer stays language-free, the UI
     * maps each case to a string resource.
     */
    fun validate(): ValidationError? = when {
        host.isBlank() -> ValidationError.HOST_MISSING
        user.isBlank() -> ValidationError.USER_MISSING
        port.trim().toIntOrNull()?.let { it in 1..65535 } != true -> ValidationError.SSH_PORT
        remotePort.trim().toIntOrNull() == null || remotePort.trim().toInt() !in 0..65535 ->
            ValidationError.OPENCODE_PORT
        authMode == AuthMode.PASSWORD && password.isEmpty() && !hasStoredSecrets ->
            ValidationError.PASSWORD_MISSING
        authMode == AuthMode.PRIVATE_KEY && keyFileName == null && keyPem.isBlank() ->
            ValidationError.KEY_MISSING
        else -> null
    }
}

/** What is wrong with a [ProfileDraft]; mapped to a message by the UI. */
enum class ValidationError {
    HOST_MISSING,
    USER_MISSING,
    SSH_PORT,
    OPENCODE_PORT,
    PASSWORD_MISSING,
    KEY_MISSING,
}

/** Secrets attached to one profile, decrypted on demand. */
data class ProfileSecrets(
    val sshPassword: String = "",
    val keyFileName: String? = null,
    val keyPassphrase: String = "",
    val opencodePassword: String = "",
)
