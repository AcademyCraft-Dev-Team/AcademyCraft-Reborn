package org.academy.internal.client.definitions;

import com.geckolib.animation.AnimationProcessor;
import com.geckolib.animation.object.LoopType;
import com.geckolib.animation.state.AnimationPoint;
import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.animation.state.ControllerState;
import com.geckolib.cache.GeckoLibResources;
import com.geckolib.cache.animation.Animation;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import it.unimi.dsi.fastutil.objects.Reference2DoubleMaps;
import net.minecraft.resources.Identifier;
import org.academy.internal.client.animation.WingFlightAnimationTimeline;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The Blockbench-authored flight rig, evaluated by GeckoLib and retargeted onto
 * vanilla players and their armor. Resource reloads replace both caches together.
 */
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

    /** Uses GeckoLib's interpolation, axis conversion and loop duration verbatim. */
    public static Map<String, BoneSnapshot> sample(
            BakedGeoModel model,
            Animation animation,
            double seconds,
            GeoRenderState renderState
    ) {
        var time = Math.max(0.0, seconds);
        if (animation.loopType() == LoopType.LOOP && animation.length() > 0.0) {
            time %= animation.length();
        }
        var snapshots = new HashMap<String, BoneSnapshot>();
        model.boneLookup().get().forEach((name, bone) -> snapshots.put(name, BoneSnapshot.create(bone)));
        var point = AnimationPoint.createFor(animation, null, animation.loopType(), time);
        var state = new ControllerState(point, null, -1.0, 0, false, null,
                renderState, Reference2DoubleMaps.emptyMap());
        AnimationProcessor.createBoneSnapshots(state, name -> Optional.ofNullable(snapshots.get(name)));
        return snapshots;
    }

    public static @Nullable String clipName(WingFlightAnimationTimeline.Phase phase) {
        return switch (phase) {
            case IDLE -> null;
            case START_FLYING_SLOW, STOP_FLYING_SLOW -> "startFlyingSlow";
            case FLYING_SLOW -> "flyingSlow";
            case START_FLYING_FAST -> "startFlyingFast";
            case FLYING_FAST -> "flyingFast";
            // Preserve the animation identifier in the supplied Blockbench model.
            case QUIT_FLYING_FAST -> "quitFlingFast";
        };
    }
}
