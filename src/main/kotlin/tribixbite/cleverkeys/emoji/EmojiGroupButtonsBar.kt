package tribixbite.cleverkeys

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.AttributeSet
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.annotation.SuppressLint
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.emoji2.text.EmojiCompat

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

    private var scrolledToStart = false

    // The tabs' symbols were made before EmojiCompat's font may have been ready (the newest
    // emoji only draw through it): make them again when it is.
    private val emojiCompatLoaded = object : EmojiCompat.InitCallback() {
        override fun onInitialized() = refreshSymbols()
        override fun onFailed(throwable: Throwable?) {}
    }

    private fun refreshSymbols() {
        for (i in 0 until childCount) (getChildAt(i) as? EmojiGroupButton)?.refreshSymbol()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (EmojiCompatGlyphs.isLoading()) {
            EmojiCompat.get().registerInitCallback(emojiCompatLoaded)
        } else {
            refreshSymbols()
        }
        val grid = findGrid()
        grid?.onGroupShown = { group -> markSelected(group) }
        markSelected(grid?.currentGroup)
    }

    override fun onDetachedFromWindow() {
        if (EmojiCompat.isConfigured()) EmojiCompat.get().unregisterInitCallback(emojiCompatLoaded)
        findGrid()?.onGroupShown = null
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // The row starts at the right (the first category there): once laid out, show that end.
        if (!scrolledToStart && width > 0) {
            val scroller = parent as? HorizontalScrollView
            if (scroller != null && scroller.width > 0) {
                scrolledToStart = true
                scroller.scrollTo(maxOf(0, width - scroller.width), 0)
            }
        }
    }

    /**
     * Mark the button of [group] (none when it is null: search results) and slide the row so the
     * marked button is in view.
     */
    private fun markSelected(group: Int?) {
        for (i in 0 until childCount) {
            val tab = getChildAt(i) as? EmojiGroupButton ?: continue
            val selected = group != null && tab.groupId == group
            tab.setSelectedMark(selected)
            if (selected) {
                tab.post { tab.requestRectangleOnScreen(Rect(0, 0, tab.width, tab.height), false) }
            }
        }
    }

    /**
     * Set the search manager for clearing search on category selection.
     */
    fun setSearchManager(manager: EmojiSearchManager) {
        this.searchManager = manager
    }

    /** The pane's grid, looked up from the ancestors (the bar sits inside the bottom row). */
    private fun findGrid(): EmojiGridView? {
        emojiGrid?.let { return it }
        var ancestor = parent
        var grid: EmojiGridView? = null
        while (grid == null && ancestor is ViewGroup) {
            grid = ancestor.findViewById(R.id.emoji_grid)
            ancestor = ancestor.parent
        }
        emojiGrid = grid
        return grid
    }

    private fun getEmojiGrid(): EmojiGridView =
        checkNotNull(findGrid()) { "emoji_grid not found above the category bar" }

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
        val groupId: Int,
        private val symbol: String
    ) : Button(ContextThemeWrapper(context, R.style.emojiTypeButton), null, 0) {

        /** The symbol again, through EmojiCompat's font when it is ready. */
        fun refreshSymbol() {
            text = EmojiCompatGlyphs.process(symbol)
        }

        init {
            text = EmojiCompatGlyphs.process(symbol)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(0, 0, 0, 0)
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            // A see-through background (the row's own colour shows behind every tab, like behind the
            // bottom row's other buttons) with the same ripple they have, drawn over it.
            background = null
            val ripple = android.util.TypedValue()
            if (this.context.theme.resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless, ripple, true) && ripple.resourceId != 0) {
                foreground = this.context.getDrawable(ripple.resourceId)
            }
            setOnClickListener {
                // Clear search when category is selected
                searchManager?.onCategorySelected()
                getEmojiGrid().setEmojiGroup(groupId)
            }
        }

        /**
         * The mark of the category shown: a rounded pill in the keyboard theme's label colour at
         * low opacity (so it suits every theme), inset from the tab's edges.
         */
        fun setSelectedMark(selected: Boolean) {
            if (!selected) {
                background = null
                return
            }
            val density = resources.displayMetrics.density
            val value = android.util.TypedValue()
            val label = if (this.context.theme.resolveAttribute(R.attr.colorLabel, value, true) &&
                value.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT &&
                value.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) value.data else currentTextColor
            val pill = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = SELECTED_RADIUS_DP * density
                setColor((label and 0x00FFFFFF) or (SELECTED_ALPHA shl 24))
            }
            background = InsetDrawable(pill, (SELECTED_INSET_DP * density).toInt())
        }
    }

    private companion object {
        /** Opacity of the selected tab's pill, over the row's colour (the label colour at 20%). */
        const val SELECTED_ALPHA = 0x33
        const val SELECTED_INSET_DP = 4
        const val SELECTED_RADIUS_DP = 8

        /** Width of a category button, the same as the bottom row's search / keys / delete. */
        const val BUTTON_WIDTH_DP = 44
    }
}
