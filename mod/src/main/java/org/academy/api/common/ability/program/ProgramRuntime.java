package org.academy.api.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.compile.ProgramCompileResult;
import org.academy.api.common.ability.program.precision.PrecisionGraph;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import org.academy.api.common.damage.SkillDamageSource;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.*;

public interface ProgramRuntime {
    int SLOT_COUNT = 10;
    long MAX_LIFETIME_TICKS = 72_000L;

    Reach query(ServerPlayer player, Identifier category);

    Reach query(ServerPlayer player);

    Reach action(ServerPlayer player, Identifier category);

    Reach action(ServerPlayer player);

    Projection requirePoint(ServerPlayer actor, ProgramWorldPosition address);

    @Nullable Projection target(ServerPlayer actor, ServerLevel level, Vec3 origin, LivingEntity target);

    @Nullable Projection target(ServerPlayer actor, ServerLevel level, Vec3 origin, Entity target);

    @Nullable Projection targetAny(ServerPlayer actor, ServerLevel level, Vec3 origin, Entity target);

    @Nullable LevelChunk loaded(ServerLevel level, BlockPos pos);

    Projection resolve(NodeContext context, ProgramFactor factor);

    boolean loadedArea(ServerLevel level, AABB box);

    ProgramActionFailure unavailable();

    Frame frame(ProgramActionTransaction transaction, @Nullable Object environment);

    Frame frame(ProgramActionTransaction transaction, @Nullable Object environment, @Nullable Invocation invocation, @Nullable LongSupplier gameTime);

    Targets targets(ServerPlayer player, Identifier category, int maximumResults);

    boolean isSupportedCategory(@Nullable Identifier category);

    void executeBlockEvent(ServerPlayer owner, Identifier category, String name, ProgramBlockEvent event);

    boolean admitBlockEffect(ServerPlayer owner, Identifier category, long gameTime);

    ProgramVmDiagnostic precisionDiagnostic(PrecisionGraph.Diagnostic diagnostic);

    ProgramVmResult settlementFailure(ProgramActionTransaction.Result transaction);

    ProgramCompileResult compile(PrecisionGraph graph);

    ProgramCompileResult compile(ProgramGraph graph);

    ProgramCompileResult compile(AbilityProgram program);

    ProgramValidationResult validate(ProgramGraph graph, ProgramCompileContext context, ProgramNodeLookup lookup);

    void distant(ServerPlayer actor, ServerLevel level, Vec3 center, double inner, double outer, Predicate<Entity> acceptMore);

    void settled(@Nullable Invocation invocation, ProgramRunStatus.Phase phase, int nodeId, ProgramVmDiagnostic diagnostic, @Nullable String port, @Nullable String detail, boolean rollbackIncomplete, long worldTick);

    boolean acceptsManualExecution(CompiledProgram program);

    boolean matches(AbilityProgram program, Trigger expected, @Nullable Movement movement, long gameTime);

    float costMultiplier(AbilityProgram program);

    boolean matchesHealth(AbilityProgram program, ServerPlayer player, Identifier category, int slot);

    Identifier entryId(Identifier category);

    ProgramNodeType<?> entryType(Identifier category);

    Session session(CompiledProgram program);

    boolean contains(MinecraftServer server, SessionKey key);

    boolean resume(MinecraftServer server, SessionKey key, Session session, Handlers executors,
                   @Nullable Object attachment, int fuelPerTick, long logicalTick, long maxLifetimeTicks,
                   BiConsumer<SessionKey, Termination> listener);

    Execution execute(CompiledProgram program, ServerPlayer player, Identifier category, int fuelPerTick,
                      Handlers executors, Frame frame, ProgramActionTransaction transaction, @Nullable Invocation invocation);

    boolean hurt(LivingEntity target, SkillDamageSource original, float amount, float percentage, @Nullable Projection projection, BooleanSupplier ordinary);

    ProgramBlockPosition block(NodeContext context, ProgramFactor factor);

    LivingEntity living(NodeContext context, ProgramFactor factor);

    ProgramFactor livingFactor(NodeContext context, LivingEntity entity);

    void registerExecutionAdapter(Identifier category, CategoryExecutionAdapter adapter);

    ExecutionOutcome failureOutcome(ProgramVmResult vmResult, Optional<ProgramActionTransaction.Result> transactionResult);

    <T extends SkillData> void registerBookMigration(Identifier category, BookMigration<T> migration);

    enum Movement {JUMP, SNEAK, SPRINT, ELYTRA, SWIM}

    enum Trigger {MELEE, LOOP, MOVEMENT, HURT, HEALTH, CHAT, SKILL, OWNED_PROJECTILE}

    enum TerminationKind {COMPLETED, FAILED, EXPIRED, CANCELLED}

    interface Reach {
        Range resolve();

        double playerRadius();

        boolean contains(Vec3 point);

        @Nullable Projection projection(ProgramWorldPosition address);

        boolean permitsStep(Vec3 from, Vec3 to);
    }

    interface Projection {
        boolean validOrigin(ServerPlayer player);

        boolean permits(ServerPlayer actor, LivingEntity entity, boolean requireAlive);

        boolean isEntityProjection();

