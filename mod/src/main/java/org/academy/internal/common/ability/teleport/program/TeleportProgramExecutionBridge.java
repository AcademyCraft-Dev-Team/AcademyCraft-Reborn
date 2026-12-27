package org.academy.internal.common.ability.teleport.program;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.academy.api.server.ability.spatial.SpatialTransferProtection;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.*;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.ProgramExecutorLookup;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

public final class TeleportProgramExecutionBridge {
    private static final int MAX_FUEL = ProgramLimits.DEFAULT.maxNodes()
            * ProgramLimits.DEFAULT.maxNodes() + 1;
    private static final Map<ResourceLocation, ProgramNodeExecutor<?>> EXECUTORS = createExecutors();

    private TeleportProgramExecutionBridge() {
    }

    public static ProgramExecutorLookup categoryExecutors() {
        return EXECUTORS::get;
    }

    public static ServerExecutionResult executeServer(
            CompiledProgram program,
            ServerPlayer player
    ) {
        return executeServer(program, player, 1.0f);
    }

    public static ServerExecutionResult executeServer(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier
    ) {
        return executeServer(program, player, costMultiplier, null);
    }

    public static ServerExecutionResult executeServer(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            @Nullable ProgramInvocationContext invocation
    ) {
        Objects.requireNonNull(player, "player");
        var transaction = ProgramActionTransaction.sequential();
        var execution = ServerProgramExecution.execute(
                program,
                player,
                TeleportProgramNodeCatalog.TELEPORT,
                MAX_FUEL,
                AbilityProgramDefinitions.require(
                        TeleportProgramNodeCatalog.TELEPORT).executors(),
                new ProgramExecutionFrame(
                        transaction,
                        new ServerTeleportProgramRuntime(player, costMultiplier),
                        invocation,
                        player.serverLevel()::getGameTime
                ),
                transaction,
                invocation
        );
        return new ServerExecutionResult(
                execution.vmResult(), execution.transactionResult());
    }

    public static ProgramVmResult execute(
            CompiledProgram program,
            long gameTime,
            TeleportProgramRuntime runtime,
            ProgramActionTransaction transaction
    ) {
        return execute(program, gameTime, runtime, transaction, null, null);
    }

