package org.academy.internal.client.renderer.entity.layers.quantum;

import org.academy.internal.common.attachment.AttachmentTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import org.academy.api.client.render.state.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.FastColor.ARGB32;
import org.academy.api.client.render.state.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.post.GlowEffect;

import static org.academy.AcademyCraft.academy;

public class QuantumInterferenceLayer<S extends LivingEntity, M extends EntityModel<S>>
        extends RenderLayer<S, M> {
    public static final LootContextParam<QuantumData> CONTEXT_KEY = new LootContextParam<>(academy("quantum"));

    public QuantumInterferenceLayer(RenderLayerParent<S, M> renderer) {
        super(renderer);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight, S entity, float walk, float speed,
                       float partialTick, float age, float yaw, float pitch) {
        var quantum = entity.getExistingDataOrNull(AttachmentTypes.QUANTUM_DATA.get());
        if (quantum == null || !quantum.active()) return;

        var intensity = quantum.intensity();

        var color = quantum.color();
        var r = ((color >> 16) & 0xFF) / 255.0f;
        var g = ((color >> 8) & 0xFF) / 255.0f;
        var b = (color & 0xFF) / 255.0f;

        var renderType = Render.RenderTypes.POS_COLOR_QUADS_GLOW_POST;
        var vertexConsumer = GlowEffect.getAfter().getBuffer(renderType);

        var model = getParentModel();
        model.renderToBuffer(
                poseStack,
                vertexConsumer,
                LightCoordsUtil.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY,
                ARGB32.colorFromFloat(
                        intensity * Math.abs(Mth.sin(age * 0.1F)),
                        r, g, b
                )
        );
    }
}
