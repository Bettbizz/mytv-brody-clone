package app.bizzflix.tv.channels

/**
 * 24/7 channel scheduler — same epoch math as Brody's TV (gx.java arithmetic).
 * Fully local: everyone sees the same film at the same point, no server needed.
 */
object ClockScheduler {

    data class Schedule(
        val nowIndex: Int,
        val nextIndex: Int,
        val progressMs: Long,
        val durationMs: Long
    )

    /** Brody's epoch: 2020-01-01 00:00:00 UTC */
    private const val EPOCH_MS = 1577836800000L

    /**
     * Given a list of nominal runtimes (in minutes), compute the current schedule.
     * Returns the index of the currently playing item, the next item, and progress.
     */
    fun schedule(runtimes: List<Int>): Schedule {
        if (runtimes.isEmpty()) {
            return Schedule(0, 0, 0, 0)
        }
        val totalMinutes = runtimes.sum()
        val totalMs = totalMinutes * 60_000L
        val now = System.currentTimeMillis()
        val elapsedSinceEpoch = now - EPOCH_MS
        val positionMs = (elapsedSinceEpoch % totalMs + totalMs) % totalMs

        var accumulatedMs = 0L
        var nowIndex = 0
        for (i in runtimes.indices) {
            val itemMs = runtimes[i] * 60_000L
            if (positionMs < accumulatedMs + itemMs) {
                nowIndex = i
                break
            }
            accumulatedMs += itemMs
        }
        val nextIndex = (nowIndex + 1) % runtimes.size
        val progressMs = positionMs - accumulatedMs
        val durationMs = runtimes[nowIndex] * 60_000L
        return Schedule(nowIndex, nextIndex, progressMs, durationMs)
    }

    fun progressPercent(schedule: Schedule, currentRuntimeMinutes: Int): Int {
        if (currentRuntimeMinutes <= 0) return 0
        val totalMs = currentRuntimeMinutes * 60_000L
        return ((schedule.progressMs * 100) / totalMs).toInt()
    }
}