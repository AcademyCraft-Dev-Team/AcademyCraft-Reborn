package org.academy.api.client.ability.program

import net.minecraft.network.chat.Component
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.common.ability.program.AbilityProgram
import org.academy.api.common.ability.program.ProgramExecutionFeedbackType
import org.academy.api.common.ability.program.precision.PrecisionGraph

abstract class ProgramWindow protected constructor(title: Component) : UiScreen(title) {
    abstract fun applyServerState(selectedSlot: Int, serverProgram: AbilityProgram, serverRevision: Long)

    abstract fun applyResult(
        resultSlot: Int,
        type: ProgramExecutionFeedbackType,
        serverRevision: Long,
        result: PrecisionGraph.Diagnostic,
        nodeId: Int
    )
}
