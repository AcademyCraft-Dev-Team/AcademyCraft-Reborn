package org.academy.api.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import org.academy.api.client.render.state.AvatarRenderState;
import org.joml.Matrix4f;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;

public final class AvatarBackPose {
    private static final Map<Integer, AvatarBackPose> AVATARS = new HashMap<>();
    private final AvatarRenderState state;
    private final Matrix4f origin;
    private BiFunction<Matrix4f, AvatarRenderState, Matrix4f> transform;
    private boolean wingsSubmitted;

    private AvatarBackPose(AvatarRenderState state, Matrix4f origin,
                           BiFunction<Matrix4f, AvatarRenderState, Matrix4f> transform) {
        this.state = state;
        this.origin = origin;
        this.transform = transform;
    }

    public static void clear() {
        AVATARS.clear();
    }

    public static void capture(AvatarRenderState state, PoseStack pose, double x, double y, double z,
                               BiFunction<Matrix4f, AvatarRenderState, Matrix4f> transform) {
        if (state.isInvisible || state.isSpectator || AVATARS.containsKey(state.id)) return;
        var client = Minecraft.getInstance();
        var viewer = client.getCameraEntity();
        if (viewer != null && client.options.getCameraType().isFirstPerson()
                && client.level != null && client.level.getEntity(state.id) == viewer) return;
        var origin = new Matrix4f(pose.last().pose()).translate((float) x, (float) y, (float) z);
        AVATARS.put(state.id, new AvatarBackPose(state, origin, transform));
    }

    public static void captureTorso(int id, Matrix4f torso) {
        var avatar = AVATARS.get(id);
        if (avatar == null) return;
        avatar.origin.set(torso);
        avatar.transform = (pose, state) -> pose;
    }

    public static void markWingsSubmitted(int id) {
        var avatar = AVATARS.get(id);
        if (avatar != null) avatar.wingsSubmitted = true;
    }

    public static Collection<AvatarBackPose> entries() {
        return Collections.unmodifiableCollection(AVATARS.values());
    }

    public AvatarRenderState state() {
        return state;
    }

    public boolean wingsSubmitted() {
        return wingsSubmitted;
    }

    public Matrix4f torso() {
        return transform.apply(new Matrix4f(origin), state);
    }
}
