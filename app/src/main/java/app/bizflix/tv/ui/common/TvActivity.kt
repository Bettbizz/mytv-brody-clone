package app.bizflix.tv.ui.common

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
 * A physical press is admitted once. Held-key repeats are admitted only after a deliberate hold
 * delay and at a slower fixed rate, so Android's burst of repeats cannot outrun Compose's focus
 * and LazyRow layout on the 1 GB TV.
 */
open class TvActivity : ComponentActivity() {

    private val heldDirections = HashSet<Int>()
    private val firstRepeatAt = HashMap<Int, Long>()
    private val lastRepeatAt = HashMap<Int, Long>()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isDirection(event.keyCode)) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    val now = android.os.SystemClock.uptimeMillis()
                    val code = event.keyCode
                    if (heldDirections.add(code)) {
                        // The initial DOWN is exactly one navigation step.
                        firstRepeatAt[code] = now + INITIAL_REPEAT_DELAY_MS
                        lastRepeatAt[code] = now
                    } else {
                        // Android sends repeated DOWN events while held. Do not let them through
                        // until a deliberate hold, then admit them at the paint-safe rate.
                        val repeatReady = now >= (firstRepeatAt[code] ?: Long.MAX_VALUE) &&
                            now - (lastRepeatAt[code] ?: 0L) >= REPEAT_INTERVAL_MS
                        if (!repeatReady) return true
                        lastRepeatAt[code] = now
                    }
                }
                KeyEvent.ACTION_UP -> {
                    heldDirections.remove(event.keyCode)
                    firstRepeatAt.remove(event.keyCode)
                    lastRepeatAt.remove(event.keyCode)
                }
                else -> return true
            }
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
        // The old 110 ms gate still allowed roughly nine focus moves per second. The TV can
        // visibly process about five without the row trailing behind the focus target.
        const val INITIAL_REPEAT_DELAY_MS = 360L
        const val REPEAT_INTERVAL_MS = 190L
    }
}
