package tribixbite.cleverkeys

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import tribixbite.cleverkeys.a11y.KeyboardGeometry
import tribixbite.cleverkeys.customization.LayoutSubkeyXml

/**
 * Personal addition (not upstream): what a layout editor preview shows.
 * - [Board]: the whole keyboard, as the real keyboard shows the layout (bottom row, number row and
 *   extra keys added, like `LayoutModifier.modify_layout`);
 * - [Row]: one row of the layout on its own;
 * - [Key]: one key on its own, large, with all its sublabels;
 * - [Editable]: the layout's own rows and keys exactly as the XML defines them, plus the number row
 *   and bottom row the keyboard adds around them and the custom rows its `<insert row="…"/>` lines
 *   ask for (all dimmed, see [LayoutModifier.addedRows], [CustomRows]); every key in the layout's
 *   own rows is a key of the XML (what [EditableLayoutPreview] needs).
 */
sealed interface PreviewTarget {
    object Board : PreviewTarget
    data class Row(val row: Int) : PreviewTarget
    data class Key(val row: Int, val key: Int) : PreviewTarget
    object Editable : PreviewTarget
}

/**
 * The part of a keyboard a lone key occupies: a key [keyUnits] wide in a keyboard [keyboardUnits]
 * wide, drawn first in the first row. [LayoutPreviewView] keeps only that cell.
 */
class LoneKeyCrop(val keyUnits: Float, val keyboardUnits: Float)

/** What [LayoutPreviewView] shows: the keyboard, the part of it to keep, and how far it may enlarge it. */
private class PreviewSpec(
    val keyboard: KeyboardData,
    val crop: LoneKeyCrop?,
    val maxScale: Float,
    /**
     * For each row of [keyboard], the index of that row in the XML, or -1 for a row the keyboard
     * adds (the number row, the bottom row, a custom row): those are not in the XML. null = every
     * row is one of the XML's, in order.
     */
    val rowMap: List<Int>? = null,
    /**
     * For each row of [keyboard], the item of the layout it comes from (its rows and `<insert>`
     * lines counted together, in order), or -1 for the number row and bottom row. null = as [rowMap].
     */
    val itemMap: List<Int>? = null,
)

