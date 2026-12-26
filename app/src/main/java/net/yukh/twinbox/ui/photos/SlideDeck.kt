package net.yukh.twinbox.ui.photos

import kotlin.random.Random

/** Generate a whole round at once. Prefetching may look ahead but never consumes a frame. */
internal class SlideDeck<T>(
    files: List<T>, start: T?, private val shuffle: Boolean, private val loop: Boolean,
    private val random: Random = Random.Default,
) {
    private val source = files.distinct()
    private var round = if (shuffle) {
        val others = source.filterNot { it == start }.shuffled(random)
        if (start in source) listOf(source.first { it == start }) + others else others
    } else source
    private var upcoming: List<T>? = null
    private var previous: List<T>? = null
    private val failed = mutableSetOf<T>()
    private var index = round.indexOf(start).coerceAtLeast(0)
    private val visited = linkedSetOf<T>().apply { round.getOrNull(index)?.let { add(it) } }
    val current get() = round.getOrNull(index)
    val position get() = index + 1
    val size get() = source.size

    /** Change the remaining order without fetching the folders again or losing the current slide. */
    fun reordered(shuffled: Boolean, anchor: T? = current, repeatAll: Boolean = loop): SlideDeck<T> {
        val updated = SlideDeck(source, anchor, shuffled, repeatAll, random)
        updated.failed.addAll(failed)
        updated.visited.clear()
        updated.visited.addAll(visited)
        if (anchor != null) updated.visited.add(anchor)
        updated.previous = previous
        if (shuffle == shuffled && anchor == current) {
            updated.round = round
            updated.index = index
            updated.upcoming = upcoming
        } else {
            val history = updated.visited.filterNot { it == anchor } + listOfNotNull(anchor)
            val remaining = source.filterNot { it in updated.visited }
            updated.round = history + if (shuffled) remaining.shuffled(random) else remaining
            updated.index = (history.size - 1).coerceAtLeast(0)
        }
        return updated
    }

    fun reject(file: T) { failed.add(file) }

    fun next(direction: Int = 1, commit: Boolean = false): T? {
        if (failed.size == size) return null
        var crossed = false
        var candidates = round
        var i = index
        repeat(size * 2) {
            i += direction
            if (i !in candidates.indices) {
                if (!loop) return null
                crossed = true
                candidates = when {
                    direction < 0 -> previous ?: round
                    !shuffle -> source
                    else -> upcoming ?: source.shuffled(random).toMutableList().also { list ->
                        val other = list.indexOfFirst { it != current && it !in failed }
                        if (other > 0 && list.firstOrNull { it !in failed } == current)
                            java.util.Collections.swap(list, 0, other)
                        upcoming = list
                    }
                }
                i = if (direction > 0) 0 else candidates.lastIndex
            }
            val file = candidates[i]
            if (file !in failed) {
                if (commit) {
                    if (crossed) {
                        if (direction > 0) { previous = round; upcoming = null }
                        else { upcoming = round; previous = null }
                        round = candidates
                        visited.clear()
                    }
                    visited.add(file)
                    index = i
                }
                return file
            }
        }
        return null
    }
}
