package org.academy.internal.client.render.vfx;

import org.academy.api.client.render.state.CameraRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import org.academy.api.client.render.state.SubmitNodeCollector;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.api.client.renderer.CylinderRenderer;
import org.academy.api.client.renderer.OrientedCylinderBeam;
import org.academy.api.client.util.VertexUtil;
import org.academy.internal.client.ability.SkillVfxStates;
import org.academy.internal.client.render.effect.FrameContext;
import org.academy.internal.client.render.effect.VfxContexts;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.common.network.SkillVfxState;

import java.util.ArrayDeque;
import java.util.Deque;

public final class ZeroDimensionCutVfx implements SkillVfxStates.OneShot {
    private static final float[][] GLOW = VertexUtil.Cylinder.getCylinderVertexBuffer(0, 1, 0.5f, 16, false);

    private record Cut(SkillVfxState.DimensionCut data, long started) {
    }

    private record Sample(SkillVfxState.DimensionCut cut, double age) {
    }

    private final Deque<Cut> cuts = new ArrayDeque<>();
    private final TemporalEffectHistory.Projection<Sample> history =
            TemporalEffectHistory.Projection.early(2L << 20, 128L << 10);

    private ZeroDimensionCutVfx() {
    }

    public static void register() {
        var effect = new ZeroDimensionCutVfx();
        SkillVfxStates.registerOneShot(effect);
        VfxContexts.register(effect::submit);
    }

    @Override
    public void reset() {
        cuts.clear();
        history.clear();
    }

    @Override
    public void accept(SkillVfxState state, long tick) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(state instanceof SkillVfxState.DimensionCut cut)) return;
        if (cuts.size() >= 64) cuts.removeFirst();
        cuts.addLast(new Cut(cut, level.getGameTime()));
    }

    private void submit(FrameContext context, PoseStack poses, SubmitNodeCollector output) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        history.beginFrame();
        var camera = CameraRenderState.current().pos;
        var iterator = cuts.iterator();
        while (iterator.hasNext()) {
            var instance = iterator.next();
            double age = level.getGameTime() - instance.started + context.partialTick();
            if (age < 0 || age >= instance.data.lifetimeTicks()) {
                iterator.remove();
                continue;
            }
            var sample = new Sample(instance.data, age);
            if (history.live(instance.data.position(), 160, null, () -> sample)) draw(poses, output, camera, sample);
        }
        history.replay(context.partialTick(), sample -> draw(poses, output, camera, sample));
    }

    private static void draw(PoseStack poses, SubmitNodeCollector output, Vec3 camera, Sample sample) {
        var cut = sample.cut;
        var age = sample.age;
        var forward = cut.position().subtract(cut.origin()).normalize();
        float opening = (float) Math.min(1, (age + .5) / 2);
        float fade = (float) Math.pow(Math.max(0, 1 - age / cut.lifetimeTicks()), .65);
        double halfLength = 1.55 * opening;

        if (age < 4 && cut.origin().distanceToSqr(cut.position()) > .16) {
            var emission = cut.origin().add(forward.scale(.55)).add(cut.across().scale(.32));
            segment(poses, output, camera, emission, cut.position(),
                    (float) (1 - age / 4), .06f);
        }

        for (int i = 0; i < 12; i++) {
            double from = -1 + i / 6.0;
            double to = -1 + (i + 1) / 6.0;
            float taper = (float) Math.sin(Math.PI * (i + .5) / 12);
            var start = cut.position().add(cut.across().scale(from * halfLength));
            var end = cut.position().add(cut.across().scale(to * halfLength));
            segment(poses, output, camera, start, end, fade, .55f * taper);
        }

        for (int sign : new int[]{-1, 1}) {
            var tip = cut.position().add(cut.across().scale(sign * halfLength));
            var tail = tip.add(forward.scale(.2 + age * .025));
            segment(poses, output, camera, tip, tail, fade, .18f);
        }
    }

    private static void segment(PoseStack poses, SubmitNodeCollector output, Vec3 camera, Vec3 start, Vec3 end,
                                float progress, float widthScale) {
        var delta = end.subtract(start);
        float length = (float) delta.length();
        float glowWidth = progress * 0.25f * widthScale;
        if (!(glowWidth > 1.0e-4f) || !OrientedCylinderBeam.preparePose(poses, start.subtract(camera), delta, length)) {
            return;
        }
        OrientedCylinderBeam.submitLayer(output, poses, length, glowWidth * 0.75f,
                Render.RenderTypes.POS_COLOR_QUADS, 1.0f, 1.0f, 1.0f, 1.0f);
        poses.scale(glowWidth, length, glowWidth);
        var glow = GlowEffect.getAfter().getBuffer(Render.RenderTypes.POS_COLOR_QUADS_GLOW_POST);
        CylinderRenderer.renderCylinder(poses.last(), glow, GLOW, 0, 1, 0, 1, 0xf000f0, 0);
        poses.popPose();
    }
}
