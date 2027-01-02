package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.text.record.TextBlobRecord

internal class LocalDrawing(val ops: List<Op>) {
    class Op(val command: DrawCommand, val pose: PoseStack.Pose, val alpha: Float)

    val estimatedBytes = 128L + ops.sumOf {
        val text = it.command as? TextBlobRecord
        256L + 2L * (text?.text?.length ?: 0) + it.command.uniforms.sumOf { binding -> binding.size.toLong() }
    }

    val isValid get() = ops.none { op -> op.command.textures.any { it.view.isClosed } }
}
