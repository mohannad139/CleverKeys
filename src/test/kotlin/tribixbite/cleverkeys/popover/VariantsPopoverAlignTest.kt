package tribixbite.cleverkeys.popover

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Where a key's `variants` popup sits for each `variants_align`, and that it always stays on screen.
 * The key is 100 wide and 50 high; a cell has the key's size.
 */
class VariantsPopoverAlignTest {

    private fun popup(
        align: VariantsAlign,
        keyLeft: Float = 300f,
        grid: List<List<String>> = listOf(listOf("a", "b", "c")),
        viewWidth: Float = 1000f,
    ) = VariantsPopoverState(
        anchorLeft = keyLeft, anchorTop = 200f, anchorRight = keyLeft + 100f, anchorBottom = 250f,
        grid = grid, viewWidth = viewWidth, align = align,
    )

    /** The left edge of each cell of the first row, in item order. */
    private fun lefts(s: VariantsPopoverState, row: Int = 0) =
        (0 until s.grid[row].size).map { s.cellRect(row, it)[0] }

    private fun assertLefts(actual: List<Float>, vararg expected: Float) {
        assertThat(actual).hasSize(expected.size)
        for (i in expected.indices) assertThat(actual[i]).isWithin(0.01f).of(expected[i])
    }

    @Test
    fun centeredIsTheDefaultAndReadsLeftToRight() {
        val s = popup(VariantsAlign.CENTER)
        // Three cells (300 wide) centered on the key's middle, x = 350.
        assertLefts(lefts(s), 200f, 300f, 400f)
        assertThat(s.popupLeft).isWithin(0.01f).of(200f)

        // Not naming an alignment is the same thing.
        val unnamed = VariantsPopoverState(300f, 200f, 400f, 250f, listOf(listOf("a", "b", "c")), 1000f, 1000f)
        assertLefts(lefts(unnamed), 200f, 300f, 400f)
    }

    @Test
    fun rightGrowsOutToTheRightFromTheKeysLeftEdge() {
        val s = popup(VariantsAlign.RIGHT)
        assertLefts(lefts(s), 300f, 400f, 500f)
        assertThat(s.popupLeft).isWithin(0.01f).of(300f)
    }

    @Test
    fun leftGrowsOutToTheLeftFromTheKeysRightEdgeAndReadsRightToLeft() {
        val s = popup(VariantsAlign.LEFT)
        // The first item is the one over the key; the next ones go leftwards.
        assertLefts(lefts(s), 300f, 200f, 100f)
        assertThat(s.popupLeft).isWithin(0.01f).of(100f)
    }

    @Test
    fun rightIsShiftedBackInNearTheRightEdgeKeepingItsOrder() {
        val s = popup(VariantsAlign.RIGHT, keyLeft = 900f)
        assertThat(s.popupLeft + s.popupWidth).isWithin(0.01f).of(1000f)
        assertLefts(lefts(s), 700f, 800f, 900f)
    }

    @Test
    fun leftIsShiftedBackInNearTheLeftEdgeKeepingItsOrder() {
        val s = popup(VariantsAlign.LEFT, keyLeft = 0f)
        assertThat(s.popupLeft).isWithin(0.01f).of(0f)
        // Still first-item-rightmost.
        assertLefts(lefts(s), 200f, 100f, 0f)
    }

    @Test
    fun centeredIsShiftedBackAtBothEdges() {
        assertThat(popup(VariantsAlign.CENTER, keyLeft = 0f).popupLeft).isWithin(0.01f).of(0f)
        val right = popup(VariantsAlign.CENTER, keyLeft = 900f)
        assertThat(right.popupLeft + right.popupWidth).isWithin(0.01f).of(1000f)
    }

    @Test
    fun everyAlignmentStaysOnScreenAtEveryKeyPosition() {
        for (align in VariantsAlign.values()) {
            for (keyLeft in listOf(0f, 100f, 450f, 800f, 900f)) {
                val s = popup(align, keyLeft = keyLeft, grid = listOf(listOf("a", "b", "c", "d")))
                assertThat(s.popupLeft).isAtLeast(-0.01f)
                assertThat(s.popupLeft + s.popupWidth).isAtMost(1000.01f)
                for (c in 0 until 4) {
                    val r = s.cellRect(0, c)
                    assertThat(r[0]).isAtLeast(-0.01f)
                    assertThat(r[2]).isAtMost(1000.01f)
                }
            }
        }
    }

    @Test
    fun aPopupWiderThanTheViewStartsAtTheLeftEdgeInsteadOfFailing() {
        for (align in VariantsAlign.values()) {
            val s = popup(align, grid = listOf(listOf("a", "b", "c", "d", "e")), viewWidth = 300f)
            assertThat(s.popupLeft).isWithin(0.01f).of(0f)
        }
    }

    @Test
    fun aShorterLineSitsAgainstTheEdgeTheAlignmentHangsFrom() {
        // A line of two under a line of four, the key at 500..600: the panel is 400 wide.
        val grid = listOf(listOf("a", "b", "c", "d"), listOf("e", "f"))
        // Centered: the pair is centered on the panel (panel 350..750), reading left to right.
        assertLefts(lefts(popup(VariantsAlign.CENTER, keyLeft = 500f, grid = grid), row = 1), 450f, 550f)
        // Right: against the panel's left edge, which is the key's left edge.
        assertLefts(lefts(popup(VariantsAlign.RIGHT, keyLeft = 500f, grid = grid), row = 1), 500f, 600f)
        // Left: against the panel's right edge (the key's right edge), first item next to the key.
        assertLefts(lefts(popup(VariantsAlign.LEFT, keyLeft = 500f, grid = grid), row = 1), 500f, 400f)
    }

    @Test
    fun theFingerPicksTheItemUnderItWhateverTheOrder() {
        val left = popup(VariantsAlign.LEFT)
        val y = left.cellRect(0, 0).let { (it[1] + it[3]) / 2f }
        left.track(350f, y)
        assertThat(left.highlightedValue()).isEqualTo("a")
        left.track(150f, y)
        assertThat(left.highlightedValue()).isEqualTo("c")

        val right = popup(VariantsAlign.RIGHT)
        right.track(350f, y)
        assertThat(right.highlightedValue()).isEqualTo("a")
        right.track(550f, y)
        assertThat(right.highlightedValue()).isEqualTo("c")
    }
}
