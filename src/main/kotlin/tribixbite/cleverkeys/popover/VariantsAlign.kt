package tribixbite.cleverkeys.popover

/**
 * Personal patch (not upstream): where a key's `variants` popup sits relative to the key, from the
 * key's `variants_align` attribute. A popup always stays fully on screen: when the chosen side has not
 * room for it, it is shifted back in, keeping the order its items read in.
 */
enum class VariantsAlign(val xmlValue: String) {
    /** Centered over the key, every line centered, items reading left to right. What no attribute means. */
    CENTER("center"),

    /**
     * Hangs off the key's right edge and grows out to the left. Each line ends at that edge and reads
     * right to left: its first item is the rightmost, the one next to the key.
     */
    LEFT("left"),

    /**
     * Hangs off the key's left edge and grows out to the right. Each line starts at that edge and reads
     * left to right: its first item is the leftmost, the one next to the key.
     */
    RIGHT("right");

    companion object {
        /** The alignment [raw] names (ignoring case and blanks), or null for no attribute or an unknown word. */
        fun parse(raw: String?): VariantsAlign? {
            val word = raw?.trim() ?: return null
            return values().firstOrNull { it.xmlValue.equals(word, ignoreCase = true) }
        }
    }
}
