package org.academy.api.client.gui.state

class UiState<T>(initial: T) {
    internal var version = 0L
        private set
    internal val subscriberCount get() = subscribers.size

    var value: T = initial
        set(v) {
            if (field != v) {
                field = v
                version++
                val snapshot = ArrayList(subscribers)
                for (subscriber in snapshot) subscriber(v)
            }
        }

    private val subscribers: MutableList<(T) -> Unit> = ArrayList()

    fun observe(fn: (T) -> Unit, fireImmediately: Boolean = true): () -> Unit {
        val observer: (T) -> Unit = { fn(it) }
        subscribers.add(observer)
        if (fireImmediately) fn(value)
        return { subscribers.remove(observer) }
    }

    fun dispose() {
        subscribers.clear()
    }
}
