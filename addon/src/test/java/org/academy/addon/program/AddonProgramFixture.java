package org.academy.addon.program;

import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.internal.common.ability.program.ProgramGroupAction;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import java.util.LinkedHashMap;

import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;

import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.internal.common.ability.program.ProgramActionTransaction;
import org.academy.internal.common.ability.program.ProgramExecutionFrame;
import org.academy.internal.common.ability.program.ProgramVm;
import org.academy.internal.common.ability.program.ProgramVmResult;
import org.academy.internal.common.ability.program.compile.CompiledProgram;

public final class AddonProgramFixture {
    private AddonProgramFixture() {}

    public static AbilityProgramDefinition require(Identifier category) {
        var live = AbilityProgramDefinitions.require(category);
        return new AbilityProgramDefinition(category, live.categoryNodeTypes(), live.categoryExecutors(),
                from(live.editorCatalog()), live.limits(), live.spatialLimits());
    }

    public static AbilityProgramDefinition mentalout() {
        return require(PrecisionProgramNodeCatalog.CONTROL);
    }

    public static ProgramVmResult execute(Identifier category, CompiledProgram program, long gameTime, Object runtime,
                                          ProgramActionTransaction transaction) {
        int maxNodes = ProgramLimits.DEFAULT.maxNodes();
        return new ProgramVm.Session(program).run(gameTime, maxNodes * maxNodes + 1, require(category).executors(),
                new ProgramExecutionFrame(transaction, runtime));
    }

    public static ProgramEditorNodeCatalog from(ProgramEditorNodeCatalog live) {
        var entries = new LinkedHashMap<net.minecraft.resources.Identifier, ProgramEditorNodeCatalog.Entry>();
        for (var entry : live.entries()) {
            var group = entry.type() instanceof ProgramGroupAction<?> grouped ? grouped : null;
            var type = group == null ? entry.type() : group.original();
            if (type instanceof ProgramFactorCatalog.Adapter<?> adapter && adapter.source().equals(entry.id())) {
                type = adapter.original();
            }
            if (type != entry.type()) entry = original(entry, type);
            entries.put(entry.id(), entry);
        }
        return new ProgramEditorNodeCatalog(live.category(), entries);
    }

    private static <C> ProgramEditorNodeCatalog.Entry original(
            ProgramEditorNodeCatalog.Entry entry, ProgramNodeType<C> type) {
        var configuration = entry.defaultConfiguration();
        configuration.getAsJsonObject().remove(ProgramGroupAction.MODE);
        var decoded = type.configurationCodec().parse(com.mojang.serialization.JsonOps.INSTANCE, configuration).getOrThrow();
        return new ProgramEditorNodeCatalog.Entry(entry.id(), type, configuration, type.resolvedSchema(decoded),
                entry.group(), entry.displayName(), entry.translationKey(), entry.portTranslationPrefix(),
                entry.visible(), entry.metadata());
    }
}
