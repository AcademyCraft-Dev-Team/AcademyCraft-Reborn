package org.academy.api.server.ability.mentalout;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.entitycontrol.*;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.MentaloutVisualEffects;
import org.academy.api.server.ability.SkillAvailability;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.api.server.damage.HealthLossGuards;
import net.minecraft.network.chat.Component;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.mentalout.control.MentalPerceptionRuntime;
import org.academy.internal.common.ability.mentalout.control.MentaloutControlContext;
import org.academy.internal.common.ability.mentalout.control.GroupControlRuntime;
import org.academy.internal.common.ability.mentalout.precision.PrecisionOperationRuntime;
import org.academy.internal.common.ability.mentalout.skills.lv5.MindDestruction;
import org.academy.internal.common.ability.mentalout.skills.lv5.WideAreaInterference;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;

import java.util.List;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** Server-side effects shared by Mentalout skills and program actions. */
public final class MentaloutEffects {
    private static final double RANGE = 32;
    private static final double COMBAT_RANGE = 64;
    private static final Identifier AREA_SOURCE = AcademyCraft.academy("mentalout_area_attack");
    private static final WeakHashMap<ServerPlayer, UUID> ATTENTION = new WeakHashMap<>();

    private MentaloutEffects() {
    }

    private static final ScopedValue<ServerPlayer> PRECISION = ScopedValue.newInstance();

    public static boolean precision(ServerPlayer caster, BooleanSupplier action) {
        return ScopedValue.where(PRECISION, caster).call(action::getAsBoolean);
    }

    public static boolean inProgram(ServerPlayer caster) {
        return PRECISION.isBound() && PRECISION.get() == caster;
    }

    private static boolean reachable(ServerPlayer caster, LivingEntity subject) {
        if (!inProgram(caster))
            return subject.level() == caster.level() && caster.distanceToSqr(subject) <= RANGE * RANGE;
        if (subject.level() == caster.level() && ProgramReach
                .action(caster, AcademyCraft.academy("mentalout")).contains(subject.position())) return true;
        return subject.level() instanceof ServerLevel level && ProgramProjection
                .target(caster, level, subject.position(), subject) != null;
    }

    public static boolean offsetAttention(ServerPlayer caster, LivingEntity subject, LivingEntity replacement) {
        if (!valid(caster, subject) || replacement.level() != subject.level() || !replacement.isAlive()
                || !reachable(caster, replacement) || subject == replacement
                || MentalControlApi.hasMentalProtection(subject)) return false;
        if (!(subject instanceof ServerPlayer) && (!(subject instanceof Mob mob)
                || !mob.canAttack(replacement) || !MentalControlApi.isHostilityAllowed(mob, replacement))) return false;
        var skill = Skills.TARGET_MISIDENTIFICATION.get();
        if (!skill.isEnabled(caster)) return false;
        return AbilitySystemServer.getSystem(caster).castCpIfPossible(caster, skill,
                cost -> skill.getCpCost(caster), (ctx, cost) -> {
                    if (subject instanceof ServerPlayer player) {
                        ATTENTION.put(player, replacement.getUUID());
                    } else {
                        ((Mob) subject).setTarget(replacement);
                    }
                    feedback(subject);
                });
    }

    public static UUID takeAttention(ServerPlayer subject) {
        return ATTENTION.remove(subject);
    }

    public static boolean attack(ServerPlayer caster, LivingEntity subject) {
        return attack(caster, subject, 1.0f, 1.0f);
    }

    public static boolean attack(ServerPlayer caster, LivingEntity subject, float damageMultiplier, float costMultiplier) {
        return attack(caster, subject, damageMultiplier, costMultiplier, false);
    }

