package org.academy.api.server.ability.mentalout;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.academy.api.common.entitycontrol.MentalControlApi;
import org.academy.api.common.entitycontrol.MentalControlRosterApi;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.mentalout.control.MentalPerceptionRuntime;
import org.academy.internal.common.ability.mentalout.control.MentaloutControlContext;
import org.academy.internal.common.ability.mentalout.precision.PrecisionOperationRuntime;
import org.academy.internal.common.ability.mentalout.skills.lv5.MindDestruction;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Collectors;

/** Server-side effects shared by Mentalout skills and program actions. */
public final class MentaloutEffects {
    private static final double RANGE = 32;
    private static final WeakHashMap<ServerPlayer, UUID> ATTENTION = new WeakHashMap<>();

    private MentaloutEffects() {
    }

    public static boolean offsetAttention(ServerPlayer caster, LivingEntity subject, LivingEntity replacement) {
        if (!valid(caster, subject) || replacement.level() != caster.level() || !replacement.isAlive()
                || caster.distanceToSqr(replacement) > RANGE * RANGE || subject == replacement
                || MentalControlApi.hasMentalProtection(subject)) return false;
        if (!(subject instanceof ServerPlayer) && (!(subject instanceof Mob mob)
                || !mob.canAttack(replacement) || !MentalControlApi.isHostilityAllowed(mob, replacement))) return false;
        var skill = Skills.TARGET_MISIDENTIFICATION.get();
        if (!skill.isEnabled(caster)) return false;
        return AbilitySystemServer.getSystem(caster).castCpIfPossible(caster, skill,
                cost -> skill.getCpCost(caster), (ctx, cost) -> {
                    if (subject instanceof ServerPlayer player) {
                        ATTENTION.put(player, replacement.getUUID());
                    } else if (subject instanceof Mob mob) {
                        mob.setTarget(replacement);
                    }
                    feedback(subject);
                });
    }

    public static UUID takeAttention(ServerPlayer subject) {
        return ATTENTION.remove(subject);
    }

    public static boolean attack(ServerPlayer caster, LivingEntity subject) {
        var skill = Skills.MIND_DESTRUCTION.get();
        if (!valid(caster, subject) || !skill.isEnabled(caster)) return false;
        return AbilitySystemServer.getSystem(caster).castCpIfPossible(caster, skill,
                ctx -> skill.getCpCost(caster), (ctx, cost) -> {
                    var hit = SkillDamageUtil.apply(caster, subject, skill, DamageTypes.MENTAL_DAMAGE,
                            MindDestruction.damagePerPulse(subject.getMaxHealth()));
                    if (hit) feedback(subject);
                });
    }

    public static boolean disarm(ServerPlayer caster, LivingEntity subject) {
        if (!valid(caster, subject) || subject instanceof Player || MentalControlApi.hasMentalProtection(subject)) return false;
        var level = caster.level();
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
        var ids = subjects.stream().filter(subject -> valid(caster, subject)).map(LivingEntity::getUUID)
                .collect(Collectors.toUnmodifiableSet());
        var result = impression ? roster.enableImpression(ids) : roster.enableStupor(ids);
        if (result.applied() > 0) subjects.stream().filter(subject -> roster.contains(subject.getUUID())).forEach(MentaloutEffects::feedback);
        return result.active() && !result.insufficientCp();
    }

    public static boolean filterSenses(ServerPlayer caster, List<LivingEntity> observers, LivingEntity hidden, int ticks) {
        var skill = Skills.SENSORY_DISTORTION.get();
        if (!skill.isEnabled(caster) || hidden.level() != caster.level() || !hidden.isAlive()
                || !enroll(caster, observers)) return false;
        var roster = MentaloutControlContext.get(caster);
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
        PrecisionOperationRuntime.releaseSubjects(caster, subjects);
        MentalPerceptionRuntime.releaseObservers(caster.getUUID(), subjects);
    }

    private static boolean valid(ServerPlayer caster, LivingEntity subject) {
        return caster.isAlive() && !caster.isSpectator() && caster != subject && subject.isAlive()
                && subject.level() == caster.level() && caster.distanceToSqr(subject) <= RANGE * RANGE
                && !PvpSetting.shouldPrevent(caster, subject);
    }

    private static void feedback(LivingEntity subject) {
        if (!(subject.level() instanceof ServerLevel level)) return;
        var center = subject.getBoundingBox().getCenter();
        level.sendParticles(ParticleTypes.SOUL, center.x, center.y, center.z, 6, .3, .4, .3, .015);
    }
}
