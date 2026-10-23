package `in`.vickyapp.mnemo.ui.settings

/** A run of text with its inline style. */
data class MdSpan(val text: String, val bold: Boolean = false, val code: Boolean = false)

sealed interface MdBlock {
    data class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock
    data class Paragraph(val spans: List<MdSpan>) : MdBlock
    data class Bullet(val spans: List<MdSpan>) : MdBlock
}

/**
 * Just enough Markdown to show `shared-assets/licenses.md`: headings, bullets, paragraphs, `**bold**`
 * and `` `code` ``. The file is shared with iOS, so it stays plain Markdown rather than something the app invents.
 */
object MarkdownLite {
    fun parse(text: String): List<MdBlock> {
        val blocks = mutableListOf<MdBlock>()
        val paragraph = StringBuilder()
        fun flush() {
            if (paragraph.isNotBlank()) blocks += MdBlock.Paragraph(spans(paragraph.toString().trim()))
            paragraph.clear()
        }
        for (raw in text.lines()) {
            val line = raw.trimEnd()
            when {
                line.isBlank() -> flush()
                line.startsWith("#") -> {
                    flush()
                    val level = line.takeWhile { it == '#' }.length
                    blocks += MdBlock.Heading(level, spans(line.drop(level).trim()))
                }
                line.trimStart().startsWith("- ") -> {
                    flush()
                    blocks += MdBlock.Bullet(spans(line.trimStart().drop(2).trim()))
                }
                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(line.trim())
                }
            }
        }
        flush()
        return blocks
    }

    fun spans(text: String): List<MdSpan> {
        val result = mutableListOf<MdSpan>()
        val current = StringBuilder()
        var bold = false
        var code = false
        fun emit() {
            if (current.isNotEmpty()) result += MdSpan(current.toString(), bold, code)
            current.clear()
        }
        var i = 0
        while (i < text.length) {
            when {
                !code && text.startsWith("**", i) -> {
                    emit()
                    bold = !bold
                    i += 2
                }
                text[i] == '`' -> {
                    emit()
                    code = !code
                    i++
                }
                else -> {
                    current.append(text[i])
                    i++
                }
            }
        }
        emit()
        return result
    }
}
