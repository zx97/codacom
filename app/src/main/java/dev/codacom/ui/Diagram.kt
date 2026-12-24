package dev.codacom.ui

/**
 * Blocks beyond these bounds stay plain scrollable text: a bitmap-like view of
 * thousands of columns is unreadable and pointless.
 */
const val MAX_DIAGRAM_LINES = 400
const val MAX_DIAGRAM_COLUMNS = 600

private val MARKDOWN_SEPARATOR = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$""")
private val ASCII_FRAME = Regex("""(?:^|\s)[+|`][-+]{2,}""")

private fun isBoxDrawing(c: Char): Boolean =
    c in '\u2500'..'\u257F' || c in '\u2580'..'\u259F'

/**
 * Returns true when [text] is laid out as columns: a Markdown or ASCII table,
 * a tree, or a diagram drawn with box-drawing characters. Wrapping such a
 * block breaks its alignment and makes it unreadable on a phone, so it is
 * rendered as a picture scaled to the screen width instead.
 *
 * The rules require at least two non-blank lines and at least one structural
 * signal (frames, pipes, aligned gaps), so ordinary prose and code stay text.
 */
fun isAlignedDiagram(text: String): Boolean {
    val content = text.trimEnd().trimStart('\n').lines()
        .map { it.trimEnd() }
        .filter { it.isNotBlank() }
    if (content.size < 2) return false
    if (content.size > MAX_DIAGRAM_LINES) return false
    if (content.maxOf { it.length } > MAX_DIAGRAM_COLUMNS) return false

    val framedLines = content.count { line -> line.any(::isBoxDrawing) }
    if (framedLines >= 2) return true
    if (content.any { line -> line.count(::isBoxDrawing) >= 3 }) return true

    if (content.any { MARKDOWN_SEPARATOR.matches(it) }) return true
    if (content.count { ASCII_FRAME.containsMatchIn(it) } >= 2) return true
    if (looksLikePipeGrid(content)) return true
    if (hasConnectorAlignment(content)) return true
    return hasAlignedColumns(content)
}

private fun isConnectorChar(c: Char): Boolean =
    c == '|' || c == '+' || c == '-' || c == '^' || c == 'v' ||
        c == '*' || c == '<' || c == '>' || c == ':'

private fun connectorColumn(line: String): Int? {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { !isConnectorChar(it) }) return null
    if (trimmed.all { it == '-' }) return null
    return line.indexOfFirst { !it.isWhitespace() }
}

/**
 * A vertical connector line (a bare `|` or `v`) standing exactly under the
 * first column of another line: the classic drawn-arrow diagram.
 */
private fun hasConnectorAlignment(lines: List<String>): Boolean {
    val connectorColumns = lines.mapNotNull(::connectorColumn).toSet()
    if (connectorColumns.isEmpty()) return false
    return lines.any { line ->
        connectorColumn(line) == null &&
            line.indexOfFirst { !it.isWhitespace() } in connectorColumns
    }
}

/** Pipes at the same column on at least two lines: a table grid, not code. */
private fun looksLikePipeGrid(lines: List<String>): Boolean {
    val piped = lines.filter { line -> line.count { it == '|' } >= 2 }
    if (piped.size < 2) return false
    val perColumn = mutableMapOf<Int, Int>()
    for (line in piped) {
        line.forEachIndexed { index, c ->
            if (c == '|') perColumn[index] = (perColumn[index] ?: 0) + 1
        }
    }
    return perColumn.values.count { it >= 2 } >= 2
}

/**
 * Ranges of runs of two or more spaces that separate two non-blank cells.
 * Leading indentation and trailing spaces are not gaps.
 */
private fun gapsOf(line: String): List<IntRange> {
    val gaps = mutableListOf<IntRange>()
    var i = 0
    while (i < line.length) {
        if (line[i] == ' ') {
            var j = i
            while (j < line.length && line[j] == ' ') j++
            if (j - i >= 2 && i > 0 && j < line.length) gaps += i until j
            i = j
        } else {
            i++
        }
    }
    return gaps
}

/**
 * Two lines (or more) sharing a column that is blank on both: a tabular or
 * diagram layout. Code with aligned trailing comments also qualifies, which is
 * fine — it needs the same treatment to keep its alignment.
 */
private fun hasAlignedColumns(lines: List<String>): Boolean {
    val width = lines.maxOf { it.length }.coerceAtLeast(1)
    val hits = IntArray(width)
    var gapLines = 0
    val marked = BooleanArray(width)
    for (line in lines) {
        val gaps = gapsOf(line)
        if (gaps.isEmpty()) continue
        gapLines++
        for (gap in gaps) for (index in gap) marked[index] = true
        for (index in 0 until width) {
            if (marked[index]) {
                hits[index]++
                marked[index] = false
            }
        }
    }
    return gapLines >= 2 && hits.any { it >= 2 }
}

/** A run of plain text, either rendered as prose or as an aligned picture. */
data class TextBlock(val text: String, val diagram: Boolean)

private val DIAGRAM_ARROWS = Regex("""(?:--?>|<-{1,2}|=>|<=|\|->|[→←↑↓])""")
private val INTERNAL_GAP = Regex("""\S {2,}\S""")
private val DIAGRAM_FRAME = Regex("""(?:^|\s)[+|`][-+]{2,}""")

private fun isDiagramishLine(line: String): Boolean {
    if (line.isBlank()) return false
    if (line.any { it in '\u2500'..'\u257F' || it in '\u2580'..'\u259F' }) return true
    if (line.count { it == '|' } >= 2) return true
    val trimmed = line.trim()
    // Connection lines carry only pipes, dashes, corners and arrow heads.
    if (trimmed.all(::isConnectorChar)) return true
    if (DIAGRAM_FRAME.containsMatchIn(line)) return true
    if (DIAGRAM_ARROWS.containsMatchIn(line)) return true
    if (INTERNAL_GAP.containsMatchIn(trimmed)) return true
    // Indented lines join the run so the alignment check sees the whole block.
    return line.length - line.trimStart().length >= 2
}

/**
 * Splits plain text into prose and diagram blocks. A contiguous run of
 * diagram-ish lines that satisfies [isAlignedDiagram] becomes a diagram, so
 * Markdown tables and ASCII art written without a code fence are also scaled
 * to the screen width instead of being wrapped.
 */
fun splitTextBlocks(text: String): List<TextBlock> {
    val lines = text.lines()
    val out = mutableListOf<TextBlock>()
    val buffer = mutableListOf<String>()
    fun flush() {
        if (buffer.isEmpty()) return
        val joined = buffer.joinToString("\n")
        if (joined.isNotBlank()) out += TextBlock(joined, diagram = false)
        buffer.clear()
    }
    var i = 0
    while (i < lines.size) {
        if (isDiagramishLine(lines[i])) {
            var j = i
            while (j < lines.size && isDiagramishLine(lines[j])) j++
            val run = lines.subList(i, j).joinToString("\n")
            if (j - i >= 2 && isAlignedDiagram(run)) {
                flush()
                out += TextBlock(run, diagram = true)
            } else {
                buffer += lines.subList(i, j)
            }
            i = j
        } else {
            buffer += lines[i]
            i++
        }
    }
    flush()
    return out
}