    public static boolean attack(ServerPlayer caster, LivingEntity subject, float damageMultiplier, float costMultiplier,
                                 boolean stripProtectionOnLethalHit) {
        var skill = Skills.MIND_DESTRUCTION.get();
        if (!valid(caster, subject) || !skill.isEnabled(caster)
                || !Float.isFinite(damageMultiplier) || damageMultiplier <= 0
                || !Float.isFinite(costMultiplier) || costMultiplier <= 0) return false;
        return AbilitySystemServer.getSystem(caster).castCpIfPossible(caster, skill,
                ctx -> skill.getCpCost(caster) * costMultiplier, (ctx, cost) -> {
                    var result = resolveMentalHit(caster, subject, stripProtectionOnLethalHit,
                            () -> SkillDamageUtil.apply(caster, subject, skill, DamageTypes.MENTAL_DAMAGE,
                                    MindDestruction.damagePerPulse(subject.getMaxHealth()) * damageMultiplier));
                    if (result.value() && !result.preventedDeath()) MentaloutVisualEffects.mindDestruction(caster, subject, false);
                });
    }

    /** Optionally trades a lethal hit against a protected subject for suppression of their mental defenses. */
    public static HealthLossGuards.ProtectedResult<Boolean> resolveMentalHit(
            ServerPlayer caster, LivingEntity subject, boolean stripProtectionOnLethalHit, Supplier<Boolean> hit
    ) {
        if (!stripProtectionOnLethalHit || !MentalControlApi.hasMentalProtection(subject)) {
            return new HealthLossGuards.ProtectedResult<>(hit.get(), false);
        }
        var result = HealthLossGuards.protectDeath(subject, MindDestruction.PROTECTED_HEALTH, hit);
        if (result.preventedDeath()) {
            MentalControlApi.suppressMentalProtection(subject);
            MentaloutVisualEffects.mindDestruction(caster, subject, true);
            caster.sendOverlayMessage(Component.translatable(
                    "message.academy.mentalout.protection_stripped", subject.getDisplayName()));
        }
        return result;
    }

    public static boolean disarm(ServerPlayer caster, LivingEntity subject) {
        if (!valid(caster, subject) || subject instanceof Player || MentalControlApi.hasMentalProtection(subject)) return false;
        var level = (ServerLevel) subject.level();
        var dropped = false;
        for (var slot : EquipmentSlot.values()) {
            var stack = subject.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            subject.setItemSlot(slot, ItemStack.EMPTY);
            if (subject.spawnAtLocation(level, stack) == null) subject.setItemSlot(slot, stack);
            else dropped = true;
        }
        if (dropped) feedback(subject);
        return dropped;
    }

    public static boolean enroll(ServerPlayer caster, List<LivingEntity> subjects) {
        if (!Skills.MENTAL_INTERVENTION.get().isEnabled(caster)) return false;
        var candidates = subjects.stream().filter(subject -> valid(caster, subject)).toList();
        var count = MentalControlRosterApi.enroll(caster, candidates);
        return count.added() > 0 || count.alreadyControlled() > 0;
    }

    public static boolean applyRosterEffect(ServerPlayer caster, List<LivingEntity> subjects, boolean impression) {
        var skill = impression ? Skills.IMPRESSION_MANIPULATION.get() : Skills.MENTAL_STUPOR.get();
        if (!skill.isEnabled(caster) || !enroll(caster, subjects)) return false;
        var roster = MentaloutControlContext.get(caster);
        if (roster == null) return false;
        var ids = subjects.stream().filter(subject -> valid(caster, subject)).map(LivingEntity::getUUID)
                .collect(Collectors.toUnmodifiableSet());
        var result = impression ? roster.enableImpression(ids) : roster.enableStupor(ids);
        if (result.applied() > 0) subjects.stream().filter(subject -> roster.contains(subject.getUUID())).forEach(MentaloutEffects::feedback);
        return result.active() && !result.insufficientCp();
    }

