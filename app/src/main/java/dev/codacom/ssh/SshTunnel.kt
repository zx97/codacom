package dev.codacom.ssh

import dev.codacom.data.AuthMode
import dev.codacom.data.Profile
import dev.codacom.data.ProfileSecrets
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.channel.ClientChannelEvent
import org.apache.sshd.client.keyverifier.ServerKeyVerifier
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.config.keys.FilePasswordProvider
import org.apache.sshd.common.util.net.SshdSocketAddress
import org.apache.sshd.common.util.security.SecurityUtils
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.net.ServerSocket
import java.net.SocketAddress
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Base64
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Machine-readable cause, so the UI can show a translated message. */
enum class SshFailure {
    GENERIC,
    SESSION_REFUSED,
    NOT_CONNECTED,
    UPLOAD_REFUSED,
    UPLOAD_NO_PATH,
    KEY_MISSING,
    KEY_UNUSABLE,
    HOST_KEY_MISMATCH,
    AUTH_REJECTED,
    TIMEOUT,
    CONNECTION_REFUSED,
    UNKNOWN_HOST,
    NETWORK_UNREACHABLE,
    SERVICE_PORT_AND_PASSWORD,
    SERVICE_PORT,
    SERVICE_PASSWORD,
}

/**
 * SSH transport error. [message] stays a technical, language-neutral summary
 * for logs; the UI renders [failure] and [args] from string resources.
 */
class SshException(
    message: String,
    cause: Throwable? = null,
    val failure: SshFailure = SshFailure.GENERIC,
    val args: List<String> = emptyList(),
) : Exception(message, cause)

data class ExecResult(val stdout: String, val stderr: String, val exit: Int) {
    val ok: Boolean get() = exit == 0
}

/**
 * Owns one SSH connection plus its local port forwardings.
 *
 * The OpenCode HTTP service listens on the remote loopback only, so the phone
 * reaches it through `direct-tcpip` channels exposed as a local TCP port.
 */
