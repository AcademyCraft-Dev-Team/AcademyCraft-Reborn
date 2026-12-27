package org.academy.api.client.render

import org.academy.api.client.render.gpu.Std140Builder
import org.academy.api.client.render.gpu.Std140SizeCalculator
import org.academy.api.client.render.gpu.DynamicGpuData
import org.joml.Vector4f
import java.nio.ByteBuffer

data class MsdfUniformData(
    val range: Float,
    val thickness: Float,
    val outlineThickness: Float,
    val outlineColor: Vector4f
) : DynamicGpuData {
    override fun write(buffer: ByteBuffer) {
        Std140Builder.intoBuffer(buffer)
            .putFloat(range)
            .putFloat(thickness)
            .putFloat(outlineThickness)
            .putVec4(outlineColor)
    }

    companion object {
        val UBO_SIZE: Int = Std140SizeCalculator()
            .putFloat()
            .putFloat()
            .putFloat()
            .putVec4()
            .get()
    }
}
