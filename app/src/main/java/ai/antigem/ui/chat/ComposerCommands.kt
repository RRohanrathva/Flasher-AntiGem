package ai.antigem.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** A suggestion belongs to one exact token, not to whichever word is under the next cursor. */
internal data class SlashTrigger(val index: Int, val query: String, val nothingBefore: Boolean)
internal data class MentionTrigger(val index: Int, val end: Int, val query: String)

internal fun slashTrigger(text: CharSequence, selection: TextRange): SlashTrigger? {
    if (!selection.collapsed || selection.end != text.length) return null
    val index = text.lastIndexOf('/')
    if (index < 0 || index > 0 && !text[index - 1].isWhitespace()) return null
    val query = text.subSequence(index + 1, text.length)
    if (query.any { it.isWhitespace() }) return null
    return SlashTrigger(index, query.toString(), text.subSequence(0, index).isBlank())
}

internal fun mentionTrigger(text: CharSequence, selection: TextRange): MentionTrigger? {
    if (!selection.collapsed) return null
    val cursor = selection.end
    val index = text.subSequence(0, cursor).lastIndexOf('@')
    if (index < 0 || index > 0 && !text[index - 1].isWhitespace()) return null
    val query = text.subSequence(index + 1, cursor)
    if (query.any { it.isWhitespace() }) return null
    return MentionTrigger(index, cursor, query.toString())
}

internal fun mentionText(path: String, workspace: String?): String {
    val root = workspace?.trimEnd('/').orEmpty()
    val shown = if (root.isEmpty()) path else path.removePrefix("$root/")
    return "@$shown "
}

/** Replace just the selected text or the suggestion span. Never commit an active IME transaction. */
internal fun TextFieldValue.insertComposerText(value: String, span: TextRange = selection): TextFieldValue {
    if (composition != null) return this
    return TextFieldValue(text.replaceRange(span.min, span.max, value), TextRange(span.min + value.length))
}

internal fun replyQuote(text: String) = text.trim().lineSequence().joinToString("\n") { "> $it" } + "\n\n"
