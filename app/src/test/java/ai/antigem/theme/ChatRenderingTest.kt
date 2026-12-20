package ai.antigem.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatRenderingTest {
    @Test fun shaderProbeRequiresAndroid13AndAnAcceleratedNonPreviewWindow() {
        val flags = listOf(false, true)
        for (sdk in listOf(24, 31, 32, 33, 36)) {
            for (accelerated in flags) for (preview in flags) for (supported in flags) {
                val case = "API $sdk accelerated=$accelerated preview=$preview supported=$supported"
                var probes = 0
                val available = chatEffectsAvailable(sdk, accelerated, preview) {
                    probes++
                    supported
                }
                val eligible = sdk >= 33 && accelerated && !preview
                assertEquals(case, if (eligible) 1 else 0, probes)
                assertEquals(case, eligible && supported, available)
            }
        }
    }

    @Test fun messagesUseSystemAndChatScaleRegardlessOfTheAppliedAppSize() {
        for (system in listOf(.9f, 1f, 1.5f)) {
            for (app in listOf(FontScaleDefaults.APP_MIN, 1f, FontScaleDefaults.APP_MAX)) {
                for (chat in listOf(.8f, 1f, FontScaleDefaults.CHAT_MAX)) {
                    assertEquals(system * chat, FontScaleDefaults.forMessages(system * app, app, chat), .0001f)
                }
            }
        }
    }
}
