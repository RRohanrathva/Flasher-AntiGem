package ai.antigem.data.audio.speech

import ai.antigem.data.audio.SpeechSegment
import kotlin.time.TimeSource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/**
 * One immutable provider snapshot per reading. All cache/player access runs on Main.
 * The download jobs belong to the session so seeking to an in-flight block reuses its request.
 */
internal class OnlineReader(
    private val blocks: List<SpeechSegment>,
    speed: Float,
    dispatcher: CoroutineDispatcher,
    private val synthesize: suspend (String) -> ByteArray,
    private val play: suspend (ByteArray, PlaybackControls, (Int, Int) -> Unit) -> Unit
) {
    constructor(profiles: VoiceProfiles, profile: VoiceProfile, blocks: List<SpeechSegment>, speed: Float) :
        this(blocks, speed, Dispatchers.Main.immediate,
            { text -> SpeechApi.synthesize(profiles, profile, text) },
            { audio, controls, position -> playSpeechAudio(audio, controls, onPosition = position) })

    val controls = PlaybackControls(speed)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var playback: Job? = null
    private val audio = mutableMapOf<Int, Deferred<ByteArray>>()
    private var latency = 2500L

    private fun fetch(index: Int) = audio.getOrPut(index) {
        scope.async {
            val started = TimeSource.Monotonic.markNow()
            val bytes = synthesize(blocks[index].text)
            latency = started.elapsedNow().inWholeMilliseconds
            bytes
        }
    }

    private fun trim(index: Int) {
        // Keep the previous block for replay and at most one ahead. Cancel unrelated requests on seek.
        for (i in audio.keys.toList()) {
            if (i !in (index - 1)..(index + 1) || (i < index && audio[i]?.isCompleted != true))
                audio.remove(i)?.cancel()
        }
    }

    fun stop() = scope.cancel()

    fun seek(
        index: Int, paused: Boolean, resume: Boolean,
        position: (index: Int, loading: Boolean, fraction: Float) -> Unit,
        finished: (Throwable?) -> Unit
    ) {
        if (resume && playback?.isActive == true) {
            controls.paused.value = false
            return
        }
        playback?.cancel()
        playback = null
        controls.paused.value = paused
        trim(index)
        if (paused) return
        playback = scope.launch {
            try {
                for (i in index..blocks.lastIndex) {
                    ensureActive()
                    controls.paused.first { !it }
                    trim(i)
                    position(i, true, 0f)
                    val bytes = fetch(i).await()
                    ensureActive()
                    play(bytes, controls) { elapsed, duration ->
                        position(i, false, if (duration > 0) (elapsed.toFloat() / duration).coerceIn(0f, 1f) else 0f)
                        val speed = controls.speed
                        if (i < blocks.lastIndex && duration > 0 && elapsed > 0 && !controls.paused.value &&
                            (duration - elapsed) / speed <= prefetchLeadMs(latency, duration, speed)) {
                            fetch(i + 1)
                        }
                    }
                }
                finished(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finished(e)
            }
        }
    }
}
