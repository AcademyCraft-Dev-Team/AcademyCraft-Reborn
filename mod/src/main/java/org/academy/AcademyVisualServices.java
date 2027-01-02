package org.academy;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.EntityVisualSnapshotProvider;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.EffectBudget;
import org.academy.api.client.render.vfxgraph.runtime.TemporalGraphFrame;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.client.render.entitycut.EntitySnapshotCapture;
import org.academy.internal.client.time.TemporalEffectHistory;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.Consumer;

public final class AcademyVisualServices {
    private AcademyVisualServices() {
    }

    public static @Nullable Replay replay(ActiveEffect effect) {
        var actor = effect.replaySubject();
        if (actor != null) return TemporalReplayClient.track(actor);
        var position = effect.position();
        var track = TemporalReplayClient.track(position.x, position.y, position.z);
        var center = effect.cullingCenter();
        return track != null || center == position ? track : TemporalReplayClient.track(center.x, center.y, center.z);
    }

    public static long frameNanos() {
        return TemporalPresentationClock.frameNanos();
    }

    public static float rate(ActiveEffect effect) {
        var actor = effect.replaySubject();
        if (actor != null) return (float) TemporalPresentationClock.effectiveEntityRate(actor);
        var level = Minecraft.getInstance().level;
        if (level == null) return 1;
        var center = effect.cullingCenter();
        return (float) TemporalPresentationClock.effectiveSpatialRate(level, TemporalVisualFields.PARTICLE,
                center.x, center.y, center.z);
    }

    public static boolean beginGraphs() {
        if (!TemporalReplayClient.active()) return false;
        TemporalEffectHistory.beginGraphs();
        return true;
    }

    public static void clearGraphs() {
        TemporalEffectHistory.clearGraphs();
    }

    public static void replayGraphs(float partialTick, Consumer<TemporalGraphFrame> draw) {
        TemporalEffectHistory.replayGraphs(partialTick, draw);
    }

    public static void registerSnapshotProvider(EntityVisualSnapshotProvider provider) {
        EntityCutClient.registerProvider(provider);
    }

    public static Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        return EntitySnapshotCapture.capture(entity, partialTick);
    }

    public interface Replay {
        boolean playing();

        void capture(ActiveEffect effect, EffectBudget budget);
    }
}
