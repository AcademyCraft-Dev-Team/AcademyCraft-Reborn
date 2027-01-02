package org.academy.internal.client.app.music.ui

import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.state.UiState
import org.academy.api.client.gui.state.bindState
import org.academy.api.client.gui.widget.FillWidget
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AvatarSelectionTest {
    private val revision = UiState(0)
    private val ready = mutableMapOf<String, String>()
    private val pending = mutableSetOf<String>()
    private val started = mutableListOf<String>()
    private val completed = mutableListOf<Pair<String, String>>()
    private var url: String? = "A"

    private fun publish() {
        for ((key, value) in completed) {
            pending.remove(key)
            ready[key] = value
        }
        completed.clear()
        revision.value++
    }

    private fun avatar(log: MutableList<String>): FillWidget {
        val selection = AvatarSelection("icon") { log.add(it) }
        return FillWidget(0).apply {
            bindState(revision) {
                selection.refresh(url) { key ->
                    ready[key] ?: run {
                        if (pending.add(key)) started.add(key)
                        null
                    }
                }
            }
        }
    }

    @Test
    fun `cold completion between roots publishes together and unchanged data does not redraw`() =
        FrameReplay().use { driver ->
            val left = mutableListOf<String>()
            val right = mutableListOf<String>()
            driver.a.addChild("avatar", avatar(left))
            driver.b.addChild("avatar", avatar(right))
            driver.frame(0, between = { completed.add("A" to "red") })
            assertEquals(listOf("A"), started)
            assertEquals(emptyList<String>(), left + right)
            driver.frame(1, before = ::publish)
            publish()
            assertEquals(listOf("red"), left)
            assertEquals(left, right)
            url = "B"
            publish()
            completed.add("B" to "blue")
            publish()
            url = null
            publish()
            assertEquals(listOf("red", "icon", "blue", "icon"), left)
            assertEquals(left, right)
            assertEquals(listOf("A", "B"), started)
        }

    @Test
    fun `late old image and retry cannot write after detach`() = FrameReplay().use { driver ->
        val writes = mutableListOf<String>()
        val child = avatar(writes)
        driver.a.addChild("avatar", child)
        url = "B"
        publish()
        pending.remove("B")
        publish()
        assertEquals(listOf("A", "B", "B"), started)
        driver.a.removeChild("avatar")
        completed.add("B" to "blue")
        publish()
        assertEquals(emptyList<String>(), writes)
        driver.b.addChild("avatar", child)
        completed.add("A" to "red")
        publish()
        assertEquals(listOf("blue"), writes)
        assertEquals(1, revision.subscriberCount)
    }
}
