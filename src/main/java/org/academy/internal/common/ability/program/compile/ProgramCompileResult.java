package org.academy.internal.common.ability.program.compile;

import org.academy.api.common.ability.program.ProgramDiagnostic;
import org.jspecify.annotations.Nullable;

import java.util.List;

public record ProgramCompileResult(
        @Nullable CompiledProgram program,
        List<ProgramDiagnostic> diagnostics
) {
    public ProgramCompileResult {
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }

    public @Nullable CompiledProgram programIfValid() {
        return diagnostics.isEmpty() ? program : null;
    }

    public boolean valid() {
        return programIfValid() != null;
    }
}
