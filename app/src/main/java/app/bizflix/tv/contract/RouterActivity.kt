package app.bizflix.tv.contract

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import app.bizflix.tv.ui.MainActivity
import app.bizflix.tv.ui.SettingsActivity
import app.bizflix.tv.ui.catalog.CatalogActivity
import app.bizflix.tv.ui.details.DetailsActivity
import app.bizflix.tv.ui.live.Channels247Activity
import app.bizflix.tv.ui.live.LiveChannelsActivity
import app.bizflix.tv.ui.live.SportsActivity
import app.bizflix.tv.ui.player.PlayerActivity
import app.bizflix.tv.ui.search.SearchActivity

/**
 * Single exported entry point for the Bizzfy TV launcher. No root / adb needed:
 * `am start -a app.bizflix.tv.OPEN -n app.bizflix.tv/.contract.RouterActivity --es type details ...`
 *
 * The launcher is optional. If it is not installed nothing here runs.
 */
class RouterActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val ok = runCatching { route(intent) }.getOrElse {
                Log.w(TAG, "route failed: $it")
                false
            }
            if (!ok) fallbackToHome()
        }
        finish()
    }

    private fun route(src: Intent?): Boolean {
        if (src == null) return false
        val type = src.getStringExtra(Contract.EXTRA_TYPE) ?: Contract.TYPE_HOME
        when (type) {
            Contract.TYPE_DETAILS -> {
                val out = newIntent(DetailsActivity::class.java)
                out.putExtra("tmdb_id", intOf(src, Contract.EXTRA_TMDB_ID, "tmdb_id", -1))
                out.putExtra("name", src.getStringExtra(Contract.EXTRA_TITLE)
                    ?: src.getStringExtra("name") ?: "Title")
                out.putExtra("is_series", boolOf(src, Contract.EXTRA_IS_SERIES, "is_series", false))
                val year = intOf(src, Contract.EXTRA_YEAR, "year", 0)
                if (year > 0) out.putExtra("year", year)
                src.getStringExtra(Contract.EXTRA_POSTER)?.let { out.putExtra("poster", it) }
                src.getStringExtra(Contract.EXTRA_BACKDROP)?.let { out.putExtra("backdrop", it) }
                src.getStringExtra(Contract.EXTRA_OVERVIEW)?.let { out.putExtra("overview", it) }
                val vote = runCatching { src.getDoubleExtra(Contract.EXTRA_VOTE, 0.0) }.getOrDefault(0.0)
                if (vote > 0.0) out.putExtra("vote", vote)
                startActivity(out)
            }

            Contract.TYPE_PLAYER -> {
                val out = newIntent(PlayerActivity::class.java)
                src.extras?.let { out.putExtras(Bundle(it)) }
                if (!out.hasExtra("tmdb_id")) {
                    out.putExtra("tmdb_id", intOf(src, Contract.EXTRA_TMDB_ID, "tmdb_id", -1))
                }
                if (!out.hasExtra("name")) {
                    out.putExtra("name", src.getStringExtra(Contract.EXTRA_TITLE) ?: "")
                }
                if (!out.hasExtra("is_series")) {
                    out.putExtra("is_series", boolOf(src, Contract.EXTRA_IS_SERIES, "is_series", false))
                }
                if (!out.hasExtra("season") && src.hasExtra(Contract.EXTRA_SEASON)) {
                    out.putExtra("season", src.getIntExtra(Contract.EXTRA_SEASON, 1))
                }
                if (!out.hasExtra("episode") && src.hasExtra(Contract.EXTRA_EPISODE)) {
                    out.putExtra("episode", src.getIntExtra(Contract.EXTRA_EPISODE, 1))
                }
                if (!out.hasExtra("positionMs") && src.hasExtra(Contract.EXTRA_POSITION_MS)) {
                    out.putExtra("positionMs", src.getLongExtra(Contract.EXTRA_POSITION_MS, -1L))
                }
                startActivity(out)
            }

            Contract.TYPE_SEARCH -> {
                val out = newIntent(SearchActivity::class.java)
                src.getStringExtra(Contract.EXTRA_QUERY)?.let { out.putExtra("query", it) }
                startActivity(out)
            }

            Contract.TYPE_CATALOG -> {
                val out = newIntent(CatalogActivity::class.java)
                val tab = src.getStringExtra(Contract.EXTRA_TAB) ?: "movies"
                out.putExtra("type", if (tab == "tv" || tab == "series") "tv" else "movie")
                startActivity(out)
            }

            Contract.TYPE_SPORTS -> {
                val out = newIntent(SportsActivity::class.java)
                out.putExtra("mode", src.getStringExtra(Contract.EXTRA_MODE) ?: "LIVE_SPORTS")
                startActivity(out)
            }

            Contract.TYPE_LIVE -> {
                val out = newIntent(LiveChannelsActivity::class.java)
                src.extras?.let { out.putExtras(Bundle(it)) }
                startActivity(out)
            }

            Contract.TYPE_CHANNELS247 -> {
                val out = newIntent(Channels247Activity::class.java)
                src.extras?.let { out.putExtras(Bundle(it)) }
                startActivity(out)
            }

            Contract.TYPE_SETTINGS -> startActivity(newIntent(SettingsActivity::class.java))

            Contract.TYPE_HOME, Contract.TYPE_CONTINUE, Contract.TYPE_MYLIST -> {
                val out = newIntent(MainActivity::class.java)
                if (type != Contract.TYPE_HOME) out.putExtra("openRow", type)
                startActivity(out)
            }

            else -> return false
        }
        return true
    }

    private fun newIntent(target: Class<*>): Intent =
        Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun fallbackToHome() {
        runCatching { startActivity(newIntent(MainActivity::class.java)) }
    }

    private fun intOf(src: Intent, primary: String, alt: String, def: Int): Int = when {
        src.hasExtra(primary) -> src.getIntExtra(primary, def)
        src.hasExtra(alt) -> src.getIntExtra(alt, def)
        else -> def
    }

    private fun boolOf(src: Intent, primary: String, alt: String, def: Boolean): Boolean = when {
        src.hasExtra(primary) -> src.getBooleanExtra(primary, def)
        src.hasExtra(alt) -> src.getBooleanExtra(alt, def)
        else -> def
    }

    companion object {
        private const val TAG = "BizflixRouter"
    }
}
