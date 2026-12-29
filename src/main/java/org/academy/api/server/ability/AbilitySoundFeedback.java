package org.academy.api.server.ability;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.server.ability.AbilitySoundCooldowns;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Broadcasts ability sounds from the server thread. Calls on the client or off-thread are ignored. */
public final class AbilitySoundFeedback {
    private static final int MAX_CHANNELS_PER_SERVER = 8192;
    private static final Map<MinecraftServer, AbilitySoundCooldowns> COOLDOWNS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private AbilitySoundFeedback() {
    }

    public static void play(LivingEntity actor, SoundEvent sound, SoundSource source, float volume, float pitch) {
        play(actor, actor.position(), sound, source, volume, pitch);
    }

    public static void play(LivingEntity actor, Vec3 position, SoundEvent sound, SoundSource source,
                            float volume, float pitch) {
        if (actor.level() instanceof ServerLevel level) play(level, position, sound, source, volume, pitch);
    }

    public static void play(ServerLevel level, Vec3 position, SoundEvent sound, SoundSource source,
                            float volume, float pitch) {
        if (!level.getServer().isSameThread()) return;
        level.playSound(null, position.x, position.y, position.z, sound, source, volume, pitch);
    }

    /**
     * Shares a cooldown across dimensions for the actor UUID and channel. Use a namespaced channel key.
     * A non-positive cooldown bypasses throttling.
     */
    public static void playThrottled(LivingEntity actor, String channelKey, int cooldownTicks,
                                     SoundEvent sound, SoundSource source, float volume, float pitch) {
        playThrottled(actor, actor.position(), channelKey, cooldownTicks, sound, source, volume, pitch);
    }

    public static void playThrottled(LivingEntity actor, Vec3 position, String channelKey, int cooldownTicks,
                                     SoundEvent sound, SoundSource source, float volume, float pitch) {
        if (!(actor.level() instanceof ServerLevel level)) return;
        if (tryAcquire(level, actor, channelKey, cooldownTicks)) {
            play(level, position, sound, source, volume, pitch);
        }
    }

    static boolean tryAcquire(ServerLevel level, LivingEntity actor, String channelKey, int cooldownTicks) {
        var server = level.getServer();
        return server.isSameThread() && (cooldownTicks <= 0
                || COOLDOWNS.computeIfAbsent(server, _ -> new AbilitySoundCooldowns(MAX_CHANNELS_PER_SERVER))
                .tryAcquire(actor.getUUID(), channelKey, cooldownTicks, Integer.toUnsignedLong(server.getTickCount())));
    }
}
