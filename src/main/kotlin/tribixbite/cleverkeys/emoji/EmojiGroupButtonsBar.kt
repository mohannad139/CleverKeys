package tribixbite.cleverkeys

import android.content.Context
import android.util.AttributeSet
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.annotation.SuppressLint
import android.widget.Button
import android.widget.LinearLayout

/**
 * Horizontal bar displaying emoji group category buttons.
 *
 * #41 v4: Category selection now clears search query via EmojiSearchManager.
 */
class EmojiGroupButtonsBar(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var emojiGrid: EmojiGridView? = null
    private var searchManager: EmojiSearchManager? = null

    init {
        orientation = HORIZONTAL
        Emoji.init(context.resources)

        // Add clock button for recently used emojis
        addView(
            EmojiGroupButton(context, EmojiGridView.GROUP_LAST_USE, "\uD83D\uDD59"),
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        )

        // Add group buttons for each emoji category
        for (i in 0 until Emoji.getNumGroups()) {
            val first = Emoji.getEmojisByGroup(i)[0]
            addView(
                EmojiGroupButton(context, i, first.kv().getString()),
                LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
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
     */
    @SuppressLint("AppCompatCustomView") // AppCompat cannot work in the IME's theme
    inner class EmojiGroupButton(
        context: Context,
        private val groupId: Int,
        symbol: String
    ) : Button(ContextThemeWrapper(context, R.style.emojiTypeButton), null, 0),
        View.OnTouchListener {

        init {
            text = EmojiCompatGlyphs.process(symbol)
            // Personal patch: the tabs now share the bottom row with three buttons, so they are a
            // little smaller and have no padding/minimum size of their own (a Button's default
            // 64dp minWidth/48dp minHeight would not fit the row).
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(0, 0, 0, 0)
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setOnTouchListener(this)
        }

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_DOWN) {
                return false
            }
            // Clear search when category is selected
            searchManager?.onCategorySelected()
            getEmojiGrid().setEmojiGroup(groupId)
            return true
        }
    }
}
