package com.aditya.universallivecapsule.engine

/**
 * Thread-safe allocator assigning stable 1-based slot numbers (#01, #02, #03...)
 * to simultaneous downloads/uploads/installs so concurrent transfers never mix slots.
 */
class DownloadSlotAllocator {

    private val lock = Any()
    private val keyToSlot = LinkedHashMap<String, Int>()
    private val usedSlots = HashSet<Int>()

    fun getOrAssignSlot(stableKey: String): Int = synchronized(lock) {
        keyToSlot[stableKey]?.let { return it }
        var candidate = 1
        while (usedSlots.contains(candidate)) {
            candidate++
        }
        keyToSlot[stableKey] = candidate
        usedSlots.add(candidate)
        candidate
    }

    fun releaseSlot(stableKey: String) = synchronized(lock) {
        val removed = keyToSlot.remove(stableKey)
        if (removed != null) {
            usedSlots.remove(removed)
        }
    }

    fun activeCount(): Int = synchronized(lock) { keyToSlot.size }
}
