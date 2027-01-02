package org.academy.internal.client.definitions;

import com.geckolib.animation.AnimationProcessor;
import com.geckolib.animation.object.LoopType;
import com.geckolib.animation.state.AnimationPoint;
import com.geckolib.animation.state.AnimationTimeline;
import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.animation.state.ControllerState;
import com.geckolib.cache.GeckoLibResources;
import com.geckolib.cache.animation.Animation;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import it.unimi.dsi.fastutil.objects.Reference2DoubleMaps;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.SkillCastPoseId;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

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
        var model = GeckoLibResources.getBakedModels().cache().get(Identifier.fromNamespaceAndPath("academy", "entity/wing_flight"));
        var animations = GeckoLibResources.getBakedAnimations().cache().get(ANIMATION_RESOURCE);
        if (model == null || animations == null) return null;
        var animation = animations.getAnimation(pose.clipName());
        if (animation == null) return null;
        return sample(model, animation, clipSeconds, renderState);
    }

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
        var stage = new AnimationTimeline.Stage(0, animation.length(), false, animation, animation.loopType());
        var state = new ControllerState(point, null, -1.0, 0, stage, false, null,
                renderState, Reference2DoubleMaps.emptyMap());
        AnimationProcessor.createBoneSnapshots(state, name -> Optional.ofNullable(snapshots.get(name)));
        return snapshots;
    }

}