/** A preview of [xml] for [target], drawn by the real keyboard renderer in the user's own theme. */
@Composable
fun LayoutPreview(xml: String, target: PreviewTarget, maxHeight: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val built = remember(xml, target) { runCatching { buildPreviewSpec(context, xml, target) } }
    val spec = built.getOrNull()
    if (spec != null) {
        // A lone key keeps the proportions of its cell and is centred; the rest span the width.
        val lone = spec.crop != null
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx -> LayoutPreviewView(ctx) },
                update = { view -> view.show(spec.keyboard, spec.crop, spec.maxScale) },
                modifier = if (lone) Modifier.heightIn(max = maxHeight) else Modifier.fillMaxWidth().heightIn(max = maxHeight),
            )
        }
    } else {
        Text(
            text = stringResource(R.string.layout_visual_preview_error, built.exceptionOrNull()?.message ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/**
 * The whole keyboard of [xml] as the editor's key picker: tapping a key reports its (row, key) in the
 * XML through [onKeyTapped], and the [selected] key is outlined. The layout's own keys are shown as
 * written, so what is drawn and what the XML holds agree; the rows the keyboard adds around it (the
 * number row, the bottom row) are drawn dimmed and a tap on one calls [onAddedRowTapped] instead
 * (see [PreviewTarget.Editable]).
 */
@Composable
fun EditableLayoutPreview(
    xml: String,
    selected: Pair<Int, Int>?,
    onKeyTapped: (row: Int, key: Int) -> Unit,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    /**
     * A tap on a row the keyboard adds, which has no key in the XML: with the item (see
     * [PreviewSpec.itemMap]) of the `<insert>` line when it is a custom row, -1 for the number row
     * and the bottom row.
     */
    onAddedRowTapped: (item: Int) -> Unit = {},
    /** The item of an inserted custom row to show undimmed and outlined whole (the one picked), or -1. */
    selectedItem: Int = -1,
    /** Outline the whole row of [selected] instead of its key (a row is picked, as when swapping rows). */
    rowSelected: Boolean = false,
    /** The layout is one custom row on its own: nothing is added around it. */
    rowOnly: Boolean = false,
) {
    val context = LocalContext.current
    val built = remember(xml, rowOnly) { runCatching { buildPreviewSpec(context, xml, PreviewTarget.Editable, rowOnly) } }
    val spec = built.getOrNull()
    if (spec != null) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx -> LayoutPreviewView(ctx) },
                update = { view ->
                    // The view reports rows of the shown keyboard; the map says which of them the XML holds.
                    val map = spec.rowMap ?: spec.keyboard.rows.indices.toList()
                    view.onKeyTapped = { row, key ->
                        val xmlRow = map.getOrElse(row) { -1 }
                        if (xmlRow >= 0) onKeyTapped(xmlRow, key) else onAddedRowTapped(spec.itemMap?.getOrNull(row) ?: -1)
                    }
                    view.selectedKey = if (rowSelected) null else selected?.let { (row, key) ->
                        val shownRow = map.indexOf(row)
                        if (shownRow >= 0) shownRow to key else null
                    }
                    // A picked row (the picked key's row when swapping rows) or an inserted custom row: outlined whole.
                    val outlined = HashSet<Int>()
                    if (rowSelected) selected?.let { (row, _) -> map.indexOf(row).takeIf { it >= 0 }?.let { outlined.add(it) } }
                    if (selectedItem >= 0) map.indices.forEach { if (map[it] < 0 && spec.itemMap?.getOrNull(it) == selectedItem) outlined.add(it) }
                    view.outlinedRows = outlined
                    view.dimmedRows = map.indices.filter {
                        map[it] < 0 && (selectedItem < 0 || spec.itemMap?.getOrNull(it) != selectedItem)
                    }.toSet()
                    view.show(spec.keyboard, spec.crop, spec.maxScale)
                },
                modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
            )
        }
    } else {
        Text(
            text = stringResource(R.string.layout_visual_preview_error, built.exceptionOrNull()?.message ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

private fun buildPreviewSpec(context: Context, xml: String, target: PreviewTarget, rowOnly: Boolean = false): PreviewSpec =
    when (target) {
        PreviewTarget.Board -> {
            LayoutPreviewView.ensureRendererData(context)
            val layout = KeyboardData.load_string_exn(xml)
            val shown = try {
                LayoutModifier.modify_layout(layout)
            } catch (e: RuntimeException) {
                layout
            }
            PreviewSpec(shown, null, 1f)
        }
        PreviewTarget.Editable -> {
            LayoutPreviewView.ensureRendererData(context)
            val layout = KeyboardData.load_string_exn(xml)
            if (rowOnly) {
                // A custom row on its own: nothing else the keyboard adds belongs in its preview.
                PreviewSpec(layout, null, 1f)
            } else {
                // The rows the keyboard adds around the layout (the number row above, the bottom row
                // below) and the custom rows its <insert> lines ask for are shown too, so the preview
                // is what is typed on. They are not in the XML, so they are dimmed and not editable;
                // the layout's own keys are shown as written.
                val customRows = try {
                    CustomRows.resolve(CustomRows.load(DirectBootAwarePreferences.get_shared_preferences(context)))
                } catch (e: RuntimeException) {
                    CustomRows.Resolved.EMPTY
                }
                val (filled, origin, itemOf) = layout.withRowInsertsMapped { name -> customRows.byName[name] }
                val added = try {
                    LayoutModifier.addedRows(layout)
                } catch (e: RuntimeException) {
                    LayoutModifier.AddedRows(null, null)
                }
                var shown = filled
                val rowMap = ArrayList(origin)
                val itemMap = ArrayList(itemOf)
                added.top?.let {
                    shown = shown.insert_row(it, 0)
                    rowMap.add(0, -1)
                    itemMap.add(0, -1)
                }
                added.bottom?.let {
                    shown = shown.insert_row(it, shown.rows.size)
                    rowMap.add(-1)
                    itemMap.add(-1)
                }
                PreviewSpec(shown, null, 1f, rowMap = rowMap, itemMap = itemMap)
            }
        }
        is PreviewTarget.Row ->
            PreviewSpec(KeyboardData.load_string_exn(LayoutSubkeyXml.rowPreviewXml(xml, target.row)), null, 1f)
        is PreviewTarget.Key -> {
            // The key is drawn in a keyboard as wide as its layout, so it has its real proportions and
            // the renderer's label sizes (which follow the keyboard's width); the view then keeps only
            // the key's cell and enlarges it.
            val layout = KeyboardData.load_string_exn(xml)
            val key = layout.rows.getOrNull(target.row)?.keys?.getOrNull(target.key)
            val previewXml = LayoutSubkeyXml.keyPreviewXml(xml, target.row, target.key, layout.keysWidth)
            PreviewSpec(
                KeyboardData.load_string_exn(previewXml),
                LoneKeyCrop(key?.width ?: 1f, layout.keysWidth),
                KEY_PREVIEW_MAX_SCALE,
            )
        }
    }

/** A lone key is enlarged at most this much, however much room there is. */
private const val KEY_PREVIEW_MAX_SCALE = 3f

/**
 * Read-only, scaled view of the REAL keyboard renderer showing one [KeyboardData] — the same
 * technique as the theme editor's `ThemeKeyboardPreviewView`: a [Keyboard2View] in preview mode,
 * measured at the device's real keyboard width (so key geometry, label sizes and the theme match the
 * keyboard) and uniformly scaled down to fit. All touches are swallowed: nothing can type. With
 * [onKeyTapped] set, a tap is reported as the (row, key) it landed on instead, and [selectedKey] is
 * outlined; that is still only a pick, never a keystroke.
 */
@SuppressLint("ViewConstructor")
class LayoutPreviewView(context: Context) : ViewGroup(context) {

    private val keyboardView: Keyboard2View
    private var shown: KeyboardData? = null
    private var crop: LoneKeyCrop? = null
    private var maxScale = 1f
    private var scale = 1f

    // Where the kept part starts inside the natural-size keyboard (px); 0 unless a lone key is cropped.
    private var cropLeft = 0f
    private var cropTop = 0f

    /** Called with the (row, key) indices into the shown layout when a key is tapped; null = read-only. */
    var onKeyTapped: ((Int, Int) -> Unit)? = null

    /** The key to outline, as (row, key) in the shown layout; null outlines nothing. */
    var selectedKey: Pair<Int, Int>? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Rows (indices into the shown layout) drawn dimmed: the ones the keyboard adds, which the XML does not hold. */
    var dimmedRows: Set<Int> = emptySet()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Rows (indices into the shown layout) outlined whole, in the selection colour: a picked row, as opposed to a picked key. */
    var outlinedRows: Set<Int> = emptySet()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val dimPaint = Paint().apply { color = 0x66808080 }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF90CAF9.toInt()
        strokeWidth = 3f * resources.displayMetrics.density
    }

    init {
        ensureRendererData(context)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        keyboardView = Keyboard2View(context).apply {
            enterThemePreviewMode()
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        addView(keyboardView)
    }

    /**
     * Show [keyboard]. With a [crop] only the cell of that lone key stays visible (the keyboard's
     * own margins and the empty rest of the row are cut away), and the view may enlarge it up to
     * [maxScale] times.
     */
    fun show(keyboard: KeyboardData, crop: LoneKeyCrop? = null, maxScale: Float = 1f) {
        if (keyboard === shown && crop === this.crop && maxScale == this.maxScale) return
        shown = keyboard
        this.crop = crop
        this.maxScale = maxScale
        keyboardView.setKeyboard(keyboard)
        requestLayout()
        invalidate()
    }

    /**
     * Clip to this view's own bounds. A lone key is shown by shifting and enlarging a full-width
     * keyboard, so the keyboard's background would otherwise be painted far outside this view (an
     * AndroidView does not clip its content in Compose).
     */
    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(0, 0, width, height)
        super.dispatchDraw(canvas)
        for (row in dimmedRows) rowBounds(row)?.let { canvas.drawRect(it, dimPaint) }
        selectedBounds()?.let { drawOutline(canvas, it) }
        for (row in outlinedRows) rowBounds(row)?.let { drawOutline(canvas, it) }
        canvas.restore()
    }

    /** The selection outline just inside [b]. */
    private fun drawOutline(canvas: Canvas, b: RectF) {
        val half = outlinePaint.strokeWidth / 2f
        val radius = 6f * resources.displayMetrics.density
        canvas.drawRoundRect(
            b.left + half, b.top + half, b.right - half, b.bottom - half, radius, radius, outlinePaint,
        )
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val callback = onKeyTapped ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP -> {
                if (abs(event.x - downX) <= touchSlop && abs(event.y - downY) <= touchSlop) {
                    keyIndicesAt(event.x, event.y)?.let { (row, key) -> callback(row, key) }
                }
            }
        }
        return true
    }

    /** The (row, key) of the key under [x],[y] (this view's pixels), found with the keyboard's own hit-test. */
    private fun keyIndicesAt(x: Float, y: Float): Pair<Int, Int>? {
        val keyboard = keyboardView.getKeyboard() ?: return null
        val params = keyboardView.geometryParams() ?: return null
        if (scale <= 0f) return null
        // The keyboard is drawn scaled about its top-left corner and laid out at (left, top).
        val key = KeyboardGeometry.keyAt(
            keyboard, params, (x - keyboardView.left) / scale, (y - keyboardView.top) / scale,
        ) ?: return null
        keyboard.rows.forEachIndexed { r, row ->
            val k = row.keys.indexOfFirst { it === key }
            if (k >= 0) return r to k
        }
        return null
    }

    /** Where row [rowIndex] of the shown layout is drawn, in this view's pixels, over the keyboard's whole width. */
    private fun rowBounds(rowIndex: Int): RectF? {
        val keyboard = keyboardView.getKeyboard() ?: return null
        val p = keyboardView.geometryParams() ?: return null
        var y = p.marginTop
        keyboard.rows.forEachIndexed { r, row ->
            val yTop = y + row.shift * p.rowHeight
            val yBottom = y + (row.shift + row.height) * p.rowHeight
            if (r == rowIndex) {
                return RectF(
                    keyboardView.left.toFloat(), keyboardView.top + yTop * scale,
                    keyboardView.left + keyboardView.measuredWidth * scale, keyboardView.top + yBottom * scale,
                )
            }
            y = yBottom
        }
        return null
    }

    /** Where [selectedKey] is drawn, in this view's pixels (the same cells the hit-test uses). */
    private fun selectedBounds(): RectF? {
        val (selRow, selKey) = selectedKey ?: return null
        val keyboard = keyboardView.getKeyboard() ?: return null
        val p = keyboardView.geometryParams() ?: return null
        var y = p.marginTop
        keyboard.rows.forEachIndexed { r, row ->
            val yTop = y + row.shift * p.rowHeight
            val yBottom = y + (row.shift + row.height) * p.rowHeight
            var x = p.marginLeft
            row.keys.forEachIndexed { k, key ->
                val xLeft = x + key.shift * p.keyWidth
                val xRight = xLeft + key.width * p.keyWidth
                if (r == selRow && k == selKey) {
                    return RectF(
                        keyboardView.left + xLeft * scale, keyboardView.top + yTop * scale,
                        keyboardView.left + xRight * scale, keyboardView.top + yBottom * scale,
                    )
                }
                x = xRight
            }
            y = yBottom
        }
        return null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val naturalWidth = resources.displayMetrics.widthPixels
        keyboardView.measure(
            MeasureSpec.makeMeasureSpec(naturalWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val naturalHeight = keyboardView.measuredHeight.coerceAtLeast(1)

        // The renderer sizes its labels from the full width, so a lone key is laid out at the full
        // width too. Its cell then starts after the keyboard's left margin and is one key unit wide
        // (unit = the width left by both margins / the keyboard's units, as Keyboard2View.onMeasure);
        // vertically it lies between the top and bottom margins.
        val lone = crop
        val visibleWidth: Float
        val visibleHeight: Float
        if (lone != null) {
            val snap = Config.globalConfig().snapshot
            val unit = (naturalWidth - snap.margin_left - snap.margin_right) / lone.keyboardUnits
            cropLeft = snap.margin_left
            cropTop = snap.marginTop
            visibleWidth = (unit * lone.keyUnits).coerceIn(1f, (naturalWidth - cropLeft).coerceAtLeast(1f))
            visibleHeight = (naturalHeight - snap.marginTop - snap.margin_bottom).coerceAtLeast(1f)
        } else {
            cropLeft = 0f
            cropTop = 0f
            visibleWidth = naturalWidth.toFloat()
            visibleHeight = naturalHeight.toFloat()
        }

        val availableWidth = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            visibleWidth.toInt()
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        val maxHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }
        scale = min(maxScale, min(availableWidth / visibleWidth, maxHeight / visibleHeight))
        val measuredWidth = if (lone != null) ceil(visibleWidth * scale).toInt() else availableWidth
        setMeasuredDimension(measuredWidth, ceil(visibleHeight * scale).toInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val naturalWidth = keyboardView.measuredWidth
        // A lone key: shift the keyboard so its cell sits at this view's origin; the view's bounds
        // clip the rest. Otherwise centre the (possibly scaled-down) keyboard.
        val left = if (crop != null) (-cropLeft * scale).toInt() else ((width - naturalWidth * scale) / 2f).toInt()
        val top = if (crop != null) (-cropTop * scale).toInt() else 0
        keyboardView.pivotX = 0f
        keyboardView.pivotY = 0f
        keyboardView.scaleX = scale
        keyboardView.scaleY = scale
        keyboardView.layout(left, top, left + naturalWidth, top + keyboardView.measuredHeight)
    }

    companion object {
        /**
         * The editor can be the process's first component: initialise the process-global data the
         * renderer reads, exactly as CleverKeysService.onCreate (and the theme editor preview) do.
         * Both initialisers are idempotent.
         */
        fun ensureRendererData(context: Context) {
            if (Config.globalConfigOrNull() == null) {
                val prefs = DirectBootAwarePreferences.get_shared_preferences(context)
                Config.ensureThemeAvailability(context)
                Config.initGlobalConfig(prefs, context.resources, null, null)
            }
            ComposeKeyData.initialize(context)
        }
    }
}