    public static boolean filterSenses(ServerPlayer caster, List<LivingEntity> observers, LivingEntity hidden, int ticks) {
        var skill = Skills.SENSORY_DISTORTION.get();
        if (!skill.isEnabled(caster) || !hidden.isAlive() || hidden != caster && !reachable(caster, hidden)
                || observers.stream().anyMatch(observer -> observer.level() != hidden.level())
                || !enroll(caster, observers)) return false;
        var roster = MentaloutControlContext.get(caster);
        if (roster == null) return false;
        var targets = observers.stream().filter(observer -> observer != hidden && valid(caster, observer)
                && roster.contains(observer.getUUID()) && !MentalControlApi.hasMentalProtection(observer)).toList();
        if (targets.isEmpty()) return false;
        return AbilitySystemServer.getSystem(caster).castCpIfPossible(caster, skill,
                context -> skill.getCpCost(caster) * targets.size(), (context, cost) -> {
                    var until = caster.level().getGameTime() + ticks;
                    for (var observer : targets) {
                        MentalPerceptionRuntime.apply(caster, observer, hidden, skill.getKey(), 250, until);
                        feedback(observer);
                    }
                });
    }

    public static void release(ServerPlayer caster, Set<UUID> subjects) {
        GroupControlApi.cancelWork(caster.level().getServer(), caster.getUUID(), subjects);
        for (var subject : subjects) {
            MentalControlApi.releaseByControllerSourceAndSubject(caster.level().getServer(),
                    caster.getUUID(), AREA_SOURCE, subject);
        }
        PrecisionOperationRuntime.releaseSubjects(caster, subjects);
        MentalPerceptionRuntime.releaseObservers(caster.getUUID(), subjects);
    }

    /** Starts the same durable work orders as the group-control screen, at an exact set of positions. */
    public static GroupControlResult orderWork(ServerPlayer caster, List<LivingEntity> subjects,
                                               List<BlockPos> positions, BlockPos destination, WorkSettings.Mode mode) {
        return orderWork(caster, subjects, positions, destination, mode, Optional.empty(), Optional.empty(), UUID.randomUUID());
    }

    public static GroupControlResult orderWork(ServerPlayer caster, List<LivingEntity> subjects,
                                               List<BlockPos> positions, BlockPos destination, WorkSettings.Mode mode,
                                               Optional<BlockPos> supply, Optional<String> crop, UUID orderId) {
        return orderWork(caster, caster.level(), subjects, positions, destination, mode, supply, crop, orderId);
    }

    public static GroupControlResult orderPrecisionWork(ServerPlayer caster, ServerLevel level, List<LivingEntity> subjects,
            List<BlockPos> positions, BlockPos destination, WorkSettings.Mode mode,
            Optional<BlockPos> supply, Optional<String> crop, UUID orderId) {
        return ScopedValue.where(PRECISION, caster).call(() ->
                orderWork(caster, level, subjects, positions, destination, mode, supply, crop, orderId));
    }

