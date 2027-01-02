package org.academy.internal.client.gui

internal class UiFailures {
    private var first: Throwable? = null

    fun attempt(action: Runnable) {
        try {
            action.run()
        } catch (failure: Throwable) {
            val previous = first
            if (previous == null) first = failure
            else if (previous !== failure) previous.addSuppressed(failure)
        }
    }

    fun throwIfAny() {
        first?.let { throw it }
    }
}
