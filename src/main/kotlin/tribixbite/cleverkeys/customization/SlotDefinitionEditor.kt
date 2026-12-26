package tribixbite.cleverkeys.customization

import tribixbite.cleverkeys.customization.KeyDefinitionParts.Syntax

/**
 * One layout slot's key definition (the text of a `c` or subkey attribute) seen as the fields of the
 * visual editor's cell panel: the key value, its label, "display only" and the option flags.
 *
 * Every `with…` function returns the definition text to store: `null` means the slot becomes empty,
 * and a function that cannot apply the edit to this definition (a command name has no flags, a
 * `label:action` key has none either) returns [raw] unchanged, so the caller can write it back
 * without special cases. Only text is read and written; whether the result is a key the keyboard
 * accepts is still decided by KeyValueParser.
 *
 * [isCommandName] says whether a bare word is a command / special key name (`cursor_left_char`),
 * which must keep its name and can only gain a label through the `label:name` syntax. It is a
 * parameter so this class does not depend on the keyboard's key tables.
 */
class SlotFields(val raw: String?, private val isCommandName: (String) -> Boolean) {
    private val text: String = raw.orEmpty()

    /** The definition split into parts, or null for an empty slot or text that is edited as it is. */
    val parts: KeyDefinitionParts? = if (text.isEmpty()) null else KeyDefinitionText.parse(text)

    // A command or special key name, a macro (`a,b`), or a definition that cannot be split: editing
    // its label or flags would change what the key does, so those edits are not offered.
    private val opaque: Boolean = text.isNotEmpty() && parts == null &&
        (text.contains(':') || isCommandName(text) || (text.length > 1 && text.contains(',')))

    val isEmpty: Boolean = text.isEmpty()

    /** A macro without a label: several keys separated by commas (a lone comma is an ordinary key). */
    private fun isMacro(t: String): Boolean = t.length > 1 && t.contains(',')

    val displayOnly: Boolean = parts != null && parts.syntax == Syntax.KIND && parts.kind == "display"

    /** What the key types or does: the payload of a detailed definition, else the text itself. */
    val value: String = if (parts != null) parts.payload else text

    /** What the key shows, when that is separate from the value (a display-only key has none). */
    val label: String = if (parts == null || displayOnly) "" else parts.symbol

    val flags: List<String> = parts?.flags.orEmpty()

    val canEditLabel: Boolean = !displayOnly && text.isNotEmpty() && (parts != null || !text.contains(':'))

    val canEditFlags: Boolean =
        text.isNotEmpty() && ((parts != null && parts.syntax == Syntax.KIND) || (parts == null && !opaque))

    // Turning a keyevent or template into "display only" would throw its action away.
    val canToggleDisplayOnly: Boolean =
        canEditFlags && (parts == null || parts.kind == "str" || parts.kind == "display")

    /** The definition with its value replaced by [newValue]. An empty plain value empties the slot. */
    fun withValue(newValue: String): String? = when {
        parts != null -> KeyDefinitionText.format(parts.copy(payload = newValue))
        newValue.isEmpty() -> null
        else -> newValue
    }

    /** The definition with its label replaced by [newLabel] (empty removes it where that is possible). */
    fun withLabel(newLabel: String): String? {
        if (!canEditLabel) return raw
        val p = parts
        // `label:action` and `label:name` cannot carry a colon in the label.
        if (newLabel.contains(':') && (p == null || p.syntax == Syntax.LABELED)) return raw
        if (p != null) {
            if (p.syntax == Syntax.LABELED && newLabel.isEmpty()) {
                return when (p.kind) {
                    "text", "name", "macro" -> p.payload.ifEmpty { null }
                    else -> raw // a label-less action needs the detailed syntax
                }
            }
            return KeyDefinitionText.format(p.copy(symbol = newLabel))
        }
        if (newLabel.isEmpty()) return raw
        if (isCommandName(text)) return "$newLabel:$text"
        // A macro (`a,b`) keeps being a macro: the label goes before it (`↻:a,b`). As a `:str` key it
        // would type the text "a,b" instead of pressing the keys.
        if (isMacro(text)) return "$newLabel:$text"
        val base = KeyDefinitionText.fromText(text) ?: return raw
        return KeyDefinitionText.format(base.copy(symbol = newLabel))
    }

    /** The definition with [flag] switched on or off. */
    fun withFlag(flag: String, on: Boolean): String? {
        if (!canEditFlags) return raw
        val p = parts ?: KeyDefinitionText.fromText(text) ?: return raw
        return KeyDefinitionText.format(p.copy(flags = KeyDefinitionText.withFlag(p.flags, flag, on)))
    }

