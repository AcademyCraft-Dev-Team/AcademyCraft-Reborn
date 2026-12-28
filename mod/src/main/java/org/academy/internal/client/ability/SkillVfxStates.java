package org.academy.internal.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.internal.client.renderer.entity.SmokeVolumes;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.common.network.SkillVfxState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@EventBusSubscriber(Dist.CLIENT)
public final class SkillVfxStates {
    public interface OneShot {
        void accept(SkillVfxState state, long tick);

        void reset();
    }

    public interface Session {
        void accept(long id, SkillVfxState state, long tick);

        void tick(long tick);

        void reset();
    }

    private static final EffectSequence SEQUENCE = new EffectSequence(16384);
    private static final List<OneShot> ONE_SHOTS = new ArrayList<>();
    private static final List<Consumer<SkillVfxState.Slash>> SLASH_LISTENERS = new ArrayList<>();
    private static final Playback PLAYBACK = new Playback(
            burst -> PlasmaGeneration.Client.PlasmaVfxClient.spawnImpact(burst.position().toVector3f()),
            KineticEnergyApplied.Client.Shockwaves::spawn, SmokeVolumes::spawn,
            slash -> SLASH_LISTENERS.forEach(listener -> listener.accept(slash)));
    private static final List<Session> SESSIONS = new ArrayList<>();
    private static @Nullable ClientLevel world;
    private static long received;
    private static long clientTick;

    private SkillVfxStates() {
    }

    public static void registerOneShot(OneShot sink) {
        ONE_SHOTS.add(sink);
    }

    public static void registerSlash(Consumer<SkillVfxState.Slash> listener) {
        SLASH_LISTENERS.add(listener);
    }

    record Playback(Consumer<SkillVfxState.Burst> plasma, Consumer<SkillVfxState.Burst> kinetic,
                    Consumer<SkillVfxState.Smoke> smoke, Consumer<SkillVfxState.Slash> slash) {
        void dispatch(SkillVfxState state) {
            switch (state) {
                case SkillVfxState.Burst burst -> (burst.plasmaImpact() ? plasma : kinetic).accept(burst);
                case SkillVfxState.Smoke volume -> smoke.accept(volume);
                case SkillVfxState.Slash cut -> slash.accept(cut);
                default -> {
                }
            }
        }
    }

    public record Snapshot<T extends SkillVfxState>(T state, long receivedAt, long fireVisibleUntil) {
        public Snapshot(T state, long now) {
            this(state, now, state instanceof SkillVfxState.Beam beam && beam.fired() ? now + 3 : 0);
        }

        public Snapshot<T> update(T next, long now) {
            if (state instanceof SkillVfxState.Beam previous && previous.fired()
                    && next instanceof SkillVfxState.Beam beam && beam.fired()) {
                return new Snapshot<>(next, now, fireVisibleUntil);
            }
            return new Snapshot<>(next, now);
        }

        public float elapsed(long now) {
            return Math.clamp(now - receivedAt, 0, 25);
        }

        public boolean expired(long now) {
            return now - receivedAt > 100;
        }
    }

    public static void registerSession(Session sink) {
        SESSIONS.add(sink);
    }

    public static void accept(ResourceLocation dimension, long id, long revision, SkillVfxState state) {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(() -> accept(dimension, id, revision, state));
            return;
        }
        var level = minecraft.level;
        if (level != world) reset(level);
        if (level == null || !level.dimension().location().equals(dimension)) return;
        var terminal = state.oneShot() || (state instanceof SkillVfxState.End end && !end.hidden());
        if (!SEQUENCE.accept(id, revision, terminal)) return;
        received++;
        if (state instanceof SkillVfxState.End) {
            for (var sink : SESSIONS) sink.accept(id, state, clientTick);
            return;
        }
        if (state.oneShot()) {
            PLAYBACK.dispatch(state);
            for (var sink : ONE_SHOTS) sink.accept(state, clientTick);
            return;
        }
        for (var sink : SESSIONS) sink.accept(id, state, clientTick);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tick(ClientTickEvent.Post ignored) {
        var level = Minecraft.getInstance().level;
        if (level != world) reset(level);
        if (level == null || Minecraft.getInstance().isPaused()) return;
        clientTick++;
        KineticEnergyApplied.Client.Shockwaves.tick(clientTick);
        for (var sink : SESSIONS) sink.tick(clientTick);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        reset(null);
    }

    private static void reset(@Nullable ClientLevel level) {
        SEQUENCE.clear();
        SmokeVolumes.clear();
        KineticEnergyApplied.Client.Shockwaves.clear();
        PlasmaGeneration.Client.PlasmaVfxClient.clear();
        for (var sink : ONE_SHOTS) sink.reset();
        for (var sink : SESSIONS) sink.reset();
        clientTick = 0;
        world = level;
    }

    public static long tick() {
        return clientTick;
    }

    public static long receivedPackets() {
        return received;
    }
}
