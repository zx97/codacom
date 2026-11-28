package dev.codacom.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class DiscoveryTest {

    @Test
    fun `parses key value output`() {
        val values = Discovery.parse("password=s3cr3t\r\nurl=http://127.0.0.1:49374\n\nerror=\n")
        assertEquals("s3cr3t", values["password"])
        assertEquals("http://127.0.0.1:49374", values["url"])
    }

    @Test
    fun `keeps empty values`() {
        val values = Discovery.parse("password=\nurl=\n")
        assertEquals("", values["password"])
        assertEquals("", values["url"])
    }

    @Test
    fun `extracts the port from several url shapes`() {
        assertEquals(49374, Discovery.parsePort("http://127.0.0.1:49374"))
        assertEquals(4096, Discovery.parsePort("https://localhost:4096/"))
        assertEquals(8080, Discovery.parsePort("127.0.0.1:8080"))
        // No explicit port: OpenCode always prints one, so nothing to guess.
        assertNull(Discovery.parsePort("http://127.0.0.1"))
        assertNull(Discovery.parsePort(""))
        assertNull(Discovery.parsePort("pas une url"))
        assertNull(Discovery.parsePort("http://127.0.0.1:0"))
        assertNull(Discovery.parsePort("http://127.0.0.1:99999"))
    }

    @Test
    fun `discovery script runs with a fake home`() {
        val sh = File("/bin/sh")
        assumeTrue("sh not available", sh.canExecute())

        val home = createTempDir("codacom-home")
        try {
            val stateDir = File(home, ".local/state/opencode").apply { mkdirs() }
            File(stateDir, "service.json")
                .writeText("""{"password":"pa ss\"word"}""")
            val binDir = File(home, ".opencode/bin").apply { mkdirs() }
            File(binDir, "opencode")
                .apply { writeText("#!/bin/sh\necho http://127.0.0.1:43210\n") }
                .setExecutable(true)

            val process = ProcessBuilder("/bin/sh", "-c", Discovery.script())
                .apply {
                    environment()["HOME"] = home.absolutePath
                    environment().remove("XDG_STATE_HOME")
                    directory(home)
                }
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor(10, TimeUnit.SECONDS)

            val values = Discovery.parse(output)
            assertEquals("pa ss\"word", values["password"])
            assertEquals(43210, Discovery.parsePort(values["url"].orEmpty()))
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun `discovery script reports missing service file`() {
        assumeTrue("sh not available", File("/bin/sh").canExecute())
        val home = createTempDir("codacom-empty")
        try {
            val process = ProcessBuilder("/bin/sh", "-c", Discovery.script())
                .apply {
                    environment()["HOME"] = home.absolutePath
                    environment().remove("XDG_STATE_HOME")
                }
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor(10, TimeUnit.SECONDS)
            assertTrue(output.contains("service.json"))
            assertTrue(Discovery.parse(output)["error"].orEmpty().contains("service.json"))
        } finally {
            home.deleteRecursively()
        }
    }
}
