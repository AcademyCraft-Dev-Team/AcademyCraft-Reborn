package org.academy.internal.common.ability.mentalout.precision;

import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.mentalout.control.MentalPerceptionRuntime;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.ability.mentalout.control.MentaloutControlCost;
import org.academy.internal.common.ability.mentalout.control.MentaloutControlContext;
import org.academy.internal.common.ability.mentalout.control.MentalIntrusionManager;
import org.academy.api.server.ability.HostileTargets;
import org.academy.api.server.ability.AbilitySystemServer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.mentalout.config.MentaloutConfig;
import org.academy.internal.common.ability.mentalout.control.*;
import org.academy.internal.common.ability.mentalout.targeting.MentaloutTargeting;
import org.academy.internal.common.ability.Skills;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.api.common.entitycontrol.*;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.academy.internal.common.ability.mentalout.precision.PrecisionProgramExecutionBridge.dataOutput;

public final class PrecisionOperationRuntime {
    public static final int PRIORITY = 200;
    private static final float UNLOCKED_DYNAMIC_COST_MULTIPLIER = 0.9f;
    private static final Identifier CONTROL_SOURCE = AcademyCraft.academy("precision_operation");
    private static final int SLOT_COUNT = AbilityProgramManager.SLOT_COUNT;
    private static final int AUTOMATIC_FUEL_PER_TICK = 128;
    private static final Map<UUID, @Nullable ActiveContext[]> ACTIVE = new HashMap<>();
    private static long nextContextSequence;
    private PrecisionOperationRuntime() {
    }

    private static ProgramReach actionReach(ServerPlayer player) {
        return ProgramReach.action(player, PrecisionProgramNodeCatalog.MENTALOUT);
    }

    public static ExecutionResult execute(
            ServerPlayer player,
            int slot,
            CompiledProgram program
    ) {
        return execute(player, slot, program, true);
    }

    public static ExecutionResult execute(
            ServerPlayer player,
            int slot,
            CompiledProgram program,
            boolean feedback
    ) {
        return execute(player, slot, program, feedback, 1.0f);
    }

    public static ExecutionResult execute(
            ServerPlayer player,
            int slot,
            CompiledProgram program,
            boolean feedback,
            float costMultiplier
    ) {
        return execute(player, slot, program, feedback, costMultiplier, null);
    }

    public static ExecutionResult execute(
            ServerPlayer player,
            int slot,
            CompiledProgram program,
            boolean feedback,
            float costMultiplier,
            @Nullable ProgramInvocationContext invocation
    ) {
        if (slot < 0 || slot >= SLOT_COUNT) {
            return ExecutionResult.failed(PrecisionGraph.Diagnostic.ACTION_FAILED);
        }
        if (!Float.isFinite(costMultiplier) || costMultiplier <= 0.0f) {
            return ExecutionResult.failed(PrecisionGraph.Diagnostic.ACTION_FAILED);
        }
        if (AbilitySystemServer.getSystem(player).getPlayerLevel(player.getUUID()) < 5) {
            return ExecutionResult.failed(PrecisionGraph.Diagnostic.SKILL_UNAVAILABLE);
        }
        var level = 2;
        var targetLimit = actionSubjectLimit(level);
        var now = player.level().getGameTime();
        var activeActions = new ArrayList<ActiveAction>();
        var transaction = new ProgramActionTransaction();
        var planner = new NativePlanner(
                player, targetLimit, activeActions, costMultiplier);
        var nativeExecution = PrecisionProgramExecutionBridge.prepareNative(
                program,
                PrecisionProgramRuntimeView.server(player),
                new PrecisionProgramTargetResolver(player),
                transaction,
                planner,
                invocation,
                player.level()::getGameTime
        );
        var vmResult = invocation == null
                ? nativeExecution.run(now)
                : nativeExecution.run(now, AUTOMATIC_FUEL_PER_TICK);
        if (vmResult.status() == ProgramVmResult.Status.SUSPENDED
                || vmResult.status() == ProgramVmResult.Status.FUEL_EXHAUSTED) {
            if (invocation == null) {
                transaction.abort();
                return ExecutionResult.failed(PrecisionGraph.Diagnostic.ADAPTER_ERROR);
            }
            var scheduled = ServerProgramScheduler.resume(
                    player.level().getServer(),
                    new ServerProgramScheduler.SessionKey(
                            player.getUUID(),
                            PrecisionProgramNodeCatalog.MENTALOUT,
                            invocation.programId(),
                            invocation.slot()
                    ),
                    nativeExecution.session(),
                    AbilityProgramDefinitions.mentalout().executors(),
                    nativeExecution.frame(),
                    AUTOMATIC_FUEL_PER_TICK,
                    now + 1L,
                    ServerProgramExecution.MAX_LIFETIME_TICKS,
                    (_, termination) -> {
                        if (termination.kind() != ProgramSessionScheduler.TerminationKind.COMPLETED) {
                            var aborted = transaction.abort();
                            var phase = switch (termination.kind()) {
                                case CANCELLED -> ProgramRunStatus.Phase.CANCELLED;
                                case EXPIRED -> ProgramRunStatus.Phase.EXPIRED;
                                default -> ProgramRunStatus.Phase.FAILED;
                            };
                            ProgramRunObservations.settled(invocation, phase,
                                    termination.nodeId(), termination.diagnostic(), termination.port(), termination.detail(),
                                    aborted.rollbackFailures() > 0, player.level().getGameTime());
                            return;
                        }
                        completeNativeExecution(
                                player,
                                slot,
                                feedback,
                                costMultiplier,
                                transaction,
                                activeActions,
                                planner,
                                new ProgramVmResult(ProgramVmResult.Status.COMPLETED, termination.nodeId(), ProgramVmDiagnostic.NONE),
                                invocation
                        );
                    }
            );
            if (!scheduled) {
                var aborted = transaction.abort();
                ProgramRunObservations.settled(invocation,
                        ProgramRunStatus.Phase.FAILED, vmResult.nodeId(),
                        ProgramVmDiagnostic.ACTION_REJECTED, null, "session_admission_rejected",
                        aborted.rollbackFailures() > 0, player.level().getGameTime());
            }
            return scheduled ? ExecutionResult.started() : ExecutionResult.failed(PrecisionGraph.Diagnostic.ACTION_FAILED);
        }
        return completeNativeExecution(
                player,
                slot,
                feedback,
                costMultiplier,
                transaction,
                activeActions,
                planner,
                vmResult,
                invocation
        );
    }

    private static void observeNativeFailure(ServerPlayer player, @Nullable ProgramInvocationContext invocation,
                                             ProgramActionTransaction transaction, ProgramVmResult failure, boolean priorRollbackIncomplete) {
        boolean rollbackIncomplete = priorRollbackIncomplete || transaction.state() == ProgramActionTransaction.State.RELEASED;
        if (!rollbackIncomplete) {
            var aborted = transaction.abort();
            rollbackIncomplete = aborted.rollbackFailures() > 0;
        }
        ProgramRunObservations.settled(invocation,
                ProgramRunStatus.Phase.FAILED, failure.nodeId(), failure.diagnostic(), failure.port(), failure.detail(),
                rollbackIncomplete, player.level().getGameTime());
    }

