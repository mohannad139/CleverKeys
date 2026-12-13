package tribixbite.cleverkeys

import android.annotation.SuppressLint
import android.content.Context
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

/** What [LayoutPreviewView] shows: the keyboard and how much of its width to keep. */
private class PreviewSpec(
    val keyboard: KeyboardData,
    /** Fraction of the width kept from the left (a lone key); 1 = all of it. */
    val cropFraction: Float,
    /** How much the view may enlarge what it shows. */
    val maxScale: Float,
)

/** A preview of [xml] for [target], drawn by the real keyboard renderer in the user's own theme. */
@Composable
fun LayoutPreview(xml: String, target: PreviewTarget, maxHeight: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val built = remember(xml, target) { runCatching { buildPreviewSpec(context, xml, target) } }
    val spec = built.getOrNull()
    if (spec != null) {
        // A lone key keeps the proportions of the key and is centred; the rest span the width.
        val lone = spec.cropFraction < 1f
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx -> LayoutPreviewView(ctx) },
                update = { view -> view.show(spec.keyboard, spec.cropFraction, spec.maxScale) },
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
            PreviewSpec(shown, 1f, 1f)
        }
        is PreviewTarget.Row ->
            PreviewSpec(KeyboardData.load_string_exn(LayoutSubkeyXml.rowPreviewXml(xml, target.row)), 1f, 1f)
        is PreviewTarget.Key -> {
            // The key is drawn in a keyboard as wide as its layout, so it has its real proportions and
            // the renderer's label sizes (which follow the keyboard's width), then only its part of the
            // width is kept and enlarged.
            val layout = KeyboardData.load_string_exn(xml)
            val key = layout.rows.getOrNull(target.row)?.keys?.getOrNull(target.key)
            val fraction = if (key != null) (key.width / layout.keysWidth).coerceIn(0.05f, 1f) else 0.1f
            val previewXml = LayoutSubkeyXml.keyPreviewXml(xml, target.row, target.key, layout.keysWidth)
            PreviewSpec(KeyboardData.load_string_exn(previewXml), fraction, KEY_PREVIEW_MAX_SCALE)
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
    private var cropFraction = 1f
    private var maxScale = 1f
    private var scale = 1f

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
     * Show [keyboard]. With [cropFraction] < 1 only that fraction of its width, from the left, stays
     * visible (a lone key), and the view may enlarge it up to [maxScale] times.
     */
    fun show(keyboard: KeyboardData, cropFraction: Float = 1f, maxScale: Float = 1f) {
        if (keyboard === shown && cropFraction == this.cropFraction && maxScale == this.maxScale) return
        shown = keyboard
        this.cropFraction = cropFraction
        this.maxScale = maxScale
        keyboardView.setKeyboard(keyboard)
        requestLayout()
        invalidate()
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
        // width too and only the part holding the key is kept (plus a little for the key margin).
        val cropped = cropFraction < 1f
        val visibleWidth = if (cropped) {
            min(naturalWidth, (naturalWidth * cropFraction + CROP_PADDING_DP * resources.displayMetrics.density).toInt())
        } else {
            naturalWidth
        }
        val availableWidth = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            visibleWidth
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        val maxHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }
        scale = min(maxScale, min(availableWidth.toFloat() / visibleWidth, maxHeight.toFloat() / naturalHeight))
        val measuredWidth = if (cropped) ceil(visibleWidth * scale).toInt() else availableWidth
        setMeasuredDimension(measuredWidth, ceil(naturalHeight * scale).toInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val naturalWidth = keyboardView.measuredWidth
        // Cropped: keep the left edge (the key is there) and let this view's bounds clip the rest.
        val left = if (cropFraction < 1f) 0 else ((width - naturalWidth * scale) / 2f).toInt()
        keyboardView.pivotX = 0f
        keyboardView.pivotY = 0f
        keyboardView.scaleX = scale
        keyboardView.scaleY = scale
        keyboardView.layout(left, 0, left + naturalWidth, keyboardView.measuredHeight)
    }

    companion object {
        /** Extra width kept to the right of a lone key, in dp (its margin and a sliver of background). */
        private const val CROP_PADDING_DP = 6f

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
