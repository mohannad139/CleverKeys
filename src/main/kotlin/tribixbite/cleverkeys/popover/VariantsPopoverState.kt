package tribixbite.cleverkeys.popover

/**
 * Personal patch (not upstream): state for a key's `variants` long-press popup — an arbitrary
 * rows×cols grid of plain strings, completely independent of the 8 compass subkeys and the
 * short-swipe/subkey-popover systems. Geometry mirrors [SubkeyPopoverState] in spirit (a small,
 * self-contained class the view reads to draw, and the pointer code mutates as the finger moves)
 * but the layout is a flexible grid instead of 8 fixed compass slots.
 *
 * The grid is drawn directly above the key, growing upward as rows are added. [grid]'s first row is
 * the one closest to the key (bottom of the popup); later rows stack above it. Each cell is the same
 * size as the anchor key. [align] puts it horizontally: centered on the key (the default), or hanging
 * off the key's left or right edge and reading outwards from the key (see [VariantsAlign]). Whichever
 * it is, the whole panel is kept inside [0, viewWidth].
 *
 * @param anchorLeft/Top/Right/Bottom the on-screen bounds of the key that opened this popup.
 * @param grid rows of items, each row the same or a different number of columns.
 */
class VariantsPopoverState(
    val anchorLeft: Float,
    val anchorTop: Float,
    val anchorRight: Float,
    val anchorBottom: Float,
    val grid: List<List<String>>,
    /** The keyboard view's size, to keep the popup fully on screen. Default = no clamping
     *  (existing callers/tests that don't care about screen edges keep working unchanged). */
    viewWidth: Float = Float.MAX_VALUE,
    viewHeight: Float = Float.MAX_VALUE,
    val align: VariantsAlign = VariantsAlign.CENTER,
) {
    /** Row/col of the cell currently nearest the finger (clamped to a valid cell). */
    var highlightRow: Int = grid.size - 1
        private set
    var highlightCol: Int = 0
        private set

    private val keyW = anchorRight - anchorLeft
    private val keyH = anchorBottom - anchorTop
    private val maxCols = grid.maxOf { it.size }

    /** Total popup bounds, in the same coordinate space as the anchor. */
    val popupWidth: Float = keyW * maxCols
    val popupHeight: Float = keyH * grid.size

    // Where the panel wants to sit, then clamped so it stays within [0, viewWidth] — a key near
    // either edge of the keyboard would otherwise push part of the popup off the (screen-width)
    // keyboard view. A panel wider than the view keeps its left edge at 0. No vertical clamp or
    // scaling: the view hierarchy is now set up (see CleverKeysService/PredictionViewSetup,
    // clipChildren = false) to let this draw above the keyboard, over the suggestion bar, at full size.
    private val panelLeft: Float = when (align) {
        VariantsAlign.CENTER -> (anchorLeft + anchorRight) / 2f - popupWidth / 2f
        VariantsAlign.RIGHT -> anchorLeft
        VariantsAlign.LEFT -> anchorRight - popupWidth
    }.coerceIn(0f, (viewWidth - popupWidth).coerceAtLeast(0f))

    /** Margin drawn around the whole panel on all four sides, a fraction of one cell's height so
     *  it scales with the keyboard. Kept here (not in the view) so the panel can be shifted up by
     *  exactly this amount: the panel's *bottom margin* then starts at the key's top edge instead
     *  of overlapping the key. */
    val outerMargin: Float = keyH * OUTER_MARGIN_FRACTION

    // Lift the whole grid by the margin so the panel (grid + margin) sits fully above the key.
    private val verticalShift: Float = -outerMargin

    val popupLeft: Float get() = panelLeft
    val popupTop: Float get() = anchorTop - popupHeight + verticalShift
    val popupBottom: Float get() = anchorTop + verticalShift

    /** Bounds of one cell, [row] 0 = closest to the key. [col] is clamped to that row's size. */
    fun cellRect(row: Int, col: Int): FloatArray {
        val r = row.coerceIn(0, grid.size - 1)
        val cols = grid[r].size.coerceAtLeast(1)
        val c = col.coerceIn(0, cols - 1)
        // A row with fewer columns than the widest sits where the alignment puts it: centered for
        // CENTER, against the panel's left edge for RIGHT, against its right edge for LEFT. Column 0
        // is the first item: leftmost for CENTER and RIGHT, rightmost (next to the key) for LEFT.
        val rowWidth = keyW * cols
        val left = when (align) {
            VariantsAlign.CENTER -> panelLeft + (popupWidth - rowWidth) / 2f + c * keyW
            VariantsAlign.RIGHT -> panelLeft + c * keyW
            VariantsAlign.LEFT -> panelLeft + popupWidth - (c + 1) * keyW
        }
        val top = anchorTop - (r + 1) * keyH + verticalShift
        return floatArrayOf(left, top, left + keyW, top + keyH)
    }

    companion object {
        /** Panel margin as a fraction of one cell's height (was 0.18, then 0.10). */
        const val OUTER_MARGIN_FRACTION = 0.06f
    }

    /** Re-targets [highlightRow]/[highlightCol] to the cell nearest ([x], [y]); always succeeds
     *  (the whole plane maps to some cell — there is no "outside the popup"). */
    fun track(x: Float, y: Float) {
        var bestRow = 0
        var bestCol = 0
        var bestDist = Float.MAX_VALUE
        for (r in grid.indices) {
            val cols = grid[r].size
            for (c in 0 until cols) {
                val rect = cellRect(r, c)
                val cx = (rect[0] + rect[2]) / 2f
                val cy = (rect[1] + rect[3]) / 2f
                val dx = x - cx
                val dy = y - cy
                val dist = dx * dx + dy * dy
                if (dist < bestDist) {
                    bestDist = dist
                    bestRow = r
                    bestCol = c
                }
            }
        }
        highlightRow = bestRow
        highlightCol = bestCol
    }

    /** The string under the current highlight. */
    fun highlightedValue(): String = grid[highlightRow][highlightCol]
}
