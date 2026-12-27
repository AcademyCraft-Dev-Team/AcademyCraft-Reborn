package org.academy.internal.client.renderer.entity;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.state.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import org.academy.api.client.render.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import org.academy.internal.client.renderer.entity.state.MagneticWeaponBladeRenderState;
import org.academy.internal.common.world.entity.skill.BladeGeometry;
import org.academy.internal.common.world.entity.skill.MagneticWeaponBlade;

public final class MagneticWeaponBladeRenderer
        extends EntityRenderer<MagneticWeaponBlade, MagneticWeaponBladeRenderState> {

    public MagneticWeaponBladeRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.0f;
    }

    @Override
    public MagneticWeaponBladeRenderState createRenderState() {
        return new MagneticWeaponBladeRenderState();
    }

    @Override
    public void extractRenderState(MagneticWeaponBlade entity,
                                   MagneticWeaponBladeRenderState state,
                                   float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.weapon = entity.getWeapon();
        state.attacking = entity.isAttacking();
        var transform = entity.transform(partialTick);
        state.x = transform.position().x;
        state.y = transform.position().y;
        state.z = transform.position().z;
        state.yRot = transform.yaw();
        state.xRot = transform.pitch();
        state.roll = transform.roll();
    }

    @Override
    public void submit(MagneticWeaponBladeRenderState state,
                       PoseStack poseStack,
                       SubmitNodeCollector collector,
                       CameraRenderState cameraState) {
        if (state.weapon.isEmpty()) return;

        poseStack.pushPose();
        poseStack.mulPose(BladeGeometry.rotation(state.yRot, state.xRot, state.roll));
        var minecraft = Minecraft.getInstance();
        minecraft.getItemRenderer().renderStatic(state.weapon, ItemDisplayContext.FIXED, state.lightCoords,
                OverlayTexture.NO_OVERLAY, poseStack, collector.buffers(), minecraft.level, state.id);
        poseStack.popPose();
        super.submit(state, poseStack, collector, cameraState);
    }
}
