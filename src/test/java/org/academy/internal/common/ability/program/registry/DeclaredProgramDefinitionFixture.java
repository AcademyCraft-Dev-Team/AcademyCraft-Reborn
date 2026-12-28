package org.academy.internal.common.ability.program.registry;

import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramExecutionFrame;
import org.academy.internal.common.ability.program.ProgramVm;
import org.academy.internal.common.ability.program.ProgramVmResult;
import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.editor.DeclaredProgramCatalogFixture;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Exercises unchanged skill effects and historical graphs without registering their port types in the editor. */
public final class DeclaredProgramDefinitionFixture {
    private static final Map<Identifier, AbilityProgramDefinition> DEFINITIONS = new ConcurrentHashMap<>();

    private DeclaredProgramDefinitionFixture() {}

    public static AbilityProgramDefinition require(Identifier category) {
        return DEFINITIONS.computeIfAbsent(category, id -> {
            var live = AbilityProgramDefinitions.require(id);
            return new AbilityProgramDefinition(id, live.categoryNodeTypes(), live.categoryExecutors(),
                    DeclaredProgramCatalogFixture.from(live.editorCatalog()), live.limits(), live.spatialLimits());
        });
    }

    public static AbilityProgramDefinition mentalout() {
        return require(PrecisionProgramNodeCatalog.MENTALOUT);
    }

    public static Collection<AbilityProgramDefinition> all() {
        return AbilityProgramDefinitions.all().stream().map(definition -> require(definition.category())).toList();
    }

    public static ProgramVmResult execute(Identifier category, CompiledProgram program, long gameTime, Object runtime,
                                          ProgramActionTransaction transaction) {
        int maxNodes = ProgramLimits.DEFAULT.maxNodes();
        return new ProgramVm.Session(program).run(gameTime, maxNodes * maxNodes + 1, require(category).executors(),
                new ProgramExecutionFrame(transaction, runtime));
    }
}
