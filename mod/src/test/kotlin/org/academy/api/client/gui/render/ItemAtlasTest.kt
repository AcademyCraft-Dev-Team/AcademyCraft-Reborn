package org.academy.api.client.gui.render

import net.minecraft.client.gui.render.DynamicAtlasAllocator
import net.minecraft.client.gui.render.DynamicAtlasAllocator.SlotState
import net.minecraft.util.Mth
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.render.Render
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.lwjgl.system.MemoryStack
import java.lang.reflect.Proxy

internal inline fun <reified T> fakeBinding(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
        when (method.name) {
            "isClosed" -> false
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args!![0]
            else -> error(method.name)
        }
    } as T

class ItemAtlasTest {
    @Test
    fun `vanilla item shader reads neutral modulation after both transform matrices`() {
        MemoryStack.stackPush().use { stack ->
            val data = UiContext.identityTransforms(stack).asFloatBuffer()
            val identity = List(16) { if (it % 5 == 0) 1f else 0f }
            assertEquals(identity, List(16) { data[it] })
            assertEquals(identity, List(16) { data[16 + it] })
            assertEquals(List(4) { 1f }, List(4) { data[32 + it] })
            assertEquals(List(3) { 0f }, List(3) { data[36 + it] })
        }
    }

    private class Atlas(val size: Int, slot: Int) : AutoCloseable {
        val allocator = DynamicAtlasAllocator<Int>(size / slot, size / slot)
        var closed = 0
        override fun close() {
            closed++
        }
    }

    @Test
    fun `six frames grow once and full page replacement retries reclamation once`() {
        val retired = mutableListOf<Atlas>()
        val cache = ItemAtlasCache({ slot, count ->
            Mth.smallestEncompassingPowerOfTwo(Mth.smallestSquareSide(count + count / 2) * slot).coerceAtLeast(512)
        }, ::Atlas, { it.allocator.endFrame() }, retired::add)
        var attempts = 0
        fun frame(count: Int, first: Int = 0, slot: Int = 64, generation: Long = 0): Atlas {
            val keys = (first until first + count).toSet()
            attempts = 0
            val atlas = cache.prepare(slot, generation, count) {
                attempts++
                it.allocator.hasSpaceForAll(keys) || it.allocator.reclaimSpaceFor(keys)
            }
            for (key in keys) assertNotNull(atlas.allocator.getOrAllocate(key, false))
            cache.endFrame()
            return atlas
        }

        val sizes = listOf(43, 44, 43, 44, 65, 43).map { frame(it).size }
        assertEquals(listOf(512, 512, 512, 512, 1024, 1024), sizes)
        assertEquals(1, retired.size)
        val fresh = frame(43, generation = 1)
        assertSame(fresh, frame(44, first = 100, generation = 1))
        assertEquals(2, attempts)
        assertEquals(20, fresh.allocator.freeSlotCount())
        assertNotSame(fresh, frame(44, slot = 32, generation = 1))
        cache.close()
        cache.close()
        assertEquals(4, retired.size)
        assertTrue(retired.all { it.closed == 0 })
        retired.forEach(Atlas::close)
        assertTrue(retired.all { it.closed == 1 })
    }

    @Test
    fun `animated slots update once per frame and a missing icon can return next frame`() {
        val allocator = DynamicAtlasAllocator<String>(2, 1)
        fun request(key: String) = allocator.getOrAllocate(key, key == "B")?.state()
        assertEquals(SlotState.EMPTY, request("A"))
        assertEquals(SlotState.EMPTY, request("B"))
        assertEquals(SlotState.READY, request("B"))
        assertNull(request("C"))
        allocator.endFrame()
        assertEquals(setOf("A"), allocator.usedSlotKeys())
        assertEquals(SlotState.READY, request("A"))
        assertEquals(SlotState.STALE, request("B"))
        allocator.endFrame()
        assertEquals(SlotState.STALE, request("C"))
    }

    @Test
    fun `premultiplied item edges modulate rgb and alpha once including placement opacity`() {
        val resolved = UiEnvironment.bind(ItemHost(TestItemRenderer())).use {
            ItemCommandResolver().use { items ->
                val canvas = Canvas()
                canvas.submit(checkNotNull(TestItem("glass").extract(0.8f)))
                items.prepare(UiRecording(canvas, 1f, 1)).single().command
            }
        }
        for (alpha in listOf(0f, 0.625f)) {
            val canvas = Canvas()
            canvas.submit(resolved, alpha)
            BatchProcessor.process(canvas.commands, NoUniforms).single().use { batch ->
                assertSame(Render.RenderPipelines.IMAGE_PREMULTIPLIED_ALPHA, batch.pipeline)
                val bytes = batch.bytes()
                val rgba = List(4) { (bytes[20 + it].toInt() and 255) / 255f }
                val expected = if (alpha == 0f) 0f else 0.25f
                val red = 0.5f * rgba[0]
                val coverage = 0.5f * rgba[3]
                assertEquals(expected, red, 1f / 255)
                assertEquals(expected, coverage, 1f / 255)
                assertEquals(1f, red + 1f - coverage, 1f / 255)
                assertEquals(1f - expected, 1f - coverage, 1f / 255)
                assertEquals(1, rgba.distinct().size)
            }
        }
    }

    @Test
    fun `a page is retired once without hiding a failed frame settlement`() {
        var retires = 0
        val cache = ItemAtlasCache({ slot, _ -> slot }, ::Atlas, { error("end") }, {
            retires++
            error("retire")
        })
        cache.prepare(16, 1, 1) { true }
        val failure = assertThrows(IllegalStateException::class.java) { cache.close() }
        cache.close()
        assertEquals("end", failure.message)
        assertEquals("retire", failure.suppressed.single().message)
        assertEquals(1, retires)
    }
}
