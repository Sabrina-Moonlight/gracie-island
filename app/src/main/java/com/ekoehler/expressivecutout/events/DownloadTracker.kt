package com.ekoehler.expressivecutout.events

/**
 * The downloads running right now, keyed by their notification. The island has room for a single
 * download pill, so several at once are summed up into one: how many there are and their average
 * progress. Plain Kotlin, not thread-safe: the listener drives it from the main thread.
 */
class DownloadTracker {

    /** One running download; [percent] is null while its size is unknown. */
    data class Active(val packageName: String, val fileName: String?, val percent: Int?)

    /** What the pill shows: [fileName] is only given when a single download is running. */
    data class Summary(val count: Int, val packageName: String, val fileName: String?, val percent: Int?)

    private val active = LinkedHashMap<String, Active>()

    fun put(key: String, download: Active) {
        active[key] = download
    }

    /** Forgets [key], returning whether it was running. */
    fun remove(key: String): Boolean = active.remove(key) != null

    fun clear() = active.clear()

    /**
     * True when the pill went from the loading ring ([previous] with no percentage, or still at zero)
     * straight to done: no full ring should be left on it then.
     */
    fun jumpedToDone(previous: Summary?, now: Summary): Boolean =
        previous != null && (previous.percent ?: 0) == 0 && now.percent == 100

    /** The running downloads as one, or null when there are none. */
    fun summary(): Summary? {
        val first = active.values.firstOrNull() ?: return null
        val known = active.values.mapNotNull { it.percent }
        return Summary(
            count = active.size,
            packageName = first.packageName,
            fileName = first.fileName.takeIf { active.size == 1 },
            percent = if (known.isEmpty()) null else known.sum() / known.size,
        )
    }
}
