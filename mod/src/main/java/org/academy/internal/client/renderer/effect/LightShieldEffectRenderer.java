package org.academy.internal.client.renderer.effect;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.resources.R;
import org.academy.internal.common.ability.meltdowner.skills.lv3.LightShield;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.joml.Matrix4f;
import static org.academy.AcademyCraft.academy;

public final class LightShieldEffectRenderer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    public static final LootContextParam<Boolean> CONTEXT_KEY = new LootContextParam<>(academy("light_shield"));
    private static final float THIRD_PERSON_HALF_SIZE = 1.55f;
    private static final float FIRST_PERSON_HALF_SIZE = 2.25f;

    public LightShieldEffectRenderer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> renderer) {
        super(renderer);
    }

    private static void submitShield(PoseStack poseStack, SubmitNodeCollector collector,
                                     int packedLight, float halfSize) {
        collector.submitCustomGeometry(
                poseStack,
                RenderType.entityTranslucent(R.textures.light_shield_effect),
                (pose, consumer) -> addDoubleSidedQuad(consumer, pose.pose(), packedLight, halfSize)
        );
    }

    private static void addDoubleSidedQuad(VertexConsumer consumer, Matrix4f matrix,
                                           int packedLight, float halfSize) {
        addQuad(consumer, matrix, packedLight, halfSize, false);
        addQuad(consumer, matrix, packedLight, halfSize, true);
    }

    private static void addQuad(VertexConsumer consumer, Matrix4f matrix, int packedLight,
                                float halfSize, boolean reverse) {
        if (reverse) {
            vertex(consumer, matrix, halfSize, -halfSize, 1, 0, packedLight);
            vertex(consumer, matrix, -halfSize, -halfSize, 0, 0, packedLight);
            vertex(consumer, matrix, -halfSize, halfSize, 0, 1, packedLight);
            vertex(consumer, matrix, halfSize, halfSize, 1, 1, packedLight);
        } else {
            vertex(consumer, matrix, -halfSize, -halfSize, 0, 0, packedLight);
            vertex(consumer, matrix, halfSize, -halfSize, 1, 0, packedLight);
            vertex(consumer, matrix, halfSize, halfSize, 1, 1, packedLight);
            vertex(consumer, matrix, -halfSize, halfSize, 0, 1, packedLight);
        }
    }

    private static void vertex(VertexConsumer consumer, Matrix4f matrix, float x, float y,
                               float u, float v, int packedLight) {
        consumer.addVertex(matrix, x, y, 0)
                .setColor(1.0f, 1.0f, 1.0f, 0.85f)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(packedLight)
                .setNormal(0, 0, 1);
    }

    public static void renderFirstPerson(PoseStack poseStack, SubmitNodeCollector collector,
                                         LocalPlayer player, int packedLight, float partialTick) {
        if (!player.getData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get())) return;
        poseStack.pushPose();
        LightShield.Client.ShieldPose.firstPerson(poseStack, player, partialTick);
        poseStack.mulPose(Axis.ZP.rotationDegrees((player.tickCount + partialTick) * 12.0f));
        submitShield(poseStack, collector, packedLight, FIRST_PERSON_HALF_SIZE);
        poseStack.popPose();
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight, AbstractClientPlayer player,
                       float walk, float speed, float partialTick, float age, float yaw, float xRot) {
        if (!player.getData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get())) return;
        var collector = new SubmitNodeCollector(buffers);
        poseStack.pushPose();
        LightShield.Client.ShieldPose.thirdPerson(poseStack, player, partialTick, yaw, xRot);
        poseStack.mulPose(Axis.ZP.rotationDegrees(age * 12.0f));
        submitShield(poseStack, collector, packedLight, THIRD_PERSON_HALF_SIZE);
        poseStack.popPose();
    }
}
