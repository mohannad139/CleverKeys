package tribixbite.cleverkeys

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * A text shortcut (personal addition, not upstream): typing [abbreviation] offers [expansion]
 * as a suggestion in the bar; tapping it replaces the typed abbreviation with the full text.
 */
data class TextShortcut(val abbreviation: String, val expansion: String)

/**
 * The user's text shortcuts (Settings → Text Shortcuts).
 *
 * Kept in their own SharedPreferences file, not in the main settings: they are personal text
 * (an address, a phone number), they are edited on their own screen, and a separate file keeps
 * them clear of the settings export/validation machinery. The file is in credential-protected
 * storage, so before the first unlock it cannot be read; that reads as "no shortcuts" and is not
 * cached, so they appear as soon as the device is unlocked.
 *
 * Matching is on the whole typed word, case-insensitive, after Unicode normalisation
 * (`الس` offers its expansion; `السل` does not).
 */
object TextShortcuts {
    private const val TAG = "TextShortcuts"
    private const val PREFS_NAME = "text_shortcuts"
    private const val KEY_ENTRIES = "entries"

    @Volatile
    private var loaded: List<TextShortcut>? = null

    @Volatile
    private var index: Map<String, String> = emptyMap()

    /** The form an abbreviation is compared in: trimmed, NFC, lower-cased. */
    fun normalize(abbreviation: String): String =
        Normalizer.normalize(abbreviation.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)

    /**
     * An abbreviation can only be typed as a word: letters (any script), nothing else. The typed
     * word the keyboard tracks is made of letters (and apostrophes), so anything else could never
     * match.
     */
    fun isValidAbbreviation(abbreviation: String): Boolean {
        val trimmed = abbreviation.trim()
        return trimmed.isNotEmpty() && trimmed.all { it.isLetter() }
    }

    /** All shortcuts, in the order the user keeps them. */
    @Synchronized
    fun all(context: Context): List<TextShortcut> {
        loaded?.let { return it }
        val read = try {
            parse(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_ENTRIES, null)
            )
        } catch (e: Exception) {
            // Storage not available yet (before the first unlock): no shortcuts for now, not cached.
            Log.w(TAG, "Shortcuts not readable yet: ${e.message}")
            return emptyList()
        }
        publish(read)
        return read
    }

    /** The full text for the typed word [typed], or null when it is no shortcut. */
    fun expansionFor(context: Context, typed: String): String? {
        val key = normalize(typed)
        if (key.isEmpty()) return null
        all(context) // loads on first use
        return index[key]
    }

    /** Replace the whole list (the settings screen's single write path). */
    @Synchronized
    fun save(context: Context, shortcuts: List<TextShortcut>) {
        val array = JSONArray()
        for (s in shortcuts) {
            array.put(JSONObject().put("a", s.abbreviation).put("e", s.expansion))
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_ENTRIES, array.toString()).apply()
        publish(shortcuts.toList())
    }

    private fun publish(list: List<TextShortcut>) {
        loaded = list
        // The first entry of an abbreviation wins if two ever normalise alike.
        val map = LinkedHashMap<String, String>()
        for (s in list) {
            val key = normalize(s.abbreviation)
            if (key.isNotEmpty() && s.expansion.isNotEmpty()) map.putIfAbsent(key, s.expansion)
        }
        index = map
    }

    private fun parse(json: String?): List<TextShortcut> {
        if (json.isNullOrBlank()) return emptyList()
        val out = ArrayList<TextShortcut>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val a = o.optString("a")
                val e = o.optString("e")
                if (a.isNotEmpty() && e.isNotEmpty()) out.add(TextShortcut(a, e))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Shortcut list unreadable, ignoring: ${e.message}")
        }
        return out
    }
}
