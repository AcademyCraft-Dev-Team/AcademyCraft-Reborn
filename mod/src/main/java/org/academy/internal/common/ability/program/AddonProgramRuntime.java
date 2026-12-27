package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.compile.ProgramCompileResult;
import org.academy.api.common.ability.program.precision.PrecisionGraph;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.program.compile.PrecisionProgramCompilation;
import org.academy.internal.common.ability.program.compile.ProgramGraphValidator;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.ProgramExecutorLookup;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

public final class AddonProgramRuntime implements ProgramRuntime {
    private record ActiveSession(ProgramVm.Session delegate) implements Session {
        @Override
        public ProgramVmResult run(long gameTime, int fuel, Handlers executors, @Nullable Object attachment) {
            return delegate.run(gameTime, fuel, lookup(executors), attachment);
        }
    }

    static ProgramExecutorLookup lookup(Handlers source) {
        return id -> adapt(source.find(id));
    }

    private static <C> @Nullable ProgramNodeExecutor<C> adapt(@Nullable NodeHandler<C> handler) {
        return handler == null ? null : handler::execute;
    }

    private static ServerProgramScheduler.SessionKey keyOf(SessionKey key) {
        return new ServerProgramScheduler.SessionKey(key.ownerId(), key.category(), key.programId(), key.slot());
    }

    private static ExecutionOutcome outcome(AbilityProgramManager.ExecutionOutcome value) {
        return new ExecutionOutcome(value.successful(), value.deferred(), value.nodeId(), value.vmDiagnostic(),
                value.port(), value.detail());
    }

    @Override
    public Reach query(ServerPlayer player, ResourceLocation category) {
        return ProgramReach.query(player, category);
    }

    @Override
    public Reach query(ServerPlayer player) {
        return ProgramReach.query(player);
    }

    @Override
    public Reach action(ServerPlayer player, ResourceLocation category) {
        return ProgramReach.action(player, category);
    }

    @Override
    public Reach action(ServerPlayer player) {
        return ProgramReach.action(player);
    }

    @Override
    public Projection requirePoint(ServerPlayer actor, ProgramWorldPosition address) {
        return ProgramProjection.requirePoint(actor, address);
    }

    @Override
    public @Nullable Projection target(ServerPlayer actor, ServerLevel level, Vec3 origin, LivingEntity target) {
        return ProgramProjection.target(actor, level, origin, target);
    }

    @Override
    public @Nullable Projection target(ServerPlayer actor, ServerLevel level, Vec3 origin, Entity target) {
        return ProgramProjection.target(actor, level, origin, target);
    }

    @Override
    public @Nullable Projection targetAny(ServerPlayer actor, ServerLevel level, Vec3 origin, Entity target) {
        return ProgramProjection.targetAny(actor, level, origin, target);
    }

    @Override
    public @Nullable LevelChunk loaded(ServerLevel level, BlockPos pos) {
        return ProgramProjection.loaded(level, pos);
    }

    @Override
    public Projection resolve(NodeContext context, ProgramFactor factor) {
        return ProgramProjection.resolve((ProgramVmContext) context, factor);
    }

    @Override
    public boolean loadedArea(ServerLevel level, AABB box) {
        return ProgramProjection.loadedArea(level, box);
    }

    @Override
    public ProgramActionFailure unavailable() {
        return ProgramProjection.unavailable();
    }

    @Override
    public Frame frame(ProgramActionTransaction transaction, @Nullable Object environment) {
        return new ProgramExecutionFrame(transaction, environment);
    }

    @Override
    public Frame frame(ProgramActionTransaction transaction, @Nullable Object environment, @Nullable Invocation invocation, @Nullable LongSupplier gameTime) {
        return new ProgramExecutionFrame(transaction, environment, (ProgramInvocationContext) invocation, gameTime);
    }

    @Override
    public Targets targets(ServerPlayer player, ResourceLocation category, int maximumResults) {
        return new ServerProgramTargetResolver(player, category, maximumResults);
    }

    @Override
    public boolean isSupportedCategory(@Nullable ResourceLocation category) {
        return AbilityProgramManager.isSupportedCategory(category);
    }

    @Override
    public void executeBlockEvent(ServerPlayer owner, ResourceLocation category, String name, ProgramBlockEvent event) {
        AbilityProgramManager.executeBlockEvent(owner, category, name, event);
    }

    @Override
    public boolean admitBlockEffect(ServerPlayer owner, ResourceLocation category, long gameTime) {
        return AbilityProgramManager.admitBlockEffect(owner, category, gameTime);
    }

    @Override
    public ProgramVmDiagnostic precisionDiagnostic(PrecisionGraph.Diagnostic diagnostic) {
        return AbilityProgramManager.precisionDiagnostic(diagnostic);
    }

    @Override
    public ProgramVmResult settlementFailure(ProgramActionTransaction.Result transaction) {
        return AbilityProgramManager.settlementFailure(transaction);
    }

    @Override
    public ProgramCompileResult compile(PrecisionGraph graph) {
        return PrecisionProgramCompilation.compile(graph);
    }

    @Override
    public ProgramCompileResult compile(ProgramGraph graph) {
        return PrecisionProgramCompilation.compile(graph);
    }

    @Override
    public ProgramCompileResult compile(AbilityProgram program) {
        return PrecisionProgramCompilation.compile(program);
    }

