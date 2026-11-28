package dev.codacom

import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.codacom.api.Message
import dev.codacom.api.OpenCodeClient
import dev.codacom.data.AuthMode
import dev.codacom.data.Profile
import dev.codacom.data.ProfileSecrets
import dev.codacom.ssh.Discovery
import dev.codacom.ssh.SshTunnel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.net.Socket

/**
 * End-to-end check of the photo attachment path: stream a PNG over SSH, then
 * admit a prompt that references it, and read back the inline base64 the server
 * stored.
 *
 * Needs the local test SSH server on 127.0.0.1:2222 (password "codacom").
 */
@RunWith(AndroidJUnit4::class)
class AttachmentTest {

    private val png: ByteArray = Base64.decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
        Base64.DEFAULT,
    )

    @Test
    fun uploadThenPromptWithImage() = runBlocking {
        assumeTrue("test SSH server not listening on 127.0.0.1:2222", tcpOpen("127.0.0.1", 2222))

        val profile = Profile(
            id = "attachment-test",
            name = "local test server",
            host = "127.0.0.1",
            port = 2222,
            user = "testuser",
            authMode = AuthMode.PASSWORD,
        )
        val secrets = ProfileSecrets(sshPassword = "codacom")
        val tunnel = SshTunnel(
            profile = profile,
            secrets = secrets,
            keyFile = null,
            knownHostKey = null,
            rememberHostKey = {},
        )
        var remotePath: String? = null
        var sessionId: String? = null
        try {
            tunnel.connect()
            val endpoint = Discovery.resolve(tunnel, profile, secrets)
            val localPort = tunnel.forward("127.0.0.1", endpoint.port)
            val client = OpenCodeClient("http://127.0.0.1:$localPort", endpoint.password)
            try {
                val created = client.createSession("/tmp", "attachment test")
                sessionId = created.id

                remotePath = tunnel.upload("codacom-test.png", png)
                assertTrue(remotePath.endsWith("codacom-test.png"))
                // The test fixture does not run a login shell, so be explicit.
                val check = tunnel.exec("sh -c 'wc -c < \"$remotePath\"'")
                assertEquals(
                    "uploaded file size (stdout=${check.stdout} stderr=${check.stderr} exit=${check.exit})",
                    png.size,
                    check.stdout.trim().toIntOrNull() ?: -1,
                )

                client.prompt(
                    sessionID = created.id,
                    directory = created.directory,
                    text = "",
                    files = listOf(OpenCodeClient.PromptFile("file://$remotePath", "codacom-test.png")),
                )

                var stored: Message? = null
                val deadline = System.currentTimeMillis() + 20_000
                while (System.currentTimeMillis() < deadline && stored == null) {
                    delay(500)
                    stored = client.messages(created.id, created.directory, 10)
                        .firstOrNull { it.type == "user" && it.files.isNotEmpty() }
                }
                assertNotNull("user message with attachment", stored)
                val attachment = stored!!.files.first()
                assertEquals("image/png", attachment.mime)
                assertEquals("codacom-test.png", attachment.name)
                assertTrue("base64 payload present", attachment.data!!.startsWith("iVBOR"))
            } finally {
                sessionId?.let { id -> runCatching { client.deleteSession(id, "/tmp") } }
                client.close()
            }
        } finally {
            remotePath?.let { path -> runCatching { tunnel.exec("rm -f '$path'") } }
            tunnel.close()
        }
    }

    @Test
    fun cameraFileIsShareableThroughFileProvider() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val dir = java.io.File(context.cacheDir, "images").apply { mkdirs() }
        val file = java.io.File(dir, "photo-test.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                file,
            )
            assertEquals("content", uri.scheme)
            assertTrue(uri.authority!!.endsWith(".fileprovider"))
            val read = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            org.junit.Assert.assertArrayEquals(byteArrayOf(1, 2, 3), read)
        } finally {
            file.delete()
        }
    }

    private fun tcpOpen(host: String, port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), 1000) }
    }.isSuccess
}
