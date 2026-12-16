package app.bizflix.tv.ui.common

import android.view.KeyEvent
import androidx.activity.ComponentActivity

/**
 * Fixed-rate D-pad navigation for the slow TV. This guard intentionally does not call
 * FocusRequester on LazyRow children: those children may not be attached while Compose is
 * extending the row, and doing so crashes focus traversal on this device.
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
                        firstRepeatAt[code] = now + INITIAL_REPEAT_DELAY_MS
                        lastRepeatAt[code] = now
                    } else {
                        val ready = now >= (firstRepeatAt[code] ?: Long.MAX_VALUE) &&
                            now - (lastRepeatAt[code] ?: 0L) >= REPEAT_INTERVAL_MS
                        if (!ready) return true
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

    private fun isDirection(code: Int) = code == KeyEvent.KEYCODE_DPAD_UP ||
        code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_LEFT ||
        code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_PAGE_UP ||
        code == KeyEvent.KEYCODE_PAGE_DOWN || code == KeyEvent.KEYCODE_MOVE_HOME ||
        code == KeyEvent.KEYCODE_MOVE_END

    private companion object {
        const val INITIAL_REPEAT_DELAY_MS = 360L
        const val REPEAT_INTERVAL_MS = 190L
    }
}
