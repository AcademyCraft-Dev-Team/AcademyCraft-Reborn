package org.academy.internal.common.ability.program.compile;

import org.academy.api.common.ability.program.compile.ProgramCompileResult;
import org.academy.api.common.ability.program.editor.PrecisionProgramImporter;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramDiagnostic;
import org.academy.api.common.ability.program.ProgramDiagnosticCode;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.precision.PrecisionGraph;

import java.util.List;
import java.util.Set;

public final class PrecisionProgramCompilation {
    private PrecisionProgramCompilation() {
    }

    public static ProgramCompileResult compile(PrecisionGraph graph) {
        var imported = PrecisionProgramImporter.importGraph(graph);
        if (!imported.valid()) {
            return new ProgramCompileResult(
                    null,
                    List.of(ProgramDiagnostic.graph(
                            ProgramDiagnosticCode.INVALID_CONFIGURATION
                    ))
            );
        }
        return compile(imported.graph());
    }

    public static ProgramCompileResult compile(ProgramGraph graph) {
        return AbilityProgramDefinitions.precision().compile(graph, Set.of());
    }

    public static ProgramCompileResult compile(AbilityProgram program) {
        return AbilityProgramDefinitions.precision().compile(program, Set.of());
    }
}
