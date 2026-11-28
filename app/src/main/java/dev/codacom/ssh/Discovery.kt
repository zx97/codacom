package dev.codacom.ssh

import dev.codacom.data.Profile
import dev.codacom.data.ProfileSecrets
import java.net.URI
import java.util.Base64

/**
 * Finds the OpenCode server (port + password) on the remote host.
 *
 * OpenCode V2 stores its HTTP password in `$XDG_STATE_HOME/opencode/service.json`
 * and exposes the running endpoint URL through `opencode service status`.
 * Both are read with one POSIX `sh` command; nothing is assumed about the login shell.
 */
object Discovery {

    data class Endpoint(val port: Int, val password: String, val source: String)

    fun resolve(tunnel: SshTunnel, profile: Profile, secrets: ProfileSecrets): Endpoint {
        var port = profile.remotePort
        var password = secrets.opencodePassword
        val sources = mutableListOf<String>()

        if (port <= 0 || password.isBlank()) {
            val result = tunnel.exec(wrap(script()), timeoutMs = 25_000)
            val values = parse(result.stdout)
            if (password.isBlank()) {
                password = values["password"].orEmpty()
                if (password.isNotBlank()) sources += "service.json"
            }
            if (port <= 0) {
                parsePort(values["url"].orEmpty())?.let {
                    port = it
                    sources += "opencode service status"
                }
            }
            if (port <= 0 || password.isBlank()) {
                val detail = buildString {
                    if (values["error"]?.isNotBlank() == true) append(values["error"])
                    if (result.stderr.isNotBlank()) append('\n').append(result.stderr.trim().take(400))
                    if (result.exit != 0) append("\n(code ${result.exit})")
                }.trim()
                val portMissing = port <= 0
                val passwordMissing = password.isBlank()
                throw SshException(
                    "service endpoint not found (port=$portMissing password=$passwordMissing)",
                    failure = when {
                        portMissing && passwordMissing -> SshFailure.SERVICE_PORT_AND_PASSWORD
                        portMissing -> SshFailure.SERVICE_PORT
                        else -> SshFailure.SERVICE_PASSWORD
                    },
                    args = if (detail.isBlank()) emptyList() else listOf(detail),
                )
            }
        } else {
            sources += "manual configuration"
        }
        return Endpoint(port, password, sources.joinToString(" + "))
    }

    /** Parses the `key=value` lines printed by [SCRIPT]. */
    fun parse(stdout: String): Map<String, String> =
        stdout.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.contains('=') }
            .associate { line ->
                val key = line.substringBefore('=')
                val value = line.substringAfter('=')
                key to value
            }

    /** Extracts the port from `http://127.0.0.1:49374` (or a bare `127.0.0.1:port`). */
    fun parsePort(url: String): Int? {
        val cleaned = url.trim()
        if (cleaned.isEmpty()) return null
        val parsed = runCatching {
            val withScheme = if (cleaned.contains("://")) cleaned else "http://$cleaned"
            URI(withScheme).port
        }.getOrNull()
        val port = parsed ?: cleaned.substringAfterLast(':', "").toIntOrNull()
        return port?.takeIf { it in 1..65535 }
    }

    /** Base64 keeps us away from the remote login shell's quoting rules. */
    private fun wrap(script: String): String {
        val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_8))
        return "sh -c 'echo $encoded | base64 -d | sh'"
    }

    /**
     * POSIX-only. Prints:
     *   password=<HTTP basic password>
     *   url=<endpoint url>
     *   error=<hint when something is missing>
     */
    internal fun script(): String = SCRIPT

    private val SCRIPT = """
        set -u
        state_dir="${'$'}{XDG_STATE_HOME:-${'$'}HOME/.local/state}/opencode"
        service_file="${'$'}state_dir/service.json"
        notes=""
        password=""
        if [ -r "${'$'}service_file" ]; then
          # Handles escaped quotes inside the JSON string.
          password=$(sed -n 's/.*"password"[[:space:]]*:[[:space:]]*"\([^"\\]*\(\\.[^"\\]*\)*\)".*/\1/p' "${'$'}service_file" | head -n 1 | sed 's/\\"/"/g')
        else
          notes="service.json introuvable (${'$'}service_file)"
        fi
        url=""
        for candidate in opencode "${'$'}HOME/.opencode/bin/opencode" "${'$'}HOME/.local/bin/opencode" /usr/local/bin/opencode /usr/bin/opencode; do
          if command -v "${'$'}candidate" >/dev/null 2>&1; then
            out=$("${'$'}candidate" service status 2>/dev/null | tr -d '\r' | head -n 1)
            case "${'$'}out" in
              http://*|https://*) url="${'$'}out"; break ;;
            esac
          fi
        done
        if [ -z "${'$'}url" ]; then
          notes="${'$'}{notes}${'$'}{notes:+; }opencode service status indisponible"
        fi
        if [ -n "${'$'}notes" ]; then
          printf 'error=%s\n' "${'$'}notes"
        fi
        printf 'password=%s\n' "${'$'}password"
        printf 'url=%s\n' "${'$'}url"
    """.trimIndent()
}
