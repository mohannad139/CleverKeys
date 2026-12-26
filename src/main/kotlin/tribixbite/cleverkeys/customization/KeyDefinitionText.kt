package tribixbite.cleverkeys.customization

import java.util.regex.Pattern

/**
 * A key definition split into the parts the visual layout editor shows: what the key displays
 * ([symbol]), what it does ([kind] + [payload]) and its [flags].
 *
 * Two of the syntaxes the layout parser reads (see KeyValueParser) can be split this way:
 * - [Syntax.KIND]: `:str symbol='ھ' flags='small,hidden':'ه'` (attributes, flags, any of the kinds
 *   in [KeyDefinitionText.KIND_KINDS]);
 * - [Syntax.LABELED]: `label:'text'`, `label:keyevent:66`, `label:template:'…'`,
 *   `label:timestamp:'…'`, `label:command_name` and the macro `label:a,b` (no flags in this syntax).
 * Anything else (a bare name or character, a macro without a label `a,b`, an intent) is edited as
 * plain text.
 *
 * This only reads and writes text: whether the result is a key the keyboard accepts is still
 * decided by KeyValueParser.
 */
data class KeyDefinitionParts(
    val syntax: Syntax,
    val kind: String,
    val symbol: String,
    val flags: List<String>,
    val payload: String,
) {
    enum class Syntax { KIND, LABELED }
}

object KeyDefinitionText {
    /** Kinds of the `:kind …` syntax. */
    val KIND_KINDS = listOf("str", "char", "keyevent", "template", "timestamp", "display")

    /** Actions of the `label:action` syntax. */
    val LABELED_KINDS = listOf("text", "keyevent", "template", "timestamp", "name", "macro")

    /** The flags the parser accepts, in the order they are written. */
    val KNOWN_FLAGS = listOf("dim", "small", "hidden", "force_repeat", "force_popover")

    // An attribute value: any character but ' and \, or an escaped quote.
    private val ATTRIBUTE: Pattern = Pattern.compile("\\s*(\\w+)\\s*=\\s*'((?:[^'\\\\]|\\\\')*)'")
    private val KIND_START: Pattern = Pattern.compile(":(\\w+)")
    private val PAYLOAD_START: Pattern = Pattern.compile("\\s*:")
    private val SIMPLE_QUOTED: Pattern = Pattern.compile("'((?:[^'\\\\]|\\\\')*)'", Pattern.DOTALL)
    private val ANY_QUOTED: Pattern = Pattern.compile("'((?:[^'\\\\]|\\\\.)*)'", Pattern.DOTALL)
    private val WORD: Pattern = Pattern.compile("\\w*")

    /** [raw] split into parts, or null when it is not in a form that can be split (edit it as text). */
    fun parse(raw: String): KeyDefinitionParts? {
        if (raw.startsWith(":")) return parseKind(raw)
        val colon = raw.indexOf(':')
        if (colon <= 0) return null
        return parseLabeled(raw.substring(0, colon), raw.substring(colon + 1))
    }

    private fun parseKind(raw: String): KeyDefinitionParts? {
        val m = KIND_START.matcher(raw)
        if (!m.lookingAt()) return null
        val kind = m.group(1)!!
        if (kind !in KIND_KINDS) return null
        var pos = m.end()
        var symbol = ""
        var flags = emptyList<String>()
        while (true) {
            val a = ATTRIBUTE.matcher(raw)
            a.region(pos, raw.length)
            if (!a.lookingAt()) break
            val value = a.group(2)!!.replace("\\'", "'")
            when (a.group(1)) {
                "symbol" -> symbol = value
                "flags" -> flags = if (value.isEmpty()) emptyList() else value.split(",")
                else -> return null
            }
            pos = a.end()
        }
        val p = PAYLOAD_START.matcher(raw)
        p.region(pos, raw.length)
        if (!p.lookingAt()) return null
        val rest = raw.substring(p.end())
        val payload = when (kind) {
            "char", "keyevent" -> if (WORD.matcher(rest).matches()) rest else return null
            "template" -> unquote(ANY_QUOTED, rest, anyEscape = true) ?: return null
            else -> unquote(SIMPLE_QUOTED, rest, anyEscape = false) ?: return null
        }
        return KeyDefinitionParts(KeyDefinitionParts.Syntax.KIND, kind, symbol, flags, payload)
    }

