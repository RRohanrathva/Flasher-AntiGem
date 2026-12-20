package ai.antigem.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class ComposerCommandsTest {
    @Test fun slashRequiresAnUnselectedFinalWord() {
        assertEquals(SlashTrigger(2, "plan", true), slashTrigger("  /plan", TextRange(7)))
        assertNull(slashTrigger("a/b", TextRange(3)))
        assertNull(slashTrigger("/plan x", TextRange(7)))
        assertNull(slashTrigger("/plan", TextRange(2, 5)))
        assertNull(slashTrigger("/plan", TextRange(2)))
    }

    @Test fun mentionsReplaceOnlyTheSpanAndKeepTheSuffix() {
        val field = TextFieldValue("read @fi now", TextRange(8))
        val token = requireNotNull(mentionTrigger(field.text, field.selection))
        assertEquals("fi", token.query)
        val next = field.insertComposerText(mentionText("/a/src/file", "/a/"), TextRange(token.index, token.end))
        assertEquals("read @src/file  now", next.text)
        assertEquals(TextRange(15), next.selection)
        assertNull(mentionTrigger("a@b.net", TextRange(7)))
        assertNull(mentionTrigger("@a", TextRange(0, 2)))
    }

    @Test fun quoteIsVisibleAndNeverReplacesAnImeTransaction() {
        val composing = TextFieldValue("東京", TextRange(2), TextRange(0, 2))
        assertSame(composing, composing.insertComposerText("x"))
        val value = TextFieldValue(" x ", TextRange(2, 1)).insertComposerText(replyQuote("first\nsecond"))
        assertEquals(" > first\n> second\n\n ", value.text)
    }
}
