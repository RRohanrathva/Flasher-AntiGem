package ai.antigem.data.audio.speech

import ai.antigem.data.audio.SpeechSegment

/**
 * A short first request bounds the cost of a quick listen. Later blocks favor paragraph
 * boundaries, then sentence ends. Pack headings and short list items together.
 */
internal fun onlineBlocks(sentences: List<SpeechSegment>): List<SpeechSegment> {
    val result = ArrayList<SpeechSegment>()
    val block = StringBuilder()
    var paragraph = false
    fun emit() {
        if (block.isEmpty()) return
        result += SpeechSegment(block.toString(), paragraph)
        block.clear()
    }
    for (sentence in sentences) {
        val text = sentence.text
        var offset = 0
        while (offset < text.length) {
            val first = result.isEmpty()
            val cap = if (first) 160 else 420
            val minimum = if (first) 72 else 180
            val newLine = sentence.paragraphBreakBefore && offset == 0
            val gap = if (block.isEmpty()) 0 else 1
            val room = cap - block.length - gap
            val remaining = text.length - offset
            if (block.length >= minimum && (newLine || remaining > room || block.length >= cap * 3 / 4)) {
                emit()
                continue
            }
            // When a large sentence follows a short heading, fill the block instead of
            // making a separate synthesis request just for the heading.
            val end = if (remaining <= room) text.length else {
                val limit = offset + room
                var pos = limit
                while (pos > offset + room / 2 && !text[pos].isWhitespace() && text[pos - 1] !in ",;:，；、") pos--
                if (pos <= offset + room / 2) pos = limit
                if (text[pos].isLowSurrogate() && text[pos - 1].isHighSurrogate()) pos--
                pos
            }
            if (block.isEmpty()) paragraph = newLine else block.append(if (newLine) '\n' else ' ')
            block.append(text, offset, end)
            offset = end
            while (offset < text.length && text[offset].isWhitespace()) offset++
            if (offset < text.length) emit()
        }
    }
    emit()
    return result
}

/** Lead time in wall-clock milliseconds. Never prefetch before playback has made progress. */
internal fun prefetchLeadMs(latencyMs: Long, durationMs: Int, speed: Float): Long =
    (latencyMs + 750L).coerceIn(2_000L, 6_000L).coerceAtMost((durationMs * .55f / speed).toLong())
