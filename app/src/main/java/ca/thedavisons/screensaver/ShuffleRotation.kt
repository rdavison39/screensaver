package ca.thedavisons.screensaver

import kotlin.random.Random

internal data class ShuffleProgress(val used: Set<String>, val lastFrame: List<String>, val cycle: Int = 1)

internal interface ShuffleProgressStore {
    fun read(): ShuffleProgress
    fun beginCycle()
    fun record(newlyUsed: Set<String>, frame: List<String>)
}

// One rotation belongs to one source and is used by the dream's main looper.
internal class ShuffleRotation(
    private val store: ShuffleProgressStore,
    private val random: Random = Random.Default,
    saved: ShuffleProgress = store.read()
) {
    private val used = saved.used.toMutableSet()
    private var lastFrame = saved.lastFrame
    private var eligible = emptySet<String>()
    private val remaining = ArrayDeque<String>()
    private val reserved = mutableSetOf<String>()
    private val unsuccessfulAttempts = mutableMapOf<String, Int>()
    private var boundaryFrame = emptyList<String>()
    private var offlineFrame = false
    private var cycle = saved.cycle

    fun diagnostics(): String = "event=shuffle_progress cycle=$cycle eligible=${eligible.size} used=${used.count { it in eligible }} remaining=${remaining.size} reserved=${reserved.count { it !in used }}"
    /** Read-only view of the current cycle number for diagnostics; never alters rotation. */
    val cycleNumber: Int get() = cycle
    /** Read-only current membership check for diagnostics; never alters rotation. */
    fun cycleUsed(asset: String): Boolean = asset in used

    fun reconcile(ids: Collection<String>) {
        val replacement = ids.toSet()
        if (eligible == replacement) return
        eligible = replacement
        unsuccessfulAttempts.keys.retainAll(replacement)
        refill()
    }

    // Read-only lookahead: never reserve or consume shuffle progress.
    fun upcoming(limit: Int): List<String> = remaining.take(limit.coerceAtLeast(0))

    fun nextOffline(candidates: List<String>, primary: Boolean): String? {
        if (primary) {
            if (!offlineFrame) {
                // Resume an interrupted online reservation at the front of the online queue.
                reserved.toList().asReversed().filter { it in eligible && it !in used }.forEach(remaining::addFirst)
            }
            reserved.clear()
            offlineFrame = true
        }
        val available = candidates.filter { it in eligible && it !in reserved }
        val unused = available.firstOrNull { it !in used }
        if (unused != null) {
            reserved.add(unused)
        }
        return unused ?: available.firstOrNull()
    }

    fun isUsed(asset: String): Boolean = asset in used

    fun nextPrimary(): String? {
        if (offlineFrame) {
            offlineFrame = false
            reserved.clear()
            remaining.removeAll { it in used }
        } else finishFrame()
        boundaryFrame = emptyList()
        if (remaining.isEmpty() && eligible.isNotEmpty()) {
            store.beginCycle()
            cycle++
            used.clear()
            unsuccessfulAttempts.clear()
            refill()
            boundaryFrame = lastFrame
        } else if (used.isEmpty()) {
            // An interrupted rollover can leave an empty used set and a saved prior frame.
            boundaryFrame = lastFrame
        }
        return reserve(avoid = boundaryFrame)
    }

    fun nextCompanion(): String? {
        if (boundaryFrame.isNotEmpty() && remaining.size <= boundaryFrame.size &&
            remaining.all { it in boundaryFrame }
        ) return null
        return reserve(avoid = boundaryFrame)
    }

    fun displayed(vararg ids: String) {
        if (ids.any { it !in reserved || it !in eligible }) return
        recordFrame(ids.toList())
    }

    fun displayedOffline(vararg ids: String) {
        if (ids.any { it !in eligible || it !in reserved && it !in used }) return
        recordFrame(ids.toList())
    }

    private fun recordFrame(frame: List<String>) {
        val newlyUsed = frame.filterNot { it in used }.toSet()
        if (newlyUsed.isEmpty()) return
        store.record(newlyUsed, frame)
        used.addAll(newlyUsed)
        lastFrame = frame
    }

    private fun finishFrame() {
        for (id in reserved) {
            if (id !in eligible || id in used) continue
            val attempts = (unsuccessfulAttempts[id] ?: 0) + 1
            unsuccessfulAttempts[id] = attempts
            // A broken image must not strand the rotation after all others have appeared.
            // It remains unused and becomes selectable again in the next cycle.
            if (attempts < ATTEMPTS_PER_CYCLE) remaining.addLast(id)
        }
        reserved.clear()
    }

    private fun refill() {
        remaining.clear()
        remaining.addAll(eligible.filterNot {
            it in used || !offlineFrame && it in reserved || (unsuccessfulAttempts[it] ?: 0) >= ATTEMPTS_PER_CYCLE
        }.shuffled(random))
    }

    private fun reserve(avoid: List<String>): String? {
        if (remaining.isEmpty()) return null
        // At most the two assets from the prior frame can be moved aside.
        val deferred = mutableListOf<String>()
        while (remaining.size > 1 && remaining.first() in avoid) {
            deferred.add(remaining.removeFirst())
        }
        val id = remaining.removeFirst()
        for (old in deferred.asReversed()) remaining.addFirst(old)
        reserved.add(id)
        return id
    }

    private companion object {
        const val ATTEMPTS_PER_CYCLE = 2
    }
}
