package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.internal.common.ability.mentalout.skills.lv4.PainSuppression;
import org.academy.internal.common.ability.accelerator.reflection.VectorReflectionRuntime;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.world.damagesource.AcademyDamageRules;
import org.academy.internal.common.world.damagesource.CategoryDamageRuntime;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(CommonHooks.class)
public abstract class MixinCommonHooksDamageComposition {
    @WrapMethod(method = "onLivingDeath")
    private static boolean academy$admitDeath(LivingEntity entity,
                                              DamageSource source,
                                              Operation<Boolean> original) {
        if (VectorReflectionRuntime.preventDeath(entity)) return true;
        return original.call(entity, source);
    }

    @WrapMethod(method = "onEntityIncomingDamage")
    private static boolean academy$incoming(LivingEntity entity, DamageContainer container, Operation<Boolean> original) {
        PainSuppression.Server.sync(entity);
        return DamageTypes.isAcademyDamage(container.getSource()) || container.getSource() instanceof SkillDamageSource
                ? AcademyDamageRules.incoming(entity, container) : original.call(entity, container);
    }

    @WrapMethod(method = "onLivingDamagePost")
    private static void academy$completed(LivingEntity entity, DamageContainer container, Operation<Void> original) {
        HealthDamageObservations.commitIntendedDamage(entity, container.getSource());
        if (HealthDamageObservations.deferDamageCompletion(entity, container, false)) return;
        TrueHealthOffsetRuntime.afterOrdinaryDamage(entity);
        PainSuppression.Server.afterDamage(entity, container);
        CategoryDamageRuntime.completed(entity, container);
        try {
            original.call(entity, container);
        } catch (RuntimeException error) {
            AcademyCraft.LOGGER.warn("Completed damage listener failed for {}", entity.getUUID(), error);
        }
    }

    @WrapMethod(method = "onLivingDamagePre")
    private static float academy$pre(LivingEntity entity, DamageContainer container, Operation<Float> original) {
        PainSuppression.Server.beforeDamage(entity, container);
        if (DamageTypes.bypassesAbsorption(container.getSource())) {
            // Absorption is calculated after Pre in both LivingEntity and Player. Skip its
            // reduction without consuming or temporarily clearing the target's yellow hearts.
            container.addModifier(DamageContainer.Reduction.ABSORPTION, (hit, reduction) -> 0.0f);
        }
        float intended = container.getNewDamage();
        float damage = DamageTypes.isAcademyDamage(container.getSource()) || container.getSource() instanceof SkillDamageSource
                ? AcademyDamageRules.pre(entity, container) : original.call(entity, container);
        HealthDamageObservations.resolveIntendedDamage(entity, container.getSource(),
                damage > 0 ? damage : intended, DamageTypes.bypassesAbsorption(container.getSource()));
        if (entity instanceof MisakaSisterEntity sister) {
            MisakaVitalState.maintain(sister);
        }
        return damage;
    }
}
