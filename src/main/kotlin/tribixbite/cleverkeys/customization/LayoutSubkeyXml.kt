package tribixbite.cleverkeys.customization

/**
 * Edits one subkey of one key in a layout's XML text, addressed by position: the [keyIndex]-th
 * `<key>` of the [rowIndex]-th `<row>` of the root `<keyboard>` — the same order
 * `KeyboardData.parse_keyboard` reads them in, so `KeyboardData.rows[r].keys[c]` is that element
 * (`LayoutSubkeyBuiltInLayoutsTest` checks every built-in layout).
 *
 * Used by the per-key customization dialog to write a LAYOUT-defined subkey into the user's
 * modified copy of a layout (docs/specs/subkey-customization-current.md "Layout subkeys and
 * modified copies"). Pure JVM, so it is unit-testable.
 *
 * The edit is made on the TEXT: only the one start tag changes, everything else (comments,
 * formatting, characters) stays byte for byte. A DOM round trip was tried first and rejected:
 * the JDK serializer wrote characters outside the BMP (`𝕨` in latn_qwerty_bqn) as numeric
 * references, which the kxml2 parser Android uses reads back truncated to 16 bits (`함`).
 *
 * A direction has two synonymous attributes (`nw` / `key1` …) and the parser rejects a key
 * carrying both, so a write always removes both before setting the short name.
 */
object LayoutSubkeyXml {

    /** The short attribute name of [direction] (`nw`, `n` …). */
    fun shortAttribute(direction: SwipeDirection): String = direction.name.lowercase()

    /** The numbered synonym of [direction] (`key1` … `key8`, `KeyboardData.Key.parse`). */
    fun numberedAttribute(direction: SwipeDirection): String = "key${direction.subLabelIndex}"

    /**
     * [xml] with the [direction] subkey of key ([rowIndex], [keyIndex]) set to [value] (a layout
     * key description such as `voice_input` or `…:'hello'`), or removed when [value] is null.
     *
     * @throws IllegalArgumentException when the XML has no such key.
     */
    fun setSubkey(xml: String, rowIndex: Int, keyIndex: Int, direction: SwipeDirection, value: String?): String {
        val tag = structure(xml).keys.getOrNull(rowIndex)?.getOrNull(keyIndex)
            ?: throw IllegalArgumentException("No key $keyIndex in row $rowIndex")
        var text = xml.substring(tag.start, tag.end)
        text = withoutAttribute(text, shortAttribute(direction))
        text = withoutAttribute(text, numberedAttribute(direction))
        if (value != null) text = withAttribute(text, shortAttribute(direction), value)
        return xml.substring(0, tag.start) + text + xml.substring(tag.end)
    }

    /** [xml] with the root `name` attribute (the layout's display name) set to [name]. */
    fun rename(xml: String, name: String): String {
        val root = structure(xml).root ?: throw IllegalArgumentException("No root element")
        val text = withAttribute(withoutAttribute(xml.substring(root.start, root.end), "name"), "name", name)
        return xml.substring(0, root.start) + text + xml.substring(root.end)
    }

    /**
     * [xml] with the main value (`key0`, or its synonym `c`) of key ([rowIndex], [keyIndex]) set to
     * [value], or removed when null. Like [setSubkey], only that one start tag changes.
     *
     * @throws IllegalArgumentException when the XML has no such key.
     */
    fun setMain(xml: String, rowIndex: Int, keyIndex: Int, value: String?): String =
        editKeyTag(xml, rowIndex, keyIndex) { tag ->
            val text = withoutAttribute(withoutAttribute(tag, "key0"), "c")
            if (value != null) withAttribute(text, "c", value) else text
        }

    /**
     * [xml] with attribute [name] (`width`, `shift` …) of key ([rowIndex], [keyIndex]) set to
     * [value], or removed when null. Not for the main value or the directions: those have
     * synonyms, use [setMain] and [setSubkey].
     *
     * @throws IllegalArgumentException when the XML has no such key.
     */
    fun setKeyAttribute(xml: String, rowIndex: Int, keyIndex: Int, name: String, value: String?): String =
        editKeyTag(xml, rowIndex, keyIndex) { tag ->
            val text = withoutAttribute(tag, name)
            if (value != null) withAttribute(text, name, value) else text
        }

