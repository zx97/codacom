package dev.codacom.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Test
    fun `parses every field kind`() {
        val list = json.decodeFromString(
            FormList.serializer(),
            """
            {"data":[{"id":"frm_1","sessionID":"ses_1","title":"Choisir","fields":[
              {"key":"mode","title":"Mode","type":"string","required":true,
               "options":[{"value":"a","label":"A","description":"premier"},{"value":"b","label":"B"}]},
              {"key":"n","title":"Nombre","type":"integer","default":2,"minimum":0},
              {"key":"ratio","type":"number"},
              {"key":"ok","type":"boolean","default":true},
              {"key":"tags","type":"multiselect","options":[{"value":"x","label":"X"}],"minItems":1},
              {"key":"doc","type":"external","url":"https://example.org/doc","title":"Doc"}
            ]}]}
            """,
        )
        val form = list.data.single()
        assertEquals("Choisir", form.title)
        assertEquals(6, form.fields.size)

        val mode = form.fields[0]
        assertTrue(mode.required)
        assertEquals("a", mode.options[0].value)
        assertEquals("premier", mode.options[0].description)

        val n = form.fields[1]
        assertEquals("integer", n.type)
        assertEquals("2", n.default?.jsonPrimitive?.content)

        assertEquals("external", form.fields[5].type)
        assertEquals("https://example.org/doc", form.fields[5].url)
    }

    @Test
    fun `parses the form created event payload`() {
        val event = json.decodeFromString(
            EventEnvelope.serializer(),
            """{"id":"evt_1","type":"form.created","location":{"directory":"/src"},
                "data":{"form":{"id":"frm_9","sessionID":"ses_9","title":"Deuxième formulaire",
                "fields":[{"key":"ok","title":"Confirmer","type":"boolean"}]}}}""",
        )
        val form = (event.data as JsonObject)["form"] as JsonObject
        val parsed = json.decodeFromString(FormInfo.serializer(), form.toString())
        assertEquals("frm_9", parsed.id)
        assertEquals("ses_9", parsed.sessionID)
        assertEquals("boolean", parsed.fields.single().type)
    }

    @Test
    fun `parses permission event data`() {
        val event = json.decodeFromString(
            EventEnvelope.serializer(),
            """{"id":"evt_2","type":"permission.asked",
                "data":{"sessionID":"ses_2","request":{"id":"per_1","sessionID":"ses_2",
                "action":"bash","resources":["rm -rf build"]}}}""",
        )
        val data = event.data as JsonObject
        assertEquals("ses_2", data["sessionID"]!!.jsonPrimitive.content)
        val request = json.decodeFromString(PermissionRequest.serializer(), (data["request"] as JsonObject).toString())
        assertEquals("bash", request.action)
    }

    @Test
    fun `tolerates missing optional form values`() {
        val form = json.decodeFromString(
            FormInfo.serializer(),
            """{"id":"frm_x","sessionID":"ses_x","title":"t",
                "fields":[{"key":"a","type":"string","hidden":true}]}""",
        )
        assertEquals(JsonNull, form.fields[0].default ?: JsonNull)
    }
}
