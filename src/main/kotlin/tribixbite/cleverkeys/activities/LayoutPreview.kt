package tribixbite.cleverkeys

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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

/** A preview of [xml] for [target], drawn by the real keyboard renderer in the user's own theme. */
@Composable
fun LayoutPreview(xml: String, target: PreviewTarget, maxHeight: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val built = remember(xml, target) { runCatching { buildPreviewKeyboard(context, xml, target) } }
    val keyboard = built.getOrNull()
    if (keyboard != null) {
        AndroidView(
            factory = { ctx -> LayoutPreviewView(ctx) },
            update = { view -> view.show(keyboard) },
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight),
        )
    } else {
        Text(
            text = stringResource(R.string.layout_visual_preview_error, built.exceptionOrNull()?.message ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

private fun buildPreviewKeyboard(context: Context, xml: String, target: PreviewTarget): KeyboardData =
    when (target) {
        PreviewTarget.Board -> {
            LayoutPreviewView.ensureRendererData(context)
            val layout = KeyboardData.load_string_exn(xml)
            try {
                LayoutModifier.modify_layout(layout)
            } catch (e: RuntimeException) {
                layout
            }
        }
        is PreviewTarget.Row -> KeyboardData.load_string_exn(LayoutSubkeyXml.rowPreviewXml(xml, target.row))
        is PreviewTarget.Key -> KeyboardData.load_string_exn(LayoutSubkeyXml.keyPreviewXml(xml, target.row, target.key))
    }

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

    fun show(keyboard: KeyboardData) {
        if (keyboard === shown) return
        shown = keyboard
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
        val availableWidth = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            naturalWidth
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        val maxHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }
        scale = min(1f, min(availableWidth.toFloat() / naturalWidth, maxHeight.toFloat() / naturalHeight))
        setMeasuredDimension(availableWidth, ceil(naturalHeight * scale).toInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val naturalWidth = keyboardView.measuredWidth
        val left = ((width - naturalWidth * scale) / 2f).toInt()
        keyboardView.pivotX = 0f
        keyboardView.pivotY = 0f
        keyboardView.scaleX = scale
        keyboardView.scaleY = scale
        keyboardView.layout(left, 0, left + naturalWidth, keyboardView.measuredHeight)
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