        Entity requireEntity(ServerPlayer player);

        boolean permitsMovement(ServerPlayer actor, Entity entity, Vec3 destination, boolean continuous);

        LivingEntity requireLiving(ServerPlayer player);

        LivingEntity requireHostileLiving(ServerPlayer player);

        boolean blockAvailable(ServerPlayer player, boolean write);

        BlockPos requireBlock(ServerPlayer player);

        ServerLevel level();

        Vec3 origin();
    }

    interface Frame {
        void markWorkPending(UUID order);

        boolean isWorkPending(UUID order);

        void stage(NodeContext context, ProgramActionTransaction.ProgramAction action);

        <T> Optional<T> environment(Class<T> type);

        Optional<? extends Invocation> invocation();
    }

    interface Invocation {
        UUID programId();

        int slot();

        Optional<ProgramBlockEvent> blockEvent();
    }

    interface NodeContext extends ProgramExecutionContext {
        int nodeId();

        Optional<ProgramTargetResolver> targetResolver();

        <T> Optional<T> attachment(Class<T> type);
    }

    interface Targets extends ProgramTargetResolver {
        Object caster();

        Optional<Object> lookTarget();

        Optional<ProgramBlockPosition> lookBlockTarget();

        Optional<ProgramWorldPosition> positionOf(@Nullable Object entityReference);

        Optional<ProgramDirection> lookDirectionOf(@Nullable Object entityReference);

        List<?> entitiesAround(ProgramWorldPosition center, double radius);

        Optional<ProgramBlockPosition> raycastBlock(ProgramWorldPosition origin, ProgramDirection direction, double maximumDistance);

        Optional<Object> raycastEntity(ProgramWorldPosition origin, ProgramDirection direction, double maximumDistance);

        Vec3 requireSameDimensionPosition(ProgramWorldPosition position);

        boolean sameUsableLevel(Entity entity);

        ServerLevel level();
    }

    interface Range {
        boolean contains(Vec3 point);

        boolean contains(Vec3 point, double maximumRadius);

        double maximumRadius();

        <T extends Entity> List<T> entities(ServerPlayer player, Class<T> type, double radius, Predicate<T> filter);

        Vec3 rayEnd(Vec3 start, Vec3 direction, double length);
    }

    interface NodeHandler<C> {
        ProgramNodeStep execute(NodeContext context, C configuration, ProgramInputView inputs);
    }

    interface Handlers {
        static Handlers firstOf(Handlers... sources) {
            var chain = List.of(sources);
            if (chain.isEmpty()) throw new IllegalArgumentException("Missing program handlers");
            return id -> {
                for (var source : chain) {
                    var handler = source.find(id);
                    if (handler != null) return handler;
                }
                return null;
            };
        }

        @Nullable NodeHandler<?> find(Identifier id);
    }

    interface Session {
        ProgramVmResult run(long gameTime, int fuel, Handlers executors, @Nullable Object attachment);
    }

    interface Execution {
        ProgramVmResult vmResult();

        Optional<ProgramActionTransaction.Result> transactionResult();
    }

    interface CategoryExecutionAdapter {
        ExecutionOutcome execute(CompiledProgram program, ServerPlayer player, float multiplier, int slot, Invocation invocation);
    }

    record BookMigration<T extends SkillData>(String legacyKey, String replacementKey, Class<T> type,
                                              BiFunction<T, UUID, ProgramBook> reader) {
    }

    record ExecutionOutcome(boolean successful, boolean deferred, int nodeId, ProgramVmDiagnostic vmDiagnostic,
                            @Nullable String port, @Nullable String detail) {
        public static ExecutionOutcome success(boolean deferred) {
            return new ExecutionOutcome(true, deferred, -1, ProgramVmDiagnostic.NONE, null, null);
        }
    }

    record Termination(TerminationKind kind, int nodeId, ProgramVmDiagnostic diagnostic,
                       @Nullable String port, @Nullable String detail) {
    }

    record SessionKey(UUID ownerId, Identifier category, UUID programId, int slot) {
    }

    record FactorNode<C>(String path, Codec<C> configurationCodec, C defaultValue,
                         Function<C, ProgramNodeSchema> schemas, ProgramNodeRole role, ProgramNodePurity purity,
                         NodeHandler<C> executor, ProgramNodeScope scope) implements ProgramNodeType<C> {
        public FactorNode(String path, Codec<C> configurationCodec, C defaultValue,
                          Function<C, ProgramNodeSchema> schemas, ProgramNodeRole role, ProgramNodePurity purity,
                          NodeHandler<C> executor) {
            this(path, configurationCodec, defaultValue, schemas, role, purity, executor, ProgramNodeScope.COMMON);
        }

        public Identifier id() {
            return AcademyCraft.academy("program/core/" + path);
        }

        public JsonObject encodeDefault() {
            return configurationCodec.encodeStart(JsonOps.INSTANCE, defaultValue)
                    .getOrThrow().getAsJsonObject();
        }

        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public ProgramNodeSchema schema(C configuration) {
            return schemas.apply(configuration);
        }

        @Override
        public List<ProgramConfigurationPort> configurationPorts(C configuration) {
            return List.of();
        }
    }
}