    @Override
    public ProgramValidationResult validate(ProgramGraph graph, ProgramCompileContext context, ProgramNodeLookup lookup) {
        return ProgramGraphValidator.validate(graph, context, lookup);
    }

    @Override
    public void distant(ServerPlayer actor, ServerLevel level, Vec3 center, double inner, double outer, Predicate<Entity> acceptMore) {
        ProgramProjectionIndex.distant(actor, level, center, inner, outer, acceptMore);
    }

    @Override
    public void settled(@Nullable Invocation invocation, ProgramRunStatus.Phase phase, int nodeId, ProgramVmDiagnostic diagnostic, @Nullable String port, @Nullable String detail, boolean rollbackIncomplete, long worldTick) {
        ProgramRunObservations.settled((ProgramInvocationContext) invocation, phase, nodeId, diagnostic, port, detail, rollbackIncomplete, worldTick);
    }

    @Override
    public boolean acceptsManualExecution(CompiledProgram program) {
        return ProgramTriggers.acceptsManualExecution(program);
    }

    @Override
    public boolean matches(AbilityProgram program, Trigger expected, @Nullable Movement movement, long gameTime) {
        return ProgramTriggers.matches(program, ProgramTriggers.Type.valueOf(expected.name()),
                movement == null ? null : CommonProgramNodeCatalog.MovementCondition.valueOf(movement.name()), gameTime);
    }

    @Override
    public float costMultiplier(AbilityProgram program) {
        return ProgramTriggers.costMultiplier(program);
    }

    @Override
    public boolean matchesHealth(AbilityProgram program, ServerPlayer player, ResourceLocation category, int slot) {
        return ProgramTriggers.matchesHealth(program, player, category, slot);
    }

    @Override
    public ResourceLocation entryId(ResourceLocation category) {
        return BaseAbilityProgramDefinition.entryId(category);
    }

    @Override
    public ProgramNodeType<?> entryType(ResourceLocation category) {
        return BaseAbilityProgramDefinition.entryType(category);
    }

    @Override
    public Session session(CompiledProgram program) {
        return new ActiveSession(new ProgramVm.Session(program));
    }

    @Override
    public boolean contains(MinecraftServer server, SessionKey key) {
        return ServerProgramScheduler.contains(server, keyOf(key));
    }

    @Override
    public boolean resume(MinecraftServer server, SessionKey key, Session session, Handlers executors,
                   @Nullable Object attachment, int fuelPerTick, long logicalTick, long maxLifetimeTicks,
                   BiConsumer<SessionKey, Termination> listener) {
        return ServerProgramScheduler.resume(server, keyOf(key), ((ActiveSession) session).delegate(),
                lookup(executors), attachment, fuelPerTick, logicalTick, maxLifetimeTicks,
                (unused, end) -> listener.accept(key, new Termination(TerminationKind.valueOf(end.kind().name()),
                        end.nodeId(), end.diagnostic(), end.port(), end.detail())));
    }

    @Override
    public Execution execute(CompiledProgram program, ServerPlayer player, ResourceLocation category, int fuelPerTick,
                      Handlers executors, Frame frame, ProgramActionTransaction transaction, @Nullable Invocation invocation) {
        return ServerProgramExecution.execute(program, player, category, fuelPerTick, lookup(executors),
                (ProgramExecutionFrame) frame, transaction, (ProgramInvocationContext) invocation);
    }

    @Override
    public boolean hurt(LivingEntity target, SkillDamageSource original, float amount, float percentage, @Nullable Projection projection, BooleanSupplier ordinary) {
        return ProgramDamage.hurt(ProgramDamage.capture(), target, original, amount, percentage, (ProgramProjection) projection, ordinary);
    }

    @Override
    public ProgramBlockPosition block(NodeContext context, ProgramFactor factor) {
        return (ProgramBlockPosition) ProgramFactorNodes.BridgeKind.BLOCK.unpack((ProgramVmContext) context, factor);
    }

    @Override
    public LivingEntity living(NodeContext context, ProgramFactor factor) {
        return (LivingEntity) ProgramFactorNodes.BridgeKind.LIVING.unpack((ProgramVmContext) context, factor);
    }

    @Override
    public ProgramFactor livingFactor(NodeContext context, LivingEntity entity) {
        return ProgramFactorNodes.BridgeKind.LIVING.pack((ProgramVmContext) context, entity);
    }

    @Override
    public void registerExecutionAdapter(ResourceLocation category, CategoryExecutionAdapter adapter) {
        AbilityProgramManager.registerExecutionAdapter(category, (program, player, cost, slot, invocation) -> {
            var result = adapter.execute(program, player, cost, slot, invocation);
            return new AbilityProgramManager.ExecutionOutcome(result.successful(), result.deferred(), result.nodeId(),
                    result.vmDiagnostic(), result.port(), result.detail());
        });
    }

    @Override
    public ExecutionOutcome failureOutcome(ProgramVmResult vmResult, Optional<ProgramActionTransaction.Result> transactionResult) {
        return outcome(AbilityProgramManager.failureOutcome(vmResult, transactionResult));
    }

    @Override
    public <T extends SkillData> void registerBookMigration(ResourceLocation category, BookMigration<T> migration) {
        AbilityProgramManager.registerBookMigration(category, new AbilityProgramManager.BookMigration<>(
                migration.legacyKey(), migration.replacementKey(), migration.type(), migration.reader()));
    }
}
