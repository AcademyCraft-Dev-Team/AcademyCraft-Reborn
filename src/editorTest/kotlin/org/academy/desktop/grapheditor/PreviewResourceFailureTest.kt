package org.academy.desktop.grapheditor

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.*
import com.mojang.blaze3d.textures.GpuTexture
import com.mojang.blaze3d.textures.GpuTextureView
import org.academy.desktop.grapheditor.viewport.PreviewTarget
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Isolated
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.lang.reflect.Proxy
import java.util.function.Supplier

@Isolated
class PreviewResourceFailureTest {
    private class Fault(step: String) : RuntimeException(step)

    private class Gpu {
        var fail = ""
        var failClose = ""
        private val handles = mutableListOf<Handle>()

        private inner class Handle(val name: String) {
            var closes = 0

            init {
                if (name == fail) throw Fault(name)
                handles.add(this)
            }

            fun close() {
                closes++
                if (name == failClose) throw Fault("close $name")
            }
        }

        fun assertLive() {
            for (handle in handles) assertEquals(1, handle.closes, handle.name)
        }

        private val info = DeviceInfo(
            "test", "", "", false, "", 0f, DeviceLimits(1, 1, 4096, 1L shl 30, 1, 1),
            DeviceFeatures(false, false, false, false, false, false, false),
            emptySet(), HintsAndWorkarounds(false, false), DeviceType.CPU
        )

        private val backend = Proxy.newProxyInstance(
            GpuDeviceBackend::class.java.classLoader, arrayOf(GpuDeviceBackend::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getDeviceInfo" -> info
                "createTexture" -> {
                    val name = (args[0] as? Supplier<*>)?.get() as? String ?: args[0] as String
                    val handle = Handle(name)
                    object : GpuTexture(
                        args[1] as Int, name, args[2] as GpuFormat, args[3] as Int, args[4] as Int,
                        args[5] as Int, args[6] as Int
                    ) {
                        override fun close() = handle.close()
                        override fun isClosed() = handle.closes > 0
                    }
                }
                "createTextureView" -> {
                    val texture = args[0] as GpuTexture
                    val handle = Handle(texture.label + " view")
                    object : GpuTextureView(texture, 0, 1) {
                        override fun close() = handle.close()
                        override fun isClosed() = handle.closes > 0
                    }
                }
                else -> error(method.name)
            }
        } as GpuDeviceBackend
        val device = GpuDevice(backend) {}
    }

    private fun withGpu(test: Gpu.() -> Unit) {
        val device = RenderSystem::class.java.getDeclaredField("DEVICE").apply { isAccessible = true }
        val thread = RenderSystem::class.java.getDeclaredField("renderThread").apply { isAccessible = true }
        val previousThread = thread.get(null)
        assertNull(device.get(null))
        val gpu = Gpu()
        try {
            thread.set(null, Thread.currentThread())
            device.set(null, gpu.device)
            gpu.test()
        } finally {
            device.set(null, null)
            thread.set(null, previousThread)
        }
    }

    private fun RenderTarget.assertEmpty() {
        assertEquals(0 to 0, width to height)
        assertNull(depthTexture)
        assertNull(depthTextureView)
        assertNull(colorTexture)
        assertNull(colorTextureView)
    }

    @ParameterizedTest
    @ValueSource(strings = ["preview / Depth", "preview / Depth view", "preview / Color", "preview / Color view"])
    fun failedCreationCanBeRetried(step: String) = withGpu {
        val target = PreviewTarget("preview", true)
        fail = step
        assertEquals(step, assertThrows(Fault::class.java) { target.resize(320, 180) }.message)
        assertLive()
        target.assertEmpty()
        fail = ""
        target.resize(640, 360)
        assertEquals(640 to 360, target.width to target.height)
        target.destroyBuffers()
        assertLive()
    }

    @Test
    fun partialTargetRollbackPreservesCauseAndDetachesEvenTheFailingResource() = withGpu {
        val target = PreviewTarget("preview", true)
        fail = "preview / Color view"
        failClose = "preview / Depth"
        val failure = assertThrows(Fault::class.java) { target.resize(512, 256) }
        assertEquals(fail, failure.message)
        assertEquals("close $failClose", failure.suppressed.single().message)
        assertLive()
        target.assertEmpty()
        fail = ""
        target.resize(512, 256)
        failClose = ""
        target.destroyBuffers()
        target.destroyBuffers()
        assertLive()
    }

    @Test
    fun resizingSurvivesFailureToCloseOldTargetWithoutDoubleClose() = withGpu {
        val target = PreviewTarget("preview", true)
        target.resize(320, 180)
        failClose = "preview / Depth view"
        assertThrows(Fault::class.java) { target.resize(640, 360) }
        assertLive()
        target.assertEmpty()
        failClose = ""
        target.resize(640, 360)
        assertEquals(640 to 360, target.width to target.height)
        target.destroyBuffers()
        assertLive()
    }
}
