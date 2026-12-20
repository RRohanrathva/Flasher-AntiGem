package ai.antigem.data.local

import kotlinx.coroutines.delay

internal enum class ForegroundRecovery { NONE, BRIDGE, HUB }

/** One decision per foreground entry. Recheck eligibility after giving a waking phone time to respond. */
internal suspend fun foregroundRecovery(
    eligible: () -> Boolean,
    listening: () -> Boolean,
    hubStatus: suspend () -> String?,
    settle: suspend () -> Unit = { delay(750) }
): ForegroundRecovery {
    if (!eligible()) return ForegroundRecovery.NONE
    if (!listening()) {
        settle()
        if (!eligible()) return ForegroundRecovery.NONE
        if (!listening()) return ForegroundRecovery.BRIDGE
    }
    return when (hubStatus()) {
        "stopped", "error" -> ForegroundRecovery.HUB
        else -> ForegroundRecovery.NONE
    }
}
