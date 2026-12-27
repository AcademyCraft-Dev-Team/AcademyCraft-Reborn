package org.academy.internal.client.definitions;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.SkillCastPoseId;
import org.jspecify.annotations.Nullable;
import software.bernie.geckolib.animation.Animation;
import software.bernie.geckolib.animation.state.BoneSnapshot;
import software.bernie.geckolib.cache.object.BakedGeoModel;

import java.util.Map;

public final class SkillCastAnimations {
    public static final ResourceLocation ANIMATION_RESOURCE = ResourceLocation.fromNamespaceAndPath("academy", "animations/entity/skill_cast.animation.json");

    private SkillCastAnimations() {
    }

    public static @Nullable Map<String, BoneSnapshot> sample(SkillCastPoseId pose, double clipSeconds) {
        if (pose == SkillCastPoseId.NONE) return null;
        return WingFlightAnimations.sample(ANIMATION_RESOURCE, pose.clipName(), clipSeconds);
    }

    public static Map<String, BoneSnapshot> sample(BakedGeoModel model, Animation animation, double seconds) {
        return WingFlightAnimations.sample(model, animation, seconds);
    }
}
