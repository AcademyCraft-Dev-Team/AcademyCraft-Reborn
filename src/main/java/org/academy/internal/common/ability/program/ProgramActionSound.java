package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

/** Propagates a program action's sound policy through synchronous server effects. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramActionSound {
    private static final ThreadLocal<@Nullable Boolean> MUTED = new ThreadLocal<>();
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
