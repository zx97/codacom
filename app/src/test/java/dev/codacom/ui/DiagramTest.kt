package dev.codacom.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagramTest {
    @Test
    fun markdownTableIsDiagram() {
        val table = """
            | Name  | Role      |
            |-------|-----------|
            | manu  | admin     |
            | lisa  | developer |
        """.trimIndent()
        assertTrue(isAlignedDiagram(table))
    }

    @Test
    fun boxDrawingTreeIsDiagram() {
        val tree = """
            src/
            ├── main
            │   └── kotlin
            └── test
        """.trimIndent()
        assertTrue(isAlignedDiagram(tree))
    }

    @Test
    fun asciiFrameIsDiagram() {
        val frame = """
            +------+------+
            | host | port |
            +------+------+
            | a    | 22   |
            +------+------+
        """.trimIndent()
        assertTrue(isAlignedDiagram(frame))
    }

    @Test
    fun alignedColumnsAreDiagram() {
        val columns = """
            client  -> proxy  -> backend
            tcp       443        8080
            udp       443        8080
        """.trimIndent()
        assertTrue(isAlignedDiagram(columns))
    }

    @Test
    fun indentedCodeStaysText() {
        val code = """
            fun main() {
                if (true) {
                    println("hello")
                }
            }
        """.trimIndent()
        assertFalse(isAlignedDiagram(code))
    }

    @Test
    fun proseWithArrowsStaysText() {
        val prose = "Client -> proxy -> backend, then the response comes back."
        assertFalse(isAlignedDiagram(prose))
    }

    @Test
    fun jsonStaysText() {
        val json = """
            {
              "host": "example.org",
              "port": 22
            }
        """.trimIndent()
        assertFalse(isAlignedDiagram(json))
    }

    @Test
    fun singleLineIsNeverDiagram() {
        assertFalse(isAlignedDiagram("| a | b |"))
        assertFalse(isAlignedDiagram(""))
    }

    @Test
    fun drawnArrowIsDiagram() {
        val arrow = listOf(
            "client -> proxy",
            "          |",
            "          v",
            "          backend",
        ).joinToString("\n")
        assertTrue(isAlignedDiagram(arrow))
    }

    @Test
    fun tableInsideProseIsSplitOut() {
        val text = """
            Here is the plan:

            | step | owner |
            |------|-------|
            | one  | manu  |
            | two  | lisa  |

            Then we ship.
        """.trimIndent()
        val blocks = splitTextBlocks(text)
        assertEquals(3, blocks.size)
        assertFalse(blocks[0].diagram)
        assertTrue(blocks[1].diagram)
        assertTrue(blocks[1].text.startsWith("| step"))
        assertFalse(blocks[2].diagram)
    }

    @Test
    fun proseAloneIsOneTextBlock() {
        val blocks = splitTextBlocks("Just a sentence.\nAnd a second one.")
        assertEquals(1, blocks.size)
        assertFalse(blocks[0].diagram)
    }

    @Test
    fun indentedProseIsNotADiagram() {
        val text = "  - first item\n  - second item"
        val blocks = splitTextBlocks(text)
        assertEquals(1, blocks.size)
        assertFalse(blocks[0].diagram)
    }
}
