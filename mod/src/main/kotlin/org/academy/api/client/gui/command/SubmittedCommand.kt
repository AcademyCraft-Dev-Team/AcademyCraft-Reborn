package org.academy.api.client.gui.command

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.frame.DrawOccurrence
import org.academy.api.client.gui.render.ScissorRect
import java.util.*

data class SubmittedCommand(
    val command: DrawCommand,
    val pose: PoseStack.Pose,
    val scissorRect: ScissorRect?,
    val commandIndex: Int = 0,
    val alphaMul: Float = 1.0f,
    val expansionIndex: Int = 0,
    val occurrence: DrawOccurrence? = null
) {
    val resourceKey: Long = calculateResourceKey(command)

    companion object {
        private fun calculateResourceKey(command: DrawCommand): Long {
            return Objects.hash(command.textures, command.uniforms).toLong()
        }
    }
}