    /**
     * The definition with [flag] switched on and every other flag of [group] switched off, for options
     * that exclude each other (what a hold does: repeat, or open the popup). A null [flag] switches the
     * whole group off. Flags outside [group] are left alone.
     */
    fun withExclusiveFlag(group: List<String>, flag: String?): String? {
        if (!canEditFlags) return raw
        val p = parts ?: KeyDefinitionText.fromText(text) ?: return raw
        var flags = p.flags
        for (member in group) flags = KeyDefinitionText.withFlag(flags, member, false)
        if (flag != null) flags = KeyDefinitionText.withFlag(flags, flag, true)
        return KeyDefinitionText.format(p.copy(flags = flags))
    }

    /** The definition as a display-only key (shows its text, does nothing) or as an ordinary text key. */
    fun withDisplayOnly(on: Boolean): String? {
        if (!canToggleDisplayOnly) return raw
        val p = parts ?: KeyDefinitionText.fromText(text) ?: return raw
        return KeyDefinitionText.format(
            if (on) p.copy(kind = "display", symbol = "", payload = p.payload.ifEmpty { p.symbol })
            else p.copy(kind = "str"),
        )
    }
}

/**
 * A key's `variants` attribute as lists, for the editor's row of variant buttons. The grammar is the
 * one KeyboardData reads: `;` separates the rows of the long-press grid and `|` the items of a row
 * (`a|b;c|d`). `|` rather than `,` so an item can itself be a macro (`x,y`) or carry flags
 * (`:str flags='small,hidden':'x'`) without its own commas being taken for cell boundaries.
 * Each item is a key definition in its own right, so it can be edited with [SlotFields].
 */
object VariantListEditor {
    /** The rows of [raw]; blank rows and items are dropped. */
    fun parse(raw: String?): List<List<String>> =
        raw.orEmpty().split(';')
            .map { row -> row.split('|').map { it.trim() }.filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }

    /** The attribute text for [rows], or null when there is nothing left (the attribute is removed). */
    fun format(rows: List<List<String>>): String? =
        rows.filter { it.isNotEmpty() }
            .joinToString(";") { it.joinToString("|") }
            .ifEmpty { null }

    /** Every item in reading order, one button each. */
    fun flatten(rows: List<List<String>>): List<String> = rows.flatten()

    /** [item] is stored in a `|`/`;` separated text, so it cannot contain either. */
    fun isValidItem(item: String): Boolean = item.isNotEmpty() && item.none { it == '|' || it == ';' }

    /** [item] appended to the last row (a new row when there is none). */
    fun add(rows: List<List<String>>, item: String): List<List<String>> =
        if (rows.isEmpty()) listOf(listOf(item)) else rows.dropLast(1) + listOf(rows.last() + item)

    /**
     * [item] appended to row [rowIndex] of [rows]. An index past the last row (the row count, or any
     * index when there are no rows) starts a new row with it.
     */
    fun addToRow(rows: List<List<String>>, rowIndex: Int, item: String): List<List<String>> =
        if (rowIndex in rows.indices) {
            rows.mapIndexed { i, row -> if (i == rowIndex) row + item else row }
        } else {
            rows + listOf(listOf(item))
        }

    /** Where in [flatten]'s order the item that [addToRow] adds to row [rowIndex] ends up. */
    fun flatIndexOfAdded(rows: List<List<String>>, rowIndex: Int): Int =
        if (rowIndex in rows.indices) rows.take(rowIndex + 1).sumOf { it.size } else rows.sumOf { it.size }

    /** The rows with the item at [flatIndex] of [flatten] replaced by [item], in the same cell. */
    fun replaceAt(rows: List<List<String>>, flatIndex: Int, item: String): List<List<String>> {
        var remaining = flatIndex
        return rows.map { row ->
            if (remaining in row.indices) {
                val at = remaining
                remaining = -1
                row.mapIndexed { i, old -> if (i == at) item else old }
            } else {
                if (remaining >= 0) remaining -= row.size
                row
            }
        }
    }

    /** The rows without the item at [flatIndex] of [flatten]; a row left empty disappears. */
    fun removeAt(rows: List<List<String>>, flatIndex: Int): List<List<String>> {
        var remaining = flatIndex
        val out = mutableListOf<List<String>>()
        for (row in rows) {
            if (remaining in row.indices) {
                val kept = row.filterIndexed { i, _ -> i != remaining }
                if (kept.isNotEmpty()) out.add(kept)
                remaining = -1
            } else {
                if (remaining >= 0) remaining -= row.size
                out.add(row)
            }
        }
        return out
    }
}
