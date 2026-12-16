package app.bizflix.tv.ui.player

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Segment-level retry policy for flaky free sports providers.
 *
 * cdnlivetv (the source behind the Sky Sports / UK sports pack) slides its live playlist normally
 * while answering a large share of the *segment* requests with HTTP 503 — measured at roughly one
 * in two on a busy Sky channel. ExoPlayer's stock policy gives up after three attempts, so the
 * playlist keeps advancing but no picture arrives and the viewer sees a frozen frame.
 *
 * Retrying more often, with a short capped backoff, converts most of those 503s into a sub-second
 * stutter instead of a stall. Errors that can never succeed with the same URL (auth expired,
 * gone, legal block) are still surfaced immediately so the player can fail over or error out
 * quickly rather than sitting on a dead link for a minute.
 */
class TolerantLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = RETRIES

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val code = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        if (code != null && !isWorthRetrying(code)) return C.TIME_UNSET
        // 1.2s, 2.4s, then flat 3.6s: enough to ride out a CDN hiccup, short enough that a truly
        // dead source hands control back to the stall watchdog within a few seconds.
        return (1_200L * loadErrorInfo.errorCount).coerceAtMost(3_600L)
    }

    private fun isWorthRetrying(code: Int): Boolean = when (code) {
        // Transient: server busy, gateway/CDN error, throttling.
        408, 425, 429, 500, 502, 503, 504 -> true
        else -> code in 200..399
    }

    companion object {
        /**
         * Total attempts are RETRIES + 1. Against a 50% per-request failure rate, six retries take
         * the chance of a hard segment failure from ~12% (stock) to ~0.2%.
         */
        const val RETRIES = 6
    }
}
