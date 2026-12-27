package org.academy.internal.client.renderer.entity.layers;

import net.minecraft.client.renderer.MultiBufferSource;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import org.academy.api.client.render.state.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import org.academy.api.client.render.gpu.RenderSetup;
import net.minecraft.client.renderer.RenderType;
import org.academy.internal.client.render.overlay.WorldLineOverlayPass;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.Util;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.render.Render;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.skills.lv3.Cloudroom;

import java.util.function.Function;

import static org.academy.AcademyCraft.academy;

/**
 * Animated, full-bright model fill: the real posed model bounds the smoke even behind walls.
 */
public final class CloudroomLayer<S extends LivingEntity, M extends EntityModel<S>>
        extends RenderLayer<S, M> {
    public static final LootContextParam<Boolean> VISIBLE = new LootContextParam<>(academy("cloudroom_visible"));
    private static final Function<ResourceLocation, RenderType> RENDER_TYPES = Util.memoize(texture ->
            RenderSetup.create("cloudroom", RenderSetup.builder(Render.RenderPipelines.CLOUDROOM)
                    .withTexture("Sampler0", texture).sortOnUpload().createRenderSetup()));
    private final LivingEntityRenderer<S, M> renderer;

    public CloudroomLayer(LivingEntityRenderer<S, M> renderer) {
        super(renderer);
        this.renderer = renderer;
    }

    public static boolean shouldReveal(LivingEntity entity) {
        var player = Minecraft.getInstance().player;
        if (player == null || !player.isAlive() || entity == player || entity.level() != player.level()
                || !entity.isAlive() || entity.isSpectator()) return false;
        var skill = Skills.CLOUDROOM.get();
        if (!AbilitySystemClient.getSkillData(skill).map(data -> data.isEnabled()).orElse(false)) return false;
        var milestone = AbilitySystemClient.getSkillProficiencyMilestone(skill);
        if (entity.isInvisibleTo(player) && milestone < 3) return false;
        var radius = Cloudroom.detectionRadius(milestone);
        return player.getBoundingBox().inflate(radius).intersects(entity.getBoundingBox());
    }

    @Override
    public void render(PoseStack poses, MultiBufferSource buffers, int light, S entity, float walk, float speed,
                       float partialTick, float age, float yaw, float pitch) {
        if (!shouldReveal(entity)) return;
        var type = RENDER_TYPES.apply(renderer.getTextureLocation(entity));
        WorldLineOverlayPass.submitCloudroom(getParentModel(), poses, type);
    }
}
