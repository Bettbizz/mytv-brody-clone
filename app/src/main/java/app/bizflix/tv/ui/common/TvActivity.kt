package app.bizflix.tv.ui.common

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity

/**
 * Fixed-rate D-pad navigation for slow TV hardware.
 *
 * Holding a direction key makes Android emit a burst of ACTION_DOWN repeats (often 20/s). Compose
 * turns every repeat into a focus move and animates the list towards the new item, so the focused
 * tile outruns the viewport: lists "jump several steps", appear to stall while composing, and
 * overshoot the row you aimed at.
 *
 * Dropping repeats faster than [minIntervalMs] keeps the cursor and the viewport in step. A held
 * key still scrolls continuously, just at a rate the TV can actually paint, and it lands where you
 * let go instead of skating past it.
 */
open class TvActivity : ComponentActivity() {

    private var lastDirectionAt = 0L

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isDirection(event.keyCode)) {
            // Brody's TV ignores the auto-repeat burst as well: one press = one step. Its dex filters
            // `getRepeatCount()` before moving focus, and this does the same plus a small debounce for
            // remotes that emit a couple of "first" downs for a single press.
            if (event.action != KeyEvent.ACTION_DOWN) return true
            if (event.repeatCount > 0) return true
            val now = SystemClock.uptimeMillis()
            if (now - lastDirectionAt < MIN_INTERVAL_MS) return true
            lastDirectionAt = now
        }
        return super.dispatchKeyEvent(event)
    }

    private fun isDirection(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_PAGE_UP,
        KeyEvent.KEYCODE_PAGE_DOWN,
        KeyEvent.KEYCODE_MOVE_HOME,
        KeyEvent.KEYCODE_MOVE_END -> true
        else -> false
    }

    private companion object {
        const val MIN_INTERVAL_MS = 110L
    }
}
