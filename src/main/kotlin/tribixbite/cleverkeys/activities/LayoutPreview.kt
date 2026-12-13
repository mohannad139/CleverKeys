package tribixbite.cleverkeys

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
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
import kotlin.math.ceil
import kotlin.math.min
import tribixbite.cleverkeys.customization.LayoutSubkeyXml

/**
 * Personal addition (not upstream): what a layout editor preview shows.
 * - [Board]: the whole keyboard, as the real keyboard shows the layout (bottom row, number row and
 *   extra keys added, like `LayoutModifier.modify_layout`);
 * - [Row]: one row of the layout on its own;
 * - [Key]: one key on its own, large, with all its sublabels.
 */
sealed interface PreviewTarget {
    object Board : PreviewTarget
    data class Row(val row: Int) : PreviewTarget
    data class Key(val row: Int, val key: Int) : PreviewTarget
}

/**
 * The part of a keyboard a lone key occupies: a key [keyUnits] wide in a keyboard [keyboardUnits]
 * wide, drawn first in the first row. [LayoutPreviewView] keeps only that cell.
 */
class LoneKeyCrop(val keyUnits: Float, val keyboardUnits: Float)

/** What [LayoutPreviewView] shows: the keyboard, the part of it to keep, and how far it may enlarge it. */
private class PreviewSpec(val keyboard: KeyboardData, val crop: LoneKeyCrop?, val maxScale: Float)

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

private fun buildPreviewSpec(context: Context, xml: String, target: PreviewTarget): PreviewSpec =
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
 * keyboard) and uniformly scaled down to fit. All touches are swallowed: nothing can type.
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
        canvas.restore()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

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
