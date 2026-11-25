package org.academy.internal.common.ability.darkmatter.program;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.ProgramExecutorLookup;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * Shared-VM execution gateway for Darkmatter programs.
 */
public final class DarkmatterProgramExecutionBridge {
    private static final int MAX_FUEL = ProgramLimits.DEFAULT.maxNodes()
            * ProgramLimits.DEFAULT.maxNodes() + 1;
    private static final Map<Identifier, ProgramNodeExecutor<?>> EXECUTORS = createExecutors();

    private DarkmatterProgramExecutionBridge() {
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
            ProgramInvocationContext invocation
    ) {
        Objects.requireNonNull(player, "player");
        var transaction = ProgramActionTransaction.sequential();
        var execution = ServerProgramExecution.execute(
                program,
                player,
                DarkmatterProgramNodeCatalog.DARKMATTER,
                invocation != null && invocation.blockEvent().isPresent() ? 256 : MAX_FUEL,
                AbilityProgramDefinitions.require(
                        DarkmatterProgramNodeCatalog.DARKMATTER).executors(),
                new ProgramExecutionFrame(
                        transaction,
                        new ServerDarkmatterProgramRuntime(player, costMultiplier,
                                invocation == null ? null : invocation.blockEvent().orElse(null)),
                        invocation,
                        player.level()::getGameTime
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
            DarkmatterProgramRuntime runtime,
            ProgramActionTransaction transaction
    ) {
        return execute(program, gameTime, runtime, transaction, null, null);
    }

    private static ProgramVmResult execute(
            CompiledProgram program,
            long gameTime,
            DarkmatterProgramRuntime runtime,
            ProgramActionTransaction transaction,
            ProgramInvocationContext invocation,
            LongSupplier worldGameTime
    ) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(transaction, "transaction");
        return new ProgramVm.Session(program).run(
                gameTime,
                MAX_FUEL,
                AbilityProgramDefinitions.require(
                        DarkmatterProgramNodeCatalog.DARKMATTER).executors(),
                new ProgramExecutionFrame(transaction, runtime, invocation, worldGameTime)
        );
    }

    private static Map<Identifier, ProgramNodeExecutor<?>> createExecutors() {
        var result = new HashMap<Identifier, ProgramNodeExecutor<?>>();
        put(result, DarkmatterProgramNodeIds.CASTER, (context, _, _) -> data(
                "entity", ProgramValueTypes.ENTITY_REFERENCE, runtime(context).caster()));
        put(result, DarkmatterProgramNodeIds.LOOK_TARGET, (context, _, _) ->
                runtime(context).lookTarget()
                        .map(value -> data(
                                "entity", ProgramValueTypes.ENTITY_REFERENCE, value))
                        .orElseGet(() -> ProgramNodeStep.data(Map.of())));
        put(result, DarkmatterProgramNodeIds.PHASE_STATE, (context, _, _) -> {
            var state = runtime(context).phaseState();
            return ProgramNodeStep.data(Map.of(
                    "alpha", new ProgramValue<>(ProgramValueTypes.FLOAT, state.alpha()),
                    "beta", new ProgramValue<>(ProgramValueTypes.FLOAT, state.beta()),
                    "gamma", new ProgramValue<>(ProgramValueTypes.FLOAT, state.gamma()),
                    "matter", new ProgramValue<>(ProgramValueTypes.FLOAT, state.matter()),
                    "capacity", new ProgramValue<>(ProgramValueTypes.FLOAT, state.capacity())
            ));
        });
        put(result, DarkmatterProgramNodeIds.DISASSEMBLE_BLOCK,
                (ProgramVmContext context,
                 DarkmatterProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).disassembleBlock(
                            blockPosition(inputs, "block"), configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, DarkmatterProgramNodeIds.DISASSEMBLE_ENTITY,
                (ProgramVmContext context,
                 DarkmatterProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).disassembleEntity(
                            entity(inputs, "entity"), configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, DarkmatterProgramNodeIds.DARKMATTER_CUT,
                (ProgramVmContext context,
                 DarkmatterProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).darkmatterCut(
                            direction(inputs, "direction"), configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, DarkmatterProgramNodeIds.DARKMATTER_INTERFERENCE,
                (ProgramVmContext context, Integer seconds, ProgramInputView inputs) -> {
                    var ticks = seconds * 20;
                    stage(context, runtime(context).darkmatterInterference(direction(inputs, "direction"), ticks));
                    return ProgramNodeStep.yield("flow", ticks);
                });
        put(result, DarkmatterProgramNodeIds.CREATE_BEETLE,
                (ProgramVmContext context,
                 DarkmatterProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).createBeetle(
                            worldPosition(inputs, "position"), configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, DarkmatterProgramNodeIds.DISASSEMBLY_FIELD,
                (ProgramVmContext context,
                 DarkmatterProgramNodeCatalog.FieldConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var runtime = runtime(context);
                    var targets = entities(inputs, "entities");
                    for (var index = 0;
                         index < Math.min(targets.size(), configuration.maximumTargets());
                         index++) {
                        stage(context, runtime.disassembleEntity(
                                targets.get(index), configuration.power()));
                    }
                    return ProgramNodeStep.next("flow");
                });
        return Map.copyOf(result);
    }

    private static DarkmatterProgramRuntime runtime(ProgramVmContext context) {
        return context.attachment(ProgramExecutionFrame.class)
                .flatMap(frame -> frame.environment(DarkmatterProgramRuntime.class))
                .orElseThrow(() -> new IllegalStateException(
                        "Missing Darkmatter program runtime"));
    }

    private static void stage(
            ProgramVmContext context,
            ProgramActionTransaction.ProgramAction action
    ) {
        var frame = context.attachment(ProgramExecutionFrame.class).orElseThrow();
        frame.stage(context, Objects.requireNonNull(
                action, "Darkmatter runtime returned a null action"));
    }

    private static ProgramBlockPosition blockPosition(ProgramInputView inputs, String port) {
        return (ProgramBlockPosition) inputs.requireCompatible(
                port, ProgramValueTypes.BLOCK_POSITION).value();
    }

    private static Object entity(ProgramInputView inputs, String port) {
        return inputs.requireCompatible(port, ProgramValueTypes.ENTITY_REFERENCE).value();
    }

    private static List<?> entities(ProgramInputView inputs, String port) {
        var value = inputs.requireCompatible(port, ProgramValueTypes.ENTITY_SET).value();
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("Program entity set input is invalid");
        }
        return list;
    }

    private static ProgramDirection direction(ProgramInputView inputs, String port) {
        return (ProgramDirection) inputs.requireCompatible(
                port, ProgramValueTypes.DIRECTION).value();
    }

    private static ProgramWorldPosition worldPosition(
            ProgramInputView inputs,
            String port
    ) {
        return (ProgramWorldPosition)
                inputs.requireCompatible(port, ProgramValueTypes.WORLD_POSITION).value();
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
            Map<Identifier, ProgramNodeExecutor<?>> result,
            Identifier id,
            ProgramNodeExecutor<C> executor
    ) {
        if (result.putIfAbsent(id, executor) != null) {
            throw new IllegalStateException("Duplicate Darkmatter program executor " + id);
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
