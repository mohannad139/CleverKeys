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
 * Each row is a small layout XML (`<keyboard><row>…</row></keyboard>`), the same format as a custom
 * layout, edited in the same visual / XML editor. It can be switched off and can be limited to some
 * of the user's layouts ([Row.layouts], by [LayoutRowKey]).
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
     * A custom row (the XML may hold several `<row>`s; they are drawn together).
     *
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

    /** The rows of a [Row] as parsed, with the layouts it is limited to (null = all). */
    class Slot(val rows: List<KeyboardData.Row>, private val layouts: Set<String>?) {
        fun appliesTo(layoutKey: String?): Boolean =
            layouts == null || (layoutKey != null && layoutKey in layouts)
    }

    /** What the keyboard draws: the slots above and below the layout's own rows, in order. */
    class Resolved(val above: List<Slot>, val below: List<Slot>) {
        val isEmpty: Boolean get() = above.isEmpty() && below.isEmpty()

        companion object {
            val EMPTY = Resolved(emptyList(), emptyList())
        }
    }

    /** A new row's XML: ten number keys with their symbols, as the number row is. */
    const val NEW_ROW_XML = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
        "<keyboard name=\"Custom row\" bottom_row=\"false\">\n" +
        "  <row height=\"0.75\">\n" +
        "    <key key0=\"1\" se=\"!\"/>\n" +
        "    <key key0=\"2\" se=\"@\"/>\n" +
        "    <key key0=\"3\" se=\"#\"/>\n" +
        "    <key key0=\"4\" se=\"$\"/>\n" +
        "    <key key0=\"5\" se=\"%\"/>\n" +
        "    <key key0=\"6\" se=\"^\"/>\n" +
        "    <key key0=\"7\" se=\"&amp;\"/>\n" +
        "    <key key0=\"8\" se=\"*\"/>\n" +
        "    <key key0=\"9\" se=\"(\"/>\n" +
        "    <key key0=\"0\" se=\")\"/>\n" +
        "  </row>\n" +
        "</keyboard>\n"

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
                        val xml = o.optString("xml")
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
                    val parsed = KeyboardData.load_string(e.xml) ?: continue
                    if (parsed.rows.isEmpty()) continue
                    target.add(Slot(parsed.rows, e.layouts))
                }
            }
        }
        return Resolved(above, below)
    }

    /** [kw] with the custom rows that apply to the layout with key [layoutKey] put around it. */
    @JvmStatic
    fun apply(kw: KeyboardData, resolved: Resolved, layoutKey: String?): KeyboardData {
        if (resolved.isEmpty) return kw
        var out = kw
        var top = 0
        for (slot in resolved.above) {
            if (!slot.appliesTo(layoutKey)) continue
            for (row in slot.rows) out = out.insert_row(row, top++)
        }
        for (slot in resolved.below) {
            if (!slot.appliesTo(layoutKey)) continue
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
