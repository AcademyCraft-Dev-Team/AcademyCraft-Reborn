package org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

public final class MagneticWeaponAttackContext implements AutoCloseable {
    private static final ThreadLocal<Deque<Frame>> FRAMES = ThreadLocal.withInitial(ArrayDeque::new);

    private final Frame frame;
    private boolean closed;

    private MagneticWeaponAttackContext(ServerPlayer player, LivingEntity target, float playerDamageMultiplier) {
        frame = new Frame(player, target, Math.max(0.0f, playerDamageMultiplier));
        FRAMES.get().push(frame);
    }

    static MagneticWeaponAttackContext open(
            ServerPlayer player,
            LivingEntity target,
            float playerDamageMultiplier
    ) {
        return new MagneticWeaponAttackContext(player, target, playerDamageMultiplier);
    }

    public static DamageSource prepareSource(Player player, DamageSource source) {
        var frame = currentFrame(player);
        if (frame == null || frame.damageSource != null) return source;
        var phase = ForcedEvolution.phase(player);
        if (phase == ForcedEvolution.Phase.OFF) return source;
        return phase.source(SkillDamageSource.from(source, Skills.MAGNETIC_WEAPON.get()).withElectricalChargePoints(0));
    }

    public static float prepareDamage(
            Player player,
            DamageSource source,
            float damage
    ) {
        var frame = currentFrame(player);
        if (frame == null || frame.damageSource != null) return damage;
        frame.damageSource = source;
        return ForcedEvolution.phase(player).damage * MagneticWeapon.Server.calculateDamage(
                damage, frame.playerDamageMultiplier);
    }

    public static boolean isCurrentAttack(Player player, Entity target) {
        var frame = currentFrame(player);
        return frame != null && frame.target == target;
    }

    public static boolean shouldSuppressExhaustion(Player player) {
        return currentFrame(player) != null;
    }

    public static boolean onHurt(DamageSource source, LivingEntity target, float damage) {
        var frame = findDamageFrame(source, target);
        if (frame == null || frame.hurtReported) return false;
        frame.hurtReported = true;
        Skills.MAGNETIC_WEAPON.get().onHurt(frame.player, target, damage);
        return true;
    }

    public static boolean onKill(DamageSource source, LivingEntity target) {
        var frame = findDamageFrame(source, target);
        if (frame == null || frame.killReported) return false;
        frame.killReported = true;
        Skills.MAGNETIC_WEAPON.get().onKill(frame.player, target);
        return true;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        var frames = FRAMES.get();
        if (frames.peek() != frame) {
            throw new IllegalStateException("Magnetic weapon attack contexts closed out of order");
        }
        frames.pop();
        if (frames.isEmpty()) FRAMES.remove();
    }

    private static @Nullable Frame currentFrame(Player player) {
        for (var frame : FRAMES.get()) {
            if (frame.player == player) return frame;
        }
        return null;
    }

    private static @Nullable Frame findDamageFrame(DamageSource source, LivingEntity target) {
        for (var frame : FRAMES.get()) {
            if (frame.target != target) continue;
            if (frame.damageSource == source
                    || frame.damageSource == null && source.getEntity() == frame.player) return frame;
        }
        return null;
    }

    private static final class Frame {
        private final ServerPlayer player;
        private final LivingEntity target;
        private final float playerDamageMultiplier;
        private @Nullable DamageSource damageSource;
        private boolean hurtReported;
        private boolean killReported;

        private Frame(ServerPlayer player, LivingEntity target, float playerDamageMultiplier) {
            this.player = player;
            this.target = target;
            this.playerDamageMultiplier = playerDamageMultiplier;
        }
    }

}
