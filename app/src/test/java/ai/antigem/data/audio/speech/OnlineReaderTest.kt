package ai.antigem.data.audio.speech

import ai.antigem.data.audio.SpeechSegment
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineReaderTest {
    private val blocks = listOf("first", "second", "third").map { SpeechSegment(it) }

    private fun OnlineReader.startAt(index: Int, paused: Boolean = false, resume: Boolean = false) =
        seek(index, paused, resume, { _, _, _ -> }, { error -> if (error != null) throw error })

    @Test fun stoppingEarlyNeverRequestsTheRest() = runTest {
        val requests = mutableListOf<String>()
        val reader = OnlineReader(blocks, 1f, StandardTestDispatcher(testScheduler), { text ->
            requests.add(text)
            text.encodeToByteArray()
        }) { _, _, tick ->
            tick(500, 10_000)
            awaitCancellation()
        }
        reader.startAt(0)
        runCurrent()
        reader.stop()
        runCurrent()
        assertEquals(listOf("first"), requests)
    }

    @Test fun pauseAndSeekReuseTheCurrentAndPrefetchedAudio() = runTest {
        val frames = Channel<Int>(Channel.UNLIMITED)
        val requests = mutableListOf<String>()
        val played = mutableListOf<String>()
        val reader = OnlineReader(blocks, 1f, StandardTestDispatcher(testScheduler), { text ->
            requests.add(text)
            text.encodeToByteArray()
        }) { audio, _, tick ->
            played.add(audio.decodeToString())
            while (true) tick(frames.receive(), 10_000)
        }
        try {
            reader.startAt(0)
            runCurrent()
            reader.controls.paused.value = true
            frames.send(9900)
            runCurrent()
            assertEquals(listOf("first"), requests)
            reader.controls.speed = 2f
            reader.startAt(0, resume = true)
            frames.send(9900)
            frames.send(9950)
            runCurrent()
            assertEquals(listOf("first", "second"), requests)
            assertEquals(listOf("first"), played)
            reader.startAt(1)
            runCurrent()
            reader.startAt(0)
            runCurrent()
            assertEquals(listOf("first", "second", "first"), played)
            assertEquals(listOf("first", "second"), requests)
            reader.startAt(2, paused = true)
            runCurrent()
            assertEquals(2, requests.size)
        } finally {
            reader.stop()
        }
    }

    @Test fun stopCancelsAnInFlightPrefetch() = runTest {
        var cancelled = false
        val reader = OnlineReader(blocks, 1f, StandardTestDispatcher(testScheduler), { text ->
            if (text != "first") {
                try { awaitCancellation() } finally { cancelled = true }
            }
            text.encodeToByteArray()
        }) { _, _, tick ->
            tick(9700, 10_000)
            awaitCancellation()
        }
        reader.startAt(0)
        runCurrent()
        assertFalse(cancelled)
        reader.stop()
        runCurrent()
        assertTrue(cancelled)
    }
}
