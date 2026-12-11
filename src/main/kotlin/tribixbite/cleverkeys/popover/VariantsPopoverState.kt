package tribixbite.cleverkeys.popover

/**
 * Personal patch (not upstream): state for a key's `variants` long-press popup — an arbitrary
 * rows×cols grid of plain strings, completely independent of the 8 compass subkeys and the
 * short-swipe/subkey-popover systems. Geometry mirrors [SubkeyPopoverState] in spirit (a small,
 * self-contained class the view reads to draw, and the pointer code mutates as the finger moves)
 * but the layout is a flexible grid instead of 8 fixed compass slots.
 *
 * The grid is drawn directly above the key, horizontally centered on it, growing upward as rows
 * are added. [grid]'s first row is the one closest to the key (bottom of the popup); later rows
 * stack above it. Each cell is the same size as the anchor key.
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
    val popupWidth: Float get() = keyW * maxCols
    val popupHeight: Float get() = keyH * grid.size
    val popupLeft: Float get() = (anchorLeft + anchorRight) / 2f - popupWidth / 2f
    val popupTop: Float get() = anchorTop - popupHeight
    val popupBottom: Float get() = anchorTop

    /** Bounds of one cell, [row] 0 = closest to the key. [col] is clamped to that row's size. */
    fun cellRect(row: Int, col: Int): FloatArray {
        val r = row.coerceIn(0, grid.size - 1)
        val cols = grid[r].size.coerceAtLeast(1)
        val c = col.coerceIn(0, cols - 1)
        // Each row is centered independently when it has fewer columns than the widest row.
        val rowWidth = keyW * cols
        val rowLeft = (anchorLeft + anchorRight) / 2f - rowWidth / 2f
        val left = rowLeft + c * keyW
        val top = anchorTop - (r + 1) * keyH
        return floatArrayOf(left, top, left + keyW, top + keyH)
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