    private static GroupControlResult orderWork(ServerPlayer caster, ServerLevel level, List<LivingEntity> subjects,
            List<BlockPos> positions, BlockPos destination, WorkSettings.Mode mode,
            Optional<BlockPos> supply, Optional<String> crop, UUID orderId) {
        var skill = Skills.WIDE_AREA_INTERFERENCE.get();
        var area = inProgram(caster) ? ProgramReach.action(caster).resolve() : null;
        boolean projected = area != null && (level != caster.level() || !area.contains(Vec3.atCenterOf(destination))
                || supply.filter(pos -> !area.contains(Vec3.atCenterOf(pos))).isPresent()
                || positions.stream().anyMatch(pos -> !area.contains(Vec3.atCenterOf(pos)))
                || subjects.stream().anyMatch(subject -> !area.contains(subject.position())));
        if (mode != WorkSettings.Mode.MINING && mode != WorkSettings.Mode.FARMING && !mode.supplyOrder()
                || mode.supplyOrder() && supply.isEmpty()
                || !skill.isEnabled(caster) || positions.isEmpty() || positions.size() > WorkSettings.MAX_POSITIONS
                || level.getServer() != caster.level().getServer() || projected && !ProgramSpacePolicy.canProject(caster)
                || subjects.stream().anyMatch(subject -> subject.level() != level)
                || invalidWorkPosition(caster, level, destination)
                || supply.filter(pos -> invalidWorkPosition(caster, level, pos)).isPresent()
                || positions.stream().anyMatch(pos -> invalidWorkPosition(caster, level, pos))) {
            return new GroupControlResult(0, 0, subjects.size(), List.of());
        }
        var bounds = BoundingBox.encapsulatingPositions(positions).orElseThrow();
        if (bounds.getXSpan() > BlockWorkRegion.MAX_SPARSE_AXIS_LENGTH
                || bounds.getYSpan() > BlockWorkRegion.MAX_SPARSE_AXIS_LENGTH
                || bounds.getZSpan() > BlockWorkRegion.MAX_SPARSE_AXIS_LENGTH)
            return new GroupControlResult(0, 0, subjects.size(), List.of());
        var region = new BlockWorkRegion(level.dimension().identifier(),
                new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()),
                new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ()), true);
        var controlled = mode.supplyOrder()
                ? MentalControlRosterApi.subjects(caster).stream().map(LivingEntity::getUUID).collect(Collectors.toSet())
                : Set.<UUID>of();
        var workers = subjects.stream().distinct()
                .filter(subject -> !(subject instanceof Player) && valid(caster, subject)
                        && (!mode.supplyOrder() || subject instanceof Mob && controlled.contains(subject.getUUID()))
                        && MentaloutControlContext.permitsRole(caster, subject, MentalRosterRole.WORK)
                        && !MentalControlApi.hasMentalProtection(subject)
                        && MentalControlApi.supports(subject, ControlCapability.PATH_CONTROL)
                        && MentalControlApi.supports(subject, ControlCapability.AI_CONTROL))
                .toList();
        if (workers.isEmpty() || !SkillAvailability.requestExecution(caster, skill, false)) {
            return new GroupControlResult(0, subjects.size(), 0, List.of());
        }
        var farming = mode == WorkSettings.Mode.FARMING;
        var settings = new WorkSettings(mode, farming, true, farming, false, crop.stream().toList(),
                supply, Optional.of(destination), WorkSettings.MiningReach.NEARBY, positions);
        var ids = workers.stream().map(LivingEntity::getUUID).collect(Collectors.toUnmodifiableSet());
        GroupControlApi.cancelWork(caster.level().getServer(), caster.getUUID(), ids);
        var result = GroupControlApi.dispatch(new GroupControlRequest(caster,
                projected ? GroupControlRuntime.PROJECTED_WORK : skill.getKey(), workers,
                new GroupControlCommand.Work(region, settings, Optional.of(orderId)), WideAreaInterference.FARMING_PRIORITY));
        if (result.applied() > 0) skill.reportTrigger(caster);
        return result;
    }

    public static GroupControlResult orderEquipment(ServerPlayer caster, List<LivingEntity> subjects,
            BlockPos supply, Optional<String> selector, UUID orderId) {
        return orderWork(caster, subjects, List.of(supply), supply, WorkSettings.Mode.EQUIPPING,
                Optional.of(supply), selector, orderId);
    }

    public static GroupControlResult orderConstruction(ServerPlayer caster, List<LivingEntity> subjects,
            BlockPos supply, List<BlockPos> positions, Optional<String> selector, UUID orderId) {
        return orderWork(caster, subjects, positions, supply, WorkSettings.Mode.BUILDING,
                Optional.of(supply), selector, orderId);
    }

    public static List<String> workOrderStatuses(ServerPlayer caster, UUID orderId) {
        return GroupControlRuntime.orderStatuses(caster.level().getServer(), caster.getUUID(), orderId);
    }

    public static List<ControlHandle> orderAreaAttack(ServerPlayer caster, List<LivingEntity> subjects, AABB bounds,
                                                      Vec3 rally, boolean spread, int durationTicks) {
        return orderAreaAttack(caster, caster.level(), subjects, bounds, rally, spread, durationTicks);
    }

    public static List<ControlHandle> orderAreaAttack(ServerPlayer caster, ServerLevel level,
            List<LivingEntity> subjects, AABB bounds, Vec3 rally, boolean spread, int durationTicks) {
        var skill = Skills.TARGET_MISIDENTIFICATION.get();
        if (!skill.isEnabled(caster) || durationTicks < 1 || durationTicks > 1200
                || invalidCombatPoint(caster, level, bounds.getMinPosition()) || invalidCombatPoint(caster, level, bounds.getMaxPosition())
                || invalidCombatPoint(caster, level, rally) || bounds.getXsize() > 32 || bounds.getYsize() > 32
                || bounds.getZsize() > 32) return List.of();
        var workers = subjects.stream().distinct()
                .filter(subject -> subject instanceof Mob && !(subject instanceof EnderDragon)
                        && MentaloutControlContext.permitsRole(caster, subject, MentalRosterRole.COMBAT)
                        && subject.isAlive() && subject.level() == level
                        && (inProgram(caster) ? reachable(caster, subject) : subject.distanceToSqr(caster) <= COMBAT_RANGE * COMBAT_RANGE)
                        && !MentalControlApi.hasMentalProtection(subject)
                        && MentalControlApi.supports(subject, ControlCapability.GUARD_CONTROL)
                        && MentalControlApi.supports(subject, ControlCapability.FORCE_TARGET)).toList();
        if (workers.isEmpty()) return List.of();
        var ids = workers.stream().map(LivingEntity::getUUID).collect(Collectors.toUnmodifiableSet());
        var destination = new ControlDestination.Position(level.dimension().identifier(), rally);
        var directive = new ControlDirective.Guard(destination, 16, 1, COMBAT_RANGE,
                Optional.of(new ControlDirective.Guard.AttackArea(bounds, ids, spread)));
        var handles = new ArrayList<ControlHandle>();
        var expiry = caster.level().getGameTime() + durationTicks;
        try {
            var success = AbilitySystemServer.getSystem(caster).castCpIfPossible(caster, skill,
                    _ -> skill.getCpCost(caster) * workers.size(), (_, _) -> {
                        for (var worker : workers) {
                            handles.add(MentalControlApi.apply(new ControlRequest(caster, worker, AREA_SOURCE,
                                    300, expiry, List.of(directive))));
                        }
                    });
            return success ? List.copyOf(handles) : List.of();
        } catch (RuntimeException exception) {
            handles.forEach(ControlHandle::close);
            throw exception;
        }
    }

    private static boolean invalidCombatPoint(ServerPlayer caster, ServerLevel level, Vec3 point) {
        var block = BlockPos.containing(point);
        boolean reachable = inProgram(caster)
                ? level == caster.level() && ProgramReach.action(caster).contains(point)
                    || ProgramSpacePolicy.canProject(caster)
                : level == caster.level() && caster.position().distanceToSqr(point) <= COMBAT_RANGE * COMBAT_RANGE;
        return !reachable || level.getServer() != caster.level().getServer() || !level.mayInteract(caster, block)
                || level.isOutsideBuildHeight(block) || !level.getWorldBorder().isWithinBounds(block)
                || !hasChunkAt(level, block);
    }

    private static boolean invalidWorkPosition(ServerPlayer caster, ServerLevel level, BlockPos pos) {
        return pos.getY() < level.getMinY() || pos.getY() >= level.getMaxY()
                || !level.getWorldBorder().isWithinBounds(pos) || !hasChunkAt(level, pos)
                || !level.mayInteract(caster, pos)
                || (!inProgram(caster) && !(pos.distToCenterSqr(caster.getX(), caster.getY(), caster.getZ()) <= RANGE * RANGE));
    }

    private static boolean valid(ServerPlayer caster, LivingEntity subject) {
        return caster.isAlive() && !caster.isSpectator() && caster != subject && subject.isAlive()
                && reachable(caster, subject)
                && !PvpSetting.shouldPrevent(caster, subject);
    }

    private static void feedback(LivingEntity subject) {
        if (!(subject.level() instanceof ServerLevel level)) return;
        var center = subject.getBoundingBox().getCenter();
        level.sendParticles(ParticleTypes.SOUL, center.x, center.y, center.z, 6, .3, .4, .3, .015);
    }
}
