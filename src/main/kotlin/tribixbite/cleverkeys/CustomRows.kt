package tribixbite.cleverkeys

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import tribixbite.cleverkeys.prefs.LayoutsPreference

/**
 * Personal addition (not upstream): rows the user makes and places around the keys of a layout.
 *
 * One ordered list. Its entries are the custom rows, plus one marker, [LayoutMarker], standing for
 * the layout's own rows: a custom row before the marker is drawn above the layout, one after it
 * below. The user moves rows (and the marker) freely, so the order is also the position.
 *
 * Each row is ONE `<row>…</row>` element (the same row format as a layout's), edited in the visual /
 * XML editor (which works on it wrapped in a `<keyboard>`, see [wrap] / [unwrap]). It can be
 * switched off and limited to some of the user's layouts ([Row.layouts], by [LayoutRowKey]).
 *
 * Its [Row.name] is also the handle a layout uses to place it exactly: a layout XML can hold
 * `<insert row="NAME"/>` between two of its `<row>`s, and that row is drawn there (on the layouts
 * it is switched on for). A row no layout places itself goes where the list puts it, above or
 * below the layout, as said.
 *
 * Stored as JSON under [PREF_KEY]; [resolve] turns it into parsed rows once per config refresh and
 * [apply] puts them around a layout in `LayoutModifier.modify_layout`.
 */
object CustomRows {
    const val PREF_KEY = "custom_rows"

    private const val VERSION = 1

    /** An entry of the ordered list: a [Row], or the [LayoutMarker]. */
    sealed interface Entry

    /** The place of the layout's own rows in the list. */
    object LayoutMarker : Entry

    /**
     * A custom row.
     *
     * @param name what the user calls it, and the handle of `<insert row="name"/>`.
     * @param xml one `<row>…</row>` element.
     * @param layouts the layouts it appears in, as [LayoutRowKey]s; null = every layout.
     */
    data class Row(
        val id: String,
        val name: String,
        val xml: String,
        val enabled: Boolean = true,
        val layouts: Set<String>? = null,
    ) : Entry {
        /** Whether this row is shown on the layout with key [layoutKey] (null: not one of the user's list). */
        fun appliesTo(layoutKey: String?): Boolean =
            layouts == null || (layoutKey != null && layoutKey in layouts)
    }

    /** A [Row] as parsed, with the layouts it is limited to (null = all). */
    class Slot(val name: String, val rows: List<KeyboardData.Row>, private val layouts: Set<String>?) {
        fun appliesTo(layoutKey: String?): Boolean =
            layouts == null || (layoutKey != null && layoutKey in layouts)
    }

    /** What the keyboard draws: the slots above and below the layout's own rows, in order. */
    class Resolved(val above: List<Slot>, val below: List<Slot>) {
        val isEmpty: Boolean get() = above.isEmpty() && below.isEmpty()

        /** Every slot by name, for the layouts' `<insert row="…"/>`. */
        val byName: Map<String, Slot> by lazy {
            val map = LinkedHashMap<String, Slot>()
            for (slot in above + below) map.putIfAbsent(slot.name, slot)
            map
        }

        companion object {
            val EMPTY = Resolved(emptyList(), emptyList())
        }
    }

    /** A new row's XML: ten number keys with their symbols, as the number row is. */
    const val NEW_ROW_XML = "<row height=\"0.75\">\n" +
        "  <key key0=\"1\" se=\"!\"/>\n" +
        "  <key key0=\"2\" se=\"@\"/>\n" +
        "  <key key0=\"3\" se=\"#\"/>\n" +
        "  <key key0=\"4\" se=\"$\"/>\n" +
        "  <key key0=\"5\" se=\"%\"/>\n" +
        "  <key key0=\"6\" se=\"^\"/>\n" +
        "  <key key0=\"7\" se=\"&amp;\"/>\n" +
        "  <key key0=\"8\" se=\"*\"/>\n" +
        "  <key key0=\"9\" se=\"(\"/>\n" +
        "  <key key0=\"0\" se=\")\"/>\n" +
        "</row>"

