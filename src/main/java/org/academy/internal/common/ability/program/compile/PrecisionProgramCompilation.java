package org.academy.internal.common.ability.program.compile;

import org.academy.internal.common.ability.program.editor.PrecisionProgramImporter;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;


import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramDiagnostic;
import org.academy.api.common.ability.program.ProgramDiagnosticCode;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;

import java.util.List;
import java.util.Set;

/**
 * Shared compiler entry point for mixed common and Mentalout-category program graphs.
 */
public final class PrecisionProgramCompilation {
    private PrecisionProgramCompilation() {
    }

    public static boolean hasAction(AbilityProgram program) {
        return program.graph().nodes().stream().anyMatch(node -> {
            var kind = PrecisionProgramNodeIds.kind(node.type());
            return kind != null && kind.isAction() && !kind.isConditionalBranch();
        });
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
        return AbilityProgramDefinitions.mentalout().compile(graph, Set.of());
    }

    public static ProgramCompileResult compile(AbilityProgram program) {
        return AbilityProgramDefinitions.mentalout().compile(program, Set.of());
    }
}
