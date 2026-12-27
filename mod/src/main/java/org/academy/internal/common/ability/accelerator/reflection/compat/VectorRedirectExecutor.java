package org.academy.internal.common.ability.accelerator.reflection.compat;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import org.academy.api.common.util.ViewTargetScanner;
import org.academy.internal.common.util.LevelUtil;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.server.team.TeamRelations;

import java.util.Comparator;

public final class VectorRedirectExecutor {
    private static final double START_EPSILON = 1.0E-3;

    private VectorRedirectExecutor() {
    }

    public static ExecutionResult execute(VectorRedirectPlan plan) {
        if (!plan.hasWorldPath()) return new ExecutionResult(0, 0.0);
        var level = plan.redirector().serverLevel();
        var direction = plan.redirectedDirection().normalize();
        var start = plan.mirrorPoint().add(direction.scale(START_EPSILON));
        var end = start.add(direction.scale(plan.redirectedLength()));
        var blockPolicy = plan.attack().executionPolicy().blockPolicy();
        if (blockPolicy == VectorBlockPolicy.BREAK_ALLOWED
                && DestroyBlocksSetting.canDestroyBlocks(plan.redirector())) {
            var blockResult = LevelUtil.destroyBlocksAlongPath(
                    level,
                    start,
                    end,
                    (float) plan.attack().radius(),
                    3,
                    false,
                    true,
                    true,
                    false,
                    plan.redirector()
            );
            end = start.add(direction.scale(blockResult.getRight()));
        } else if (blockPolicy != VectorBlockPolicy.PASS_THROUGH) {
            var blockHit = level.clip(new ClipContext(
                    start,
                    end,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    plan.redirector()
            ));
            if (blockHit.getType() != HitResult.Type.MISS) end = blockHit.getLocation();
        }

        if (!plan.kind().dealsRedirectedEntityDamage()) {
            return new ExecutionResult(0, start.distanceTo(end));
        }

        var radius = plan.attack().radius();
        var targets = ViewTargetScanner.scan(
                        level,
                        LivingEntity.class,
                        start,
                        direction,
                        start.distanceTo(end),
                        ViewTargetScanner.inflatedAabbSegmentExcludingOrigin(radius),
                        target -> target.isAlive()
                                && target != plan.redirector()
                                && !TeamRelations.areAllied(plan.redirector(), target)
                                && !CtaFriendlyFireWhitelist.shouldProtect(plan.redirector(), target)
                ).stream()
                .limit(VectorExecutionPolicy.HARD_MAXIMUM_TARGETS)
                .sorted(Comparator.comparingDouble(target ->
                        target.getBoundingBox().getCenter().distanceToSqr(start)))
                .limit(plan.attack().executionPolicy().maximumTargets())
                .toList();

        var hitCount = 0;
        for (var target : targets) {
            if (VectorReflectedDamageAccumulator.submit(
                    plan.redirector(),
                    target,
                    plan.attack().source(),
                    plan.attack().attribution().originalAttacker(),
                    plan.kind(),
                    plan.attack().damage())) {
                hitCount++;
            }
            if (!plan.attack().executionPolicy().piercing()) break;
        }
        return new ExecutionResult(hitCount, start.distanceTo(end));
    }

    public static int executeDamageFallback(VectorRedirectPlan plan) {
        if (!plan.kind().dealsRedirectedEntityDamage()) return 0;
        var target = plan.attack().attribution().originalAttacker();
        var living = target instanceof LivingEntity candidate && candidate.isAlive()
                ? candidate
                : null;
        if (living == null) {
            target = plan.attack().attribution().directEntity();
            if (!(target instanceof LivingEntity directLiving) || !directLiving.isAlive()) return 0;
            living = directLiving;
        }
        if (living == plan.redirector()
                || TeamRelations.areAllied(plan.redirector(), living)
                || CtaFriendlyFireWhitelist.shouldProtect(plan.redirector(), living)) {
            return 0;
        }
        return VectorReflectedDamageAccumulator.submit(
                plan.redirector(),
                living,
                plan.attack().source(),
                plan.attack().attribution().originalAttacker(),
                plan.kind(),
                plan.attack().damage()) ? 1 : 0;
    }

    public record ExecutionResult(int hitCount, double redirectedLength) {
    }
}