    /**
     * [row] as a one-row layout, which is what the layout parser and the visual editor read. The
     * keyboard has no bottom row of its own, so nothing but the row is in it.
     */
    @JvmStatic
    fun wrap(row: String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<keyboard name=\"Custom row\" bottom_row=\"false\">\n" + row.trim() + "\n</keyboard>\n"

    /** The `<row>…</row>` part of [xml] (a wrapped row, or a whole layout's first rows); trimmed text when none. */
    @JvmStatic
    fun unwrap(xml: String): String {
        val start = xml.indexOf("<row")
        val endTag = "</row>"
        val end = xml.lastIndexOf(endTag)
        return if (start >= 0 && end > start) xml.substring(start, end + endTag.length) else xml.trim()
    }

    /**
     * Why [row] is not a usable custom row, or null when it is: one `<row>…</row>` that reads as a
     * row of a layout. (The reasons are English: they are the editor's technical feedback.)
     */
    @JvmStatic
    fun problemOf(row: String): String? {
        val t = row.trim()
        if (!t.startsWith("<row") || !t.endsWith("</row>")) return "The text must start with <row and end with </row>"
        return try {
            val rows = KeyboardData.load_string_exn(wrap(t)).rows.size
            if (rows == 1) null else "The text must hold exactly one row ($rows found)"
        } catch (e: Exception) {
            e.message ?: "The row cannot be read"
        }
    }

    /** The first "custom_rowN" no row of [entries] is called yet. */
    @JvmStatic
    fun nextName(entries: List<Entry>): String {
        val used = entries.filterIsInstance<Row>().map { it.name }.toSet()
        var n = 1
        while ("custom_row$n" in used) n++
        return "custom_row$n"
    }

    /** [wanted] cleaned for use as an attribute value and made different from the other rows' names. */
    @JvmStatic
    fun uniqueName(wanted: String, others: Collection<String>): String {
        val base = wanted.trim().replace(Regex("[\"'<>&\\s]+"), "_").trim('_').ifEmpty { "custom_row" }
        if (base !in others) return base
        var n = 2
        while ("${base}_$n" in others) n++
        return "${base}_$n"
    }

    // ---- Storage ------------------------------------------------------------------------------

    /** The stored list; never without its marker (an empty or unreadable preference is just the marker). */
    @JvmStatic
    fun load(prefs: SharedPreferences): List<Entry> {
        val text = try {
            prefs.getString(PREF_KEY, null)
        } catch (e: ClassCastException) {
            null
        }
        return parse(text)
    }

    @JvmStatic
    fun save(prefs: SharedPreferences, entries: List<Entry>) {
        prefs.edit().putString(PREF_KEY, toJson(entries)).apply()
    }

    internal fun parse(text: String?): List<Entry> {
        if (text.isNullOrBlank()) return listOf(LayoutMarker)
        val out = ArrayList<Entry>()
        try {
            val items = JSONObject(text).getJSONArray("entries")
            for (i in 0 until items.length()) {
                val o = items.optJSONObject(i) ?: continue
                when (o.optString("type")) {
                    "layout" -> out.add(LayoutMarker)
                    "row" -> {
                        // The first version stored a whole one-row layout: keep just its row.
                        val xml = o.optString("xml").let { if (it.contains("<keyboard")) unwrap(it) else it }
                        if (xml.isBlank()) continue
                        val layouts = o.optJSONArray("layouts")?.let { arr ->
                            (0 until arr.length()).map { arr.optString(it) }.toSet()
                        }
                        out.add(
                            Row(
                                id = o.optString("id").ifBlank { newId() },
                                name = o.optString("name"),
                                xml = xml,
                                enabled = o.optBoolean("enabled", true),
                                layouts = layouts,
                            )
                        )
                    }
                }
            }
        } catch (e: JSONException) {
            return listOf(LayoutMarker)
        }
        return withSingleMarker(out)
    }

    internal fun toJson(entries: List<Entry>): String {
        val arr = JSONArray()
        for (e in withSingleMarker(entries)) {
            val o = JSONObject()
            when (e) {
                is LayoutMarker -> o.put("type", "layout")
                is Row -> {
                    o.put("type", "row")
                    o.put("id", e.id)
                    o.put("name", e.name)
                    o.put("xml", e.xml)
                    o.put("enabled", e.enabled)
                    e.layouts?.let { set -> o.put("layouts", JSONArray(set.toList())) }
                }
            }
            arr.put(o)
        }
        return JSONObject().put("v", VERSION).put("entries", arr).toString()
    }

    /** Exactly one marker: extra ones are dropped, a missing one is put after the last row. */
    internal fun withSingleMarker(entries: List<Entry>): List<Entry> {
        val firstMarker = entries.indexOfFirst { it === LayoutMarker }
        if (firstMarker < 0) return entries + LayoutMarker
        return entries.filterIndexed { i, e -> e !== LayoutMarker || i == firstMarker }
    }

    @JvmStatic
    fun newId(): String = java.util.UUID.randomUUID().toString()

    // ---- Resolving and applying ---------------------------------------------------------------

    /**
     * The list as the keyboard draws it: switched-off rows and rows whose XML does not read are
     * left out; the rest are parsed and split at the marker.
     */
    @JvmStatic
    fun resolve(entries: List<Entry>): Resolved {
        val above = ArrayList<Slot>()
        val below = ArrayList<Slot>()
        var target = above
        for (e in entries) {
            when (e) {
                is LayoutMarker -> target = below
                is Row -> {
                    if (!e.enabled) continue
                    val parsed = KeyboardData.load_string(wrap(e.xml)) ?: continue
                    if (parsed.rows.isEmpty()) continue
                    target.add(Slot(e.name, parsed.rows, e.layouts))
                }
            }
        }
        return Resolved(above, below)
    }

    /**
     * [kw] with the custom rows that apply to the layout with key [layoutKey] in it: where the
     * layout says (`<insert row="NAME"/>`), and the others above or below it as the list says.
     */
    @JvmStatic
    fun apply(kw: KeyboardData, resolved: Resolved, layoutKey: String?): KeyboardData {
        // The layout's own spots first (and gone from the result, used or not).
        val placedByLayout = kw.rowInserts.map { it.name }.toSet()
        var out = kw.withRowInserts { name ->
            resolved.byName[name]?.takeIf { it.appliesTo(layoutKey) }?.rows
        }
        if (resolved.isEmpty) return out
        var top = 0
        for (slot in resolved.above) {
            if (slot.name in placedByLayout || !slot.appliesTo(layoutKey)) continue
            for (row in slot.rows) out = out.insert_row(row, top++)
        }
        for (slot in resolved.below) {
            if (slot.name in placedByLayout || !slot.appliesTo(layoutKey)) continue
            for (row in slot.rows) out = out.insert_row(row, out.rows.size)
        }
        return out
    }
}

/**
 * How a layout of the user's list is named in [CustomRows.Row.layouts]: the layout's own identity
 * (not its position, which changes when the list is reordered). Two custom layouts with the same
 * name share a key.
 */
object LayoutRowKey {
    const val SYSTEM = "system"

    @JvmStatic
    fun of(layout: LayoutsPreference.Layout): String = when (layout) {
        is LayoutsPreference.NamedLayout -> "n:" + layout.name
        is LayoutsPreference.CustomLayout -> "c:" + (layout.parsed?.name ?: "")
        else -> SYSTEM
    }
}
