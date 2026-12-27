package org.academy.api.client.gui.text.font

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.environment.UiEnvironment
import org.lwjgl.system.MemoryUtil
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

object FontBytes {
    private val bytes = ConcurrentHashMap<ResourceLocation, ByteArray>()
    private val buffers = ConcurrentHashMap<ResourceLocation, ByteBuffer>()

    fun bytes(id: ResourceLocation): ByteArray? {
        bytes[id]?.let { return it }
        val stream = UiEnvironment.get().openResource(id.namespace, id.path) ?: return null
        return try {
            stream.use { data ->
                data.readAllBytes().also { bytes[id] = it }
            }
        } catch (e: IOException) {
            throw RuntimeException("Failed to read font bytes: $id", e)
        }
    }

    fun buffer(id: ResourceLocation): ByteBuffer? {
        buffers[id]?.let { return it }
        val data = bytes(id) ?: return null
        return buffers.computeIfAbsent(id) {
            MemoryUtil.memAlloc(data.size).put(data).flip()
        }
    }

    fun clear() {
        buffers.values.forEach(MemoryUtil::memFree)
        buffers.clear()
        bytes.clear()
    }
}
