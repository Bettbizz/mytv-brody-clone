package app.bizflix.tv.ui.browse

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Parental lock: keeps Bizflix on the Kids section only.
 *
 * Toggle it in Settings -> Kids, or from adb:
 *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_LOCK --ez enabled true
 *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_LOCK --ez enabled false
 */
object KidsLock {
    const val ACTION_DEBUG = "app.bizflix.tv.DEBUG_KIDS_LOCK"
    private const val TAG = "BizflixKids"
    private const val PREFS = "bizflix_kids"
    private const val KEY_LOCK = "kids_lock"
    private const val KEY_PIN = "kids_pin"
    const val DEFAULT_PIN = "1234"

    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        _locked.value = prefs(context).getBoolean(KEY_LOCK, false)
    }

    fun isLocked(context: Context): Boolean = prefs(context).getBoolean(KEY_LOCK, false)

    fun pin(context: Context): String =
        prefs(context).getString(KEY_PIN, DEFAULT_PIN)?.takeIf { it.length == 4 } ?: DEFAULT_PIN

    fun verifyPin(context: Context, input: String): Boolean = input == pin(context)

    fun setLocked(context: Context, locked: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOCK, locked).apply()
        _locked.value = locked
        Log.i(TAG, "kids lock=$locked")
    }

    fun onDebugBroadcast(context: Context, intent: Intent) {
        if (!intent.hasExtra("enabled")) {
            Log.w(TAG, "lock debug ignored: pass --ez enabled true|false")
            return
        }
        setLocked(context, intent.getBooleanExtra("enabled", false))
    }
}