    private static ProgramVmResult execute(
            CompiledProgram program,
            long gameTime,
            TeleportProgramRuntime runtime,
            ProgramActionTransaction transaction,
            @Nullable ProgramInvocationContext invocation,
            @Nullable LongSupplier worldGameTime
    ) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(transaction, "transaction");
        return new ProgramVm.Session(program).run(
                gameTime,
                MAX_FUEL,
                AbilityProgramDefinitions.require(
                        TeleportProgramNodeCatalog.TELEPORT).executors(),
                new ProgramExecutionFrame(transaction, runtime, invocation, worldGameTime)
        );
    }

    private static Map<ResourceLocation, ProgramNodeExecutor<?>> createExecutors() {
        var result = new HashMap<ResourceLocation, ProgramNodeExecutor<?>>();
        put(result, TeleportProgramNodeIds.FILTER_SPATIAL_IMMUNITY, (context, unused, inputs) -> {
            var caster = (Entity) runtime(context).caster();
            return ProgramImmunityFilter.execute(inputs, target -> target instanceof Entity entity
                    && SpatialTransferProtection.isTeleportBlocked(caster, entity));
        });
        put(result, TeleportProgramNodeIds.CASTER, (context, unused, unused2) -> data(
                "entity", ProgramValueTypes.ENTITY_REFERENCE, runtime(context).caster()));
        put(result, TeleportProgramNodeIds.LOOK_TARGET, (context, unused, unused2) ->
                runtime(context).lookTarget()
                        .map(value -> data(
                                "entity", ProgramValueTypes.ENTITY_REFERENCE, value))
                        .orElseGet(() -> ProgramNodeStep.data(Map.of())));
        put(result, TeleportProgramNodeIds.SELF_TELEPORT,
                (ProgramVmContext context,
                 TeleportProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).teleportSelf(
                            worldPosition(inputs, "destination"), configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, TeleportProgramNodeIds.ENTITY_TELEPORT,
                (ProgramVmContext context,
                 TeleportProgramNodeCatalog.TargetTeleportConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).teleportEntity(
                            inputs.requireCompatible(configuration.targetType().port(),
                                    configuration.targetType().valueType()).value(),
                            inputs.requireCompatible(
                                    "destination", ProgramValueTypes.CONTROL_DESTINATION).value(),
                            optionalDirection(inputs, "direction"),
                            configuration.power(),
                            configuration.targetType()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT,
                (ProgramVmContext context,
                 TeleportProgramNodeCatalog.BlockItemTeleportConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var slot = inputs.first("slot")
                            .map(value -> (Integer) value.value())
                            .orElse(0);
                    stage(context, runtime(context).teleportBlockOrItem(
                            blockPosition(inputs, "position"), slot, configuration.mode(), configuration.damage(),
                            configuration.power(), optionalDirection(inputs, "direction")));
                    return ProgramNodeStep.next("flow");
                });
        put(result, TeleportProgramNodeIds.SPACE_SAFETY, (context, unused, inputs) -> data(
                "result",
                ProgramValueTypes.BOOLEAN,
                runtime(context).isSpaceSafe(
                        entity(inputs, "entity"), worldPosition(inputs, "position"))));
        return Map.copyOf(result);
    }

    private static TeleportProgramRuntime runtime(ProgramVmContext context) {
        return context.attachment(ProgramExecutionFrame.class)
                .flatMap(frame -> frame.environment(TeleportProgramRuntime.class))
                .orElseThrow(() -> new IllegalStateException(
                        "Missing Teleport program runtime"));
    }

    private static void stage(
            ProgramVmContext context,
            ProgramActionTransaction.ProgramAction action
    ) {
        var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
        frame.stage(context, Objects.requireNonNull(
                action, "Teleport runtime returned a null action"));
    }

    private static Object entity(ProgramInputView inputs, String port) {
        return inputs.requireCompatible(port, ProgramValueTypes.ENTITY_REFERENCE).value();
    }

    private static ProgramWorldPosition worldPosition(ProgramInputView inputs, String port) {
        return (ProgramWorldPosition) inputs.requireCompatible(
                port, ProgramValueTypes.WORLD_POSITION).value();
    }

    private static ProgramBlockPosition blockPosition(
            ProgramInputView inputs,
            String port
    ) {
        return (ProgramBlockPosition)
                inputs.requireCompatible(port, ProgramValueTypes.BLOCK_POSITION).value();
    }

    private static @Nullable ProgramDirection optionalDirection(ProgramInputView inputs, String port) {
        return inputs.first(port).map(value -> (ProgramDirection) value.value()).orElse(null);
    }

    private static <T> ProgramNodeStep data(
            String port,
            ProgramValueType type,
            T value
    ) {
        return ProgramNodeStep.data(Map.of(
                port,
                new ProgramValue<>(type, Objects.requireNonNull(value, "Program output"))
        ));
    }

    private static <C> void put(
            Map<ResourceLocation, ProgramNodeExecutor<?>> result,
            ResourceLocation id,
            ProgramNodeExecutor<C> executor
    ) {
        if (result.putIfAbsent(id, executor) != null) {
            throw new IllegalStateException("Duplicate Teleport program executor " + id);
        }
    }

    public record ServerExecutionResult(
            ProgramVmResult vmResult,
            Optional<ProgramActionTransaction.Result> transactionResult
    ) {
        public boolean successful() {
            return vmResult.status() == ProgramVmResult.Status.SUSPENDED
                    || vmResult.status() == ProgramVmResult.Status.FUEL_EXHAUSTED
                    || vmResult.status() == ProgramVmResult.Status.COMPLETED
                    && transactionResult.map(ProgramActionTransaction.Result::successful)
                    .orElse(false);
        }
    }
}