    /**
     * Every attribute of key ([rowIndex], [keyIndex]) in document order, values decoded
     * (`&amp;` → `&`). A synonym is reported under the name the file uses (`c` or `key0`).
     *
     * @throws IllegalArgumentException when the XML has no such key.
     */
    fun keyAttributes(xml: String, rowIndex: Int, keyIndex: Int): Map<String, String> {
        val tag = structure(xml).keys.getOrNull(rowIndex)?.getOrNull(keyIndex)
            ?: throw IllegalArgumentException("No key $keyIndex in row $rowIndex")
        return attributesOf(xml.substring(tag.start, tag.end))
    }

    /** Every attribute in start-tag text [tag], in document order, values decoded. */
    private fun attributesOf(tag: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val attribute = Regex("""\s([A-Za-z_][\w:.\-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
        for (m in attribute.findAll(tag)) {
            result[m.groupValues[1]] = unescape(m.groups[2]?.value ?: m.groups[3]?.value ?: "")
        }
        return result
    }

    /**
     * Every attribute of `<row>` [rowIndex] (`height`, `shift` …) in document order, values decoded.
     *
     * @throws IllegalArgumentException when the XML has no such row.
     */
    fun rowAttributes(xml: String, rowIndex: Int): Map<String, String> {
        val row = rowSpans(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        return attributesOf(xml.substring(row.span.start, row.startTagEnd))
    }

    /**
     * [xml] with attribute [name] of `<row>` [rowIndex] set to [value], or removed when null. Like the
     * key edits, only that start tag changes, so comments and formatting survive.
     *
     * @throws IllegalArgumentException when the XML has no such row.
     */
    fun setRowAttribute(xml: String, rowIndex: Int, name: String, value: String?): String {
        val row = rowSpans(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        val text = withoutAttribute(xml.substring(row.span.start, row.startTagEnd), name)
        return xml.substring(0, row.span.start) + (if (value != null) withAttribute(text, name, value) else text) +
            xml.substring(row.startTagEnd)
    }

    /** Every attribute of the root `<keyboard>` element (`bottom_row`, `script`, `width` …), values decoded. */
    fun keyboardAttributes(xml: String): Map<String, String> {
        val root = structure(xml).root ?: throw IllegalArgumentException("No root element")
        return attributesOf(xml.substring(root.start, root.end))
    }

    /** [xml] with attribute [name] of the root `<keyboard>` element set to [value], or removed when null. */
    fun setKeyboardAttribute(xml: String, name: String, value: String?): String {
        val root = structure(xml).root ?: throw IllegalArgumentException("No root element")
        val text = withoutAttribute(xml.substring(root.start, root.end), name)
        return xml.substring(0, root.start) + (if (value != null) withAttribute(text, name, value) else text) +
            xml.substring(root.end)
    }

    /** Number of `<row>` children of the root of [xml]. */
    fun rowCount(xml: String): Int = structure(xml).keys.size

    // --- structural edits: add, duplicate, delete and move keys and rows -------------------------
    //
    // Same rule as the attribute edits above: only the affected element (and the blank space around
    // it) changes, so comments and the file's own formatting survive. An element that sits alone on
    // its lines is inserted / removed as whole lines, with the neighbour's indentation.

    /** [index] is where the new key goes in the row (0 = first, the key count = last). */
    fun insertKey(xml: String, rowIndex: Int, index: Int, mainValue: String): String {
        val row = rowSpans(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        require(index in 0..row.keys.size) { "No position $index in row $rowIndex" }
        val text = newKeyXml(mainValue)
        return when {
            row.keys.isEmpty() -> insertIntoEmptyRow(xml, row, text)
            index < row.keys.size -> insertNear(xml, row.keys[index], text, after = false)
            else -> insertNear(xml, row.keys.last(), text, after = true)
        }
    }

    /** A copy of key ([rowIndex], [keyIndex]) right after it. */
    fun duplicateKey(xml: String, rowIndex: Int, keyIndex: Int): String {
        val key = keySpan(xml, rowIndex, keyIndex)
        return insertNear(xml, key, xml.substring(key.start, key.end), after = true)
    }

    fun deleteKey(xml: String, rowIndex: Int, keyIndex: Int): String =
        deleteElement(xml, keySpan(xml, rowIndex, keyIndex))

    /** Swap key ([rowIndex], [keyIndex]) with its neighbour [delta] places away (-1 earlier, +1 later). */
    fun moveKey(xml: String, rowIndex: Int, keyIndex: Int, delta: Int): String {
        val keys = (rowSpans(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")).keys
        require(keyIndex in keys.indices && keyIndex + delta in keys.indices) { "Cannot move key $keyIndex by $delta" }
        return swap(xml, keys[keyIndex], keys[keyIndex + delta])
    }

    /**
     * Key ([rowA], [keyA]) and key ([rowB], [keyB]) trade places, each as the whole element it is:
     * everything it carries (swipe values, variants, width, label and flags) goes with it. The two may
     * be in different rows; the blanks and comments around them stay where they are. Swapping a key
     * with itself changes nothing.
     */
    fun swapKeys(xml: String, rowA: Int, keyA: Int, rowB: Int, keyB: Int): String {
        val a = keySpan(xml, rowA, keyA)
        val b = keySpan(xml, rowB, keyB)
        if (rowA == rowB && keyA == keyB) return xml
        return swap(xml, a, b)
    }

    /** A new row holding one key, at [index] (0 = first, the row count = last). */
    fun insertRow(xml: String, index: Int, mainValue: String): String {
        val rows = rowSpans(xml)
        require(index in 0..rows.size) { "No position $index among ${rows.size} rows" }
        val nl = newline(xml)
        val key = newKeyXml(mainValue)
        if (rows.isEmpty()) {
            val close = xml.lastIndexOf("</")
            require(close >= 0) { "No root element" }
            return xml.substring(0, close) + "  <row>" + nl + "    " + key + nl + "  </row>" + nl + xml.substring(close)
        }
        val neighbour = if (index < rows.size) rows[index].span else rows.last().span
        val lines = ownLines(xml, neighbour)
        val indent = if (lines != null) xml.substring(lines[0], neighbour.start) else ""
        val text = "<row>" + nl + indent + "  " + key + nl + indent + "</row>"
        return insertNear(xml, neighbour, text, after = index >= rows.size)
    }

    /**
     * An `<insert row="[name]"/>` line (a custom row, see `CustomRows`) at [index] among the rows
     * (0 = before the first row, the row count = after the last). It is not a row: the rows keep
     * their indices.
     */
    fun insertRowReference(xml: String, index: Int, name: String): String {
        val rows = rowSpans(xml)
        require(rows.isNotEmpty()) { "No rows to put it between" }
        require(index in 0..rows.size) { "No position $index among ${rows.size} rows" }
        val neighbour = if (index < rows.size) rows[index].span else rows.last().span
        return insertNear(xml, neighbour, "<insert row=\"${escape(name)}\"/>", after = index >= rows.size)
    }

    /**
     * Move key [from] of row [rowIndex] so that it ends up at position [to] (drag and drop): the
     * keys in between shift by one, and the blanks and comments between them stay where they are.
     */
    fun moveKeyTo(xml: String, rowIndex: Int, from: Int, to: Int): String {
        val count = keyCounts(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        require(from in 0 until count && to in 0 until count) { "Cannot move key $from to $to of $count" }
        var result = xml
        var at = from
        while (at != to) {
            val step = if (to > at) 1 else -1
            result = moveKey(result, rowIndex, at, step)
            at += step
        }
        return result
    }

    /** Move row [from] so that it ends up at position [to] (drag and drop); see [moveKeyTo]. */
    fun moveRowTo(xml: String, from: Int, to: Int): String {
        val count = rowCount(xml)
        require(from in 0 until count && to in 0 until count) { "Cannot move row $from to $to of $count" }
        var result = xml
        var at = from
        while (at != to) {
            val step = if (to > at) 1 else -1
            result = moveRow(result, at, step)
            at += step
        }
        return result
    }

    /**
     * A layout with only row [rowIndex] of [xml] (everything before the first row and after the last
     * one is kept), for previewing that row alone.
     *
     * @throws IllegalArgumentException when the XML has no such row.
     */
    fun rowPreviewXml(xml: String, rowIndex: Int): String {
        val rows = rowSpans(xml)
        val row = rows.getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        return xml.substring(0, rows.first().span.start) +
            xml.substring(row.span.start, row.span.end) +
            xml.substring(rows.last().span.end)
    }

    /**
     * A layout holding only key ([rowIndex], [keyIndex]) of [xml], in a keyboard [keyboardWidth] units
     * wide (the original layout's width) and in a row of the original row's height, so it draws at the
     * key's real proportions. The key keeps its own `width` and loses its `shift`.
     *
     * @throws IllegalArgumentException when the XML has no such key.
     */
    fun keyPreviewXml(xml: String, rowIndex: Int, keyIndex: Int, keyboardWidth: Float): String {
        val row = rowSpans(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        val key = row.keys.getOrNull(keyIndex) ?: throw IllegalArgumentException("No key $keyIndex in row $rowIndex")
        val height = attributeValue(xml.substring(row.span.start, row.startTagEnd), "height")
            ?.takeIf { it.trim().toFloatOrNull() != null } ?: "1"
        val startTagEnd = tagEnd(xml, key.start)
        val startTag = withoutAttribute(xml.substring(key.start, startTagEnd), "shift")
        return "<keyboard width=\"$keyboardWidth\"><row height=\"$height\">" +
            startTag + xml.substring(startTagEnd, key.end) + "</row></keyboard>"
    }

    /** A copy of row [rowIndex] right after it. */
    fun duplicateRow(xml: String, rowIndex: Int): String {
        val row = rowSpans(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        return insertNear(xml, row.span, xml.substring(row.span.start, row.span.end), after = true)
    }

    fun deleteRow(xml: String, rowIndex: Int): String {
        val row = rowSpans(xml).getOrNull(rowIndex) ?: throw IllegalArgumentException("No row $rowIndex")
        return deleteElement(xml, row.span)
    }

    /** Swap row [rowIndex] with its neighbour [delta] places away (-1 up, +1 down). */
    fun moveRow(xml: String, rowIndex: Int, delta: Int): String {
        val rows = rowSpans(xml)
        require(rowIndex in rows.indices && rowIndex + delta in rows.indices) { "Cannot move row $rowIndex by $delta" }
        return swap(xml, rows[rowIndex].span, rows[rowIndex + delta].span)
    }

    /**
     * What the layout lists directly under its root, in order: a `<row>` ([isRow]; [row] is its index
     * among the rows) or an `<insert row="name"/>` line ([name]; a custom row, see `CustomRows`).
     */
    class Item(val isRow: Boolean, val row: Int, val name: String?)

    fun items(xml: String): List<Item> = itemSpans(xml).map { Item(it.isRow, it.row, it.name) }

    /** Items [a] and [b] (indices into [items]) trade places, each as the whole element it is. */
    fun swapItems(xml: String, a: Int, b: Int): String {
        val spans = itemSpans(xml)
        require(a in spans.indices && b in spans.indices) { "No items $a and $b among ${spans.size}" }
        if (a == b) return xml
        return swap(xml, spans[a].span, spans[b].span)
    }

    /** The `<insert>` line that is item [item]; a row cannot be removed this way (see [deleteRow]). */
    fun deleteItem(xml: String, item: Int): String {
        val spans = itemSpans(xml)
        val it = spans.getOrNull(item) ?: throw IllegalArgumentException("No item $item")
        require(!it.isRow) { "Item $item is a row" }
        return deleteElement(xml, it.span)
    }

    private class ItemSpan(val isRow: Boolean, val span: Span, val row: Int, val name: String?)

    /** Like [rowSpans], for the root's `<row>` and `<insert>` children together, in document order. */
    private fun itemSpans(xml: String): List<ItemSpan> {
        val items = ArrayList<ItemSpan>()
        val stack = ArrayList<String>()
        val open = ArrayList<Span?>()
        var rowCount = 0
        var i = 0
        while (true) {
            i = xml.indexOf('<', i)
            if (i < 0) break
            when {
                xml.startsWith("<!--", i) -> i = skipPast(xml, i, "-->")
                xml.startsWith("<![CDATA[", i) -> i = skipPast(xml, i, "]]>")
                xml.startsWith("<?", i) -> i = skipPast(xml, i, "?>")
                xml.startsWith("<!", i) -> i = skipPast(xml, i, ">")
                xml.startsWith("</", i) -> {
                    val end = tagEnd(xml, i)
                    if (stack.isNotEmpty()) {
                        stack.removeAt(stack.size - 1)
                        open.removeAt(open.size - 1)?.end = end
                    }
                    i = end
                }
                else -> {
                    val end = tagEnd(xml, i)
                    val name = tagName(xml, i + 1)
                    val selfClosing = xml[end - 2] == '/'
                    var span: Span? = null
                    if (stack.size == 1 && (name == "row" || name == "insert")) {
                        span = Span(i, end)
                        val isRow = name == "row"
                        items.add(
                            ItemSpan(
                                isRow, span, if (isRow) rowCount++ else -1,
                                if (isRow) null else attributeValue(xml.substring(i, end), "row"),
                            )
                        )
                    }
                    if (!selfClosing) {
                        stack.add(name)
                        open.add(span)
                    }
                    i = end
                }
            }
        }
        require(stack.isEmpty()) { "Unclosed element <${stack.last()}>" }
        return items
    }

    /** A whole element in the text: [start] at its `<`, [end] just past its end tag (or its `/>`). */
    private class Span(val start: Int, var end: Int)

    private class RowSpans(val span: Span, val selfClosing: Boolean, val startTagEnd: Int, val keys: MutableList<Span>)

    /** Like [structure], but with the extent of each whole `<row>` and `<key>` element. */
    private fun rowSpans(xml: String): List<RowSpans> {
        val rows = ArrayList<RowSpans>()
        val stack = ArrayList<String>()
        val open = ArrayList<Span?>()
        var i = 0
        while (true) {
            i = xml.indexOf('<', i)
            if (i < 0) break
            when {
                xml.startsWith("<!--", i) -> i = skipPast(xml, i, "-->")
                xml.startsWith("<![CDATA[", i) -> i = skipPast(xml, i, "]]>")
                xml.startsWith("<?", i) -> i = skipPast(xml, i, "?>")
                xml.startsWith("<!", i) -> i = skipPast(xml, i, ">")
                xml.startsWith("</", i) -> {
                    val end = tagEnd(xml, i)
                    if (stack.isNotEmpty()) {
                        stack.removeAt(stack.size - 1)
                        open.removeAt(open.size - 1)?.end = end
                    }
                    i = end
                }
                else -> {
                    val end = tagEnd(xml, i)
                    val name = tagName(xml, i + 1)
                    val selfClosing = xml[end - 2] == '/'
                    var span: Span? = null
                    when {
                        stack.size == 1 && name == "row" -> {
                            span = Span(i, end)
                            rows.add(RowSpans(span, selfClosing, end, ArrayList()))
                        }
                        stack.size == 2 && name == "key" && stack[1] == "row" -> {
                            span = Span(i, end)
                            rows.last().keys.add(span)
                        }
                    }
                    if (!selfClosing) {
                        stack.add(name)
                        open.add(span)
                    }
                    i = end
                }
            }
        }
        require(stack.isEmpty()) { "Unclosed element <${stack.last()}>" }
        return rows
    }

    private fun keySpan(xml: String, rowIndex: Int, keyIndex: Int): Span =
        rowSpans(xml).getOrNull(rowIndex)?.keys?.getOrNull(keyIndex)
            ?: throw IllegalArgumentException("No key $keyIndex in row $rowIndex")

    private fun newKeyXml(mainValue: String) = "<key c=\"${escape(mainValue)}\"/>"

    private fun newline(xml: String) = if ("\r\n" in xml) "\r\n" else "\n"

    /**
     * `[lineStart, lineEnd]` when [s] is alone on its line(s) — only blanks before it on the first
     * line and after it on the last — where lineEnd is just past that line's newline; else null.
     */
    private fun ownLines(xml: String, s: Span): IntArray? {
        var from = s.start
        while (from > 0 && (xml[from - 1] == ' ' || xml[from - 1] == '\t')) from--
        if (from > 0 && xml[from - 1] != '\n') return null
        var to = s.end
        while (to < xml.length && (xml[to] == ' ' || xml[to] == '\t' || xml[to] == '\r')) to++
        if (to < xml.length && xml[to] != '\n') return null
        return intArrayOf(from, if (to < xml.length) to + 1 else to)
    }

    /** Insert [text] (one element) before or after [near], on its own line when [near] has one. */
    private fun insertNear(xml: String, near: Span, text: String, after: Boolean): String {
        val lines = ownLines(xml, near)
        if (lines != null) {
            val indent = xml.substring(lines[0], near.start)
            val at = if (after) lines[1] else lines[0]
            return xml.substring(0, at) + indent + text + newline(xml) + xml.substring(at)
        }
        return if (after) {
            xml.substring(0, near.end) + " " + text + xml.substring(near.end)
        } else {
            xml.substring(0, near.start) + text + " " + xml.substring(near.start)
        }
    }

    /** Put [text] into a `<row>` that has no keys yet, expanding a self-closing `<row/>` if needed. */
    private fun insertIntoEmptyRow(xml: String, row: RowSpans, text: String): String {
        val nl = newline(xml)
        val lines = ownLines(xml, row.span)
        val indent = if (lines != null) xml.substring(lines[0], row.span.start) else ""
        if (row.selfClosing) {
            val open = xml.substring(row.span.start, row.span.end).removeSuffix("/>").trimEnd() + ">"
            val expanded = open + nl + indent + "  " + text + nl + indent + "</row>"
            return xml.substring(0, row.span.start) + expanded + xml.substring(row.span.end)
        }
        val at = row.startTagEnd
        return xml.substring(0, at) + nl + indent + "  " + text + xml.substring(at)
    }

    /** [xml] without [s]: its whole lines when it has them, else it and the blanks before it. */
    private fun deleteElement(xml: String, s: Span): String {
        val lines = ownLines(xml, s)
        if (lines != null) return xml.substring(0, lines[0]) + xml.substring(lines[1])
        var from = s.start
        while (from > 0 && (xml[from - 1] == ' ' || xml[from - 1] == '\t')) from--
        return xml.substring(0, from) + xml.substring(s.end)
    }

    /** Exchange two elements, keeping whatever (blanks, comments) lies between them in place. */
    private fun swap(xml: String, x: Span, y: Span): String {
        val (a, b) = if (x.start < y.start) x to y else y to x
        return xml.substring(0, a.start) + xml.substring(b.start, b.end) +
            xml.substring(a.end, b.start) + xml.substring(a.start, a.end) + xml.substring(b.end)
    }

    /** Apply [edit] to the start-tag text of key ([rowIndex], [keyIndex]), leaving the rest of [xml] untouched. */
    private fun editKeyTag(xml: String, rowIndex: Int, keyIndex: Int, edit: (String) -> String): String {
        val tag = structure(xml).keys.getOrNull(rowIndex)?.getOrNull(keyIndex)
            ?: throw IllegalArgumentException("No key $keyIndex in row $rowIndex")
        return xml.substring(0, tag.start) + edit(xml.substring(tag.start, tag.end)) + xml.substring(tag.end)
    }

    /**
     * The main value (`key0`, or its synonym `c`) of every `<key>` of each `<row>` of [xml], in
     * the parser's order, with XML references decoded (`&amp;` → `&`); null for a key without one.
     *
     * @throws IllegalArgumentException when the markup is unterminated.
     */
    fun mainValues(xml: String): List<List<String?>> = structure(xml).keys.map { row ->
        row.map { tag ->
            val text = xml.substring(tag.start, tag.end)
            attributeValue(text, "key0") ?: attributeValue(text, "c")
        }
    }

    /** The decoded value of attribute [name] in start-tag [tag] text, or null. */
    private fun attributeValue(tag: String, name: String): String? {
        val m = Regex("""\s${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(tag) ?: return null
        return unescape(m.groups[1]?.value ?: m.groups[2]?.value ?: "")
    }

    /** Decode the five predefined entities and numeric character references of an attribute. */
    private fun unescape(value: String): String {
        if ('&' !in value) return value
        return Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);").replace(value) { m ->
            when (val ref = m.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                else -> {
                    val cp = if (ref.startsWith("#x")) ref.substring(2).toInt(16) else ref.substring(1).toInt()
                    String(Character.toChars(cp))
                }
            }
        }
    }