    private fun parseLabeled(label: String, rest: String): KeyDefinitionParts? {
        fun parts(kind: String, payload: String) =
            KeyDefinitionParts(KeyDefinitionParts.Syntax.LABELED, kind, label, emptyList(), payload)
        return when {
            rest.startsWith("'") -> parts("text", unquote(ANY_QUOTED, rest, anyEscape = true) ?: return null)
            rest.startsWith("keyevent:") ->
                rest.removePrefix("keyevent:").takeIf { WORD.matcher(it).matches() }?.let { parts("keyevent", it) }
            rest.startsWith("template:") ->
                unquote(ANY_QUOTED, rest.removePrefix("template:"), anyEscape = true)?.let { parts("template", it) }
            rest.startsWith("timestamp:") ->
                unquote(ANY_QUOTED, rest.removePrefix("timestamp:"), anyEscape = true)?.let { parts("timestamp", it) }
            rest.startsWith("intent:") -> null
            // A macro with a label (`↻:selectAll,paste`): the keys it presses, in order, separated by
            // commas (the keys may carry their own quotes and colons, so only the comma is looked for).
            rest.contains(',') && rest.length > 1 -> parts("macro", rest)
            // A bare name (a command or key name): no quote, comma (macro) or further colon.
            rest.isNotEmpty() && rest.none { it == '\'' || it == ',' || it == ':' } -> parts("name", rest)
            else -> null
        }
    }

    /** The definition text for [parts]. */
    fun format(parts: KeyDefinitionParts): String = when (parts.syntax) {
        KeyDefinitionParts.Syntax.KIND -> {
            val sb = StringBuilder(":").append(parts.kind)
            if (parts.symbol.isNotEmpty()) sb.append(" symbol='").append(parts.symbol.replace("'", "\\'")).append("'")
            if (parts.flags.isNotEmpty()) sb.append(" flags='").append(parts.flags.joinToString(",")).append("'")
            sb.append(":")
            when (parts.kind) {
                "char", "keyevent" -> sb.append(parts.payload)
                "template" -> sb.append(quote(parts.payload, anyEscape = true))
                else -> sb.append(quote(parts.payload, anyEscape = false))
            }
            sb.toString()
        }
        KeyDefinitionParts.Syntax.LABELED -> parts.symbol + ":" + when (parts.kind) {
            "text" -> quote(parts.payload, anyEscape = true)
            "keyevent" -> "keyevent:" + parts.payload
            "template" -> "template:" + quote(parts.payload, anyEscape = true)
            "timestamp" -> "timestamp:" + quote(parts.payload, anyEscape = true)
            else -> parts.payload
        }
    }

    /**
     * The detailed form of a plain text key (`x` → `:str:'x'`), or null when [text] cannot be
     * written that way (it contains a backslash, which the `:str` syntax cannot carry).
     */
    fun fromText(text: String): KeyDefinitionParts? =
        if (text.contains('\\')) null
        else KeyDefinitionParts(KeyDefinitionParts.Syntax.KIND, "str", "", emptyList(), text)

    /** [flags] with [flag] switched on or off, known flags in their canonical order. */
    fun withFlag(flags: List<String>, flag: String, on: Boolean): List<String> {
        val set = flags.toMutableSet()
        if (on) set.add(flag) else set.remove(flag)
        return KNOWN_FLAGS.filter { it in set } + set.filter { it !in KNOWN_FLAGS }
    }

    /**
     * A key's `variants` attribute (`a,b;c,d`: `;` separates the rows of the long-press grid, `,` the
     * items of a row) as one row per line, for editing: `a,b` newline `c,d`.
     */
    fun variantsToLines(raw: String): String =
        raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** The `variants` attribute for text edited one row per line; empty when there is no row. */
    fun linesToVariants(text: String): String =
        text.lines().flatMap { it.split(';') }.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(";")

    private fun unquote(pattern: Pattern, text: String, anyEscape: Boolean): String? {
        val m = pattern.matcher(text)
        if (!m.matches()) return null
        val inner = m.group(1)!!
        if (!anyEscape) return inner.replace("\\'", "'")
        val out = StringBuilder()
        var i = 0
        while (i < inner.length) {
            if (inner[i] == '\\' && i + 1 < inner.length) i++
            out.append(inner[i++])
        }
        return out.toString()
    }

    private fun quote(payload: String, anyEscape: Boolean): String =
        if (anyEscape) "'" + payload.replace("\\", "\\\\").replace("'", "\\'") + "'"
        else "'" + payload.replace("'", "\\'") + "'"
}
