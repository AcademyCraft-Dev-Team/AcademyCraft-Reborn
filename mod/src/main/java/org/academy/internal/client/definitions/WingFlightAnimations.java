package org.academy.internal.client.definitions;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.cache.GeckoLibResources;
import com.geckolib.cache.animation.Animation;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.jspecify.annotations.Nullable;

import java.util.Map;

public final class WingFlightAnimations {
    public static final Identifier RESOURCE = Identifier.fromNamespaceAndPath("academy", "entity/wing_flight");

    private WingFlightAnimations() {
    }

    public static @Nullable Map<String, BoneSnapshot> sample(
            WingFlightAnimationTimeline.Playback playback,
            GeoRenderState renderState
    ) {
        var name = clipName(playback.phase());
        if (name == null) return null;
        var model = GeckoLibResources.getBakedModels().cache().get(RESOURCE);
        var animations = GeckoLibResources.getBakedAnimations().cache().get(RESOURCE);
        if (model == null || animations == null) return null;
        var animation = animations.getAnimation(name);
        if (animation == null) return null;
        return sample(model, animation, playback.clipTimeSeconds(), renderState);
    }

    public static Map<String, BoneSnapshot> sample(
            BakedGeoModel model,
            Animation animation,
            double seconds,
            GeoRenderState renderState
    ) {
        return SkillCastAnimations.sample(model, animation, seconds, renderState);
    }

    public static @Nullable String clipName(WingFlightAnimationTimeline.Phase phase) {
        return switch (phase) {
            case IDLE -> null;
            case START_FLYING_SLOW, STOP_FLYING_SLOW -> "startFlyingSlow";
            case FLYING_SLOW -> "flyingSlow";
            case START_FLYING_FAST -> "startFlyingFast";
            case FLYING_FAST -> "flyingFast";
            case QUIT_FLYING_FAST -> "quitFlingFast";
        };
    }
}
