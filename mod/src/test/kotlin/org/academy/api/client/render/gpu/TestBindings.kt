package org.academy.api.client.render.gpu

import org.academy.api.common.util.ScopedBinding
import java.nio.ByteBuffer
import java.util.OptionalDouble
import java.util.function.Supplier

internal object TestBindings {
    open class Buffer(size: Long) : GpuBuffer(size) {
        fun mapped(bytes: ByteBuffer, offset: Long, length: Long) = MappedView(bytes, slice(offset, length)) {}
    }

    open class Fence : GpuFence(0)

    fun page(hash: Int? = null, width: Int = 1, height: Int = 1): GpuTextureView =
        object : GpuTextureView(GpuTexture(1, width, height, GpuFormat.RGBA8_UNORM, false)) {
            override fun hashCode() = hash ?: super.hashCode()
        }

    fun sampler() = GpuSampler(0)

    fun withDevice(device: GpuDevice, draw: () -> Unit) = ScopedBinding.where(Graphics.ACTIVE_DEVICE, device).run(draw)

    class Device(private val step: () -> Unit, private val acquire: () -> () -> Unit) : GpuDevice() {
        private val commands = object : CommandEncoder() {
            override fun writeToBuffer(slice: GpuBufferSlice, bytes: ByteBuffer) = step()

            override fun writeToTexture(
                texture: GpuTexture, bytes: ByteBuffer, mip: Int, layer: Int, x: Int, y: Int, width: Int, height: Int
            ) = step()

            override fun copyTextureToTexture(
                source: GpuTexture, destination: GpuTexture, mip: Int, targetX: Int, targetY: Int,
                sourceX: Int, sourceY: Int, width: Int, height: Int
            ) = step()
        }

        override fun createCommandEncoder(): CommandEncoder {
            step()
            return commands
        }

        override fun createBuffer(name: Supplier<String>, usage: Int, size: Long): GpuBuffer {
            step()
            return object : Buffer(size) {
                val release = acquire()
                override fun close() = release()
            }
        }

        override fun createTexture(
            label: String, usage: Int, format: GpuFormat, width: Int, height: Int, layers: Int, mips: Int
        ): GpuTexture {
            step()
            return object : GpuTexture(1, width, height, format, false) {
                val release = acquire()
                override fun close() {
                    super.close()
                    release()
                }
            }
        }

        override fun createTextureView(texture: GpuTexture): GpuTextureView {
            step()
            return object : GpuTextureView(texture) {
                val release = acquire()
                override fun close() {
                    super.close()
                    release()
                }
            }
        }

        override fun createSampler(
            u: AddressMode, v: AddressMode, min: FilterMode, mag: FilterMode, anisotropy: Int, maxLod: OptionalDouble
        ): GpuSampler {
            step()
            return object : GpuSampler(0) {
                val release = acquire()
                override fun close() = release()
            }
        }
    }
}
