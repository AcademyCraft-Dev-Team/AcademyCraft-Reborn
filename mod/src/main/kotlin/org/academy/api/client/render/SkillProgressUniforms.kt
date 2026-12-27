package org.academy.api.client.render

import org.academy.api.client.render.gpu.Std140Builder
import org.academy.api.client.render.gpu.Std140SizeCalculator
import org.academy.api.client.render.gpu.DynamicGpuData
import java.nio.ByteBuffer

class SkillProgressUniforms(val progress: Float) : DynamicGpuData {
    override fun write(buffer: ByteBuffer) {
        Std140Builder.intoBuffer(buffer).putFloat(progress)
    }

    companion object {
        val UBO_SIZE: Int = Std140SizeCalculator().putFloat().get()
    }
}
