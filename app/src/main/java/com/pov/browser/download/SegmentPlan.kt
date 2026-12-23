package com.pov.browser.download

/** Bytes `[start, end)` of a file; everything before [pos] is already on disk. */
data class SegmentState(val start: Long, val end: Long, val pos: Long)

/**
 * Splits a file between connections. A connection that runs out of work takes an abandoned segment,
 * or the second half of the largest one still in progress, so one slow connection cannot hold up the end.
 */
class SegmentPlan(segments: List<SegmentState>) {
    class Segment internal constructor(val start: Long, end: Long, pos: Long) {
        @Volatile var end: Long = end
            internal set

        @Volatile var pos: Long = pos
            internal set
        internal var owned = false
        val remaining: Long get() = end - pos
    }

    private val segments = segments.map { Segment(it.start, it.end, it.pos) }.toMutableList()

    val downloaded: Long
        @Synchronized get() = segments.sumOf { it.pos - it.start }

    val isComplete: Boolean
        @Synchronized get() = segments.all { it.remaining <= 0 }

    @Synchronized
    fun snapshot(): List<SegmentState> = segments.map { SegmentState(it.start, it.end, it.pos) }

    @Synchronized
    fun claim(): Segment? {
        segments.firstOrNull { !it.owned && it.remaining > 0 }?.let {
            it.owned = true
            return it
        }
        val largest = segments.maxByOrNull { it.remaining } ?: return null
        if (largest.end == UNKNOWN_END || largest.remaining < 2 * MIN_SPLIT) return null
        // The owner may be writing a buffer right now; MIN_SPLIT keeps the midpoint far beyond it.
        val middle = largest.pos + largest.remaining / 2
        val half = Segment(middle, largest.end, middle).also { it.owned = true }
        largest.end = middle
        segments.add(half)
        return half
    }

    @Synchronized
    fun release(segment: Segment) {
        segment.owned = false
    }

    /** How many of [size] bytes just read still belong to [segment]. */
    @Synchronized
    fun accept(segment: Segment, size: Int): Int = minOf(size.toLong(), segment.remaining).toInt()

    @Synchronized
    fun advance(segment: Segment, size: Int) {
        segment.pos += size
    }

    /** Ends a segment of unknown length at the last byte received. */
    @Synchronized
    fun finishUnknown(segment: Segment) {
        segment.end = segment.pos
    }

    companion object {
        const val MIN_SPLIT = 1L shl 20
        const val UNKNOWN_END = Long.MAX_VALUE

        fun whole(total: Long) =
            SegmentPlan(listOf(SegmentState(0, if (total >= 0) total else UNKNOWN_END, 0)))
    }
}
