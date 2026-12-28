package org.academy.internal.common.ability.program.registry;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.api.common.ability.program.ProgramVmResult;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.compile.ProgramCompileResult;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.internal.common.ability.program.ProgramExecutionFrame;
import org.academy.internal.common.ability.program.ProgramVm;
import org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class DeclaredProgramDefinitionFixture {
    private static final Map<ResourceLocation, AbilityProgramDefinition> DEFINITIONS = new ConcurrentHashMap<>();

    private DeclaredProgramDefinitionFixture() {}

    public static CompiledProgram assertCompiled(ProgramCompileResult result) {
        assertTrue(result.valid(), () -> result.diagnostics().toString());
        var program = result.program();
        assertNotNull(program);
        return program;
    }

    public static AbilityProgramDefinition require(ResourceLocation category) {
        return DEFINITIONS.computeIfAbsent(category, id -> {
            var live = AbilityProgramDefinitions.require(id);
            return new AbilityProgramDefinition(id, live.categoryNodeTypes(), live.categoryExecutors(),
                    DeclaredProgramCatalogFixture.from(live.editorCatalog()), live.limits(), live.spatialLimits());
        });
    }

    public static AbilityProgramDefinition precision() {
        return require(PrecisionProgramNodeCatalog.CONTROL);
    }

    public static Collection<AbilityProgramDefinition> all() {
        return AbilityProgramDefinitions.all().stream().map(definition -> require(definition.category())).toList();
    }

    public static ProgramVmResult execute(ResourceLocation category, CompiledProgram program, long gameTime, Object runtime,
                                          ProgramActionTransaction transaction) {
        int maxNodes = ProgramLimits.DEFAULT.maxNodes();
        return new ProgramVm.Session(program).run(gameTime, maxNodes * maxNodes + 1, require(category).executors(),
                new ProgramExecutionFrame(transaction, runtime));
    }
}
