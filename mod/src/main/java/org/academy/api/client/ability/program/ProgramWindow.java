package org.academy.api.client.ability.program;

import net.minecraft.network.chat.Component;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramExecutionFeedbackType;
import org.academy.api.common.ability.program.precision.PrecisionGraph;

public abstract class ProgramWindow extends UiScreen {
    protected ProgramWindow(Component title) {
        super(title);
    }

    public abstract void applyServerState(int selectedSlot, AbilityProgram serverProgram, long serverRevision);

    public abstract void applyResult(int resultSlot, ProgramExecutionFeedbackType type, long serverRevision,
                                     PrecisionGraph.Diagnostic result, int nodeId);
}
