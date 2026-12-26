package tribixbite.cleverkeys

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

/**
 * Long-press popup that lets the user pick a skin-tone variant of an emoji instead of
 * the base grid showing all five tones (plus the default) as separate cells.
 *
 * Mirrors [EmojiTooltipManager]'s PopupWindow approach: views are built programmatically
 * (no themed-context resource lookups needed) and the popup is anchored to the pressed cell.
 */
class EmojiVariantPickerManager(private val context: Context) {

    private val row: LinearLayout
    private val popupWindow: PopupWindow
    private val density = context.resources.displayMetrics.density

    init {
        val padding = (6 * density).toInt()
        val background = GradientDrawable().apply {
            setColor(0xDD333333.toInt())
            cornerRadius = 10 * density
        }
        row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padding, padding, padding, padding)
            this.background = background
        }
        popupWindow = PopupWindow(
            row,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            // Must be false — a focusable popup steals window focus from the IME's content
            // pane and the system treats that as the keyboard losing focus, closing it.
            // Taps don't need focus, only typed key events do, so non-focusable is still
            // fully tappable (see the same pattern in KeyboardReceiver's GIF action popup).
            isFocusable = false
            isTouchable = true
            isOutsideTouchable = true
            elevation = 8f
        }
    }

    /**
     * Show the variant row anchored above [anchor]. [onPicked] is called with the chosen
     * variant's glyph when the user taps one; the popup dismisses itself either way.
     */
    fun show(anchor: View, variants: List<Emoji>, onPicked: (Emoji) -> Unit) {
        row.removeAllViews()
        val cellSize = (40 * density).toInt()
        for (variant in variants) {
            val cell = TextView(context).apply {
                // Same path as the grid cells: a variant only EmojiCompat's font can draw would
                // otherwise show as an "x" box in this plain TextView.
                text = EmojiCompatGlyphs.process(variant.kv().getString())
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(cellSize, cellSize)
                isClickable = true
                setOnClickListener {
                    onPicked(variant)
                    dismiss()
                }
            }
            row.addView(cell)
        }

        row.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val rowWidth = row.measuredWidth
        val rowHeight = row.measuredHeight

        if (popupWindow.isShowing) popupWindow.dismiss()

        try {
            val offsetX = (anchor.width - rowWidth) / 2
            val offsetY = -anchor.height - rowHeight - 8
            popupWindow.showAsDropDown(anchor, offsetX, offsetY, Gravity.TOP or Gravity.START)
        } catch (e: Exception) {
            android.util.Log.e("EmojiVariantPickerManager", "Failed to show variant picker", e)
        }
    }

    fun dismiss() {
        if (popupWindow.isShowing) {
            try {
                popupWindow.dismiss()
            } catch (e: Exception) {
                android.util.Log.w("EmojiVariantPickerManager", "Error dismissing popup", e)
            }
        }
    }

    fun isShowing(): Boolean = popupWindow.isShowing
}
