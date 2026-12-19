package tribixbite.cleverkeys

/**
 * An in-memory trace of what the keyboard sent to the editor and what the editor answered
 * (personal addition, not upstream): the last [MAX_LINES] events, readable and copyable from
 * Settings → Activities → Input Trace. It exists to settle editor-specific problems (a space
 * that does not appear, a bracket that comes out as the other one) from facts instead of
 * guesses. Nothing is written to disk and nothing leaves the device; it is cleared when the
 * process ends, and by the Clear button.
 *
 * Text is shown as escapes (`\u0643`) for anything but printable ASCII, so what is logged is
 * exactly which characters were involved, whatever the script or direction.
 */
object InputTrace {
    private const val MAX_LINES = 150
    private const val MAX_ESCAPED_CHARS = 24

    private val lines = ArrayDeque<String>()
    private val clock = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.ROOT)

    @Synchronized
    fun log(message: String) {
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast("${clock.format(java.util.Date())} $message")
    }

    @Synchronized
    fun dump(): String = if (lines.isEmpty()) "" else lines.joinToString("\n")

    @Synchronized
    fun clear() = lines.clear()

    /** [text] with every character outside printable ASCII written as `\uXXXX`; `null` as `<null>`. */
    fun esc(text: CharSequence?): String {
        if (text == null) return "<null>"
        val shown = if (text.length > MAX_ESCAPED_CHARS) text.subSequence(text.length - MAX_ESCAPED_CHARS, text.length) else text
        val sb = StringBuilder(if (text.length > MAX_ESCAPED_CHARS) "…" else "").append('\'')
        for (c in shown) {
            if (c in ' '..'~' && c != '\\') sb.append(c) else sb.append("\\u%04X".format(c.code))
        }
        return sb.append('\'').toString()
    }
}
