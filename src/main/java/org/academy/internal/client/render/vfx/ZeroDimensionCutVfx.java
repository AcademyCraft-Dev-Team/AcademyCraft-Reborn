package org.academy.internal.client.render.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.vfx.Vfx;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.api.common.vfx.SkillVfxState;
import org.academy.internal.client.time.TemporalEffectHistory;

/** Uses the electron beam's exact white core, green bloom and depth-tested material. */
public final class ZeroDimensionCutVfx implements Vfx {
    private final ClientLevel level;
    private final SkillVfxState.DimensionCut cut;
    private final double started;
    private boolean alive = true;
    private static long sampledFrames;

    public ZeroDimensionCutVfx(ClientLevel level, SkillVfxState.DimensionCut cut) {
        this.level = level;
        this.cut = cut;
        started = level.getGameTime();
    }

    public static long sampledFrames() { return sampledFrames; }

    @Override public boolean isAlive() { return alive; }

    @Override public void sample(VfxFrameContext context, VfxSink sink) {
        double age = level.getGameTime() + context.partialTick() - started;
        if (Minecraft.getInstance().level != level || age >= cut.lifetimeTicks() || age < 0) {
            alive = false;
            return;
        }
        sink = TemporalEffectHistory.sink(sink, null, cut.position());
        if (sink == null) return;
        sampledFrames++;
        var forward = cut.position().subtract(cut.origin()).normalize();
        float opening = (float) Math.min(1, (age + .5) / 2);
        float fade = (float) Math.pow(Math.max(0, 1 - age / cut.lifetimeTicks()), .65);
        double halfLength = 1.55 * opening;

        // The penetrating thread lasts only through the opening flash.
        if (age < 4 && cut.origin().distanceToSqr(cut.position()) > .16) {
            var emission = cut.origin().add(forward.scale(.55)).add(cut.across().scale(.32));
            BeamVfx.pushSegment(context, sink, emission, cut.position(),
                    (float) (1 - age / 4), false, .06f, 0);
        }
        // Tapered transverse slit, wholly inside the authoritative attack plane.
        for (int i = 0; i < 12; i++) {
            double from = -1 + i / 6.0;
            double to = -1 + (i + 1) / 6.0;
            float taper = (float) Math.sin(Math.PI * (i + .5) / 12);
            var start = cut.position().add(cut.across().scale(from * halfLength));
            var end = cut.position().add(cut.across().scale(to * halfLength));
            BeamVfx.pushSegment(context, sink, start, end, fade, false, .55f * taper, 0);
        }
        // Two short, receding edge filaments hint at the opening's depth without rotating the blade.
        for (int sign : new int[]{-1, 1}) {
            var tip = cut.position().add(cut.across().scale(sign * halfLength));
            var tail = tip.add(forward.scale(.2 + age * .025));
            BeamVfx.pushSegment(context, sink, tip, tail, fade, false, .18f, 0);
        }
    }
}
