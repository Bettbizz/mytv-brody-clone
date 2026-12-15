package app.bizflix.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Which Live TV groups and channels the viewer keeps (Settings -> "Channel groups").
 *
 * Everything is ON by default, so what gets stored is the OFF set: a group or channel that shows
 * up in an updated playlist appears straight away instead of needing a tick in Settings first.
 *
 * Groups are keyed `provider|group` because the same group name ("SPORTS") exists in several
 * playlists; single channels are keyed `provider|name` (names survive playlist reordering, indices
 * do not).
 */
object ChannelFilter {

    private const val KEY_GROUPS = "channels_off_groups"
    private const val KEY_ITEMS = "channels_off_items"

    /** Bumped on every change so screens recompose and the channel list reloads. */
    var version by mutableStateOf(0)
        private set

    private fun readOff(key: String): MutableSet<String> =
        HashSet(Library.prefsRef().getStringSet(key, emptySet()).orEmpty())

    private fun writeOff(key: String, value: Set<String>) {
        Library.prefsRef().edit().putStringSet(key, HashSet(value)).apply()
        version++
    }

    // ------------------------------------------------------------------ groups

    /** The full key for a folder: provider + group name. */
    fun groupKey(provider: String, group: String?) = "$provider|${group.orEmpty()}"

    /** True when the group is kept. Blank group names have nothing to hide, so they are always on. */
    fun isGroupOn(provider: String, group: String?): Boolean {
        if (group.isNullOrBlank()) return true
        return groupKey(provider, group) !in offGroups()
    }

    fun setGroup(provider: String, group: String, on: Boolean) {
        if (group.isBlank()) return
        val key = groupKey(provider, group)
        val off = offGroups()
        if (on) off.remove(key) else off.add(key)
        writeOff(KEY_GROUPS, off)
    }

    /** Groups the viewer switched off, as `provider|group` keys. */
    fun offGroups(): MutableSet<String> = readOff(KEY_GROUPS)

    // ------------------------------------------------------------------ single channels

    fun channelKey(provider: String, name: String) = "$provider|$name"

    /** True when the channel itself is kept and its group is on. */
    fun isChannelOn(provider: String, name: String, group: String?): Boolean =
        isGroupOn(provider, group) && channelKey(provider, name) !in offItems()

    fun isChannelTicked(provider: String, name: String, group: String?): Boolean =
        isGroupOn(provider, group) && channelKey(provider, name) !in offItems()

    fun setChannel(provider: String, name: String, on: Boolean) {
        val key = channelKey(provider, name)
        val off = offItems()
        if (on) off.remove(key) else off.add(key)
        writeOff(KEY_ITEMS, off)
    }

    fun offItems(): MutableSet<String> = readOff(KEY_ITEMS)

    // ------------------------------------------------------------------ bulk

    /** Untick everything the app knows about. */
    fun setAllOff(groups: Collection<Pair<String, String>>, channels: Collection<Triple<String, String, String?>>) {
        writeOff(KEY_GROUPS, groups.map { groupKey(it.first, it.second) }.toSet())
        // A group that is off already hides its channels, so only the ungrouped ones need an entry.
        writeOff(KEY_ITEMS, channels.filter { it.third.isNullOrBlank() }.map { channelKey(it.first, it.second) }.toSet())
    }

    /** Back to all-on (the default). */
    fun reset() {
        writeOff(KEY_GROUPS, emptySet())
        writeOff(KEY_ITEMS, emptySet())
    }

    /** Same as [reset]: "All" in the UI is simply an empty off-set. */
    fun setAllOn() = reset()

    // ------------------------------------------------------------------ ordering

    /**
     * Sports folders lead with the leagues the owner watches, everything else keeps playlist order.
     * Compared as a prefix so "SKY SPORTS F1" still sorts inside the SKY SPORTS block.
     */
    private val GROUP_ORDER = listOf("SKY SPORTS", "TNT SPORTS", "BEIN SPORTS")

    fun groupRank(group: String?): Int {
        val g = group.orEmpty().uppercase()
        // Blank/unknown groups share the last rank, so a stable sort leaves them in playlist order.
        if (g.isBlank()) return GROUP_ORDER.size
        val i = GROUP_ORDER.indexOfFirst { g.startsWith(it) }
        return if (i < 0) GROUP_ORDER.size else i
    }
}
