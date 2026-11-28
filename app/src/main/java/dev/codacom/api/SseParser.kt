package dev.codacom.api

/**
 * Incremental parser for `text/event-stream` payloads.
 *
 * OpenCode sends `data: {json}` frames separated by a blank line and uses `:` lines
 * as heartbeats. Field parsing stays deliberately small: only `data` is used.
 */
class SseParser {

    private val data = StringBuilder()

    /** Feeds one line (without the trailing newline); returns framed payloads, if any. */
    fun feed(line: String): List<String> {
        val clean = line.removeSuffix("\r")
        if (clean.isEmpty()) {
            if (data.isEmpty()) return emptyList()
            val payload = data.toString()
            data.setLength(0)
            return listOf(payload)
        }
        if (clean.startsWith(":")) return emptyList()
        val colon = clean.indexOf(':')
        val field = if (colon < 0) clean else clean.substring(0, colon)
        if (field != "data") return emptyList()
        var value = if (colon < 0) "" else clean.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        if (data.isNotEmpty()) data.append('\n')
        data.append(value)
        return emptyList()
    }

    fun reset() = data.setLength(0)
}
