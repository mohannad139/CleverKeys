package tribixbite.cleverkeys

import android.content.Context
import android.content.SharedPreferences
import tribixbite.cleverkeys.prefs.LayoutsPreference

/**
 * The third value of the `numpad_layout` setting (personal addition, not upstream): besides
 * `default` (7-8-9 on top) and `low_first` (1-2-3 on top), `layout:<name>` makes the numeric
 * keypad and number fields use a layout from the layouts list instead of the built-in numeric
 * pane. `<name>` is either a shipped layout's name (as in `pref_layout_values`, e.g. `latn_qwerty_us`)
 * or the name a custom layout in the user's own list declares.
 *
 * The value stays one string, in the same pref, so no second key has to be exported, validated or
 * migrated.
 */
object NumpadLayoutChoice {
    const val PREFIX = "layout:"

    /** The layout name inside a `layout:<name>` value, or null for any other value. */
    @JvmStatic
    fun nameOf(prefValue: String?): String? =
        prefValue?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.takeIf { it.isNotEmpty() }

    @JvmStatic
    fun valueFor(name: String): String = PREFIX + name

    /**
     * Every layout that can be chosen, as `(name to label)`: the shipped layouts (not the
     * `system` / `custom` entries of the layouts picker), then the named custom layouts of the
     * user's own list. When [current] names a layout that is in neither (it was deleted) it is
     * kept at the end, marked, so the setting shows what is really stored.
     */
    fun choices(context: Context, prefs: SharedPreferences, current: String?): List<Pair<String, String>> {
        val res = context.resources
        val values = res.getStringArray(R.array.pref_layout_values)
        val entries = res.getStringArray(R.array.pref_layout_entries)
        val out = ArrayList<Pair<String, String>>()
        for (i in values.indices) {
            val name = values[i]
            if (name == "system" || name == "custom") continue
            out.add(name to entries.getOrElse(i) { name })
        }
        try {
            for (layout in LayoutsPreference.loadFromPreferences(res, prefs)) {
                val declared = layout?.name ?: continue
                if (out.none { it.first == declared }) out.add(declared to declared)
            }
        } catch (e: Exception) {
            // A layouts list that cannot be read only costs the custom entries.
        }
        if (current != null && out.none { it.first == current }) {
            out.add(current to context.getString(R.string.input_numpad_layout_missing, current))
        }
        return out
    }
}
