package app.bizflix.tv.ui.common

import androidx.activity.ComponentActivity

/**
 * Common base for TV activities. Browse rows implement acknowledged navigation locally: a
 * directional event is consumed, the exact next tile is requested, and the row accepts another
 * event only after that tile reports focus. Keeping this class transparent is important because
 * the remote emits separate DOWN/UP pulses even while a button is held; an activity-level timer
 * cannot tell a real press from a repeat or know whether Compose has finished moving.
 */
open class TvActivity : ComponentActivity() {
}
