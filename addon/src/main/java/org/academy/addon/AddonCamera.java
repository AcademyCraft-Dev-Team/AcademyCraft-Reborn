package org.academy.addon;

import net.minecraft.client.Camera;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.academy.addon.client.mentalout.WideAreaInterferenceClientState;

final class AddonCamera {
    private AddonCamera() {
    }

    static void updateFog(Camera camera, ViewportEvent.RenderFog fog) {
        if (WideAreaInterferenceClientState.isRtsView()
                && camera.getFluidInCamera() == FogType.NONE
                && !(camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS)
                || living.hasEffect(MobEffects.DARKNESS)))) {
            var distance = (float) camera.getPosition().distanceTo(
                    WideAreaInterferenceClientState.focusPosition());
            fog.setNearPlaneDistance(fog.getNearPlaneDistance() + distance);
            fog.setFarPlaneDistance(fog.getFarPlaneDistance() + distance);
            fog.setCanceled(true);
        }
    }
}