    /** Number of `<key>` elements in each `<row>` of [xml], in order. */
    fun keyCounts(xml: String): List<Int> = structure(xml).keys.map { it.size }

    /** A start tag in the text: [start] at `<`, [end] just past `>`. */
    private data class StartTag(val start: Int, val end: Int, val name: String, val selfClosing: Boolean)

    /** The root start tag and, per `<row>` child of the root, its `<key>` children. */
    private class Structure(val root: StartTag?, val keys: List<List<StartTag>>)

    /**
     * Scan the start and end tags of [xml] (skipping comments, CDATA, processing instructions
     * and declarations) and collect the root, its `<row>` children and their `<key>` children.
     */
    private fun structure(xml: String): Structure {
        var root: StartTag? = null
        val rows = ArrayList<MutableList<StartTag>>()
        // Element names from the root down to the current element.
        val stack = ArrayList<String>()
        var i = 0
        while (true) {
            i = xml.indexOf('<', i)
            if (i < 0) break
            when {
                xml.startsWith("<!--", i) -> i = skipPast(xml, i, "-->")
                xml.startsWith("<![CDATA[", i) -> i = skipPast(xml, i, "]]>")
                xml.startsWith("<?", i) -> i = skipPast(xml, i, "?>")
                xml.startsWith("<!", i) -> i = skipPast(xml, i, ">")
                xml.startsWith("</", i) -> {
                    i = tagEnd(xml, i)
                    if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                }
                else -> {
                    val end = tagEnd(xml, i)
                    val name = tagName(xml, i + 1)
                    val selfClosing = xml[end - 2] == '/'
                    val tag = StartTag(i, end, name, selfClosing)
                    when {
                        stack.isEmpty() && root == null -> root = tag
                        stack.size == 1 && name == "row" -> rows.add(ArrayList())
                        stack.size == 2 && name == "key" && stack[1] == "row" -> rows.last().add(tag)
                    }
                    if (!selfClosing) stack.add(name)
                    i = end
                }
            }
        }
        return Structure(root, rows)
    }

