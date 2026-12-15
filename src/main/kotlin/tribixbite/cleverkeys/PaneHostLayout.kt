package tribixbite.cleverkeys

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout

/**
 * Personal addition (not upstream): the container the emoji / clipboard / GIF panes are shown in.
 *
 * A pane replaces the keys while it is open ([KeyboardReceiver.showInPlaceOfKeyboard]), but typing in
 * a pane's search box or in a clipboard entry goes through the keys. So this reports a tap that
 * lands on a text field of the open pane, and the receiver brings the keys back.
 */
class PaneHostLayout(context: Context) : FrameLayout(context) {

    /** A touch that started on a text field of the pane was released (run after the tap is handled). */
    var onTextFieldTouched: (() -> Unit)? = null

    private var gestureOnTextField = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            gestureOnTextField = hasTextFieldAt(this, ev.x, ev.y)
        }
        val handled = super.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_UP -> {
                if (gestureOnTextField) {
                    gestureOnTextField = false
                    // After this event: the tap itself (focus, search mode) must complete before the layout changes.
                    post { onTextFieldTouched?.invoke() }
                }
            }
            MotionEvent.ACTION_CANCEL -> gestureOnTextField = false
        }
        return handled
    }

    /** True when the point ([x], [y]), in [group]'s coordinates, is over a visible [EditText]. */
    private fun hasTextFieldAt(group: ViewGroup, x: Float, y: Float): Boolean {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val childX = x + group.scrollX - child.left
            val childY = y + group.scrollY - child.top
            if (childX < 0f || childY < 0f || childX >= child.width || childY >= child.height) continue
            if (child is EditText) return true
            if (child is ViewGroup && hasTextFieldAt(child, childX, childY)) return true
        }
        return false
    }
}
