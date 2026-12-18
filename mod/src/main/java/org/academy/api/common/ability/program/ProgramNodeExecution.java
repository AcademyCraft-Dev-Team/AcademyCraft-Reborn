package org.academy.api.common.ability.program;

@FunctionalInterface
public interface ProgramNodeExecution<C> {
    ProgramNodeStep execute(
            ProgramExecutionContext context,
            C configuration,
            ProgramInputView inputs
    );
}
