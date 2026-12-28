package org.academy.addon.common.mentalout.control;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterDisassemble;
import org.academy.addon.registry.AddonAbilityCategories;
import org.academy.addon.registry.AddonSkills;
import org.jspecify.annotations.Nullable;

import static org.academy.AcademyServices.ABILITIES;
import static org.academy.AcademyServices.SKILL_ACTIONS;

final class ControlledPlayerCombat {
    private ControlledPlayerCombat() {
    }

    static double abilityRange(ServerPlayer player) {
        var system = ABILITIES.system(player);
        var category = system.getPlayerAbilityCategory(player.getUUID());
        if (category == SKILL_ACTIONS.accelerator()
                && SKILL_ACTIONS.vectorBlast().isEnabled(player)) return 64.0;
        if (category == SKILL_ACTIONS.electromaster()
                && SKILL_ACTIONS.arcGenerate().isEnabled(player)) return 10.0;
        if (category == SKILL_ACTIONS.meltdowner()
                && SKILL_ACTIONS.singleHighSpeedElectronBeam().isEnabled(player)) return 48.0;
        if (category == AddonAbilityCategories.DARKMATTER.get()
                && AddonSkills.DARKMATTER_DISASSEMBLE.get().isEnabled(player)) return 32.0;
        if (category == SKILL_ACTIONS.aeromanip()
                && SKILL_ACTIONS.rejectingWind().isEnabled(player)) return 8.0;
        return 0.0;
    }

    static boolean tryAbilityAttack(@Nullable ServerPlayer player, @Nullable LivingEntity target) {
        if (player == null || target == null || !MentalControlRuntime.canForceAttack(player, target)
                || target.level() != player.level() || !player.hasLineOfSight(target)) return false;
        var range = abilityRange(player);
        if (range <= 0.0 || player.distanceToSqr(target) > range * range) return false;
        var category = ABILITIES.system(player)
                .getPlayerAbilityCategory(player.getUUID());
        if (category == SKILL_ACTIONS.accelerator()) {
            return SKILL_ACTIONS.tryAutomatedAttackVectorBlast(player);
        }
        if (category == SKILL_ACTIONS.electromaster()) {
            return SKILL_ACTIONS.tryAutomatedAttackArcGenerate(player);
        }
        if (category == SKILL_ACTIONS.meltdowner()) {
            return SKILL_ACTIONS.tryAutomatedAttackSingleHighSpeedElectronBeam(player);
        }
        if (category == AddonAbilityCategories.DARKMATTER.get()) {
            return DarkmatterDisassemble.Server.tryAutomatedAttack(player, target);
        }
        if (category == SKILL_ACTIONS.aeromanip()) {
            return SKILL_ACTIONS.tryAutomatedAttackRejectingWind(player);
        }
        return false;
    }
}
