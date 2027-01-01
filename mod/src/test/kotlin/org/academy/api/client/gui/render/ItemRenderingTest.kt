package org.academy.api.client.gui.render

import net.minecraft.client.gui.render.DynamicAtlasAllocator
import net.minecraft.world.item.ItemStack
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.ItemStackDrawCommand
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.environment.UiItemRenderer
import org.academy.api.client.gui.frame.UiSampleWindow
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.math.ceil

internal class ItemHost(override val itemRenderer: UiItemRenderer? = null) : UiEnvironment by UiEnvironment.get()

internal class TestItem(val key: String) : UiItemRenderer.Source {
    override val stack: ItemStack get() = error("The test renderer uses its own item source")

    fun extract(alpha: Float = 1f) = ItemStackDrawCommand.extract(this, 16f, 16f, alpha)
}

internal class TestItemRenderer : UiItemRenderer {
    private class Model(override val identity: String, val sample: Int) : UiItemRenderer.Model

    class Page(val slotSize: Int) : AutoCloseable {
        val slots = DynamicAtlasAllocator<Any>(1, 1)
        val slot = UiItemRenderer.Slot(fakeBinding(), fakeBinding(), 0f, 1f, 1f, 0f)
        val updates = mutableListOf<Int>()
        var closed = 0
        var ends = 0

        override fun close() {
            closed++
        }
    }

    val pages = mutableListOf<Page>()
    val retired = mutableListOf<Page>()
    val preparations = mutableListOf<Set<Any>>()
    val failures = mutableSetOf<String>()
    var missing = false
    var extractions = 0
    var ends = 0
    var closes = 0

    private fun attempt(stage: String) {
        if (stage in failures) error(stage)
    }

    override fun extract(source: UiItemRenderer.Source): UiItemRenderer.Model {
        attempt("extract")
        return Model((source as TestItem).key, ++extractions)
    }

    override fun createContext(): UiItemRenderer.Context {
        attempt("create")
        return object : UiItemRenderer.Context {
            private val cache = ItemAtlasCache({ slot, _ -> slot }, { _, slot -> Page(slot).also(pages::add) }, {
                it.ends++
                it.slots.endFrame()
            }, retired::add)

            override fun prepare(
                guiScale: Float,
                resourceGeneration: Long,
                identities: Set<Any>
            ): UiItemRenderer.Slots {
                preparations.add(identities)
                val page = cache.prepare(ceil(guiScale * 16).toInt(), resourceGeneration, identities.size) { true }
                attempt("prepare")
                return UiItemRenderer.Slots { model ->
                    attempt("slot")
                    if (missing) return@Slots null
                    val slot = page.slots.getOrAllocate(model.identity, true) ?: return@Slots null
                    if (slot.state() != DynamicAtlasAllocator.SlotState.READY) page.updates.add((model as Model).sample)
                    page.slot
                }
            }

            override fun endFrame() {
                ends++
                cache.endFrame()
                attempt("end")
            }

            override fun close() {
                closes++
                cache.close()
                attempt("close")
            }
        }
    }
}

class ItemRenderingTest {
    private val item = TestItem("animated")
    private val fill = FillRectDrawCommand(1f, 1f, 1f, 1f, 1f, 1f)

    private fun record(frame: Long, scale: Float = 2f, generation: Long = 0): UiRecording {
        val canvas = Canvas()
        canvas.submit(fill)
        canvas.submit(checkNotNull(item.extract()))
        canvas.submit(fill)
        return UiRecording(canvas, scale, frame, resourceGeneration = generation)
    }

    @Test
    fun `a host can supply an item without a Minecraft client`() {
        val renderer = TestItemRenderer()
        UiEnvironment.bind(ItemHost(renderer)).use {
            val canvas = Canvas()
            val window = UiSampleWindow(1, 1)
            val resolver = ItemCommandResolver()
            resolver.use { items ->
                window.record(1, UiSampleWindow.Root("test", "icons", 1, 1, 1)) {
                    measure(UiSampleWindow.Stage.RECORD) {
                        canvas.submit(checkNotNull(item.extract()))
                        canvas.pose().translate(19f, 2f)
                        canvas.clipRect(0f, 0f, 12f, 16f)
                        canvas.submit(checkNotNull(item.extract(0.5f)), 0.75f)
                    }
                    measure(UiSampleWindow.Stage.RESOLVE) {
                        val recording = UiRecording(canvas, 2f, 1)
                        val commands = items.prepare(recording)
                        val slot = renderer.pages.single().slot
                        for ((index, op) in commands.withIndex()) {
                            val original = canvas.commands[index]
                            assertEquals(original.copy(command = op.command), op)
                            assertSame(slot.view, op.command.textures.single().view)
                            assertSame(slot.sampler, op.command.textures.single().sampler)
                        }
                        assertEquals(2, commands.size)
                        assertEquals(listOf(setOf("animated")), renderer.preparations)
                        items.prepare(recording)
                        assertEquals(listOf(1), renderer.pages.single().updates)
                        assertEquals(0, renderer.ends)
                    }
                }
                val counts = window.samples().single().counters
                assertEquals(2L, counts["itemModelRequests"])
                assertEquals(2L, counts["itemModels"])
                assertNull(counts["itemSlotMisses"])
                items.prepare(record(2))
                assertEquals(listOf(1, 3), renderer.pages.single().updates)
                assertEquals(1, renderer.ends)
                val empty = UiRecording(Canvas(), 2f, 3)
                assertSame(empty.commands, items.prepare(empty))
                items.prepare(empty)
                assertEquals(2, renderer.ends)
            }
            resolver.close()
            assertEquals(2, renderer.ends)
            assertEquals(1, renderer.closes)
            assertEquals(renderer.pages, renderer.retired)
        }
    }

