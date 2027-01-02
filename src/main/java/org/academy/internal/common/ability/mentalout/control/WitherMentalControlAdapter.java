package org.academy.internal.common.ability.mentalout.control;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import org.academy.api.common.entitycontrol.*;

import java.util.UUID;

public final class WitherMentalControlAdapter implements MentalControlAdapter {
    private static void clearHeads(WitherBoss wither) {
        for (var head = 0; head < 3; head++) wither.setAlternativeTarget(head, 0);
    }

    @Override
    public boolean matches(LivingEntity subject) {
        return subject instanceof WitherBoss;
    }

    @Override
    public ControlSupport support(LivingEntity subject, ControlCapability capability) {
        if (!(subject instanceof WitherBoss wither)) return ControlSupport.UNSUPPORTED;
        if (capability == ControlCapability.FREEZE_AI && wither.getInvulnerableTicks() > 0) {
            return ControlSupport.UNSUPPORTED;
        }
        return ControlSupport.FULL;
    }

    @Override
    public ControlRejectionReason rejectionReason(
            LivingEntity subject,
            ControlCapability capability
    ) {
        if (subject instanceof WitherBoss wither
                && capability == ControlCapability.FREEZE_AI
                && wither.getInvulnerableTicks() > 0) {
            return ControlRejectionReason.TEMPORARILY_UNAVAILABLE;
        }
        return MentalControlAdapter.super.rejectionReason(subject, capability);
    }

    @Override
    public ControlBinding activate(ControlContext context, ControlDirective directive) {
        if (!(context.subject() instanceof WitherBoss wither)) {
            throw new IllegalArgumentException("Wither adapter requires a Wither subject");
        }
        return switch (directive) {
            case ControlDirective.TakeoverAi takeover -> StandardMobControlBindings.create(context, wither, takeover);
            case ControlDirective.ForceTarget forceTarget -> new ForceTargetBinding(wither, forceTarget.targetUuid());
            case ControlDirective.FreezeAi ignored -> new FreezeBinding(wither);
            case ControlDirective.ImpressionAlliance ignored -> new RelationBinding(wither);
            case ControlDirective.MoveTo moveTo -> StandardMobControlBindings.create(context, wither, moveTo);
            case ControlDirective.LookAt lookAt -> StandardMobControlBindings.create(context, wither, lookAt);
            case ControlDirective.DirectControl direct -> StandardMobControlBindings.create(context, wither, direct);
            case ControlDirective.Guard guard -> StandardMobControlBindings.create(context, wither, guard);
        };
    }

    private static final class ForceTargetBinding implements ControlBinding {
        private final WitherBoss wither;
        private final UUID targetId;
        private int lastEntityId = -1;

        private ForceTargetBinding(WitherBoss wither, UUID targetId) {
            this.wither = wither;
            this.targetId = targetId;
        }

        @Override
        public void tick() {
            if (MentalControlRuntime.isFrozen(wither)) {
                clearHeads(wither);
                return;
            }
            var level = wither.level();
            var server = level.getServer();
            if (server == null) return;
            var target = MentalControlRuntime.findLivingEntity(server, targetId);
            if (target == null || target.level() != level || !target.isAlive() || target.isRemoved()) return;
            MentalControlRuntime.maintainTarget(wither);
            lastEntityId = target.getId();
            for (var head = 0; head < 3; head++) wither.setAlternativeTarget(head, target.getId());
        }

        @Override
        public void close() {
            for (var head = 0; head < 3; head++) {
                if (wither.getAlternativeTarget(head) == lastEntityId) wither.setAlternativeTarget(head, 0);
            }
        }
    }

    private record FreezeBinding(WitherBoss wither) implements ControlBinding {
        private FreezeBinding {
            if (wither.getInvulnerableTicks() > 0) {
                throw new IllegalStateException("Wither is still in its spawn invulnerability phase");
            }
        }

        @Override
        public void tick() {
            clearHeads(wither);
            wither.stopInPlace();
            wither.getNavigation().stop();
            wither.setJumping(false);
            wither.setDeltaMovement(0.0, 0.0, 0.0);
        }

        @Override
        public void close() {
        }
    }

    private record RelationBinding(WitherBoss wither) implements ControlBinding {

        @Override
        public void tick() {
            MentalControlRuntime.enforceTargetWhitelist(wither);
            for (var head = 0; head < 3; head++) {
                var target = wither.level().getEntity(wither.getAlternativeTarget(head));
                if (target instanceof LivingEntity living
                        && MentalControlRuntime.attackDecision(wither, living) == AttackDecision.DENY) {
                    wither.setAlternativeTarget(head, 0);
                }
            }
        }

        @Override
        public void close() {
        }
    }
}
