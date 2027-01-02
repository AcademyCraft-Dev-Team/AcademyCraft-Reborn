package org.academy.api.client.gui.render

internal class ItemAtlasSlots<K>(columns: Int, rows: Int) {
    enum class SlotState { EMPTY, READY, STALE }

    class Slot(val index: Int, val state: SlotState)

    private val capacity = columns * rows
    private val used = LinkedHashMap<K, Int>()
    private val free = ArrayDeque<Int>()
    private val animated = HashSet<K>()
    private val recent = HashSet<K>()
    private var next = 0

    fun freeSlotCount() = capacity - used.size
    fun usedSlotKeys(): Set<K> = used.keys

    fun hasSpaceForAll(keys: Set<K>) = keys.count { it !in used } <= freeSlotCount()

    fun reclaimSpaceFor(keys: Set<K>): Boolean {
        val stale = used.keys.filter { it !in keys && it !in recent }
        stale.forEach(::release)
        recent.clear()
        return hasSpaceForAll(keys)
    }

    fun getOrAllocate(key: K, updateEveryFrame: Boolean): Slot? {
        val cached = used[key]
        if (cached != null) {
            recent += key
            if (updateEveryFrame) animated += key
            return Slot(cached, SlotState.READY)
        }
        if (used.size == capacity) return null
        val index = free.removeFirstOrNull()
        val slot = if (index != null) Slot(index, SlotState.STALE) else Slot(next++, SlotState.EMPTY)
        used[key] = slot.index
        recent += key
        if (updateEveryFrame) animated += key
        return slot
    }

    private fun release(key: K) {
        used.remove(key)?.let(free::addLast)
        recent.remove(key)
    }

    fun endFrame() {
        animated.forEach(::release)
        animated.clear()
    }
}