    @Test
    fun `unsupported and replacement hosts skip foreign items without renumbering adjacent draws`() {
        val first = TestItemRenderer()
        val second = TestItemRenderer()
        ItemCommandResolver().use { resolver ->
            val recording = UiEnvironment.bind(ItemHost(first)).use { record(1).also(resolver::prepare) }
            UiEnvironment.bind(ItemHost(first)).use {
                assertEquals(listOf(0, 2), resolver.prepare(recording).map { it.commandIndex })
                assertEquals(1, first.preparations.size)
            }
            UiEnvironment.bind(ItemHost()).use {
                assertNull(item.extract())
                assertEquals(listOf(0, 2), resolver.prepare(recording).map { it.commandIndex })
                assertEquals(1, first.ends)
                assertEquals(1, first.closes)
            }
            UiEnvironment.bind(ItemHost(second)).use {
                assertEquals(listOf(0, 2), resolver.prepare(recording).map { it.commandIndex })
                assertTrue(second.preparations.isEmpty())
                assertEquals(3, resolver.prepare(record(2)).size)
                assertNotSame(first.pages.single().slot.view, second.pages.single().slot.view)
            }
        }
        assertEquals(1, second.closes)
    }

    @Test
    fun `contexts own distinct pages and retire each size or generation exactly once`() {
        val renderer = TestItemRenderer()
        UiEnvironment.bind(ItemHost(renderer)).use {
            ItemCommandResolver().use { a ->
                ItemCommandResolver().use { b ->
                    val first = record(1)
                    a.prepare(first)
                    b.prepare(first)
                    a.prepare(record(2, 1.26f))
                    a.prepare(record(3, 1.26f, 1))
                    b.prepare(record(3))
                    assertEquals(listOf(32, 32, 21, 21), renderer.pages.map { it.slotSize })
                    assertEquals(listOf(0, 2), renderer.retired.map(renderer.pages::indexOf))
                }
            }
            assertEquals(listOf(0, 2, 1, 3), renderer.retired.map(renderer.pages::indexOf))
            assertTrue(renderer.pages.all { it.closed == 0 })
            renderer.retired.forEach(AutoCloseable::close)
            assertTrue(renderer.pages.all { it.closed == 1 })
            assertEquals(5, renderer.ends)
        }
    }

    @Test
    fun `replacing an atlas mid frame finishes only the page being retired`() {
        val renderer = TestItemRenderer()
        UiEnvironment.bind(ItemHost(renderer)).use {
            ItemCommandResolver().use { items ->
                items.prepare(record(1))
                items.prepare(record(1, scale = 3f))
                items.prepare(record(1, scale = 3f))
                assertEquals(listOf(1, 0), renderer.pages.map { it.ends })
                assertEquals(0, renderer.ends)
            }
            assertEquals(listOf(1, 1), renderer.pages.map { it.ends })
            assertEquals(1, renderer.ends)
        }
    }

    @Test
    fun `failed extraction and creation do not leave an active context`() {
        val renderer = TestItemRenderer()
        UiEnvironment.bind(ItemHost(renderer)).use {
            ItemCommandResolver().use { items ->
                renderer.failures.add("extract")
                assertNull(item.extract())
                renderer.failures.clear()
                renderer.failures.add("create")
                assertEquals("create", assertThrows<IllegalStateException> { items.prepare(record(1)) }.message)
                assertEquals(0, renderer.closes)
                renderer.failures.clear()
                assertEquals(3, items.prepare(record(2)).size)
            }
            assertEquals(1, renderer.closes)
        }
    }

    @Test
    fun `preparation and slot failures retire the broken page and keep the original failure`() {
        for (stage in listOf("prepare", "slot", "end")) {
            val renderer = TestItemRenderer()
            UiEnvironment.bind(ItemHost(renderer)).use {
                val resolver = ItemCommandResolver()
                if (stage == "end") resolver.prepare(record(1))
                renderer.failures.addAll(listOf(stage, "close"))
                val failure = assertThrows<IllegalStateException> { resolver.prepare(record(2)) }
                assertEquals(stage, failure.message)
                assertEquals("close", failure.suppressed.single().message)
                assertEquals(1, renderer.ends)
                assertEquals(renderer.pages, renderer.retired)
                renderer.failures.clear()
                assertEquals(3, resolver.prepare(record(3)).size)
                resolver.close()
                resolver.close()
                assertEquals(2, renderer.ends)
                assertEquals(2, renderer.closes)
                assertEquals(renderer.pages, renderer.retired)
            }
        }
    }
}
