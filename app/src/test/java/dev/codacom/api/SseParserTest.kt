package dev.codacom.api

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    private fun frame(vararg lines: String): List<String> =
        lines.flatMap { SseParser().let { p -> p.feed(it) } }

    @Test
    fun `emits a payload on the blank line`() {
        val parser = SseParser()
        assertTrue(parser.feed("data: {\"type\":\"server.connected\"}").isEmpty())
        assertEquals(listOf("{\"type\":\"server.connected\"}"), parser.feed(""))
    }

    @Test
    fun `ignores heartbeats and unknown fields`() {
        val parser = SseParser()
        assertTrue(parser.feed(": heartbeat").isEmpty())
        assertTrue(parser.feed("event: message").isEmpty())
        assertTrue(parser.feed("id: 42").isEmpty())
        assertTrue(parser.feed("").isEmpty())
    }

    @Test
    fun `joins multi line data`() {
        val parser = SseParser()
        parser.feed("data: line1")
        parser.feed("data: line2")
        assertEquals(listOf("line1\nline2"), parser.feed(""))
    }

    @Test
    fun `tolerates carriage returns and missing space`() {
        val parser = SseParser()
        parser.feed("data:{\"a\":1}\r")
        assertEquals(listOf("{\"a\":1}"), parser.feed(""))
    }

    @Test
    fun `parses an opencode event envelope`() {
        val json = Json { ignoreUnknownKeys = true }
        val event = json.decodeFromString(
            EventEnvelope.serializer(),
            """{"id":"evt_1","created":1795549964259,"type":"session.tool.success",
               "location":{"directory":"/src/demo"},
               "data":{"sessionID":"ses_1","id":"call_1"}}""",
        )
        assertEquals("session.tool.success", event.type)
        assertTrue(event.data.toString().contains("ses_1"))
    }
}
