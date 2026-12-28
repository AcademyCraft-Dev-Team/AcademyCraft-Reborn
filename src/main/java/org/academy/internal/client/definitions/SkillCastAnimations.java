package org.academy.internal.client.definitions;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.cache.GeckoLibResources;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.SkillCastPoseId;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Evaluates upper-body skill casting clips from {@code geckolib/animations/entity/skill_cast.animation.json}
 * against the shared player rig ({@link WingFlightAnimations#RESOURCE}).
 */
public final class SkillCastAnimations {
    public static final Identifier ANIMATION_RESOURCE = Identifier.fromNamespaceAndPath("academy", "entity/skill_cast");

    private SkillCastAnimations() {
    }

    public static @Nullable Map<String, BoneSnapshot> sample(
            @Nullable SkillCastPoseId pose,
            double clipSeconds,
            GeoRenderState renderState
    ) {
        if (pose == null || pose == SkillCastPoseId.NONE) return null;
        var model = GeckoLibResources.getBakedModels().cache().get(WingFlightAnimations.RESOURCE);
        var animations = GeckoLibResources.getBakedAnimations().cache().get(ANIMATION_RESOURCE);
        if (model == null || animations == null) return null;
        var animation = animations.getAnimation(pose.clipName());
        if (animation == null) return null;
        return WingFlightAnimations.sample(model, animation, clipSeconds, renderState);
    }
}
