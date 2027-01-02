package org.academy.api.client.gui.render

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.commands.CommandEncoder
import com.mojang.renderpearl.api.device.GpuDevice
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import org.academy.api.client.gui.environment.UiImageTexture
import org.academy.api.client.gui.text.atlas.AtlasPage
import org.academy.api.client.gui.text.glyph.bitmap.BitmapAtlas
import org.academy.api.client.render.vfxgraph.render.SceneDepth
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Isolated
import java.lang.reflect.Proxy

@Isolated
class GpuRollbackTest {
    private class Fault : RuntimeException()

    private class Device(var faultAt: Int = -1, val failClose: Int = -1) {
        var steps = 0
        val closes = mutableListOf<Int>()
        private fun step() {
            if (++steps == faultAt) throw Fault()
        }

        private fun resource(type: Class<*>, creation: Array<out Any?>): Any {
            val index = closes.size
            closes.add(0)
            return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                when (method.name) {
                    "close" -> {
                        closes[index]++
                        if (index == failClose) throw Fault()
                        null
                    }

                    "getFormat" -> creation[2]
                    "getWidth" -> creation[3]
                    "getHeight" -> creation[4]
                    "isClosed" -> closes[index] != 0
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args[0]
                    "toString" -> type.simpleName
                    else -> error(method.name)
                }
            }
        }

        private val encoder = Proxy.newProxyInstance(
            CommandEncoder::class.java.classLoader, arrayOf(CommandEncoder::class.java)
        ) { _, method, _ ->
            check(method.name == "writeToTexture" || method.name == "copyTextureToTexture")
            step()
            null
        }

        val device =
            Proxy.newProxyInstance(GpuDevice::class.java.classLoader, arrayOf(GpuDevice::class.java)) { _, method, args ->
                step()
                when (method.name) {
                    "createCommandEncoder" -> encoder
                    "createTexture", "createTextureView", "createSampler", "createBuffer" -> resource(method.returnType, args)
                    else -> error(method.name)
                }
            } as GpuDevice
    }

    private fun exercise(createAndClose: () -> Unit) {
        val slot = RenderSystem::class.java.getDeclaredField("DEVICE").apply { isAccessible = true }
        assertNull(slot.get(null))
        try {
            val success = Device(-1)
            slot.set(null, success.device)
            createAndClose()
            assertTrue(success.steps > 1)
            assertTrue(success.closes.isNotEmpty() && success.closes.all { it == 1 })
            for (index in 1..success.steps) {
                val broken = Device(index)
                slot.set(null, broken.device)
                assertThrows(Fault::class.java) { createAndClose() }
                assertTrue(broken.closes.all { it == 1 }, "step=$index closes=${broken.closes}")
            }
        } finally {
            slot.set(null, null)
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
        var width = 64
        val texture = GpuTexture::class.java
        val source = Proxy.newProxyInstance(texture.classLoader, arrayOf(texture)) { _, method, _ ->
            when (method.name) {
                "getWidth" -> width
                "getHeight" -> 32
                "getFormat" -> GpuFormat.D32_FLOAT
                else -> error(method.name)
            }
        }
        val view = GpuTextureView::class.java
        val depth = Proxy.newProxyInstance(view.classLoader, arrayOf(view)) { _, method, _ ->
            check(method.name == "texture")
            source
        } as GpuTextureView
        val slot = RenderSystem::class.java.getDeclaredField("DEVICE").apply { isAccessible = true }
        assertNull(slot.get(null))
        try {
            for (step in 1..4) {
                val device = Device()
                slot.set(null, device.device)
                val copy = SceneDepth()
                copy.copyFrom(depth)
                val previous = checkNotNull(copy.view())
                width++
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
        } finally {
            slot.set(null, null)
        }
    }

    @Test
    fun brokenViewCloseDoesNotStrandOtherPages() {
        val slot = RenderSystem::class.java.getDeclaredField("DEVICE").apply { isAccessible = true }
        assertNull(slot.get(null))
        val device = Device(failClose = 1)
        slot.set(null, device.device)
        try {
            val atlas = BitmapAtlas.create(0)
            repeat(3) { assertNotNull(atlas.reserve(2048, 2048)) }
            assertThrows(Fault::class.java) { atlas.close() }
            atlas.close()
            assertEquals(0, atlas.pageCount())
            assertEquals(List(6) { 1 }, device.closes)
        } finally {
            slot.set(null, null)
        }
    }

    @Test
    fun atlasViewFailureClosesTexture() = exercise {
        val page = AtlasPage(16, "test")
        page.close()
        page.close()
    }

    @Test
    fun imageFailureReleasesNativePixelsAndLeavesBorrowedSamplersAlone() {
        val cache = RenderSystem.getSamplerCache()
        val field = cache.javaClass.getDeclaredField("samplers").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val samplers = field.get(cache) as Array<GpuSampler?>
        val previous = samplers.clone()
        samplers.fill(fakeBinding<GpuSampler>())
        try {
            exercise {
                val pixels = NativeImage(NativeImage.Format.RGBA, 4, 4, true)
                try {
                    val texture = UiImageTexture.create("test", pixels)
                    texture.close()
                    texture.close()
                } finally {
                    assertTrue(pixels.isClosed)
                }
            }
        } finally {
            previous.copyInto(samplers)
        }
    }
}