class SshTunnel(
    private val profile: Profile,
    private val secrets: ProfileSecrets,
    private val keyFile: File?,
    private val knownHostKey: String?,
    private val rememberHostKey: (String) -> Unit,
) : Closeable {

    private var client: SshClient? = null
    private var session: ClientSession? = null
    private val forwardings = mutableListOf<SshdSocketAddress>()

    @Volatile
    private var keyRejection: SshException? = null

    fun connect() {
        val ssh = SshClient.setUpDefaultClient()
        ssh.serverKeyVerifier = TofuVerifier(profile.hostKeyId, knownHostKey, rememberHostKey) {
            keyRejection = SshException(
                "host key mismatch for ${profile.hostKeyId}",
                failure = SshFailure.HOST_KEY_MISMATCH,
                args = it,
            )
        }
        ssh.start()
        client = ssh
        try {
            val connectFuture = ssh.connect(profile.user, profile.host, profile.port)
            val s = connectFuture.verify(20, TimeUnit.SECONDS).session
                ?: throw SshException(
                    "connection refused by ${profile.host}",
                    failure = SshFailure.SESSION_REFUSED,
                    args = listOf(profile.host),
                )

            when (profile.authMode) {
                AuthMode.PASSWORD -> s.addPasswordIdentity(secrets.sshPassword)
                AuthMode.PRIVATE_KEY -> s.addPublicKeyIdentity(loadKey(secrets))
            }
            s.auth().verify(25, TimeUnit.SECONDS)
            session = s
        } catch (e: Exception) {
            close()
            val rejection = keyRejection
            throw when {
                rejection != null -> rejection
                else -> friendly(e, cause = e)
            }
        }
    }

    fun exec(command: String, timeoutMs: Long = 20_000): ExecResult {
        val s = session ?: throw SshException("not connected", failure = SshFailure.NOT_CONNECTED)
        val channel = s.createExecChannel(command)
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        channel.setOut(stdout)
        channel.setErr(stderr)
        channel.open().verify(15, TimeUnit.SECONDS)
        channel.waitFor(EnumSet.of(ClientChannelEvent.CLOSED), timeoutMs)
        val exit = channel.exitStatus ?: -1
        channel.close(false)
        return ExecResult(stdout.toString("UTF-8"), stderr.toString("UTF-8"), exit)
    }

    /**
     * Streams [bytes] into `~/.cache/codacom/uploads/<fileName>` on the server and
     * returns the absolute remote path (used as a prompt attachment URI).
     */
    fun upload(fileName: String, bytes: ByteArray): String {
        val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "upload.bin" }
        val script = "d=\"\$HOME/.cache/codacom/uploads\"; mkdir -p \"\$d\" || exit 1; " +
            "cat > \"\$d/$safe\" || exit 1; printf %s \"\$d/$safe\""
        val result = execWithStdin("sh -c " + shellQuote(script), bytes, timeoutMs = 120_000)
        if (!result.ok) {
            throw SshException(
                "upload refused: ${result.stderr.trim().take(300)}",
                failure = SshFailure.UPLOAD_REFUSED,
                args = listOf(result.stderr.trim().take(300)),
            )
        }
        val path = result.stdout.trim()
        if (path.isEmpty()) throw SshException("empty remote path", failure = SshFailure.UPLOAD_NO_PATH)
        return path
    }

    /** Opens a local TCP port that forwards to [remoteHost]:[remotePort] on the server. */
    fun forward(remoteHost: String, remotePort: Int): Int {
        val s = session ?: throw SshException("not connected", failure = SshFailure.NOT_CONNECTED)
        val localPort = findFreePort()
        val local = SshdSocketAddress("127.0.0.1", localPort)
        s.startLocalPortForwarding(local, SshdSocketAddress(remoteHost, remotePort))
        forwardings += local
        return localPort
    }

    private fun execWithStdin(command: String, input: ByteArray, timeoutMs: Long): ExecResult {
        val s = session ?: throw SshException("not connected", failure = SshFailure.NOT_CONNECTED)
        val channel = s.createExecChannel(command)
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        channel.setOut(stdout)
        channel.setErr(stderr)
        channel.setIn(java.io.ByteArrayInputStream(input))
        channel.open().verify(15, TimeUnit.SECONDS)
        channel.waitFor(EnumSet.of(ClientChannelEvent.CLOSED), timeoutMs)
        val exit = channel.exitStatus ?: -1
        channel.close(false)
        return ExecResult(stdout.toString("UTF-8"), stderr.toString("UTF-8"), exit)
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun isOpen(): Boolean = session?.isOpen == true

    override fun close() {
        session?.let { s ->
            forwardings.forEach { runCatching { s.stopLocalPortForwarding(it) } }
            forwardings.clear()
            runCatching { s.close(false) }
        }
        session = null
        client?.let { runCatching { it.stop() } }
        client = null
    }

    private fun loadKey(secrets: ProfileSecrets): java.security.KeyPair {
        val file = keyFile
        if (file == null || !file.isFile) {
            throw SshException("private key file missing", failure = SshFailure.KEY_MISSING)
        }
        val passphrase = secrets.keyPassphrase
        val provider = if (passphrase.isEmpty()) {
            FilePasswordProvider.EMPTY
        } else {
            FilePasswordProvider.of(passphrase)
        }
        return file.inputStream().use { input ->
            SecurityUtils.loadKeyPairIdentities(null, null, input, provider).firstOrNull()
                ?: throw SshException(
                    "no usable key in ${file.name}",
                    failure = SshFailure.KEY_UNUSABLE,
                    args = listOf(file.name),
                )
        }
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class TofuVerifier(
        private val id: String,
        private val known: String?,
        private val remember: (String) -> Unit,
        private val onRejection: (List<String>) -> Unit,
    ) : ServerKeyVerifier {
        override fun verifyServerKey(session: ClientSession, remoteAddress: SocketAddress, serverKey: PublicKey): Boolean {
            val fingerprint = fingerprint(serverKey)
            return when {
                known == null -> {
                    remember(fingerprint)
                    true
                }
                known == fingerprint -> true
                else -> {
                    // id, received fingerprint, pinned fingerprint
                    onRejection(listOf(id, fingerprint, known ?: ""))
                    false
                }
            }
        }
    }

    companion object {
        fun fingerprint(key: PublicKey): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(key.encoded)
            return Base64.getEncoder().withoutPadding().encodeToString(digest)
        }

        private fun friendly(e: Exception, cause: Throwable): SshException {
            val text = (e.message ?: e.javaClass.simpleName).lowercase()
            val detail = e.message ?: e.javaClass.simpleName
            return when {
                "auth" in text || "password" in text ->
                    SshException(detail, cause, SshFailure.AUTH_REJECTED)
                "timeout" in text || "timed out" in text ->
                    SshException(detail, cause, SshFailure.TIMEOUT)
                "connection refused" in text ->
                    SshException(detail, cause, SshFailure.CONNECTION_REFUSED)
                "unknownhost" in text || "unknown host" in text ->
                    SshException(detail, cause, SshFailure.UNKNOWN_HOST)
                "network is unreachable" in text ->
                    SshException(detail, cause, SshFailure.NETWORK_UNREACHABLE)
                else -> SshException(detail, cause, SshFailure.GENERIC, listOf(detail))
            }
        }
    }
}
