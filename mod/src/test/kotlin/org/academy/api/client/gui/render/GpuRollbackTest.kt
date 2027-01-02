package org.academy.api.client.gui.render

import org.academy.api.client.gui.text.atlas.AtlasPage
import org.academy.api.client.gui.text.glyph.bitmap.BitmapAtlas
import org.academy.api.client.render.gpu.TestBindings
import org.academy.api.client.render.vfxgraph.render.SceneDepth
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Isolated
import java.nio.ByteBuffer

@Isolated
class GpuRollbackTest {
    private class Fault : RuntimeException()

    private class Device(var faultAt: Int = -1, val failClose: Int = -1) {
        var steps = 0
        val closes = mutableListOf<Int>()
        private fun step() {
            if (++steps == faultAt) throw Fault()
        }

        val device = TestBindings.Device(::step) {
            val index = closes.size
            closes.add(0)
            val release: () -> Unit = {
                closes[index]++
                if (index == failClose) throw Fault()
            }
            release
        }
    }

    private fun exercise(createAndClose: () -> Unit) {
        val success = Device(-1)
        TestBindings.withDevice(success.device, createAndClose)
        assertTrue(success.steps > 1)
        assertTrue(success.closes.isNotEmpty() && success.closes.all { it == 1 })
        for (index in 1..success.steps) {
            val broken = Device(index)
            assertThrows(Fault::class.java) { TestBindings.withDevice(broken.device, createAndClose) }
            assertTrue(broken.closes.all { it == 1 }, "step=$index closes=${broken.closes}")
        }
    }

    @Test
    fun rendererRollsBackEveryBufferSamplerTextureViewAndUpload() = exercise {
        val renderer = VfxGraphRenderer()
        renderer.close()
        renderer.close()
    }

    @Test
    fun depthResizeRetainsLastViewAndReleasesPartialAllocation() {
        for (step in 1..4) {
            val device = Device()
            TestBindings.withDevice(device.device) {
                val copy = SceneDepth()
                copy.copyFrom(TestBindings.page(width = 64, height = 32))
                val depth = TestBindings.page(width = 128, height = 32)
                val previous = checkNotNull(copy.view())
                device.faultAt = device.steps + step
                assertThrows(Fault::class.java) { copy.copyFrom(depth) }
                assertSame(previous, copy.view())
                assertFalse(previous.isClosed)
                copy.copyFrom(depth)
                assertTrue(previous.isClosed)
                copy.close()
                copy.close()
                assertTrue(device.closes.all { it == 1 })
            }
        }
    }

    @Test
    fun brokenViewCloseDoesNotStrandOtherPages() {
        val device = Device(failClose = 1)
        TestBindings.withDevice(device.device) {
            val atlas = BitmapAtlas.create(0)
            repeat(3) { assertNotNull(atlas.reserve(2048, 2048)) }
            assertThrows(Fault::class.java) { atlas.close() }
            atlas.close()
            assertEquals(0, atlas.pageCount())
            assertEquals(List(6) { 1 }, device.closes)
        }
    }

    @Test
    fun atlasViewFailureClosesTexture() = exercise {
        val page = AtlasPage(16, "test")
        page.close()
        page.close()
    }

    @Test
    fun uploadFailureReleasesTheBufferAndRetainsTheCause() {
        val broken = Device(faultAt = 3, failClose = 0)
        val failure = assertThrows(Fault::class.java) {
            broken.device.createBuffer({ "upload" }, 0, ByteBuffer.allocate(4))
        }
        assertTrue(failure.suppressed.single() is Fault)
        assertEquals(listOf(1), broken.closes)
    }
}
