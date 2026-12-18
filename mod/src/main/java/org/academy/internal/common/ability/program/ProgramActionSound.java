package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;

@EventBusSubscriber
public final class ProgramActionSound {
    private static final ThreadLocal<Boolean> MUTED = new ThreadLocal<>();
    private static final Scope NO_CHANGE = () -> {};

    private ProgramActionSound() {
    }

    public static boolean muted() {
        return Boolean.TRUE.equals(MUTED.get());
    }

    public static Scope enter(boolean mute) {
        if (!mute || muted()) return NO_CHANGE;
        MUTED.set(true);
        return MUTED::remove;
    }

    @SubscribeEvent
    public static void onSound(PlayLevelSoundEvent event) {
        if (event.getLevel() instanceof ServerLevel && muted()) event.setCanceled(true);
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override void close();
    }
}
