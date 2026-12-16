package tribixbite.cleverkeys

import android.content.Context
import android.util.AttributeSet
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.annotation.SuppressLint
import android.widget.Button
import android.widget.LinearLayout

/**
 * Horizontal bar displaying emoji group category buttons. Every button is as wide as the pane's
 * other bottom-row buttons ([BUTTON_WIDTH_DP]); the bar is as wide as they all need, and its
 * scroller in `emoji_pane.xml` lets the row slide sideways when they do not fit.
 *
 * #41 v4: Category selection now clears search query via EmojiSearchManager.
 */
class EmojiGroupButtonsBar(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var emojiGrid: EmojiGridView? = null
    private var searchManager: EmojiSearchManager? = null

    init {
        orientation = HORIZONTAL
        Emoji.init(context.resources)
        val buttonWidth = (BUTTON_WIDTH_DP * context.resources.displayMetrics.density).toInt()

        // Add clock button for recently used emojis
        addView(
            EmojiGroupButton(context, EmojiGridView.GROUP_LAST_USE, "\uD83D\uDD59"),
            LayoutParams(buttonWidth, LayoutParams.MATCH_PARENT)
        )

        // Add group buttons for each emoji category
        for (i in 0 until Emoji.getNumGroups()) {
            val first = Emoji.getEmojisByGroup(i)[0]
            addView(
                EmojiGroupButton(context, i, first.kv().getString()),
                LayoutParams(buttonWidth, LayoutParams.MATCH_PARENT)
            )
        }
    }

    /**
     * Set the search manager for clearing search on category selection.
     */
    fun setSearchManager(manager: EmojiSearchManager) {
        this.searchManager = manager
    }

    private fun getEmojiGrid(): EmojiGridView {
        return emojiGrid ?: run {
            // The bar now sits inside the pane's bottom row, not directly under the pane root
            // (it used to be a sibling of the grid's frame): walk up until the grid is found.
            var ancestor = parent
            var grid: EmojiGridView? = null
            while (grid == null && ancestor is ViewGroup) {
                grid = ancestor.findViewById(R.id.emoji_grid)
                ancestor = ancestor.parent
            }
            val found = checkNotNull(grid) { "emoji_grid not found above the category bar" }
            emojiGrid = found
            found
        }
    }

    /**
     * A category tab. A plain [Button], not `AppCompatButton`: the IME's theme is never a
     * Theme.AppCompat, so each AppCompat tab logged a `ThemeUtils` error. Its emoji goes
     * through EmojiCompat explicitly, as the grid's cells do.
     *
     * It picks its group on click (touch up), not on touch down: the row scrolls sideways, and a
     * drag that starts on a tab must scroll, not switch the category.
     */
    @SuppressLint("AppCompatCustomView") // AppCompat cannot work in the IME's theme
    inner class EmojiGroupButton(
        context: Context,
        private val groupId: Int,
        symbol: String
    ) : Button(ContextThemeWrapper(context, R.style.emojiTypeButton), null, 0) {

        init {
            text = EmojiCompatGlyphs.process(symbol)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(0, 0, 0, 0)
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            // The same see-through ripple as the bottom row's other buttons, so the row's own
            // background (the theme's key colour) shows behind every tab alike.
            val ripple = android.util.TypedValue()
            if (this.context.theme.resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless, ripple, true) && ripple.resourceId != 0) {
                setBackgroundResource(ripple.resourceId)
            } else {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
            setOnClickListener {
                // Clear search when category is selected
                searchManager?.onCategorySelected()
                getEmojiGrid().setEmojiGroup(groupId)
            }
        }
    }

    private companion object {
        /** Width of a category button, the same as the bottom row's search / keys / delete. */
        const val BUTTON_WIDTH_DP = 44
    }
}