    private static ExecutionResult completeNativeExecution(
            ServerPlayer player,
            int slot,
            boolean feedback,
            float costMultiplier,
            ProgramActionTransaction transaction,
            ArrayList<ActiveAction> activeActions,
            NativePlanner planner,
            ProgramVmResult vmResult,
            @Nullable ProgramInvocationContext invocation
    ) {
        var nativeResult = PrecisionProgramExecutionBridge.nativeResult(vmResult);

        if (planner.canSettleWithoutControl(nativeResult)) {
            var committed = transaction.commit();
            if (!committed.successful()) {
                var failure = AbilityProgramManager.settlementFailure(committed);
                observeNativeFailure(player, invocation, transaction, failure, committed.rollbackFailures() > 0);
                return ExecutionResult.failed(PrecisionGraph.Diagnostic.ACTION_FAILED).withVmFailure(failure);
            }
            transaction.release();
            ProgramRunObservations.settled(invocation,
                    ProgramRunStatus.Phase.COMPLETED, -1, ProgramVmDiagnostic.NONE, null, "committed", false, player.level().getGameTime());
            return ExecutionResult.completed();
        }
        var evaluated = planner.finish(nativeResult);
        if (!evaluated.valid()) {
            var failure = planner.failure == PrecisionGraph.Diagnostic.OK && vmResult.status() == ProgramVmResult.Status.FAILED
                    ? vmResult : new ProgramVmResult(ProgramVmResult.Status.FAILED, evaluated.nodeId,
                    AbilityProgramManager.precisionDiagnostic(evaluated.diagnostic), null, evaluated.diagnostic.name());
            observeNativeFailure(player, invocation, transaction, failure, false);
            return ExecutionResult.failed(evaluated.diagnostic, evaluated.nodeId)
                    .withVmFailure(failure);
        }
        var actionKinds = new HashMap<Integer, PrecisionGraph.NodeKind>();
        for (var action : evaluated.actions) {
            actionKinds.put(action.nodeId, action.kind);
        }

        var removedSubjects = removedSubjects(evaluated.actions);
        var now = player.level().getGameTime();
        var slots = ACTIVE.computeIfAbsent(player.getUUID(), _ -> new ActiveContext[SLOT_COUNT]);
        var occupationPlan = projectedOccupationPlan(
                player, slots, slot, evaluated, removedSubjects, now, costMultiplier);
        var system = AbilitySystemServer.getSystem(player);
        var skill = Skills.WIDE_AREA_INTERFERENCE.get();
        if (!system.canReplacePermanentOccupationAndAddTimedOccupations(
                player.getUUID(),
                skill,
                occupationPlan.permanentCost(),
                occupationPlan.timedCharges()
        )) {
            observeNativeFailure(player, invocation, transaction, new ProgramVmResult(
                    ProgramVmResult.Status.FAILED, -1, ProgramVmDiagnostic.INSUFFICIENT_CP), false);
            return ExecutionResult.failed(PrecisionGraph.Diagnostic.INSUFFICIENT_CP);
        }

        var applyingNodeId = -1;
        PrecisionGraph.NodeKind applyingKind = null;
        ProgramActionTransaction.Result settlement = null;
        try {
            var previous = slots[slot];
            slots[slot] = null;
            if (previous != null) previous.close(player);
            settlement = transaction.commit();
            if (!settlement.successful()) {
                applyingNodeId = settlement.nodeId();
                applyingKind = actionKinds.get(applyingNodeId);
                throw runtimeFailure(settlement.cause());
            }
            releaseSubjects(player, removedSubjects);
            if (!system.replacePermanentOccupationAndAddTimedOccupations(
                    player.getUUID(), skill, occupationPlan.permanentCost(), occupationPlan.timedCharges())) {
                throw new IllegalStateException("CP occupation rejected");
            }
            if (evaluated.endIntrusion) MentalIntrusionManager.stopAny(player);
            slots[slot] = activeActions.isEmpty()
                    ? null : new ActiveContext(++nextContextSequence, activeActions, feedback);
            transaction.release();
            ProgramRunObservations.settled(invocation,
                    ProgramRunStatus.Phase.COMPLETED, -1,
                    ProgramVmDiagnostic.NONE, null, "committed", false, player.level().getGameTime());
            if (Arrays.stream(slots).allMatch(Objects::isNull)) {
                ACTIVE.remove(player.getUUID(), slots);
            }
            return activeActions.isEmpty() ? ExecutionResult.completed() : ExecutionResult.started();
        } catch (RuntimeException exception) {
            boolean rollbackIncomplete = false;
            if (transaction.state() == ProgramActionTransaction.State.COMMITTED) {
                rollbackIncomplete = !transaction.rollback().successful();
            }
            activeActions.forEach(action -> action.close(player));
            system.replacePermanentOccupation(player.getUUID(), permanentCost(slots), skill);
            var diagnostic = actionDiagnostic(exception);
            var failure = settlement != null && !settlement.successful()
                    ? AbilityProgramManager.settlementFailure(settlement)
                    : new ProgramVmResult(ProgramVmResult.Status.FAILED, applyingNodeId,
                    AbilityProgramManager.precisionDiagnostic(diagnostic), null, "native_action_failed");
            observeNativeFailure(player, invocation, transaction, failure, rollbackIncomplete);
            if (diagnostic == PrecisionGraph.Diagnostic.ACTION_FAILED) {
                AcademyCraft.LOGGER.error(
                        "Precision Operation action node {} ({}) failed and was rolled back",
                        applyingNodeId,
                        applyingKind,
                        exception
                );
            } else {
                AcademyCraft.LOGGER.debug(
                        "Precision Operation action node {} ({}) was rejected as {}",
                        applyingNodeId,
                        applyingKind,
                        diagnostic,
                        exception
                );
            }
            return ExecutionResult.failed(diagnostic, applyingNodeId).withVmFailure(failure);
        }
    }

    private static @Nullable ActiveAction applyPendingAction(
            ServerPlayer player,
            PendingAction action,
            float costMultiplier
    ) {
        var subjectHandles = new HashMap<UUID, List<AutoCloseable>>();
        var subjectCosts = new HashMap<UUID, Float>();
        var fixedCost = 0.0f;
        UUID intrusionSession = null;
        try {
            switch (action.kind) {
                case TARGET_MISIDENTIFICATION -> applyMisidentification(
                        player, action.entities, action.requiredEntity(), action.scopeId, action.expiresAt,
                        subjectHandles, subjectCosts);
                case MENTAL_STUPOR -> applyDirective(
                        player, action.entities, new ControlDirective.FreezeAi(),
                        PrecisionGraph.NodeKind.MENTAL_STUPOR, action.scopeId, action.expiresAt,
                        subjectHandles, subjectCosts);
                case IMPRESSION_MANIPULATION -> applyDirective(
                        player, action.entities, new ControlDirective.ImpressionAlliance(),
                        PrecisionGraph.NodeKind.IMPRESSION_MANIPULATION, action.scopeId, action.expiresAt,
                        subjectHandles, subjectCosts);
                case PERCEPTION_MASK -> applyPerception(
                        player, action.entities, action.requiredEntity(), action.expiresAt,
                        subjectHandles, subjectCosts);
                case START_INTRUSION -> {
                    intrusionSession = MentalIntrusionManager.startPrecision(
                            player,
                            action.requiredEntity(),
                            action.expiresAt
                    );
                    if (intrusionSession == null) {
                        throw new IllegalStateException("Intrusion rejected");
                    }
                    fixedCost += fixedActionCost(player, action.kind);
                }
                case END_INTRUSION, REMOVE_CONTROL,
                     HEALTH_RATIO_BRANCH, DISTANCE_BRANCH, ENTITY_TYPE_BRANCH,
                     STATUS_EFFECT_BRANCH -> {
                }
                case PATH_TO -> applyDirective(
                        player, action.entities, new ControlDirective.MoveTo(action.requiredDestination()),
                        PrecisionGraph.NodeKind.PATH_TO, action.scopeId, action.expiresAt,
                        subjectHandles, subjectCosts);
                case VIEW_CONTROL -> applyDirective(
                        player, action.entities, new ControlDirective.LookAt(action.requiredEntity().getUUID()),
                        PrecisionGraph.NodeKind.VIEW_CONTROL, action.scopeId, action.expiresAt,
                        subjectHandles, subjectCosts);
                case GUARD_MODE -> {
                    var settings = action.guardSettings;
                    var ordered = action.entities.stream().sorted(Comparator.comparing(Entity::getUUID)).toList();
                    for (var i = 0; i < ordered.size(); i++) {
                        var angle = i * 2.399963229728653;
                        var radius = Math.min(settings.spacing() * Math.sqrt(i), settings.detection() * 0.75);
                        var offset = new Vec3(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                        applyDirective(player, List.of(ordered.get(i)), new ControlDirective.Guard(action.requiredDestination(),
                                        settings.detection(), 1, settings.pursuit(), Optional.empty(), offset),
                                PrecisionGraph.NodeKind.GUARD_MODE, action.scopeId, action.expiresAt, subjectHandles, subjectCosts);
                    }
                }
            }
        } catch (RuntimeException exception) {
            subjectHandles.values().forEach(PrecisionOperationRuntime::closeReverse);
            if (intrusionSession != null) {
                MentalIntrusionManager.stopPrecision(player, intrusionSession);
            }
            throw exception;
        }
        if (subjectHandles.isEmpty() && fixedCost <= 0.0f && intrusionSession == null) return null;
        subjectCosts.replaceAll((_, cost) -> cost * costMultiplier);
        fixedCost *= costMultiplier;
        return new ActiveAction(
                action.nodeId,
                action.kind,
                action.expiresAt,
                new HashMap<>(subjectHandles),
                new HashMap<>(subjectCosts),
                fixedCost,
                intrusionSession,
                action.dependencyIds()
        );
    }

    private static RuntimeException runtimeFailure(@Nullable Throwable cause) {
        return cause instanceof RuntimeException exception
                ? exception
                : new IllegalStateException("Program action transaction failed", cause);
    }

    static int actionSubjectLimit(int level) {
        return switch (Math.clamp(level, 0, 2)) {
            case 0 -> 16;
            case 1 -> 32;
            default -> 64;
        };
    }

    public static void tick(MinecraftServer server) {
        var now = server.overworld().getGameTime();
        for (var entry : List.copyOf(ACTIVE.entrySet())) {
            var player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || !player.isAlive()
                    || AbilitySystemServer.getSystem(player).getPlayerLevel(player.getUUID()) < 5) {
                releaseController(entry.getKey(), player);
                continue;
            }
            var changed = false;
            for (var slot = 0; slot < entry.getValue().length; slot++) {
                var context = entry.getValue()[slot];
                if (context == null) continue;
                var tick = context.tick(player, now);
                changed |= tick.changed();
                if (context.feedback) {
                    for (var failure : tick.failures()) {
                        PrecisionOperationManager.runtimeError(
                                player, slot, failure.diagnostic(), failure.nodeId(), failure.affectedCount());
                    }
                }
                if (context.empty()) {
                    entry.getValue()[slot] = null;
                    if (context.feedback && tick.failures().isEmpty()) {
                        PrecisionOperationManager.runtimeCompleted(player, slot);
                    }
                }
            }
            if (changed) refreshOccupation(player, entry.getValue());
            if (Arrays.stream(entry.getValue()).allMatch(Objects::isNull)) {
                ACTIVE.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    public static void releaseController(UUID controllerId) {
        releaseController(controllerId, null);
    }

    public static void releaseController(ServerPlayer player) {
        releaseController(player.getUUID(), player);
    }

    public static void releaseEntity(MinecraftServer server, UUID entityId) {
        for (var entry : List.copyOf(ACTIVE.entrySet())) {
            var player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) continue;
            var changed = false;
            for (var slot = 0; slot < entry.getValue().length; slot++) {
                var context = entry.getValue()[slot];
                if (context == null) continue;
                changed |= context.releaseEntity(player, entityId);
                if (context.empty()) entry.getValue()[slot] = null;
            }
            if (changed) refreshOccupation(player, entry.getValue());
            if (Arrays.stream(entry.getValue()).allMatch(Objects::isNull)) {
                ACTIVE.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    public static void clear(MinecraftServer server) {
        for (var controllerId : List.copyOf(ACTIVE.keySet())) {
            releaseController(controllerId, server.getPlayerList().getPlayer(controllerId));
        }
        ACTIVE.clear();
    }

    private static List<LivingEntity> livingSet(List<? extends LivingEntity> entities) {
        return List.copyOf(new LinkedHashSet<>(entities));
    }

    private static List<LivingEntity> pvpAllowedLiving(
            ServerPlayer player,
            List<? extends LivingEntity> entities
    ) {
        return livingSet(entities).stream()
                .filter(entity -> !PvpSetting.shouldPrevent(player, entity))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Entity> entitySet(Object value) {
        return value instanceof List<?> list && list.stream().allMatch(Entity.class::isInstance)
                ? (List<Entity>) list
                : List.of();
    }

    private static @Nullable Entity entity(Object value) {
        return value instanceof Entity entity ? entity : null;
    }

    private static ControlDestination actionDestination(ServerPlayer player, Object value) {
        ControlDestination destination;
        ResolvedPosition position;
        try {
            destination = requireDestination(player, value);
            position = resolvedPosition(destination, player);
        } catch (EvaluationFailure failure) {
            if (failure.diagnostic != PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE) throw failure;
            throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_ENTITY_UNAVAILABLE,
                    "destination", null);
        }
        if (projectedPosition(player, position)) return destination;
        if (!position.dimension().equals(player.level().dimension().identifier())) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_CROSS_DIMENSION,
                    "destination", null);
        }
        var reach = actionReach(player);
        if (!reach.contains(position.value())) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_OUT_OF_RANGE,
                    "destination", Double.toString(reach.playerRadius()));
        }
        return destination;
    }

    private static ControlDestination requireDestination(ServerPlayer player, Object value) {
        if (value instanceof ProgramProjection projection) {
            if (projection.isEntityProjection()) {
                var target = projection.requireEntity(player);
                return target instanceof LivingEntity living
                        ? new ControlDestination.Entity(living.getUUID())
                        : new ControlDestination.Position(target.level().dimension().identifier(), target.position());
            }
            return new ControlDestination.Position(projection.level().dimension().identifier(), projection.origin());
        }
        return requireDestination(value);
    }

    private static ControlDestination requireDestination(Object value) {
        return switch (value) {
            case LivingEntity living -> {
                requireUsable(living);
                yield new ControlDestination.Entity(living.getUUID());
            }
            case Entity entity -> {
                requireUsable(entity);
                yield new ControlDestination.Position(entity.level().dimension().identifier(), entity.position());
            }
            case ProgramWorldPosition(var dimension, var x, var y, var z) ->
                    new ControlDestination.Position(dimension, new Vec3(x, y, z));
            case ProgramBlockPosition position -> requireDestination(position.center());
            case ControlDestination destination -> destination;
            default -> throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_EFFECTIVE_TARGET);
        };
    }

