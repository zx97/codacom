package dev.codacom

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.codacom.api.OpenCodeClient
import dev.codacom.data.AuthMode
import dev.codacom.data.Profile
import dev.codacom.data.ProfileSecrets
import dev.codacom.data.SecretStore
import dev.codacom.ssh.Discovery
import dev.codacom.ssh.SshTunnel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.net.Socket

/**
 * On-device checks for the pieces that cannot run on the JVM: Android Keystore,
 * SSH (MINA) and the HTTP/SSE stack over a tunnel.
 *
 * The SSH part needs a local test server reachable on 127.0.0.1:2222 with the
 * password "codacom" (see README, section "Test d'intégration"); it is skipped
 * when nothing listens there.
 */
@RunWith(AndroidJUnit4::class)
class StackTest {

    @Test
    fun secretStoreRoundTripUsesKeystore() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SecretStore(context)
        val id = "instrumentation-test"
        try {
            store.put(
                id,
                ProfileSecrets(
                    sshPassword = "pässwörd-\u00e9\u00e0",
                    keyFileName = "id_ed25519.pem",
                    keyPassphrase = "phrase",
                    opencodePassword = "token-123",
                ),
            )
            val read = store.get(id)
            assertEquals("pässwörd-\u00e9\u00e0", read.sshPassword)
            assertEquals("id_ed25519.pem", read.keyFileName)
            assertEquals("phrase", read.keyPassphrase)
            assertEquals("token-123", read.opencodePassword)
        } finally {
            store.delete(id)
            assertEquals("", store.get(id).sshPassword)
        }
    }

    @Test
    fun sshTunnelDiscoveryAndApi() = runBlocking {        assumeTrue("test SSH server not listening on 127.0.0.1:2222", tcpOpen("127.0.0.1", 2222))

        val profile = Profile(
            id = "instrumentation",
            name = "local test server",
            host = "127.0.0.1",
            port = 2222,
            user = "testuser",
            authMode = AuthMode.PASSWORD,
        )
        val secrets = ProfileSecrets(sshPassword = "codacom")
        var fingerprint: String? = null
        val tunnel = SshTunnel(
            profile = profile,
            secrets = secrets,
            keyFile = null,
            knownHostKey = null,
            rememberHostKey = { fingerprint = it },
        )
        try {
            tunnel.connect()
            assertTrue("session should be open", tunnel.isOpen())
            assertNotNull("host key must be pinned", fingerprint)

            val endpoint = Discovery.resolve(tunnel, profile, secrets)
            assertTrue("discovered port", endpoint.port in 1..65535)
            assertTrue("discovered password", endpoint.password.isNotEmpty())

            val localPort = tunnel.forward("127.0.0.1", endpoint.port)
            val client = OpenCodeClient("http://127.0.0.1:$localPort", endpoint.password)
            try {
                val info = client.info()
                assertTrue("server version", info.version.isNotEmpty())

                val sessions = client.sessions(limit = 5)
                assertTrue("session list returned", sessions.isNotEmpty())
                sessions.firstOrNull()?.let { session ->
                    client.messages(session.id, session.directory, limit = 5)
                }

                val event = withTimeoutOrNull(10_000) { client.events().first() }
                assertNotNull("sse event received", event)
            } finally {
                client.close()
            }
        } finally {
            tunnel.close()
        }
    }

    /**
     * Validates the exact path used by a key-based profile: passphrase-protected
     * OpenSSH ed25519 key + SSH + discovery + tunnel + HTTP.
     *
     * Skipped unless a copy of the key is pushed to /data/local/tmp/codacom_key.
     * An empty (unencrypted) key is fine: `keyPass` is optional.
     */
    @Test
    fun keyAuthWithPassphrase() = runBlocking {
        val keyFile = java.io.File("/data/local/tmp/codacom_key")
        val passphrase = InstrumentationRegistry.getArguments().getString("keyPass").orEmpty()
        assumeTrue("no test key on the device", keyFile.isFile)
        assumeTrue("test SSH server not listening on 127.0.0.1:2222", tcpOpen("127.0.0.1", 2222))

        val profile = Profile(
            id = "instrumentation-key",
            name = "local test server (key)",
            host = "127.0.0.1",
            port = 2222,
            user = "testuser",
            authMode = AuthMode.PRIVATE_KEY,
        )
        val secrets = ProfileSecrets(keyPassphrase = passphrase)
        val tunnel = SshTunnel(
            profile = profile,
            secrets = secrets,
            keyFile = keyFile,
            knownHostKey = null,
            rememberHostKey = {},
        )
        try {
            tunnel.connect()
            assertTrue("key authentication should open the session", tunnel.isOpen())

            val endpoint = Discovery.resolve(tunnel, profile, ProfileSecrets())
            val localPort = tunnel.forward("127.0.0.1", endpoint.port)
            val client = OpenCodeClient("http://127.0.0.1:$localPort", endpoint.password)
            try {
                assertTrue(client.info().version.isNotEmpty())
            } finally {
                client.close()
            }
        } finally {
            tunnel.close()
        }
    }

    private fun tcpOpen(host: String, port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), 1000) }
    }.isSuccess
}
