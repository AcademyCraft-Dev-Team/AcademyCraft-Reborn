package org.academy.addon;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.AcademyCraft;
import org.academy.addon.common.darkmatter.program.DarkmatterProgramDefinition;
import org.academy.addon.common.darkmatter.program.DarkmatterProgramExecutionBridge;
import org.academy.addon.common.darkmatter.program.DarkmatterProgramNodeCatalog;
import org.academy.addon.common.mentalout.precision.MentaloutProgramDefinition;
import org.academy.addon.common.mentalout.precision.PrecisionOperationRuntime;
import org.academy.addon.common.mentalout.skills.lv5.PrecisionOperation;
import org.academy.addon.common.world.entity.ability.DarkmatterBeetle;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.addon.server.ability.mentalout.MentaloutEffects;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.ProgramRuntime.BookMigration;
import org.academy.api.common.ability.program.ProgramRuntime.ExecutionOutcome;
import org.academy.api.common.ability.program.ProgramRuntime.Invocation;
import org.academy.api.common.ability.program.ProgramRuntime.SessionKey;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.api.common.registries.Registries;

import java.util.List;
import java.util.Map;

import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.academy.AcademyServices.PROGRAM_RUNTIME;

final class AddonPrograms {
    private AddonPrograms() {
    }

    static void registerNodes(IEventBus bus) {
        if (!ProgramBindings.CONSTRUCTION.equals("darkmatter") || !ProgramBindings.CONTROL.equals("mentalout")) {
            throw new IllegalStateException("Missing addon program bindings");
        }
        var nodes = DeferredRegister.create(Registries.Keys.PROGRAM_NODE_TYPES, AcademyCraft.MOD_ID);
        for (var definition : Definitions.ALL) {
            definition.categoryNodeTypes().forEach((id, type) -> nodes.register(id.getPath(), () -> type));
        }
        nodes.register(bus);
    }

    private static final class Definitions {
        static final List<ProgramCatalogs.Definition> ALL = definitions();

        private static List<ProgramCatalogs.Definition> definitions() {
            AbilityProgramSpatialRanges.register(DarkmatterProgramNodeCatalog.DARKMATTER, ProgramSpatialLimits.uniform(48));
            AbilityProgramSpatialRanges.register(PrecisionProgramNodeCatalog.CONTROL, ProgramSpatialLimits.uniform(64));
            return List.of(DarkmatterProgramDefinition.create(), MentaloutProgramDefinition.create());
        }
    }

    static void setup() {
        ProgramCategoryHooks.registerInputAliases(AcademyCraft.academy("program/core/action/darkmatter_construct"),
                Map.of("disguise_name", "jade_disguise"));
        ProgramCategoryHooks.registerAttention(MentaloutEffects::takeAttention);
        ProgramCategoryHooks.registerGeneratedTargets(entity -> entity instanceof DarkmatterBeetle,
                block -> block instanceof DarkmatterConfigurableBlock);
        Definitions.ALL.forEach(PROGRAM_CATALOGS::registerDefinition);
        PROGRAM_RUNTIME.registerExecutionAdapter(DarkmatterProgramNodeCatalog.DARKMATTER, AddonPrograms::executeDarkmatter);
        PROGRAM_RUNTIME.registerExecutionAdapter(PrecisionProgramNodeCatalog.CONTROL, AddonPrograms::executeMentalout);
        PROGRAM_RUNTIME.registerBookMigration(PrecisionProgramNodeCatalog.CONTROL,
                new BookMigration<>(PrecisionOperation.Data.ID.toString(),
                        AcademyCraft.academy("wide_area_interference").toString(),
                        PrecisionOperation.Data.class, PrecisionOperation.Data::programBook));
    }

    private static ExecutionOutcome executeDarkmatter(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int ignoredSlot,
            Invocation invocation
    ) {
        var execution = DarkmatterProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return PROGRAM_RUNTIME.failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static ExecutionOutcome executeMentalout(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            Invocation invocation
    ) {
        var execution = PrecisionOperationRuntime.execute(
                player, slot, program, false, costMultiplier, invocation);
        if (execution.state() != PrecisionOperationRuntime.ExecutionState.FAILED) {
            return ExecutionOutcome.success(PROGRAM_RUNTIME.contains(
                    player.serverLevel().getServer(),
                    new SessionKey(
                            player.getUUID(),
                            PrecisionProgramNodeCatalog.CONTROL,
                            invocation.programId(),
                            invocation.slot()
                    )
            ));
        }
        var failure = execution.vmFailure();
        if (failure != null) {
            return new ExecutionOutcome(false, false, failure.nodeId(), failure.diagnostic(),
                    failure.port(), failure.detail());
        }
        return new ExecutionOutcome(
                false,
                false,
                execution.nodeId(),
                PROGRAM_RUNTIME.precisionDiagnostic(execution.diagnostic()),
                null,
                null
        );
    }
}
