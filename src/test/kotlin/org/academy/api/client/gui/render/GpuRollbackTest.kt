package org.academy.api.client.gui.render

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.*
import com.mojang.blaze3d.textures.GpuSampler
import com.mojang.blaze3d.textures.GpuTexture
import com.mojang.blaze3d.textures.GpuTextureView
import org.academy.api.client.gui.environment.UiImageTexture
import org.academy.api.client.gui.text.atlas.AtlasPage
import org.academy.api.client.gui.text.glyph.bitmap.BitmapAtlas
import org.academy.api.client.render.vfxgraph.render.SceneDepth
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Isolated
import java.lang.reflect.Proxy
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

        private fun release(): () -> Unit {
            val index = closes.size
            closes.add(0)
            return {
                closes[index]++
                if (index == failClose) throw Fault()
            }
        }

        private fun buffer(usage: Int, storage: Any): GpuBuffer {
            val size = if (storage is ByteBuffer) storage.remaining().toLong() else storage as Long
            val closeBuffer = release()
            return object : GpuBuffer(usage, size) {
                private var closed = false

                override fun close() {
                    closed = true
                    closeBuffer()
                }

                override fun isClosed() = closed

                override fun map(offset: Long, length: Long, read: Boolean, write: Boolean) = error("Unexpected map")
            }
        }

        private val info = DeviceInfo(
            "test", "", "", false, "", 0f, DeviceLimits(1, 1, 4096, 1L shl 30, 1, 1),
            DeviceFeatures(false, false, false, false, false, false, false),
            emptySet(), HintsAndWorkarounds(false, false), DeviceType.CPU
        )

        private val encoder = Proxy.newProxyInstance(
            CommandEncoderBackend::class.java.classLoader, arrayOf(CommandEncoderBackend::class.java)
        ) { _, method, _ ->
            check(method.name == "writeToTexture" || method.name == "copyTextureToTexture" || method.name == "writeToBuffer")
            step()
            null
        }

        private val backend = Proxy.newProxyInstance(
            GpuDeviceBackend::class.java.classLoader, arrayOf(GpuDeviceBackend::class.java)
        ) { _, method, args ->
            if (method.name == "getDeviceInfo") return@newProxyInstance info
            step()
            when (method.name) {
                "createCommandEncoder" -> encoder
                "createTexture" -> GpuTestTexture(
                    args[1] as Int, args[2] as GpuFormat, args[3] as Int, args[4] as Int,
                    args[5] as Int, args[6] as Int, release()
                )
                "createTextureView" -> GpuTestView(args[0] as GpuTexture, args[1] as Int, args[2] as Int, release())
                "createSampler" -> GpuTestSampler(release())
                "createBuffer" -> buffer(args[1] as Int, args[2])
                else -> error(method.name)
            }
        } as GpuDeviceBackend

        val device = GpuDevice(backend) {}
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
        fun depth(width: Int): GpuTextureView =
            GpuTestView(GpuTestTexture(GpuTexture.USAGE_COPY_SRC, GpuFormat.D32_FLOAT, width, 32))

        val slot = RenderSystem::class.java.getDeclaredField("DEVICE").apply { isAccessible = true }
        assertNull(slot.get(null))
        try {
            for (step in 1..4) {
                val device = Device()
                slot.set(null, device.device)
                val copy = SceneDepth()
                copy.copyFrom(depth(64))
                val previous = checkNotNull(copy.view())
                val resized = depth(65)
                device.faultAt = device.steps + step
                assertThrows(Fault::class.java) { copy.copyFrom(resized) }
                assertSame(previous, copy.view())
                assertFalse(previous.isClosed)
                copy.copyFrom(resized)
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
