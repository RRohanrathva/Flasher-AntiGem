package ai.antigem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import top.yukonga.miuix.kmp.material.GlassMaterial

internal enum class GlassStrength(val factor: Float) { LIGHT(.45f), STANDARD(1f), STRONG(1.6f) }

internal enum class SessionMarker { MONO, COLOR, NAME, HIDDEN }

// Keep the library call lazy. The blur AAR targets API 33 even when the app runs on API 24.
internal inline fun chatEffectsAvailable(
    sdk: Int, accelerated: Boolean, preview: Boolean, shaderSupported: () -> Boolean
): Boolean = sdk >= 33 && accelerated && !preview && shaderSupported()

internal fun GlassMaterial.adjustBlur(level: GlassStrength): GlassMaterial =
    if (level == GlassStrength.STANDARD) this else copy(blurRadius = blurRadius * level.factor)

/** Platform-provided glass/blur and menu motion state read by shared surfaces and overlays. */
@Immutable
internal data class UiSurfaceConfig(
    val effects: Boolean = false,
    val effectsAvailable: Boolean = false,
    val strength: GlassStrength = GlassStrength.STANDARD,
    val menuMotion: Boolean = false,
    val motionSupported: Boolean = false,
) {
    val live: Boolean get() = effects && effectsAvailable
}

internal val LocalUiSurfaceConfig = compositionLocalOf { UiSurfaceConfig() }
