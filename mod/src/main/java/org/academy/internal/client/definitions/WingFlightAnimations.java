package org.academy.internal.client.definitions;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.jspecify.annotations.Nullable;
import software.bernie.geckolib.animation.Animation;
import software.bernie.geckolib.animation.keyframe.AnimationPoint;
import software.bernie.geckolib.animation.keyframe.Keyframe;
import software.bernie.geckolib.animation.state.BoneSnapshot;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.loading.math.MathValue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class WingFlightAnimations {
    public static final ResourceLocation RESOURCE = ResourceLocation.fromNamespaceAndPath("academy", "geo/entity/wing_flight.geo.json");
    private static final ResourceLocation ANIMATIONS = ResourceLocation.fromNamespaceAndPath("academy", "animations/entity/wing_flight.animation.json");

    private WingFlightAnimations() {
    }

    public static @Nullable Map<String, BoneSnapshot> sample(WingFlightAnimationTimeline.Playback playback) {
        var name = clipName(playback.phase());
        if (name == null) return null;
        return sample(ANIMATIONS, name, playback.clipTimeSeconds());
    }

    static @Nullable Map<String, BoneSnapshot> sample(ResourceLocation resource, String name, double seconds) {
        var model = GeckoLibCache.getBakedModels().get(RESOURCE);
        var clips = GeckoLibCache.getBakedAnimations().get(resource);
        if (model == null || clips == null) return null;
        var animation = clips.getAnimation(name);
        return animation == null ? null : sample(model, animation, seconds);
    }

    public static Map<String, BoneSnapshot> sample(BakedGeoModel model, Animation animation, double seconds) {
        var ticks = Math.max(0, seconds * 20);
        if (animation.loopType() == Animation.LoopType.LOOP && animation.length() > 0) {
            ticks %= animation.length();
        }
        var snapshots = new HashMap<String, BoneSnapshot>();
        for (var bone : model.topLevelBones()) collect(bone, snapshots);
        for (var track : animation.boneAnimations()) {
            var snapshot = snapshots.get(track.boneName());
            if (snapshot == null) continue;
            var bone = snapshot.getBone();
            var rotation = track.rotationKeyFrames();
            snapshot.updateRotation(
                    bone.getRotX() + value(rotation.xKeyframes(), ticks, 0),
                    bone.getRotY() + value(rotation.yKeyframes(), ticks, 0),
                    bone.getRotZ() + value(rotation.zKeyframes(), ticks, 0)
            );
            var offset = track.positionKeyFrames();
            snapshot.updateOffset(
                    value(offset.xKeyframes(), ticks, 0),
                    value(offset.yKeyframes(), ticks, 0),
                    value(offset.zKeyframes(), ticks, 0)
            );
            var scale = track.scaleKeyFrames();
            snapshot.updateScale(
                    value(scale.xKeyframes(), ticks, 1),
                    value(scale.yKeyframes(), ticks, 1),
                    value(scale.zKeyframes(), ticks, 1)
            );
        }
        return snapshots;
    }

    private static void collect(GeoBone bone, Map<String, BoneSnapshot> snapshots) {
        snapshots.put(bone.getName(), new BoneSnapshot(bone));
        for (var child : bone.getChildBones()) collect(child, snapshots);
    }

    private static float value(List<Keyframe<MathValue>> frames, double ticks, float fallback) {
        if (frames.isEmpty()) return fallback;
        for (var frame : frames) {
            if (ticks < frame.length()) {
                var point = new AnimationPoint(frame, ticks, frame.length(), frame.startValue().get(), frame.endValue().get());
                return (float) frame.easingType().apply(point);
            }
            ticks -= frame.length();
        }
        return (float) frames.getLast().endValue().get();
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
