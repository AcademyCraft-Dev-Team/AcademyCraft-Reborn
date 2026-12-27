package org.academy.addon.common.darkmatter.program;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.ProgramRuntime.*;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.academy.AcademyServices.PROGRAM_RUNTIME;

public final class DarkmatterProgramExecutionBridge {
    private static final int MAX_FUEL = ProgramLimits.DEFAULT.maxNodes()
            * ProgramLimits.DEFAULT.maxNodes() + 1;
    private static final Map<ResourceLocation, NodeHandler<?>> EXECUTORS = createExecutors();

    private DarkmatterProgramExecutionBridge() {
    }

    public static Handlers categoryExecutors() {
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
            @Nullable Invocation invocation
    ) {
        Objects.requireNonNull(player, "player");
        var transaction = ProgramActionTransaction.sequential();
        var execution = PROGRAM_RUNTIME.execute(
                program,
                player,
                DarkmatterProgramNodeCatalog.DARKMATTER,
                invocation != null && invocation.blockEvent().isPresent() ? 256 : MAX_FUEL,
                PROGRAM_CATALOGS.require(
                        DarkmatterProgramNodeCatalog.DARKMATTER).executors(),
                PROGRAM_RUNTIME.frame(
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
            @Nullable Invocation invocation,
            @Nullable LongSupplier worldGameTime
    ) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(transaction, "transaction");
        return PROGRAM_RUNTIME.session(program).run(
                gameTime,
                MAX_FUEL,
                PROGRAM_CATALOGS.require(
                        DarkmatterProgramNodeCatalog.DARKMATTER).executors(),
                PROGRAM_RUNTIME.frame(transaction, runtime, invocation, worldGameTime)
        );
    }

    private static Map<ResourceLocation, NodeHandler<?>> createExecutors() {
        var result = new HashMap<ResourceLocation, NodeHandler<?>>();
        put(result, DarkmatterProgramNodeIds.CASTER, (context, unused, unused2) -> data(
                "entity", ProgramValueTypes.ENTITY_REFERENCE, runtime(context).caster()));
        put(result, DarkmatterProgramNodeIds.LOOK_TARGET, (context, unused, unused2) ->
                runtime(context).lookTarget()
                        .map(value -> data(
                                "entity", ProgramValueTypes.ENTITY_REFERENCE, value))
                        .orElseGet(() -> ProgramNodeStep.data(Map.of())));
        put(result, DarkmatterProgramNodeIds.PHASE_STATE, (context, unused, unused2) -> {
            var state = runtime(context).phaseState();
            return ProgramNodeStep.data(Map.of(
                    "alpha", new ProgramValue<>(ProgramValueTypes.FLOAT, state.alpha()),
                    "beta", new ProgramValue<>(ProgramValueTypes.FLOAT, state.beta()),
                    "gamma", new ProgramValue<>(ProgramValueTypes.FLOAT, state.gamma()),
                    "matter", new ProgramValue<>(ProgramValueTypes.FLOAT, state.matter()),
                    "capacity", new ProgramValue<>(ProgramValueTypes.FLOAT, state.capacity())
            ));
        });
        put(result, DarkmatterProgramNodeIds.DISASSEMBLE,
                (NodeContext context,
                 DarkmatterProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    var targets = (ProgramFactor.Collection) inputs.require("targets", ProgramValueTypes.FACTOR_COLLECTION).value();
                    var runtime = runtime(context);
                    stage(context, runtime instanceof ServerDarkmatterProgramRuntime server
                            ? server.disassemble(targets, configuration.power(),
                            phase -> PROGRAM_RUNTIME.resolve(context, phase))
                            : runtime.disassemble(targets, configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, DarkmatterProgramNodeIds.DARKMATTER_CUT,
                (NodeContext context,
                 DarkmatterProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).darkmatterCut(
                            direction(inputs, "direction"), configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        put(result, DarkmatterProgramNodeIds.DARKMATTER_INTERFERENCE,
                (NodeContext context, Integer seconds, ProgramInputView inputs) -> {
                    var ticks = seconds * 20;
                    stage(context, runtime(context).darkmatterInterference(direction(inputs, "direction"), ticks));
                    return ProgramNodeStep.yield("flow", ticks);
                });
        put(result, DarkmatterProgramNodeIds.CREATE_BEETLE,
                (NodeContext context,
                 DarkmatterProgramNodeCatalog.PowerConfiguration configuration,
                 ProgramInputView inputs) -> {
                    stage(context, runtime(context).createBeetle(
                            worldPosition(inputs, "position"), configuration.power()));
                    return ProgramNodeStep.next("flow");
                });
        return Map.copyOf(result);
    }

    private static DarkmatterProgramRuntime runtime(NodeContext context) {
        return context.attachment(Frame.class)
                .flatMap(frame -> frame.environment(DarkmatterProgramRuntime.class))
                .orElseThrow(() -> new IllegalStateException(
                        "Missing Darkmatter program runtime"));
    }

    private static void stage(
            NodeContext context,
            ProgramActionTransaction.ProgramAction action
    ) {
        var frame = context.attachment(Frame.class).orElseThrow();
        frame.stage(context, Objects.requireNonNull(
                action, "Darkmatter runtime returned a null action"));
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
            Map<ResourceLocation, NodeHandler<?>> result,
            ResourceLocation id,
            NodeHandler<C> executor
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
