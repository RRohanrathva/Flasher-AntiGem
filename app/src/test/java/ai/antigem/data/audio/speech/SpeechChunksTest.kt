package ai.antigem.data.audio.speech

import ai.antigem.data.audio.SpeechSegment
import org.junit.Assert.*
import org.junit.Test

class SpeechChunksTest {
    @Test fun blankInputHasNoRequests() {
        assertTrue(onlineBlocks(emptyList()).isEmpty())
    }

    @Test fun smallParagraphsShareARequestAndRetainLineBreaks() {
        val parts = listOf(SpeechSegment("Today"), SpeechSegment("Coffee.", true),
            SpeechSegment("Then lunch."), SpeechSegment("Tomorrow", true))
        assertEquals(listOf(SpeechSegment("Today\nCoffee. Then lunch.\nTomorrow")), onlineBlocks(parts))
    }

    @Test fun prefersParagraphBoundariesWhenThereIsEnoughToPlay() {
        val input = listOf(SpeechSegment("a".repeat(80)), SpeechSegment("b".repeat(190), true),
            SpeechSegment("c".repeat(130), true))
        assertEquals(input, onlineBlocks(input))
    }

    @Test fun longUnbrokenUnicodeTextKeepsEveryCodePoint() {
        val text = "x" + "😀".repeat(1300) + "終"
        val blocks = onlineBlocks(listOf(SpeechSegment(text)))
        assertTrue(blocks.first().text.length <= 160)
        assertTrue(blocks.all { it.text.length in 1..420 })
        assertTrue(blocks.none { it.text.first().isLowSurrogate() || it.text.last().isHighSurrogate() })
        assertEquals(text, blocks.joinToString("") { it.text })
    }

    @Test fun headingAndLongSentenceShareAFirstBlock() {
        val words = List(500) { "word$it" }
        val blocks = onlineBlocks(listOf(SpeechSegment("Title"), SpeechSegment(words.joinToString(" "), true)))
        assertTrue(blocks.first().text.startsWith("Title\nword0"))
        assertTrue(blocks.first().text.length <= 160)
        assertTrue(blocks.drop(1).all { it.text.length <= 420 })
        assertEquals(listOf("Title") + words, blocks.flatMap { it.text.split(Regex("\\s+")) })
    }

    @Test fun prefetchWindowTracksLatencyAndNeverConsumesTheWholeClip() {
        assertEquals(2000L, prefetchLeadMs(120, 30_000, 1f))
        assertEquals(3250L, prefetchLeadMs(2500, 30_000, 1f))
        assertEquals(6000L, prefetchLeadMs(25_000, 30_000, 1f))
        assertEquals(1100L, prefetchLeadMs(25_000, 4000, 2f))
    }
}
