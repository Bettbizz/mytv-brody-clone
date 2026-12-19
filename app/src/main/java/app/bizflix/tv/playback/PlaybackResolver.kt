package app.bizflix.tv.playback

import app.bizflix.tv.sources.SourceHealth
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Walks the provider chain in order and returns the first non-empty result. Results are cached
 * briefly per title/episode so re-opening the player does not redo the network work.
 *
 * Native providers are tried first and stop at the first non-empty answer (the player probes the
 * returned links before playing). Embed providers are exposed as an ordered chain because only
 * the player's hidden WebView can verify their pages by sniffing the real playlist.
 *
 * Providers with consecutive failures are demoted for 10 minutes via [SourceHealth].
 */
class PlaybackResolver(
    private val providers: List<PlaybackProvider> = ProviderRegistry.providers,
    private val cacheTtlMs: Long = 20 * 60_000L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry(val at: Long, val candidates: List<StreamCandidate>)

    private val cache = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > 24
    }

    fun cached(request: ResolveRequest): List<StreamCandidate>? {
        val e = synchronized(cache) { cache[request.key] } ?: return null
        if (clock() - e.at > cacheTtlMs) {
            synchronized(cache) { cache.remove(request.key) }
            return null
        }
        return e.candidates
    }

    fun invalidate(request: ResolveRequest) {
        synchronized(cache) { cache.remove(request.key) }
    }

    /** Provider ids in try order, with cool-down (recently failing) providers pushed to the end. */
    fun orderedIds(filter: Set<String>? = null): List<PlaybackProvider> =
        providers
            .filter { filter == null || it.id in filter }
            .sortedWith(compareBy<PlaybackProvider> { if (SourceHealth.isCoolingDown(it.id)) 1 else 0 })

    /** True when any embed provider could be tried for this request/filter. */
    fun hasEmbed(filter: Set<String>? = null): Boolean = orderedIds(filter).any { !it.native }

    /**
     * Try native providers in order and stop at the first non-empty answer.
     * @param onAttempt called with the provider id before each try (for a "Trying source." hint)
     */
    suspend fun resolveNative(
        request: ResolveRequest,
        providerFilter: Set<String>? = null,
        onAttempt: (PlaybackProvider) -> Unit = {}
    ): List<StreamCandidate> {
        cached(request)?.let { return it }

        for (provider in orderedIds(providerFilter).filter { it.native }) {
            onAttempt(provider)
            val started = clock()
            val found = withTimeoutOrNull(provider.timeoutMs) {
                runCatching { provider.resolve(request) }.getOrNull()
            }.orEmpty()
            if (found.isNotEmpty()) {
                SourceHealth.success(provider.id, clock() - started)
                synchronized(cache) { cache[request.key] = Entry(clock(), found) }
                return found
            }
            SourceHealth.failure(provider.id)
        }
        return emptyList()
    }

    /** Embed providers in try order (cool-down providers last). */
    fun embedChain(providerFilter: Set<String>? = null): List<PlaybackProvider> =
        orderedIds(providerFilter).filter { !it.native }

    /** Ask one embed provider for its page candidate(s). */
    suspend fun resolveEmbedPage(provider: PlaybackProvider, request: ResolveRequest): List<StreamCandidate> {
        val found = withTimeoutOrNull(provider.timeoutMs) {
            runCatching { provider.resolve(request) }.getOrNull()
        }.orEmpty()
        if (found.isEmpty()) SourceHealth.failure(provider.id)
        return found
    }

    fun reportEmbedResult(provider: PlaybackProvider, ok: Boolean, elapsedMs: Long = 0) {
        if (ok) SourceHealth.success(provider.id, elapsedMs) else SourceHealth.failure(provider.id)
    }

    /**
     * One-call convenience: native providers first; if none answered, returns every embed page
     * candidate in order (unverified, for the sniffer). The result is only cached when a native
     * provider won.
     */
    suspend fun resolve(
        request: ResolveRequest,
        providerFilter: Set<String>? = null,
        onAttempt: (PlaybackProvider) -> Unit = {}
    ): List<StreamCandidate> {
        val native = resolveNative(request, providerFilter, onAttempt)
        if (native.isNotEmpty()) return native
        val pages = ArrayList<StreamCandidate>()
        for (provider in embedChain(providerFilter)) {
            onAttempt(provider)
            pages += resolveEmbedPage(provider, request)
        }
        return pages
    }
}
