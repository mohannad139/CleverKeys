package tribixbite.cleverkeys

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Personal addition (not upstream): rows the user makes and a layout places itself.
 *
 * Each row is ONE `<row>…</row>` element (the same row format as a layout's), named by the user
 * ([Row.name]) and edited in the visual / XML editor (which works on it wrapped in a `<keyboard>`,
 * see [wrap] / [unwrap]). It appears only where a layout asks for it: a layout XML holds
 * `<insert row="NAME"/>` between two of its `<row>`s and that row is drawn there. A layout without
 * such a line never shows any custom row, and a row can be switched off as a whole.
 *
 * Stored as JSON under [PREF_KEY]; [resolve] parses the switched-on rows once per config refresh
 * and [apply] fills a layout's spots in `LayoutModifier.modify_layout`.
 */
object CustomRows {
    const val PREF_KEY = "custom_rows"

    private const val VERSION = 2

    /**
     * A custom row.
     *
     * @param name what the user calls it, and the handle of `<insert row="name"/>`.
     * @param xml one `<row>…</row>` element.
     */
    data class Row(
        val id: String,
        val name: String,
        val xml: String,
        val enabled: Boolean = true,
    )

    /** What the keyboard draws: the parsed rows of the switched-on custom rows, by name. */
    class Resolved(val byName: Map<String, List<KeyboardData.Row>>) {
        val isEmpty: Boolean get() = byName.isEmpty()

        companion object {
            val EMPTY = Resolved(emptyMap())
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

    /** Why a row is not usable, for the editor to say in the user's language ([detail]: see [Kind]). */
    class Problem(val kind: Kind, val detail: String = "") {
        enum class Kind {
            /** Not one `<row>…</row>`. */
            NOT_A_ROW,

            /** Holds several rows ([detail] = how many). */
            ROW_COUNT,

            /** The layout parser's own message ([detail], English and technical; may be empty). */
            UNREADABLE,
        }
    }

    /** Why [row] is not a usable custom row, or null when it is: one `<row>…</row>` that reads as a row of a layout. */
    @JvmStatic
    fun problemOf(row: String): Problem? {
        val t = row.trim()
        if (!t.startsWith("<row") || !t.endsWith("</row>")) return Problem(Problem.Kind.NOT_A_ROW)
        return try {
            val rows = KeyboardData.load_string_exn(wrap(t)).rows.size
            if (rows == 1) null else Problem(Problem.Kind.ROW_COUNT, rows.toString())
        } catch (e: Exception) {
            Problem(Problem.Kind.UNREADABLE, e.message ?: "")
        }
    }

    /** The first "custom_rowN" no row of [rows] is called yet. */
    @JvmStatic
    fun nextName(rows: List<Row>): String {
        val used = rows.map { it.name }.toSet()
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

    @JvmStatic
    fun load(prefs: SharedPreferences): List<Row> {
        val text = try {
            prefs.getString(PREF_KEY, null)
        } catch (e: ClassCastException) {
            null
        }
        return parse(text)
    }

    @JvmStatic
    fun save(prefs: SharedPreferences, rows: List<Row>) {
        prefs.edit().putString(PREF_KEY, toJson(rows)).apply()
    }

    /**
     * Earlier versions also stored a place marker (rows drawn above / below every layout) and the
     * layouts a row was limited to: both are dropped, a row shows only where a layout inserts it.
     * And the first version stored a whole one-row layout: just its row is kept.
     */
    internal fun parse(text: String?): List<Row> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<Row>()
        try {
            val items = JSONObject(text).getJSONArray("entries")
            for (i in 0 until items.length()) {
                val o = items.optJSONObject(i) ?: continue
                if (o.optString("type") != "row") continue
                val xml = o.optString("xml").let { if (it.contains("<keyboard")) unwrap(it) else it }
                if (xml.isBlank()) continue
                out.add(
                    Row(
                        id = o.optString("id").ifBlank { newId() },
                        name = o.optString("name"),
                        xml = xml,
                        enabled = o.optBoolean("enabled", true),
                    )
                )
            }
        } catch (e: JSONException) {
            return emptyList()
        }
        return out
    }

    internal fun toJson(rows: List<Row>): String {
        val arr = JSONArray()
        for (r in rows) {
            arr.put(
                JSONObject()
                    .put("type", "row")
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("xml", r.xml)
                    .put("enabled", r.enabled)
            )
        }
        return JSONObject().put("v", VERSION).put("entries", arr).toString()
    }

    @JvmStatic
    fun newId(): String = java.util.UUID.randomUUID().toString()

    // ---- Resolving and applying ---------------------------------------------------------------

    /** The switched-on rows whose XML reads, parsed; a name used twice keeps its first row. */
    @JvmStatic
    fun resolve(rows: List<Row>): Resolved {
        val byName = LinkedHashMap<String, List<KeyboardData.Row>>()
        for (r in rows) {
            if (!r.enabled || r.name.isEmpty() || r.name in byName) continue
            val parsed = KeyboardData.load_string(wrap(r.xml)) ?: continue
            if (parsed.rows.isEmpty()) continue
            byName[r.name] = parsed.rows
        }
        return Resolved(byName)
    }

    /**
     * [kw] with the layout's `<insert row="NAME"/>` spots filled by the custom rows called so. The
     * spots are gone from the result, filled or not, and a layout without any is returned as it is.
     */
    @JvmStatic
    fun apply(kw: KeyboardData, resolved: Resolved): KeyboardData =
        kw.withRowInserts { name -> resolved.byName[name] }
}
