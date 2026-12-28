package org.academy.internal.client.time;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;

import java.util.function.LongConsumer;

/** Smooth precipitation texture time in the local weather field. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalWeatherPresentation {
    private static @Nullable ClientLevel level;
    private static double time;
    private static double rate = 1.0D;
    private static long effectsTime;
    private static final TemporalAccumulator EFFECT_TICKS = new TemporalAccumulator();

    private TemporalWeatherPresentation() {}

    public static double sample(ClientLevel current, float partialTick) {
        return current == level ? time + partialTick * rate : current.getGameTime() + (double) partialTick;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        var client = Minecraft.getInstance();
        var current = client.level;
        if (current == null || client.isPaused()) return;
        if (current != level) {
            level = current;
            time = current.getGameTime();
        } else {
            time += rate;
        }
        rate = effectiveRate(current);
    }

    public static void dispatchEffects(ClientLevel current, LongConsumer effects) {
        double scale = effectiveRate(current);
        if (current != level) effectsTime = current.getGameTime();
        if (scale == 1.0D) {
            EFFECT_TICKS.reset();
        }
        int ticks = EFFECT_TICKS.advance(scale, 8);
        for (int index = 0; index < ticks; index++) effects.accept(++effectsTime);
    }

    private static double effectiveRate(ClientLevel current) {
        if (!current.tickRateManager().runsNormally()) return 0.0D;
        Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
        return TemporalSpatialPresentation.scale(current, TemporalVisualFields.WEATHER, camera.x, camera.y, camera.z);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() == level) {
            level = null;
            rate = 1.0D;
            EFFECT_TICKS.reset();
        }
    }
}
