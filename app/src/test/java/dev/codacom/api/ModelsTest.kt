package dev.codacom.api

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Test
    fun `parses a session list with unknown fields`() {
        val response = json.decodeFromString(
            SessionsResponse.serializer(),
            """
            {"data":[
              {"id":"ses_1","projectID":"p1","agent":"build","title":"Corriger le tunnel",
               "model":{"id":"gpt","providerID":"acme","variant":"default"},
               "time":{"created":1000,"updated":2000,"busy":1500},
               "location":{"directory":"/home/dev/src/demo"},
               "extraField":{"ignored":true}},
              {"id":"ses_2","parentID":"ses_1","time":{"created":3000,"updated":3000}}
            ],"cursor":{"previous":null,"next":null}}
            """,
        )
        assertEquals(2, response.data.size)
        val first = response.data[0]
        assertEquals("Corriger le tunnel", first.displayTitle)
        assertEquals("acme/gpt", first.model?.label)
        assertEquals("/home/dev/src/demo", first.directory)
        assertEquals("ses_1", response.data[1].parentID)
    }

    @Test
    fun `parses assistant parts including tool state`() {
        val response = json.decodeFromString(
            MessagesResponse.serializer(),
            """
            {"data":[{"id":"msg_1","type":"assistant","time":{"created":10,"completed":20},
              "content":[
                {"type":"reasoning","text":"je réfléchis"},
                {"type":"text","text":"voici le résultat"},
                {"type":"tool","id":"call_1","name":"shell","executed":true,
                 "state":{"status":"completed","input":{"command":"ls -la"},"content":[{"type":"text","text":"total 0"}]},
                 "time":{"created":11,"completed":12}}
              ]}],"cursor":{"previous":null,"next":null}}
            """,
        )
        val message = response.data.single()
        assertEquals("assistant", message.type)
        assertEquals(3, message.content.size)
        val tool = message.content[2]
        assertEquals("shell", tool.name)
        assertEquals("completed", tool.state?.status)
        assertEquals("ls -la", (tool.state?.input as kotlinx.serialization.json.JsonObject)["command"].toString().trim('"'))
    }

    @Test
    fun `parses user messages and shell messages`() {
        val response = json.decodeFromString(
            MessagesResponse.serializer(),
            """
            {"data":[
              {"id":"msg_2","type":"user","time":{"created":1},"text":"bonjour","files":[],"agents":[]},
              {"id":"msg_3","type":"shell","time":{"created":2},"shellID":"sh_1","command":"git status",
               "status":"exited","exit":0,"output":{"output":"clean","cursor":1,"size":5,"truncated":false}}
            ],"cursor":{"previous":null,"next":null}}
            """,
        )
        assertEquals("bonjour", response.data[0].text)
        assertEquals("git status", response.data[1].command)
        assertEquals("clean", response.data[1].output?.output)
    }

    @Test
    fun `parses inline image attachments`() {
        val response = json.decodeFromString(
            MessagesResponse.serializer(),
            """{"data":[{"id":"msg_1","type":"user","time":{"created":1},"text":"",
               "files":[{"data":"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
                         "mime":"image/png",
                         "name":"photo.jpg",
                         "source":{"type":"uri","uri":"file:///home/dev/.cache/codacom/uploads/photo.jpg"}}]}],
               "cursor":{"previous":null,"next":null}}""",
        )
        val file = response.data.single().files.single()
        assertEquals("image/png", file.mime)
        assertEquals("photo.jpg", file.name)
        assertTrue(file.data!!.startsWith("iVBOR"))
    }

    @Test
    fun `parses permission requests`() {
        val list = json.decodeFromString(
            PermissionList.serializer(),
            """{"location":{"directory":"/src"},"data":[
                 {"id":"per_1","sessionID":"ses_1","action":"bash","resources":["rm -rf build"],"message":"confirmer"}
               ]}""",
        )
        assertEquals(1, list.data.size)
        assertEquals("bash", list.data[0].action)
    }

    @Test
    fun `parses active sessions`() {
        val active = json.decodeFromString(
            ActiveSessions.serializer(),
            """{"data":{"ses_1":{"type":"running"},"ses_2":{"type":"running"}}}""",
        )
        assertEquals(setOf("ses_1", "ses_2"), active.data.keys)
    }

    @Test
    fun `ignores unknown tool state shapes`() {
        val response = json.decodeFromString(
            MessagesResponse.serializer(),
            """{"data":[{"id":"m","type":"assistant","time":{"created":1},
               "content":[{"type":"tool","id":"c","name":"x","state":{"status":"streaming","input":"{\"a\":"},"time":{"created":1}}]}],
               "cursor":{"previous":null,"next":null}}""",
        )
        assertEquals("streaming", response.data[0].content[0].state?.status)
        assertNull(response.data[0].text)
    }
}
