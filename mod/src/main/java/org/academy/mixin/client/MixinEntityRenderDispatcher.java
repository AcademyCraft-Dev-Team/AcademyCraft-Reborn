package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.client.render.state.AvatarRenderState;
import org.academy.api.client.render.AvatarBackPose;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.common.geometry.EntityMaterialProfiles;
import org.academy.internal.client.ability.teleport.ChunkLeapGodView;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.client.render.overlay.WorldLineOverlayPass;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.client.render.entitycut.VanillaEntitySnapshot;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.LivingErosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class MixinEntityRenderDispatcher {
    @Shadow private boolean shouldRenderShadow;

    @WrapMethod(method = "render")
    private void academy$render(Entity entity, double x, double y, double z, float yaw, float partialTick,
                                PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> original) {
        if (EntityRenderContext.isInventoryPreview(entity)) {
            original.call(entity, x, y, z, yaw, partialTick, pose, buffers, light);
            return;
        }
        if (!shouldRenderShadow && entity instanceof LivingEntity living
                && RenderSystem.getVertexSorting() == VertexSorting.ORTHOGRAPHIC_Z) {
            try (var ignoredPreview = EntityRenderContext.hudPreview(living, partialTick, light)) {
                original.call(entity, x, y, z, yaw, partialTick, pose, buffers, light);
            }
            return;
        }
        try (var context = new EntityRenderContext(entity, partialTick, light)) {
            var state = context.state;
            x += state.x - Mth.lerp(partialTick, entity.xOld, entity.getX());
            y += state.y - Mth.lerp(partialTick, entity.yOld, entity.getY());
            z += state.z - Mth.lerp(partialTick, entity.zOld, entity.getZ());
            if (state instanceof AvatarRenderState avatar && WorldLineOverlayPass.collectingEntities()) {
                AvatarBackPose.capture(avatar, pose, x, y, z, GeckoPlayerModelAdapter::backPose);
            }
            if (WorldSurfaceMasks.active()) {
                WorldSurfaceMasks.capture(state, CameraRenderState.current(), x, y, z, pose);
            }
            original.call(entity, x, y, z, yaw, state.partialTick, pose, buffers, light);
        }
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void academy$submitMaterial(EntityRenderer<?> renderer, Entity entity, float yaw, float partialTick,
                                        PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> original) {
        if (entity instanceof LivingEntity living && !entity.isInvisible() && !EntityRenderContext.isInventoryPreview(entity)) {
            var grid = entity.getExistingDataOrNull(AttachmentTypes.LIVING_EROSION.get());
            if (grid != null) {
                var damage = new VanillaEntitySnapshot.Damage(LivingErosion.Frame.of(living, partialTick),
                        grid, EntityMaterialProfiles.original(living), living, partialTick);
                if (VanillaEntitySnapshot.submitDamaged(damage, pose, new SubmitNodeCollector(buffers),
                        collector -> original.call(renderer, entity, yaw, partialTick,
                                new PoseStack(), collector.buffers(), light))) return;
            }
        }
        original.call(renderer, entity, yaw, partialTick, pose, buffers, light);
    }

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void academy$hideGodViewPlayer(Entity entity, Frustum ignoredCuller, double ignoredCamX, double ignoredCamY, double ignoredCamZ,
                                           CallbackInfoReturnable<Boolean> cir) {
        if (EntityCutClient.hides(entity)
                || ChunkLeapGodView.isActive() && entity == Minecraft.getInstance().player) {
            cir.setReturnValue(false);
        }
    }
}
