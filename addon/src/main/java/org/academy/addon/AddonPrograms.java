package org.academy.addon;

import org.academy.api.common.ability.program.ProgramBindings;
import net.minecraft.server.level.ServerPlayer;
import org.academy.AcademyCraft;
import org.academy.addon.common.darkmatter.program.DarkmatterProgramExecutionBridge;
import org.academy.addon.common.darkmatter.program.DarkmatterProgramNodeCatalog;
import org.academy.addon.common.mentalout.precision.PrecisionOperationRuntime;
import org.academy.addon.common.mentalout.skills.lv5.PrecisionOperation;
import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.AbilityProgramSpatialRanges;
import org.academy.api.common.ability.program.ProgramSpatialLimits;

import java.util.*;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.registries.Registries;
import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.program.AbilityProgramManager.ExecutionOutcome;
import org.academy.addon.common.darkmatter.program.DarkmatterProgramDefinition;
import org.academy.addon.common.mentalout.precision.MentaloutProgramDefinition;

final class AddonPrograms {
    private AddonPrograms() {
    }

    static void registerNodes(IEventBus bus) {
        if (!ProgramBindings.CONSTRUCTION.equals("darkmatter") || !ProgramBindings.CONTROL.equals("mentalout")) {
            throw new IllegalStateException("Missing addon program bindings");
        }
        var nodes = DeferredRegister.<ProgramNodeType<?>>create(Registries.Keys.PROGRAM_NODE_TYPES, AcademyCraft.MOD_ID);
        for (var definition : Definitions.ALL) {
            definition.categoryNodeTypes().forEach((id, type) -> nodes.register(id.getPath(), () -> type));
        }
        nodes.register(bus);
    }

    private static final class Definitions {
        static final List<AbilityProgramDefinition> ALL = definitions();

        private static List<AbilityProgramDefinition> definitions() {
            AbilityProgramSpatialRanges.register(DarkmatterProgramNodeCatalog.DARKMATTER, ProgramSpatialLimits.uniform(48));
            AbilityProgramSpatialRanges.register(PrecisionProgramNodeCatalog.CONTROL, ProgramSpatialLimits.uniform(64));
            return List.of(DarkmatterProgramDefinition.create(), MentaloutProgramDefinition.create());
        }
    }

    static void setup() {
        ProgramCategoryHooks.registerAttention(org.academy.addon.server.ability.mentalout.MentaloutEffects::takeAttention);
        ProgramCategoryHooks.registerGeneratedTargets(entity -> entity instanceof org.academy.addon.common.world.entity.ability.DarkmatterBeetle,
                block -> block instanceof org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock);
        Definitions.ALL.forEach(AbilityProgramDefinitions::registerDefinition);
        AbilityProgramManager.registerExecutionAdapter(DarkmatterProgramNodeCatalog.DARKMATTER, AddonPrograms::executeDarkmatter);
        AbilityProgramManager.registerExecutionAdapter(PrecisionProgramNodeCatalog.CONTROL, AddonPrograms::executeMentalout);
        AbilityProgramManager.registerBookMigration(PrecisionProgramNodeCatalog.CONTROL,
                new AbilityProgramManager.BookMigration<>(PrecisionOperation.Data.ID.toString(),
                        AcademyCraft.academy("wide_area_interference").toString(),
                        PrecisionOperation.Data.class, PrecisionOperation.Data::programBook));
    }

    private static ExecutionOutcome executeDarkmatter(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = DarkmatterProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return AbilityProgramManager.failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static ExecutionOutcome executeMentalout(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = PrecisionOperationRuntime.execute(
                player, slot, program, false, costMultiplier, invocation);
        if (execution.state() != PrecisionOperationRuntime.ExecutionState.FAILED) {
            return ExecutionOutcome.success(ServerProgramScheduler.contains(
                    player.level().getServer(),
                    new ServerProgramScheduler.SessionKey(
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
                AbilityProgramManager.precisionDiagnostic(execution.diagnostic()),
                null,
                null
        );
    }
}
