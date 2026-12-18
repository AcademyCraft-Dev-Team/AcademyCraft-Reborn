package org.academy.addon;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;

final class AddonCamera {
    private AddonCamera() {
    }

    static void updateFog(Camera camera, FogData fog) {
        if (WideAreaInterferenceClientState.isRtsView()
                && camera.getFluidInCamera() == FogType.ATMOSPHERIC
                && !(camera.entity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS)
                || living.hasEffect(MobEffects.DARKNESS)))) {
            var distance = (float) camera.position().distanceTo(
                    WideAreaInterferenceClientState.focusPosition());
            fog.renderDistanceStart += distance;
            fog.renderDistanceEnd += distance;
            fog.environmentalStart += distance;
            fog.environmentalEnd += distance;
            fog.skyEnd += distance;
            fog.cloudEnd += distance;
        }
    }
}
