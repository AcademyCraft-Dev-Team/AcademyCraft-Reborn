package org.academy.internal.client.hud

import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.internal.client.hud.HudLayer
import org.academy.internal.client.hud.HudLayers
import org.academy.internal.client.hud.HudPlacement
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class HudLayerHostTest {
    private open class Layer(private val name: String) : HudLayer {
        private val tree = FrameLayoutWidget()
        var starts = 0
        var removals = 0

        override fun id() = name
        override fun root() = tree
        override fun initMain() {
            assertFalse(tree.isAttached())
            starts++
        }

        override fun onRemoved() {
            assertFalse(tree.isAttached())
            removals++
        }
    }

    @Test
    fun `a frame keeps its layer order and the host owns mount and removal`() {
        val a = Layer("test_a")
        val b = Layer("test_b")
        val host = HudLayerHost()
        val before = HudLayers.registered()
        try {
            HudLayers.register(a)
            HudLayers.register(a)
            HudLayers.register(b)
            assertThrows<IllegalArgumentException> { HudLayers.register(Layer(a.id())) }
            val frame = HudLayers.registered()
            assertEquals(before + a + b, frame)
            assertThrows<UnsupportedOperationException> { (frame as MutableList).remove(a) }
            host.sync()
            host.sync()
            assertTrue(a.root().isAttached() && b.root().isAttached())
            HudLayers.unregister(a)
            assertSame(frame, host.installed)
            assertTrue(a.root().isAttached())
            host.sync()
            assertFalse(a.root().isAttached())
            assertTrue(b.root().isAttached())
            assertEquals(1, b.starts)
            val replacement = Layer(a.id())
            HudLayers.register(replacement)
            try {
                host.sync()
            } finally {
                HudLayers.unregister(replacement)
            }
            assertEquals(1, replacement.starts)
            assertEquals(1, a.removals)
            host.close()
            host.close()
            assertEquals(1, replacement.removals)
            assertEquals(1, b.removals)
        } finally {
            host.close()
            HudLayers.unregister(a)
            HudLayers.unregister(b)
        }
        assertEquals(before, HudLayers.registered())
    }

    @Test
    fun `HUD layer can unregister during extraction without changing this frame`() {
        lateinit var overlay: HudLayer
        val widget = object : FrameLayoutWidget() {
            override fun render(context: Canvas) {
                HudLayers.unregister(overlay)
            }
        }
        overlay = object : HudLayer {
            override fun id() = "test_raw"
            override fun root() = widget
        }
        try {
            HudLayers.register(overlay)
            assertThrows<IllegalArgumentException> { HudLayers.register(overlay, HudPlacement.AFTER_HOTBAR) }
            assertTrue(overlay in HudLayers.registered())
            HudLayerHost().use { host ->
                host.sync()
                val frame = host.installed
                val root = frame.single { it === overlay }.root()
                assertTrue(root.isAttached())
                Canvas().drawWidget(root)
                assertSame(frame, host.installed)
                assertTrue(overlay in host.installed)
                assertFalse(overlay in HudLayers.registered())
                host.sync()
                assertFalse(overlay in host.installed)
                assertFalse(root.isAttached())
            }
        } finally {
            HudLayers.unregister(overlay)
        }
    }

    @Test
    fun `same object registered again gets a new mount only on the next frame`() {
        val a = Layer("test_slot_a")
        val b = Layer("test_slot_b")
        val host = HudLayerHost()
        try {
            HudLayers.register(a, HudPlacement.AFTER_HOTBAR)
            HudLayers.register(a, HudPlacement.AFTER_HOTBAR)
            assertThrows<IllegalArgumentException> { HudLayers.register(a) }
            host.sync()
            val frame = host.installed
            assertTrue(host.hasAfterHotbar)
            HudLayers.unregister(a)
            HudLayers.register(b, HudPlacement.AFTER_HOTBAR)
            HudLayers.register(a, HudPlacement.AFTER_HOTBAR)
            assertSame(frame, host.installed)
            assertFalse(host.hasAfterHotbar)
            assertFalse(b.root().isAttached())
            host.sync()
            assertEquals(listOf(b, a), host.installed.takeLast(2))
            assertTrue(host.hasAfterHotbar)
            assertEquals(2, a.starts)
            assertEquals(1, a.removals)
        } finally {
            host.close()
            HudLayers.unregister(a)
            HudLayers.unregister(b)
        }
    }

    @Test
    fun `only a successful GUI reference can publish and each output is submitted once`() {
        val frame = HudGuiFrame()
        var clears = 0
        var draws = 0
        frame.reference { false }
        assertThrows<IllegalStateException> { frame.reference { error("innerBlit") } }
        assertFalse(frame.ready)
        assertFalse(frame.finish())
        frame.reference { true }
        frame.reference { error("duplicate registration") }
        assertTrue(frame.ready)
        repeat(2) { frame.submit(true, { clears++ }) { draws++ } }
        assertTrue(frame.finish())
        assertFalse(frame.finish())
        assertEquals(1, clears)
        assertEquals(1, draws)
        assertEquals(UiFrameAccounting.Snapshot(1, 1, 0, 0, 0, 0), frame.snapshot())
    }

    @Test
    fun `resize removal and interrupted frames cannot replay a referenced output`() {
        val frame = HudGuiFrame()
        var clears = 0
        frame.reference { true }
        repeat(2) { assertTrue(frame.invalidate()) }
        assertFalse(frame.ready)
        frame.submit(true, { clears++ }) { error("same size rebuild") }
        assertFalse(frame.finish())
        frame.reference { true }
        frame.submit(false, { clears++ }) { error("removed") }
        frame.finish()
        frame.reference { true }
        assertFalse(frame.finish())
        frame.submit(true, { error("not referenced") }) { error("interrupted") }
        assertEquals(2, clears)
        assertEquals(UiFrameAccounting.Snapshot(3, 0, 0, 2, 0, 1), frame.snapshot())
    }

    @Test
    fun `an interrupted upload clears partial output and settles even when cleanup fails`() {
        val frame = HudGuiFrame()
        frame.reference { true }
        var clears = 0
        val failure = assertThrows<IllegalStateException> {
            frame.submit(true, { if (++clears == 2) error("cleanup") }) { error("draw") }
        }
        assertEquals("draw", failure.message)
        assertEquals("cleanup", failure.suppressed.single().message)
        frame.finish()
        frame.submit(true, { error("duplicate") }) { error("duplicate") }
        frame.reference { true }
        frame.submit(true, { clears++ }) {}
        assertEquals(3, clears)
        assertEquals(UiFrameAccounting.Snapshot(2, 1, 0, 0, 1, 0), frame.snapshot())
    }

    @Test
    fun `a failed initial clear cannot leave the previous output reusable`() {
        val frame = HudGuiFrame()
        var pixel = 1
        frame.reference { true }
        var clears = 0
        val failure = assertThrows<IllegalStateException> {
            frame.submit(true, {
                if (++clears == 1) error("clear")
                pixel = 0
            }) { error("draw after failed clear") }
        }
        assertEquals("clear", failure.message)
        assertEquals(0, pixel)
        assertFalse(frame.finish())
        assertEquals(UiFrameAccounting.Snapshot(1, 0, 0, 0, 1, 0), frame.snapshot())
    }

    @Test
    fun `rebuilding during upload clears already drawn layers before sampling`() {
        val frame = HudGuiFrame()
        var pixel = 0
        frame.reference { true }
        frame.submit(true, { pixel = 0 }) {
            pixel = 1
            frame.invalidate()
        }
        assertEquals(0, pixel)
        assertFalse(frame.finish())
        assertEquals(UiFrameAccounting.Snapshot(1, 0, 0, 1, 0, 0), frame.snapshot())
    }

    @Test
    fun `failure during attach rolls back just that layer and preserves successful mounts`() {
        val good = Layer("test_stable_mount")
        val broken = Layer("test_broken_mount")
        val cancel = broken.root().addOnAttach { error("attach") }
        val host = HudLayerHost()
        try {
            HudLayers.register(good)
            HudLayers.register(broken, HudPlacement.AFTER_HOTBAR)
            assertEquals("attach", assertThrows<IllegalStateException> { host.sync() }.message)
            assertTrue(good.root().isAttached())
            assertFalse(broken.root().isAttached())
            assertEquals(1, broken.removals)
            assertFalse(host.hasAfterHotbar)
            cancel()
            host.sync()
            assertTrue(host.hasAfterHotbar)
            assertEquals(1, good.starts)
            assertEquals(2, broken.starts)
        } finally {
            host.close()
            HudLayers.unregister(good)
            HudLayers.unregister(broken)
        }
    }

    @Test
    fun `failed removal still detaches siblings and is not repeated on close`() {
        val broken = object : Layer("test_broken_removal") {
            override fun onRemoved() {
                super.onRemoved()
                error("remove")
            }
        }
        val good = Layer("test_other_removal")
        val host = HudLayerHost()
        try {
            HudLayers.register(broken, HudPlacement.AFTER_HOTBAR)
            HudLayers.register(good)
            host.sync()
            assertEquals("remove", assertThrows<IllegalStateException> { host.close() }.message)
            host.close()
            assertEquals(1, broken.removals)
            assertEquals(1, good.removals)
            assertFalse(good.root().isAttached())
            assertTrue(host.installed.isEmpty())
        } finally {
            HudLayers.unregister(broken)
            HudLayers.unregister(good)
        }
    }

    @Test
    fun `a failing detach cannot hide the primary error or strand the rest of the plugin tree`() {
        val log = mutableListOf<String>()
        val layer = object : Layer("test_throwing_detach") {
            override fun onRemoved() {
                log += "removed"
                error("removed")
            }
        }
        val first = FrameLayoutWidget()
        val sibling = FrameLayoutWidget()
        first.addOnDetach { error("detach") }
        first.addOnDetach { log += "listener" }
        sibling.addOnDetach { log += "sibling" }
        layer.root().addChild("first", first)
        layer.root().addChild("sibling", sibling)
        val host = HudLayerHost()
        try {
            HudLayers.register(layer, HudPlacement.AFTER_HOTBAR)
            host.sync()
            val failure = assertThrows<IllegalStateException> { host.close() }
            host.close()
            assertEquals("detach", failure.message)
            assertEquals(listOf("removed"), failure.suppressed.map { it.message })
            assertEquals(listOf("listener", "sibling", "removed"), log)
            assertFalse(layer.root().isAttached() || first.isAttached() || sibling.isAttached())
        } finally {
            HudLayers.unregister(layer)
            host.close()
        }
    }

    @Test
    fun `a failed layout rebuild still reaches other registered plugins`() {
        var calls = 0
        val broken = object : Layer("test_broken_rebuild") {
            override fun rebuildLayout() = error("layout")
        }
        val other = object : Layer("test_other_rebuild") {
            override fun rebuildLayout() {
                calls++
            }
        }
        try {
            HudLayers.register(broken)
            HudLayers.register(other, HudPlacement.AFTER_HOTBAR)
            HudLayerHost().use { host ->
                host.sync()
                assertEquals("layout", assertThrows<IllegalStateException> { host.rebuildLayouts() }.message)
                assertEquals(1, calls)
                HudLayers.unregister(broken)
                host.sync()
                host.rebuildLayouts()
                assertEquals(2, calls)
            }
        } finally {
            HudLayers.unregister(broken)
            HudLayers.unregister(other)
        }
    }
}
