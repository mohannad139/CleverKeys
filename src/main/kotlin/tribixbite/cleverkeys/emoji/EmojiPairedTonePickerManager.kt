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
 * WhatsApp-style long-press picker for "paired-tone" emoji: a two-person gesture (a
 * handshake, two people holding hands, a couple) where each side's skin tone is chosen
 * independently, rather than one tone for the whole glyph.
 *
 * Three rows: the first two pick a tone for each side (five cells each, default-to-dark)
 * and only update the preview — they never insert anything themselves, since typing one
 * of these without a tone isn't possible. The third row previews the current combination
 * on the left and the tone-independent default on the right; tapping either of those
 * inserts it and dismisses the picker.
 */
class EmojiPairedTonePickerManager(private val context: Context) {

    private val density = context.resources.displayMetrics.density
    private val popupWindow: PopupWindow
    private val root: LinearLayout
    private val rowA: LinearLayout
    private val rowB: LinearLayout
    private val customResultCell: TextView
    private val defaultResultCell: TextView

    private var selectedA: Int? = null
    private var selectedB: Int? = null
    private var sideABase = ""
    private var sideBBase = ""
    private var base = ""
    private var pool: List<Emoji> = emptyList()
    private var onPicked: ((Emoji) -> Unit)? = null

    init {
        val padding = (6 * density).toInt()
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            background = GradientDrawable().apply {
                setColor(0xDD333333.toInt())
                cornerRadius = 10 * density
            }
        }
        rowA = buildRow()
        rowB = buildRow()
        val divider = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (1 * density).toInt()
            ).apply {
                topMargin = (4 * density).toInt()
                bottomMargin = (4 * density).toInt()
            }
            setBackgroundColor(0x33FFFFFF)
        }
        val resultRow = buildRow()
        customResultCell = makeCell { onResultTap(custom = true) }
        defaultResultCell = makeCell { onResultTap(custom = false) }
        resultRow.addView(customResultCell)
        resultRow.addView(defaultResultCell)

        root.addView(rowA)
        root.addView(rowB)
        root.addView(divider)
        root.addView(resultRow)

        popupWindow = PopupWindow(
            root,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            // Same reasoning as EmojiVariantPickerManager and KeyboardReceiver's GIF
            // popup: a focusable popup steals window focus from the IME's content pane,
            // and the system reads that as the keyboard losing focus and closes it.
            isFocusable = false
            isTouchable = true
            isOutsideTouchable = true
            elevation = 8f
        }
    }

    private fun buildRow(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun makeCell(onClick: () -> Unit): TextView {
        val cellSize = (40 * density).toInt()
        return TextView(context).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(cellSize, cellSize)
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    private fun highlightRow(row: LinearLayout, selectedTone: Int?) {
        for (i in 0 until row.childCount) {
            val cell = row.getChildAt(i) as TextView
            cell.background = if (Emoji.SKIN_TONES[i] == selectedTone) {
                GradientDrawable().apply { setColor(0x5590CAF9); cornerRadius = 6 * density }
            } else null
        }
    }

    /**
     * Show the picker anchored above [anchor]. [base] is the family's cell key (as
     * [Emoji.strippedBase] gives it) and [pool] is [Emoji.variantsFor]'s result for the
     * long-pressed cell — the same two values [Emoji.isPairedToneFamily] was checked
     * against. [onPicked] fires with the chosen emoji; the picker dismisses either way
     * once something is actually inserted.
     */
    fun show(anchor: View, base: String, pool: List<Emoji>, onPicked: (Emoji) -> Unit) {
        this.base = base
        this.pool = pool
        this.onPicked = onPicked
        selectedA = null
        selectedB = null

        // The sides come from the two-tone members, not from [base]: the handshake's cell key
        // is its single glyph (🤝), while its two sides are 🫱 and 🫲.
        val segments = (Emoji.pairedToneBase(pool) ?: base).split("\u200d")
        sideABase = segments.first()
        sideBBase = segments.last()

        rowA.removeAllViews()
        rowB.removeAllViews()
        for (tone in Emoji.SKIN_TONES) {
            rowA.addView(makeCell {
                selectedA = tone
                highlightRow(rowA, tone)
                updatePreview()
            }.apply { text = EmojiCompatGlyphs.process(sideABase + Emoji.toneChar(tone)) })
            rowB.addView(makeCell {
                selectedB = tone
                highlightRow(rowB, tone)
                updatePreview()
            }.apply { text = EmojiCompatGlyphs.process(sideBBase + Emoji.toneChar(tone)) })
        }

        val default = Emoji.pairedToneDefault(base, pool)
        defaultResultCell.text = default?.kv()?.getString()?.let { EmojiCompatGlyphs.process(it) } ?: ""
        defaultResultCell.visibility = if (default == null) View.GONE else View.VISIBLE
        updatePreview()

        root.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        if (popupWindow.isShowing) popupWindow.dismiss()
        try {
            val offsetX = (anchor.width - root.measuredWidth) / 2
            val offsetY = -anchor.height - root.measuredHeight - 8
            popupWindow.showAsDropDown(anchor, offsetX, offsetY, Gravity.TOP or Gravity.START)
        } catch (e: Exception) {
            android.util.Log.e("EmojiPairedTonePickerManager", "Failed to show picker", e)
        }
    }

    /** The emoji the two rows currently resolve to, or null while incomplete/unavailable. */
    private fun currentCustomResult(): Emoji? {
        val a = selectedA ?: return null
        val b = selectedB ?: return null
        return if (a == b) Emoji.pairedToneSameTone(base, a, pool) else Emoji.pairedToneLookup(pool)[Pair(a, b)]
    }

    private fun updatePreview() {
        val result = currentCustomResult()
        customResultCell.text = result?.kv()?.getString()?.let { EmojiCompatGlyphs.process(it) } ?: "•"
        customResultCell.alpha = if (result != null) 1f else 0.4f
    }

    private fun onResultTap(custom: Boolean) {
        val emoji = if (custom) currentCustomResult() else Emoji.pairedToneDefault(base, pool)
        if (emoji != null) {
            onPicked?.invoke(emoji)
            dismiss()
        }
    }

    fun dismiss() {
        if (popupWindow.isShowing) {
            try {
                popupWindow.dismiss()
            } catch (e: Exception) {
                android.util.Log.w("EmojiPairedTonePickerManager", "Error dismissing popup", e)
            }
        }
    }

    fun isShowing(): Boolean = popupWindow.isShowing
}