    private fun skipPast(xml: String, from: Int, terminator: String): Int {
        val j = xml.indexOf(terminator, from)
        require(j >= 0) { "Unterminated markup at $from" }
        return j + terminator.length
    }

    /** Index just past the `>` closing the tag that starts at [from] (quotes respected). */
    private fun tagEnd(xml: String, from: Int): Int {
        var quote: Char? = null
        var i = from + 1
        while (i < xml.length) {
            val c = xml[i]
            if (quote != null) {
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '>') {
                return i + 1
            }
            i++
        }
        throw IllegalArgumentException("Unterminated tag at $from")
    }

    private fun tagName(xml: String, from: Int): String {
        var i = from
        while (i < xml.length && !xml[i].isWhitespace() && xml[i] != '/' && xml[i] != '>') i++
        return xml.substring(from, i)
    }

    /** [tag] text without attribute [name] (and the whitespace before it). */
    private fun withoutAttribute(tag: String, name: String): String =
        Regex("""\s+${Regex.escape(name)}\s*=\s*("[^"]*"|'[^']*')""").replace(tag, "")

    /** [tag] text with ` name="value"` added before its closing `>` or `/>`. */
    private fun withAttribute(tag: String, name: String, value: String): String {
        val close = if (tag.endsWith("/>")) tag.length - 2 else tag.length - 1
        var insertAt = close
        while (insertAt > 0 && tag[insertAt - 1].isWhitespace()) insertAt--
        return tag.substring(0, insertAt) + " $name=\"${escape(value)}\"" + tag.substring(insertAt)
    }

    /** Escape [value] for a double-quoted attribute; line breaks and tabs as references. */
    private fun escape(value: String): String = buildString {
        for (c in value) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '"' -> append("&quot;")
                '\n' -> append("&#10;")
                '\r' -> append("&#13;")
                '\t' -> append("&#9;")
                else -> append(c)
            }
        }
    }
}