    private static ResolvedPosition resolvedPosition(Object value, ServerPlayer player) {
        return switch (value) {
            case Entity entity -> {
                requireUsable(entity);
                yield new ResolvedPosition(entity.level().dimension().identifier(), entity.position());
            }
            case ControlDestination.Position(var dimension, var position) -> new ResolvedPosition(dimension, position);
            case ProgramWorldPosition(var dimension, var x, var y, var z) ->
                    new ResolvedPosition(dimension, new Vec3(x, y, z));
            case ProgramBlockPosition position -> resolvedPosition(position.center(), player);
            case ControlDestination.Entity(var uuid) -> resolveEntityPosition(uuid, player);
            default -> throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_EFFECTIVE_TARGET);
        };
    }

    private static ResolvedPosition resolveEntityPosition(UUID uuid, ServerPlayer player) {
        for (var level : player.level().getServer().getAllLevels()) {
            var target = level.getEntity(uuid);
            if (target != null) return resolvedPosition(target, player);
        }
        throw new EvaluationFailure(PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE);
    }

    private static void requireSameDimension(ResolvedPosition origin, ResolvedPosition target) {
        if (!origin.dimension().equals(target.dimension())) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE);
        }
    }

    private static Vec3 requireDirection(Object value) {
        if (value instanceof ProgramDirection(var x, var y, var z)) {
            return new Vec3(x, y, z);
        }
        if (!(value instanceof Vec3 direction) || direction.lengthSqr() <= 1.0e-8
                || !Double.isFinite(direction.x) || !Double.isFinite(direction.y)
                || !Double.isFinite(direction.z)) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.INVALID_DIRECTION);
        }
        return direction.normalize();
    }

    static long actionExpiresAt(long now, double seconds) {
        return seconds == 0.0 ? Long.MAX_VALUE : now + (long) seconds * 20L;
    }

    private static List<LivingEntity> requireSet(Object value, ServerPlayer player) {
        var entities = entitySet(value).stream()
                .filter(LivingEntity.class::isInstance)
                .map(LivingEntity.class::cast)
                .toList();
        if (entities.isEmpty()) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_EFFECTIVE_SUBJECTS);
        }
        for (var entity : entities) requireActionRange(player, entity);
        return entities;
    }

    private static Entity requireEntity(Object value) {
        var entity = entity(value);
        if (entity == null) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_EFFECTIVE_TARGET);
        }
        requireUsable(entity);
        return entity;
    }

    private static LivingEntity requireLivingEntity(Object value) {
        var entity = entity(value);
        if (!(entity instanceof LivingEntity living)) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_EFFECTIVE_TARGET);
        }
        requireUsable(living);
        return living;
    }

    private static void requireUsable(@Nullable Entity entity) {
        if (entity == null || !entity.isAlive() || entity.isRemoved()) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE);
        }
    }

    private static boolean projectedPosition(ServerPlayer player, ResolvedPosition position) {
        if (position.dimension().equals(player.level().dimension().identifier())
                && actionReach(player).contains(position.value())) return false;
        if (!ProgramSpacePolicy.canProject(player)) return false;
        var p = position.value();
        ProgramProjection.requirePoint(player, new ProgramWorldPosition(position.dimension(), p.x, p.y, p.z));
        return true;
    }

    private static void checkWorlds(ServerPlayer player, PendingAction action) {
        if (action.entity != null) requireActionRange(player, action.entity);
        if (action.destination != null) requireActionRange(player, action.destination);
        var dimension = action.destination != null ? resolvedPosition(action.destination, player).dimension()
                : action.entity == null ? null : action.entity.level().dimension().identifier();
        for (var subject : action.entities) {
            requireActionRange(player, subject);
            if (dimension != null && !dimension.equals(subject.level().dimension().identifier()))
                throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_CROSS_DIMENSION, "destination", null);
        }
    }

    private static boolean projectedSubject(ServerPlayer player, Entity entity) {
        return entity.level() instanceof ServerLevel level
                && ProgramProjection.targetAny(player, level, entity.position(), entity) != null;
    }

    private static void requireActionRange(ServerPlayer player, Entity entity) {
        requireUsable(entity);
        if ((entity.level() != player.level()
                || !actionReach(player).contains(entity.position())) && !projectedSubject(player, entity)) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE);
        }
    }

    private static void requireActionRange(
            ServerPlayer player,
            ControlDestination destination
    ) {
        var resolved = resolvedPosition(destination, player);
        if (projectedPosition(player, resolved)) return;
        if (!resolved.dimension().equals(player.level().dimension().identifier())
                || !actionReach(player).contains(resolved.value())) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE);
        }
    }

    private static void requireSkill(Skill skill, ServerPlayer player) {
        if (!skill.isEnabled(player)) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.SKILL_UNAVAILABLE);
        }
    }

    private static double controlledCost(ServerPlayer player, LivingEntity entity, float base) {
        return MentaloutControlCost.capSingleEntityCost(player,
                base * MentaloutControlCost.multiplier(player, entity));
    }

    private static void addSubjects(Set<UUID> subjectIds, List<LivingEntity> entities) {
        entities.forEach(subject -> subjectIds.add(subject.getUUID()));
    }

    private static List<LivingEntity> usableSet(Object value, ServerPlayer player) {
        var area = actionReach(player).resolve();
        return entitySet(value).stream()
                .filter(LivingEntity.class::isInstance)
                .map(LivingEntity.class::cast)
                .filter(LivingEntity::isAlive)
                .filter(entity -> !entity.isRemoved())
                .filter(entity -> entity.level() == player.level() && area.contains(entity.position())
                        || projectedSubject(player, entity))
                .toList();
    }

    private static List<LivingEntity> requireSupportedSet(
            Object value,
            ControlCapability capability,
            ServerPlayer player
    ) {
        var entities = usableSet(value, player);
        if (entities.isEmpty()) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_EFFECTIVE_SUBJECTS);
        }
        ensureUnprotected(player, entities, capability);
        var supported = entities.stream()
                .filter(entity -> entity == player
                        && (capability == ControlCapability.PATH_CONTROL
                        || capability == ControlCapability.VIEW_CONTROL)
                        || MentalControlRuntime.evaluate(entity, capability).supported())
                .toList();
        if (supported.isEmpty()) {
            throw new EvaluationFailure(PrecisionGraph.Diagnostic.UNSUPPORTED_TARGET);
        }
        return supported;
    }

    private static void ensureUnprotected(ServerPlayer player, List<LivingEntity> entities) {
        if (entities.stream().anyMatch(entity -> PvpSetting.shouldPrevent(player, entity))) {
            throw new ProtectedTargetException();
        }
        var protectedTarget = entities.stream()
                .filter(MentalControlRuntime::isProtectedTarget)
                .findFirst()
                .orElse(null);
        if (protectedTarget == null) return;
        MentalControlRuntime.notifyProtectionBlocked(player, protectedTarget);
        throw new ProtectedTargetException();
    }

    private static void ensureUnprotected(
            ServerPlayer player,
            List<LivingEntity> entities,
            ControlCapability capability
    ) {
        if (capability != ControlCapability.PATH_CONTROL
                && capability != ControlCapability.VIEW_CONTROL) {
            ensureUnprotected(player, entities);
            return;
        }
        ensureUnprotected(player, entities.stream().filter(entity -> entity != player).toList());
    }

    private static List<LivingEntity> excludeDestinationTarget(
            List<LivingEntity> subjects,
            ControlDestination destination
    ) {
        if (!(destination instanceof ControlDestination.Entity(var uuid))) return subjects;
        return subjects.stream().filter(subject -> !subject.getUUID().equals(uuid)).toList();
    }

    private static @Nullable LivingEntity effectiveTarget(LivingEntity entity) {
        if (entity instanceof Mob mob) {
            var forced = MentalControlRuntime.getForcedTarget(mob);
            return forced != null ? forced : mob.getTarget();
        }
        return null;
    }

    public static boolean isHostileTo(LivingEntity entity, LivingEntity target) {
        var decision = MentalControlApi.attackDecision(entity, target);
        if (decision == AttackDecision.ALLOW) return true;
        if (decision == AttackDecision.DENY) return false;
        return HostileTargets.isMarked(target, entity)
                || entity instanceof Mob mob && mob.getTarget() == target
                || entity.getLastHurtByMob() == target;
    }

    private static Set<UUID> removedSubjects(List<PendingAction> actions) {
        var result = new HashSet<UUID>();
        for (var action : actions) {
            if (action.kind == PrecisionGraph.NodeKind.REMOVE_CONTROL) {
                action.entities.forEach(entity -> result.add(entity.getUUID()));
            }
        }
        return result;
    }

    public static void releaseSubjects(ServerPlayer player, Set<UUID> subjects) {
        if (subjects.isEmpty()) return;
        var slots = ACTIVE.get(player.getUUID());
        if (slots != null) {
            for (var context : slots) {
                if (context != null) context.releaseSubjects(subjects);
            }
            refreshOccupation(player, slots);
        }
        MentaloutControlContext.releaseInterventionSubjects(player, subjects);
    }

    private static float actionCost(ServerPlayer player, LivingEntity subject, PrecisionGraph.NodeKind kind) {
        var baseCost = switch (kind) {
            case TARGET_MISIDENTIFICATION -> MentaloutConfig.precisionMisidentificationCost(player);
            case MENTAL_STUPOR -> (float) controlledCost(player, subject, MentaloutConfig.precisionStuporCost(player));
            case IMPRESSION_MANIPULATION -> (float) controlledCost(
                    player, subject, MentaloutConfig.precisionImpressionCost(player));
            case PATH_TO -> (float) controlledCost(player, subject, MentaloutConfig.precisionPathCost(player));
            case VIEW_CONTROL -> (float) controlledCost(player, subject, MentaloutConfig.precisionViewCost(player));
            case GUARD_MODE -> (float) controlledCost(player, subject, MentaloutConfig.precisionGuardCost(player));
            case PERCEPTION_MASK -> MentaloutConfig.precisionSensoryCost(
                    player, Math.clamp(Skills.SENSORY_DISTORTION.get().getLevel(player), 0, 2));
            default -> 0.0f;
        };
        return unlockedDynamicCost(baseCost);
    }

    private static void applyDirective(
            ServerPlayer player,
            List<LivingEntity> subjects,
            ControlDirective directive,
            PrecisionGraph.NodeKind kind,
            UUID scopeId,
            long expiresAt,
            Map<UUID, List<AutoCloseable>> subjectHandles,
            Map<UUID, Float> subjectCosts
    ) {
        for (var subject : subjects) {
            var selfMovementOrView = subject == player
                    && (kind == PrecisionGraph.NodeKind.PATH_TO
                    || kind == PrecisionGraph.NodeKind.VIEW_CONTROL);
            if (!selfMovementOrView && MentalControlRuntime.isProtectedTarget(subject)) {
                MentalControlRuntime.notifyProtectionBlocked(player, subject);
                throw new ProtectedTargetException();
            }
            var handle = MentalControlApi.apply(new ControlRequest(
                    player,
                    subject,
                    CONTROL_SOURCE,
                    scopeId,
                    PRIORITY,
                    expiresAt,
                    List.of(directive)
            ));
            subjectHandles.computeIfAbsent(subject.getUUID(), _ -> new ArrayList<>()).add(handle);
            subjectCosts.merge(subject.getUUID(), actionCost(player, subject, kind), Float::sum);
        }
    }

    private static void applyMisidentification(
            ServerPlayer player,
            List<LivingEntity> subjects,
            LivingEntity target,
            UUID scopeId,
            long expiresAt,
            Map<UUID, List<AutoCloseable>> subjectHandles,
            Map<UUID, Float> subjectCosts
    ) {
        for (var subject : subjects) {
            applyDirective(
                    player,
                    List.of(subject),
                    new ControlDirective.ForceTarget(target.getUUID()),
                    PrecisionGraph.NodeKind.TARGET_MISIDENTIFICATION,
                    scopeId,
                    expiresAt,
                    subjectHandles,
                    subjectCosts
            );
        }
    }

    private static PrecisionGraph.Diagnostic actionDiagnostic(RuntimeException exception) {
        return switch (exception) {
            case ProtectedTargetException _ -> PrecisionGraph.Diagnostic.PROTECTED_TARGET;
            case ControlApplyException failure -> switch (failure.reason()) {
                case IMMUNE_TAG, PROTECTED_PLAYER -> PrecisionGraph.Diagnostic.PROTECTED_TARGET;
                case NO_ADAPTER, UNSUPPORTED_CAPABILITY -> PrecisionGraph.Diagnostic.UNSUPPORTED_TARGET;
                case TEMPORARILY_UNAVAILABLE, AMBIGUOUS_ADAPTER, ADAPTER_ERROR ->
                        PrecisionGraph.Diagnostic.ADAPTER_ERROR;
                case INVALID_DIRECTIVE -> PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE;
                case SUPPORTED -> PrecisionGraph.Diagnostic.ACTION_FAILED;
            };
            case IllegalStateException state when "CP occupation rejected".equals(state.getMessage()) ->
                    PrecisionGraph.Diagnostic.INSUFFICIENT_CP;
            default -> PrecisionGraph.Diagnostic.ACTION_FAILED;
        };
    }

    private static void applyPerception(
            ServerPlayer player,
            List<LivingEntity> observers,
            LivingEntity hidden,
            long expiresAt,
            Map<UUID, List<AutoCloseable>> subjectHandles,
            Map<UUID, Float> subjectCosts
    ) {
        var sensoryLevel = Math.clamp(Skills.SENSORY_DISTORTION.get().getLevel(player), 0, 2);
        var cost = unlockedDynamicCost(MentaloutConfig.precisionSensoryCost(player, sensoryLevel));
        for (var observer : observers) {
            if (MentalControlRuntime.isProtectedTarget(observer)) {
                MentalControlRuntime.notifyProtectionBlocked(player, observer);
                throw new ProtectedTargetException();
            }
            var handle = MentalPerceptionRuntime.apply(
                    player,
                    observer,
                    hidden,
                    CONTROL_SOURCE,
                    PRIORITY,
                    expiresAt
            );
            subjectHandles.computeIfAbsent(observer.getUUID(), _ -> new ArrayList<>()).add(handle);
            subjectCosts.merge(observer.getUUID(), cost, Float::sum);
        }
    }

    private static void releaseController(UUID controllerId, @Nullable ServerPlayer knownPlayer) {
        var slots = ACTIVE.remove(controllerId);
        if (slots == null) return;
        for (var context : slots) {
            if (context != null) context.close(knownPlayer);
        }
        if (knownPlayer != null) {
            AbilitySystemServer.getSystem(knownPlayer).releaseMaintenanceOccupation(
                    controllerId,
                    Skills.WIDE_AREA_INTERFERENCE.get().getKeyString()
            );
        }
    }

    private static void refreshOccupation(ServerPlayer player, @Nullable ActiveContext[] slots) {
        var remaining = permanentCost(slots);
        var system = AbilitySystemServer.getSystem(player);
        var skill = Skills.WIDE_AREA_INTERFERENCE.get();
        if (remaining <= 0.0f) {
            system.releaseMaintenanceOccupation(player.getUUID(), skill.getKeyString());
        } else {
            system.replacePermanentOccupation(player.getUUID(), remaining, skill);
        }
    }

    private static float permanentCost(@Nullable ActiveContext[] slots) {
        var shared = new HashSet<SharedCostKey>();
        var result = 0.0f;
        var ordered = Arrays.stream(slots)
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingLong(context -> context.sequence))
                .toList();
        for (var context : ordered) {
            for (var action : context.actions) {
                if (!action.isPermanent()) continue;
                result += action.fixedCost;
                for (var entry : action.subjectCosts.entrySet()) {
                    var key = new SharedCostKey(action.kind, entry.getKey());
                    if (chargeSubject(shared, key)) {
                        result += entry.getValue();
                    }
                }
            }
        }
        return result;
    }

    private static PrecisionOccupationPlan projectedOccupationPlan(
            ServerPlayer player,
            @Nullable ActiveContext[] slots,
            int replacedSlot,
            Evaluation evaluated,
            Set<UUID> removedSubjects,
            long now,
            float costMultiplier
    ) {
        var sharedPermanent = new HashSet<SharedCostKey>();
        var sharedTimed = new HashSet<SharedCostKey>();
        var permanentCost = 0.0f;
        var timedCharges = new ArrayList<AbilitySystemServer.TimedOccupationCharge>();
        var ordered = IntStream.range(0, slots.length)
                .filter(slot -> slot != replacedSlot)
                .mapToObj(slot -> slots[slot])
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingLong(context -> context.sequence))
                .toList();
        for (var context : ordered) {
            for (var action : context.actions) {
                var permanent = action.isPermanent();
                var shared = permanent ? sharedPermanent : sharedTimed;
                if (permanent) permanentCost += action.fixedCost;
                for (var entry : action.subjectCosts.entrySet()) {
                    if (removedSubjects.contains(entry.getKey())) continue;
                    var key = new SharedCostKey(action.kind, entry.getKey());
                    if (chargeSubject(shared, key)) {
                        if (permanent) permanentCost += entry.getValue();
                    }
                }
            }
        }
        for (var action : evaluated.actions) {
            var permanent = action.expiresAt == Long.MAX_VALUE;
            var shared = permanent ? sharedPermanent : sharedTimed;
            var cost = fixedActionCost(player, action.kind);
            for (var subject : action.entities) {
                var key = new SharedCostKey(action.kind, subject.getUUID());
                if (chargeSubject(shared, key)) {
                    cost += actionCost(player, subject, action.kind);
                }
            }
            cost *= costMultiplier;
            if (!(cost > 0.0f)) continue;
            if (permanent) {
                permanentCost += cost;
            } else {
                timedCharges.add(new AbilitySystemServer.TimedOccupationCharge(
                        cost, durationIterationPoints(now, action.expiresAt)));
            }
        }
        return new PrecisionOccupationPlan(
                Math.max(0.0f, permanentCost), List.copyOf(timedCharges));
    }

    private static float fixedActionCost(ServerPlayer player, PrecisionGraph.NodeKind kind) {
        if (kind != PrecisionGraph.NodeKind.START_INTRUSION) return 0.0f;
        var level = Math.clamp(Skills.MENTAL_INTRUSION.get().getLevel(player), 0, 2);
        return unlockedDynamicCost(MentaloutConfig.precisionIntrusionCost(player, level));
    }

    static float unlockedDynamicCost(float baseCost) {
        return baseCost * UNLOCKED_DYNAMIC_COST_MULTIPLIER;
    }

    static int durationIterationPoints(long now, long expiresAt) {
        if (expiresAt == Long.MAX_VALUE) return 0;
        var durationTicks = Math.max(1L, expiresAt - now);
        return Math.clamp((int) Math.ceil(durationTicks / 40.0), 5, 20);
    }

    private static boolean chargeSubject(Set<SharedCostKey> shared, SharedCostKey key) {
        return switch (key.kind) {
            case PERCEPTION_MASK, PATH_TO, VIEW_CONTROL, GUARD_MODE -> shared.add(key);
            default -> true;
        };
    }

    private static void closeReverse(List<? extends AutoCloseable> handles) {
        for (var i = handles.size() - 1; i >= 0; i--) {
            try {
                handles.get(i).close();
            } catch (Exception failure) {
                AcademyCraft.LOGGER.warn("Failed to release precision control handle", failure);
            }
        }
    }

    private static boolean isHandleClosed(AutoCloseable handle) {
        if (handle instanceof ControlHandle control) return control.isClosed();
        if (handle instanceof MentalPerceptionRuntime.Handle perception) return perception.isClosed();
        return false;
    }

    private static PrecisionGraph.Diagnostic diagnostic(ControlFailureReason reason) {
        return switch (reason) {
            case UNREACHABLE_DESTINATION -> PrecisionGraph.Diagnostic.UNREACHABLE_DESTINATION;
            case TARGET_UNAVAILABLE -> PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE;
            case CONTROL_RESISTANCE -> PrecisionGraph.Diagnostic.CONTROL_RESISTANCE;
            case UNSUPPORTED_MOVEMENT_MODE -> PrecisionGraph.Diagnostic.UNSUPPORTED_MOVEMENT_MODE;
            case PLANNING_BUDGET_EXHAUSTED -> PrecisionGraph.Diagnostic.PLANNING_BUDGET_EXHAUSTED;
            case CLIENT_TIMEOUT -> PrecisionGraph.Diagnostic.CLIENT_TIMEOUT;
            case ADAPTER_ERROR -> PrecisionGraph.Diagnostic.ADAPTER_ERROR;
        };
    }

    public enum ExecutionState {
        STARTED,
        CANCELLED,
        COMPLETED,
        FAILED
    }

    private static final class NativePlanner
            implements PrecisionProgramExecutionBridge.NativeNodeHandler {
        private final ServerPlayer player;
        private final int targetLimit;
        private final List<ActiveAction> activeActions;
        private final float costMultiplier;
        private final List<PendingAction> actions = new ArrayList<>();
        private final Set<UUID> uniqueSubjects = new HashSet<>();
        private boolean endIntrusion;
        private PrecisionGraph.Diagnostic failure = PrecisionGraph.Diagnostic.OK;
        private int failureNodeId = -1;

        private NativePlanner(
                ServerPlayer player,
                int targetLimit,
                List<ActiveAction> activeActions,
                float costMultiplier
        ) {
            this.player = player;
            this.targetLimit = targetLimit;
            this.activeActions = activeActions;
            this.costMultiplier = costMultiplier;
        }

        private static double guardNumber(ProgramInputView inputs, String port, double fallback, double min, double max) {
            double value = inputs.first(port).map(input -> ((Number) input.value()).doubleValue()).orElse(fallback);
            if (!Double.isFinite(value) || value < min || value > max) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.CONFIGURATION_INPUT_RANGE, port);
            }
            return value;
        }

        private static Object value(
                ProgramInputView inputs,
                String port,
                ProgramValueType type
        ) {
            return inputs.requireCompatible(port, type).value();
        }

        private static List<Entity> setInput(ProgramInputView inputs, String port) {
            return entitySet(value(inputs, port, ProgramValueTypes.ENTITY_SET));
        }

        private static LivingEntity entityInput(ProgramInputView inputs, String port) {
            return requireLivingEntity(value(inputs, port, ProgramValueTypes.ENTITY_REFERENCE));
        }

        private static void requireNonEmpty(List<?> values) {
            if (values.isEmpty()) {
                throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_EFFECTIVE_SUBJECTS);
            }
        }

        @Override
        public ProgramNodeStep execute(
                ProgramVmContext context,
                PrecisionGraph.NodeKind kind,
                PrecisionProgramNodeCatalog.PrecisionConfiguration configuration,
                ProgramInputView inputs
        ) {
            try {
                if (kind.isAction()) {
                    if (kind.isConditionalBranch()) {
                        throw new IllegalStateException("Conditional node reached native action planner");
                    }
                    return action(context, kind, configuration.parameter(), inputs);
                }
                return data(kind, configuration.parameter(), inputs);
            } catch (ProgramActionFailure exception) {

                throw exception;
            } catch (ProtectedTargetException exception) {
                recordFailure(PrecisionGraph.Diagnostic.PROTECTED_TARGET, context.nodeId());
                throw exception;
            } catch (EvaluationFailure exception) {
                recordFailure(exception.diagnostic, context.nodeId());
                throw exception;
            } catch (RuntimeException exception) {
                recordFailure(PrecisionGraph.Diagnostic.ACTION_FAILED, context.nodeId());
                AcademyCraft.LOGGER.error(
                        "Precision Operation native planner failed at node {} ({})",
                        context.nodeId(),
                        kind,
                        exception
                );
                throw exception;
            }
        }

        private ProgramNodeStep data(
                PrecisionGraph.NodeKind kind,
                double parameter,
                ProgramInputView inputs
        ) {
            return switch (kind) {
                case ROSTER -> dataOutput(kind, pvpAllowedLiving(
                        player, MentaloutControlContext.subjects(player)));
                case INTRUSION_TARGET -> selectedOutput(kind, MentalIntrusionManager.target(player));
                case LOOK_TARGET -> {
                    var target = MentaloutTargeting.findPrecisionLookedAtLiving(player);
                    if (target == null) {
                        throw new EvaluationFailure(PrecisionGraph.Diagnostic.NO_SIGHT_TARGET);
                    }
                    yield dataOutput(kind, target);
                }
                case SIGHT_POSITION -> {
                    var observer = entityInput(inputs, "observer");
                    var destination = MentaloutTargeting.findPrecisionSightDestination(
                            player, observer, ProgramReach.query(player).resolve().maximumRadius());
                    if (destination == null) {
                        throw new ProgramActionFailure(ProgramVmDiagnostic.MENTAL_SIGHT_NO_HIT, "observer", null);
                    }
                    yield dataOutput(kind, destination);
                }
                case ENTITY_POSITION -> {
                    var target = requireEntity(value(
                            inputs, "entity", ProgramValueTypes.ENTITY_REFERENCE));
                    var position = resolvedPosition(target, player);
                    yield dataOutput(kind, new ControlDestination.Position(
                            position.dimension(), position.value()));
                }
                case DIRECTION_BETWEEN -> {
                    var origin = resolvedPosition(value(
                            inputs, "origin", ProgramValueTypes.CONTROL_DESTINATION), player);
                    var target = resolvedPosition(value(
                            inputs, "target", ProgramValueTypes.CONTROL_DESTINATION), player);
                    requireSameDimension(origin, target);
                    var delta = target.value().subtract(origin.value());
                    if (delta.lengthSqr() <= 1.0e-8) {
                        throw new EvaluationFailure(PrecisionGraph.Diagnostic.INVALID_DIRECTION);
                    }
                    yield dataOutput(kind, delta.normalize());
                }
                case POSITION_OFFSET -> {
                    var origin = resolvedPosition(value(
                            inputs, "origin", ProgramValueTypes.CONTROL_DESTINATION), player);
                    var direction = requireDirection(value(
                            inputs, "direction", ProgramValueTypes.DIRECTION));
                    yield dataOutput(kind, new ControlDestination.Position(
                            origin.dimension(), origin.value().add(direction.scale(parameter))));
                }
                case PLAYER_TARGET -> {
                    var target = player.getLastHurtMob();
                    yield selectedOutput(kind, target != null && target.isAlive()
                            && !target.isRemoved() && target.level() == player.level()
                            ? target : null);
                }
                case CURRENT_TARGET -> {
                    var subject = requireEntity(value(
                            inputs, "subject", ProgramValueTypes.ENTITY_REFERENCE));
                    yield selectedOutput(kind, subject instanceof LivingEntity living
                            ? effectiveTarget(living) : null);
                }
                case LAST_ATTACKER -> {
                    var subject = requireEntity(value(
                            inputs, "subject", ProgramValueTypes.ENTITY_REFERENCE));
                    var attacker = subject instanceof LivingEntity living
                            ? living.getLastHurtByMob() : null;
                    yield selectedOutput(kind, attacker != null && attacker.isAlive()
                            && !attacker.isRemoved() && attacker.level() == player.level()
                            ? attacker : null);
                }
                case ABILITY_SUPPORTED -> {
                    var capability = ControlCapability.values()[(int) parameter];
                    yield dataOutput(kind, setInput(inputs, "entities").stream()
                            .filter(LivingEntity.class::isInstance)
                            .filter(entity -> MentalControlRuntime.evaluate(
                                    (LivingEntity) entity, capability).supported())
                            .toList());
                }
                case TARGETED_BY -> {
                    var target = entityInput(inputs, "target");
                    yield dataOutput(kind, setInput(inputs, "entities").stream()
                            .filter(entity -> {
                                var current = entity instanceof LivingEntity living
                                        ? effectiveTarget(living) : null;
                                return current != null
                                        && current.getUUID().equals(target.getUUID());
                            })
                            .toList());
                }
                case HOSTILE_TO -> {
                    var target = entityInput(inputs, "target");
                    yield dataOutput(kind, setInput(inputs, "entities").stream()
                            .filter(entity -> entity instanceof LivingEntity living
                                    && isHostileTo(living, target))
                            .toList());
                }
                case LAST_DAMAGED_BY -> {
                    var attacker = entityInput(inputs, "attacker");
                    yield dataOutput(kind, setInput(inputs, "entities").stream()
                            .filter(entity -> entity instanceof LivingEntity living
                                    && living.getLastHurtByMob() == attacker)
                            .toList());
                }
                case AFFECTED -> {
                    var rosterIds = MentaloutControlContext.subjects(player).stream()
                            .map(LivingEntity::getUUID)
                            .collect(Collectors.toSet());
                    yield dataOutput(kind, setInput(inputs, "entities").stream()
                            .filter(LivingEntity.class::isInstance)
                            .filter(entity -> rosterIds.contains(entity.getUUID())
                                    || MentalControlApi.hasActiveControl((LivingEntity) entity))
                            .toList());
                }
                case CASTER, NEARBY_ENTITIES, NEARBY_ALL_ENTITIES, NEARBY_ITEMS,
                     NEARBY_PROJECTILES, ALIVE, DISTANCE, ALLIES, ENEMIES, EXCLUDE,
                     NEAREST, ENTITY_TO_SET, UNION, INTERSECTION, SUBTRACT_SET,
                     FARTHEST, LOWEST_HEALTH, HIGHEST_HEALTH, LIMIT, SORT_BY_DISTANCE,
                     RANDOM, TYPE_FILTER, HEALTH_FILTER, HEALTH_BELOW, HAS_TARGET,
                     VISIBLE_FROM -> throw new IllegalStateException(
                        "Built-in precision node reached category planner: " + kind);
                case TARGET_MISIDENTIFICATION, MENTAL_STUPOR, IMPRESSION_MANIPULATION,
                     PERCEPTION_MASK, START_INTRUSION, END_INTRUSION, PATH_TO,
                     VIEW_CONTROL, REMOVE_CONTROL, GUARD_MODE, HEALTH_RATIO_BRANCH,
                     DISTANCE_BRANCH, ENTITY_TYPE_BRANCH, STATUS_EFFECT_BRANCH ->
                        throw new IllegalStateException("Action node reached data planner: " + kind);
            };
        }

        private ProgramNodeStep action(
                ProgramVmContext context,
                PrecisionGraph.NodeKind kind,
                double parameter,
                ProgramInputView inputs
        ) {
            var expiresAt = actionExpiresAt(now(), parameter);
            PendingAction action;
            switch (kind) {
                case TARGET_MISIDENTIFICATION -> {
                    var subjects = requireSupportedSet(
                            setInput(inputs, "subjects"), ControlCapability.FORCE_TARGET, player);
                    subjects = subjects.stream().filter(subject -> MentaloutControlContext.permitsRole(
                            player, subject, MentalRosterRole.COMBAT)).toList();
                    var target = entityInput(inputs, "target");
                    requireActionRange(player, target);
                    subjects = subjects.stream().filter(subject -> subject != target).toList();
                    requireNonEmpty(subjects);
                    requireSkill(Skills.TARGET_MISIDENTIFICATION.get(), player);
                    addSubjects(uniqueSubjects, subjects);
                    action = PendingAction.withBoth(
                            context.nodeId(), kind, subjects, target, expiresAt);
                }
                case MENTAL_STUPOR -> {
                    var subjects = requireSupportedSet(
                            setInput(inputs, "subjects"), ControlCapability.FREEZE_AI, player);
                    requireSkill(Skills.MENTAL_STUPOR.get(), player);
                    addSubjects(uniqueSubjects, subjects);
                    action = PendingAction.withSet(
                            context.nodeId(), kind, subjects, expiresAt);
                }
                case IMPRESSION_MANIPULATION -> {
                    var subjects = requireSupportedSet(
                            setInput(inputs, "subjects"), ControlCapability.RELATION_CONTROL, player);
                    requireSkill(Skills.IMPRESSION_MANIPULATION.get(), player);
                    addSubjects(uniqueSubjects, subjects);
                    action = PendingAction.withSet(
                            context.nodeId(), kind, subjects, expiresAt);
                }
                case PERCEPTION_MASK -> {
                    var observers = requireSet(setInput(inputs, "observers"), player);
                    var hidden = entityInput(inputs, "hidden");
                    requireActionRange(player, hidden);
                    ensureUnprotected(player, observers);
                    requireSkill(Skills.SENSORY_DISTORTION.get(), player);
                    addSubjects(uniqueSubjects, observers);
                    action = PendingAction.withBoth(
                            context.nodeId(), kind, observers, hidden, expiresAt);
                }
                case START_INTRUSION -> {
                    var target = entityInput(inputs, "target");

                    if (target.level() != player.level())
                        throw new ProgramActionFailure(ProgramVmDiagnostic.CONTROL_DESTINATION_CROSS_DIMENSION, "target", null);
                    requireActionRange(player, target);
                    ensureUnprotected(player, List.of(target));
                    requireSkill(Skills.MENTAL_INTRUSION.get(), player);
                    addSubjects(uniqueSubjects, List.of(target));
                    action = PendingAction.withEntity(
                            context.nodeId(), kind, target, expiresAt);
                }
                case PATH_TO, GUARD_MODE -> {
                    var capability = kind == PrecisionGraph.NodeKind.PATH_TO
                            ? ControlCapability.PATH_CONTROL : ControlCapability.GUARD_CONTROL;
                    var subjects = requireSupportedSet(
                            setInput(inputs, "subjects"), capability, player);
                    if (kind == PrecisionGraph.NodeKind.GUARD_MODE) {
                        subjects = subjects.stream().filter(subject -> MentaloutControlContext.permitsRole(
                                player, subject, MentalRosterRole.GUARD)).toList();
                    }
                    var destination = actionDestination(player, value(
                            inputs, "destination", ProgramValueTypes.CONTROL_DESTINATION));
                    subjects = excludeDestinationTarget(subjects, destination);
                    requireNonEmpty(subjects);
                    addSubjects(uniqueSubjects, subjects);
                    action = PendingAction.withDestination(
                            context.nodeId(), kind, subjects, destination, expiresAt);
                    if (kind == PrecisionGraph.NodeKind.GUARD_MODE) {
                        var detection = guardNumber(inputs, "guard_detection", 16, 1, 64);
                        var pursuit = guardNumber(inputs, "guard_pursuit", detection, 1, 64);
                        var spacing = guardNumber(inputs, "guard_spacing", 0, 0, 8);
                        action = action.withGuardSettings(new GuardSettings(detection, pursuit, spacing));
                    }
                }
                case VIEW_CONTROL -> {
                    var subjects = requireSupportedSet(
                            setInput(inputs, "subjects"), ControlCapability.VIEW_CONTROL, player);
                    var target = entityInput(inputs, "target");
                    requireActionRange(player, target);
                    subjects = subjects.stream().filter(subject -> subject != target).toList();
                    requireNonEmpty(subjects);
                    addSubjects(uniqueSubjects, subjects);
                    action = PendingAction.withBoth(
                            context.nodeId(), kind, subjects, target, expiresAt);
                }
                case REMOVE_CONTROL -> {
                    var subjects = usableSet(setInput(inputs, "subjects"), player);
                    requireNonEmpty(subjects);
                    addSubjects(uniqueSubjects, subjects);
                    action = PendingAction.withSet(context.nodeId(), kind, subjects, now() + 1L);
                }
                case END_INTRUSION -> {
                    endIntrusion = true;
                    action = PendingAction.empty(context.nodeId(), kind, now() + 1L);
                }
                default -> throw new IllegalStateException("Unsupported precision action " + kind);
            }
            if (uniqueSubjects.size() > targetLimit) {
                throw new EvaluationFailure(PrecisionGraph.Diagnostic.TARGET_LIMIT);
            }
            if (actions.size() >= ProgramActionTransaction.DEFAULT_MAX_ACTIONS) {
                throw new EvaluationFailure(
                        PrecisionGraph.Diagnostic.PLANNING_BUDGET_EXHAUSTED);
            }
            var planned = action;
            checkWorlds(player, planned);
            actions.add(planned);
            context.attachment(ProgramExecutionFrame.class).orElseThrow().stage(context, () -> {
                checkWorlds(player, planned);
                var active = applyPendingAction(player, planned, costMultiplier);
                if (active == null) return ProgramActionTransaction.Undo.NONE;
                activeActions.add(active);
                return () -> {
                    active.close(player);
                    activeActions.remove(active);
                };
            });
            return ProgramNodeStep.next("flow");
        }

        private boolean canSettleWithoutControl(PrecisionProgramExecutionBridge.NativeResult result) {
            return result.valid() && failure == PrecisionGraph.Diagnostic.OK && actions.isEmpty() && !endIntrusion;
        }

        private Evaluation finish(PrecisionProgramExecutionBridge.NativeResult result) {
            if (failure != PrecisionGraph.Diagnostic.OK) {
                return Evaluation.error(failure, failureNodeId);
            }
            if (!result.valid()) {
                var diagnostic = switch (result.vmDiagnostic()) {
                    case MISSING_INPUT_VALUE -> PrecisionGraph.Diagnostic.NO_EFFECTIVE_TARGET;
                    case DIVISION_BY_ZERO -> PrecisionGraph.Diagnostic.DIVISION_BY_ZERO;
                    case NON_FINITE_RESULT -> PrecisionGraph.Diagnostic.NON_FINITE_RESULT;
                    case INSUFFICIENT_CP -> PrecisionGraph.Diagnostic.INSUFFICIENT_CP;
                    case SKILL_UNAVAILABLE -> PrecisionGraph.Diagnostic.SKILL_UNAVAILABLE;
                    case TARGET_PROTECTED -> PrecisionGraph.Diagnostic.PROTECTED_TARGET;
                    case TARGET_TYPE_UNSUPPORTED -> PrecisionGraph.Diagnostic.UNSUPPORTED_TARGET;
                    case TARGET_INVALID -> PrecisionGraph.Diagnostic.TARGET_UNAVAILABLE;
                    case INVALID_DIRECTION -> PrecisionGraph.Diagnostic.INVALID_DIRECTION;
                    default -> result.diagnostic();
                };
                return Evaluation.error(diagnostic, result.nodeId());
            }
            return new Evaluation(List.copyOf(actions), endIntrusion, PrecisionGraph.Diagnostic.OK, -1);
        }

        private long now() {
            return player.level().getGameTime();
        }

        private void recordFailure(PrecisionGraph.Diagnostic diagnostic, int nodeId) {
            if (failure != PrecisionGraph.Diagnostic.OK) return;
            failure = diagnostic;
            failureNodeId = nodeId;
        }

        private ProgramNodeStep selectedOutput(
                PrecisionGraph.NodeKind kind,
                @Nullable Object value
        ) {
            if (value instanceof LivingEntity living
                    && PvpSetting.shouldPrevent(player, living)) value = null;
            return value == null ? ProgramNodeStep.data(Map.of()) : dataOutput(kind, value);
        }
    }

    private static final class EvaluationFailure extends RuntimeException {
        private final PrecisionGraph.Diagnostic diagnostic;

        private EvaluationFailure(PrecisionGraph.Diagnostic diagnostic) {
            this.diagnostic = diagnostic;
        }
    }

    private record ResolvedPosition(Identifier dimension, Vec3 value) {
    }

    private static final class ProtectedTargetException extends RuntimeException {
        private ProtectedTargetException() {
            super(null, null, false, false);
        }
    }

    private record SharedCostKey(PrecisionGraph.NodeKind kind, UUID subject) {
    }

    private record PrecisionOccupationPlan(
            float permanentCost,
            List<AbilitySystemServer.TimedOccupationCharge> timedCharges
    ) {
    }

    public record ExecutionResult(
            ExecutionState state,
            PrecisionGraph.Diagnostic diagnostic,
            int nodeId,
            int port,
            int affectedCount,
            @Nullable ProgramVmResult vmFailure
    ) {
        public ExecutionResult(ExecutionState state, PrecisionGraph.Diagnostic diagnostic, int nodeId, int port, int affectedCount) {
            this(state, diagnostic, nodeId, port, affectedCount, null);
        }

        private static ExecutionResult failed(PrecisionGraph.Diagnostic diagnostic) {
            return failed(diagnostic, -1);
        }

        private static ExecutionResult failed(PrecisionGraph.Diagnostic diagnostic, int nodeId) {
            return new ExecutionResult(ExecutionState.FAILED, diagnostic, nodeId, -1, 0);
        }

        private static ExecutionResult started() {
            return new ExecutionResult(ExecutionState.STARTED, PrecisionGraph.Diagnostic.OK, -1, -1, 0);
        }

        private static ExecutionResult completed() {
            return new ExecutionResult(ExecutionState.COMPLETED, PrecisionGraph.Diagnostic.OK, -1, -1, 0);
        }

        private ExecutionResult withVmFailure(ProgramVmResult failure) {
            return new ExecutionResult(state, diagnostic, failure.nodeId(), port, affectedCount, failure);
        }
    }

    private record Evaluation(
            List<PendingAction> actions,
            boolean endIntrusion,
            PrecisionGraph.Diagnostic diagnostic,
            int nodeId
    ) {
        private static Evaluation error(PrecisionGraph.Diagnostic diagnostic, int nodeId) {
            return new Evaluation(List.of(), false, diagnostic, nodeId);
        }

        private boolean valid() {
            return diagnostic == PrecisionGraph.Diagnostic.OK;
        }
    }

    private record GuardSettings(double detection, double pursuit, double spacing) {
        static final GuardSettings DEFAULT = new GuardSettings(16, 16, 0);
    }

    private record PendingAction(
            int nodeId,
            PrecisionGraph.NodeKind kind,
            UUID scopeId,
            List<LivingEntity> entities,
            @Nullable LivingEntity entity,
            @Nullable ControlDestination destination,
            long expiresAt,
            GuardSettings guardSettings
    ) {
        private PendingAction(int nodeId, PrecisionGraph.NodeKind kind, UUID scopeId, List<LivingEntity> entities,
                              @Nullable LivingEntity entity, @Nullable ControlDestination destination, long expiresAt) {
            this(nodeId, kind, scopeId, entities, entity, destination, expiresAt, GuardSettings.DEFAULT);
        }

        private static PendingAction empty(int nodeId, PrecisionGraph.NodeKind kind, long expiresAt) {
            return new PendingAction(nodeId, kind, UUID.randomUUID(), List.of(), null, null, expiresAt);
        }

        private static PendingAction withSet(
                int nodeId,
                PrecisionGraph.NodeKind kind,
                List<LivingEntity> entities,
                long expiresAt
        ) {
            return new PendingAction(
                    nodeId, kind, UUID.randomUUID(), List.copyOf(entities), null, null, expiresAt);
        }

        private static PendingAction withEntity(
                int nodeId,
                PrecisionGraph.NodeKind kind,
                LivingEntity entity,
                long expiresAt
        ) {
            return new PendingAction(
                    nodeId, kind, UUID.randomUUID(), List.of(), entity, null, expiresAt);
        }

        private static PendingAction withBoth(
                int nodeId,
                PrecisionGraph.NodeKind kind,
                List<LivingEntity> entities,
                LivingEntity entity,
                long expiresAt
        ) {
            return new PendingAction(
                    nodeId, kind, UUID.randomUUID(), List.copyOf(entities), entity, null, expiresAt);
        }

        private static PendingAction withDestination(
                int nodeId,
                PrecisionGraph.NodeKind kind,
                List<LivingEntity> entities,
                ControlDestination destination,
                long expiresAt
        ) {
            return new PendingAction(
                    nodeId, kind, UUID.randomUUID(), List.copyOf(entities), null, destination, expiresAt);
        }

        private LivingEntity requiredEntity() {
            if (entity == null) throw new IllegalStateException("Missing entity for " + kind);
            return entity;
        }

        private ControlDestination requiredDestination() {
            if (destination == null) throw new IllegalStateException("Missing destination for " + kind);
            return destination;
        }

        private PendingAction withGuardSettings(GuardSettings settings) {
            return new PendingAction(nodeId, kind, scopeId, entities, entity, destination, expiresAt, settings);
        }

        private Set<UUID> dependencyIds() {
            var result = new HashSet<UUID>();
            if (entity != null) result.add(entity.getUUID());
            if (destination instanceof ControlDestination.Entity(var uuid)) result.add(uuid);
            return Set.copyOf(result);
        }
    }

    private record ActiveContext(long sequence, List<ActiveAction> actions, boolean feedback) {
        private ActiveContext(long sequence, List<ActiveAction> actions, boolean feedback) {
            this.sequence = sequence;
            this.actions = new ArrayList<>(actions);
            this.feedback = feedback;
        }

        private void close(@Nullable ServerPlayer player) {
            actions.forEach(action -> action.close(player));
            actions.clear();
        }

        private void releaseSubjects(Set<UUID> subjects) {
            for (var action : actions) action.releaseSubjects(subjects);
            actions.removeIf(ActiveAction::empty);
        }

        private boolean releaseEntity(ServerPlayer player, UUID entityId) {
            var changed = false;
            var iterator = actions.iterator();
            while (iterator.hasNext()) {
                var action = iterator.next();
                if (!action.releaseEntity(player, entityId)) continue;
                changed = true;
                if (action.empty()) iterator.remove();
            }
            return changed;
        }

        private ContextTick tick(ServerPlayer player, long now) {
            var changed = false;
            var failures = new HashMap<FailureKey, Integer>();
            var iterator = actions.iterator();
            while (iterator.hasNext()) {
                var action = iterator.next();
                var tick = action.tick(player, now);
                changed |= tick.changed();
                for (var failure : tick.failures()) {
                    failures.merge(
                            new FailureKey(failure.diagnostic(), failure.nodeId()),
                            failure.affectedCount(),
                            Integer::sum
                    );
                }
                if (action.empty()) iterator.remove();
            }
            return new ContextTick(changed, failures.entrySet().stream()
                    .map(entry -> new ActionFailure(
                            entry.getKey().diagnostic(),
                            entry.getKey().nodeId(),
                            entry.getValue()
                    )).toList());
        }

        private boolean empty() {
            return actions.isEmpty();
        }
    }

    private static final class ActiveAction {
        private final int nodeId;
        private final PrecisionGraph.NodeKind kind;
        private final long expiresAt;
        private final Map<UUID, List<AutoCloseable>> subjectHandles;
        private final Map<UUID, Float> subjectCosts;
        private final Set<UUID> targetIds;
        private float fixedCost;
        private @Nullable UUID intrusionSession;

        private ActiveAction(
                int nodeId,
                PrecisionGraph.NodeKind kind,
                long expiresAt,
                Map<UUID, List<AutoCloseable>> subjectHandles,
                Map<UUID, Float> subjectCosts,
                float fixedCost,
                @Nullable UUID intrusionSession,
                Set<UUID> targetIds
        ) {
            this.nodeId = nodeId;
            this.kind = kind;
            this.expiresAt = expiresAt;
            this.subjectHandles = subjectHandles;
            this.subjectCosts = subjectCosts;
            this.fixedCost = fixedCost;
            this.intrusionSession = intrusionSession;
            this.targetIds = targetIds;
        }

        private boolean isPermanent() {
            return expiresAt == Long.MAX_VALUE;
        }

        private ActionTick tick(ServerPlayer player, long now) {
            if (now >= expiresAt) {
                close(player);
                return new ActionTick(true, List.of());
            }
            var changed = false;
            var failures = new HashMap<PrecisionGraph.Diagnostic, Integer>();
            var iterator = subjectHandles.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (!entry.getValue().stream().allMatch(PrecisionOperationRuntime::isHandleClosed)) continue;
                entry.getValue().stream()
                        .filter(ControlHandle.class::isInstance)
                        .map(ControlHandle.class::cast)
                        .map(ControlHandle::failureReason)
                        .flatMap(Optional::stream)
                        .findFirst()
                        .map(PrecisionOperationRuntime::diagnostic)
                        .ifPresent(diagnostic -> failures.merge(diagnostic, 1, Integer::sum));
                iterator.remove();
                subjectCosts.remove(entry.getKey());
                changed = true;
            }
            if (intrusionSession != null
                    && !MentalIntrusionManager.isPrecisionActive(player, intrusionSession)) {
                intrusionSession = null;
                fixedCost = 0.0f;
                changed = true;
            }
            return new ActionTick(changed, failures.entrySet().stream()
                    .map(entry -> new ActionFailure(entry.getKey(), nodeId, entry.getValue()))
                    .toList());
        }

        private void close(@Nullable ServerPlayer player) {
            subjectHandles.values().forEach(PrecisionOperationRuntime::closeReverse);
            subjectHandles.clear();
            subjectCosts.clear();
            fixedCost = 0.0f;
            if (player != null && intrusionSession != null) {
                MentalIntrusionManager.stopPrecision(player, intrusionSession);
            }
            intrusionSession = null;
        }

        private void releaseSubjects(Set<UUID> subjects) {
            for (var subjectId : subjects) {
                var handles = subjectHandles.remove(subjectId);
                if (handles != null) closeReverse(handles);
                subjectCosts.remove(subjectId);
            }
        }

        private boolean releaseEntity(ServerPlayer player, UUID entityId) {
            if (targetIds.contains(entityId)) {
                close(player);
                return true;
            }
            var handles = subjectHandles.remove(entityId);
            if (handles == null) return false;
            closeReverse(handles);
            subjectCosts.remove(entityId);
            return true;
        }

        private boolean empty() {
            return subjectHandles.isEmpty() && fixedCost <= 0.0f && intrusionSession == null;
        }
    }

    private record FailureKey(PrecisionGraph.Diagnostic diagnostic, int nodeId) {
    }

    private record ActionFailure(
            PrecisionGraph.Diagnostic diagnostic,
            int nodeId,
            int affectedCount
    ) {
    }

    private record ActionTick(boolean changed, List<ActionFailure> failures) {
    }

    private record ContextTick(boolean changed, List<ActionFailure> failures) {
    }
}
