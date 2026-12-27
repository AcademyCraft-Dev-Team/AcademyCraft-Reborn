package org.academy.api.server.ability;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.academy.api.common.ability.SkillSoundPacket;
import org.misaka.MisakaNetworkServer;

import java.util.Map;
import java.util.WeakHashMap;

public final class SkillSound {
    private static final int REFRESH_TICKS = 8;
    private final DeferredHolder<SoundEvent, SoundEvent> sound;
    private final Map<Entity, Integer> refresh = new WeakHashMap<>();

    public SkillSound(DeferredHolder<SoundEvent, SoundEvent> sound) {
        this.sound = sound;
    }

    public SoundEvent event() {
        return sound.get();
    }

    public void play(Entity actor) {
        play(actor.level(), actor.position());
    }

    public void play(Level level, Vec3 position) {
        if (level instanceof ServerLevel serverLevel) {
            AbilitySoundFeedback.play(serverLevel, position, event(), SoundSource.PLAYERS, 1.0f, 1.0f);
        }
    }

    public void pulse(LivingEntity actor, Vec3 position, int cooldownTicks) {
        AbilitySoundFeedback.playThrottled(actor, position, sound.getId().toString(), cooldownTicks,
                event(), SoundSource.PLAYERS, 1.0f, 1.0f);
    }

    public void start(Entity actor) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        refresh.put(actor, level.getServer().getTickCount());
        send(actor, SkillSoundPacket.Action.START);
    }

    public void loop(Entity actor) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        int now = level.getServer().getTickCount();
        var last = refresh.get(actor);
        if (last != null && now - last < REFRESH_TICKS) return;
        refresh.put(actor, now);
        send(actor, SkillSoundPacket.Action.LOOP);
    }

    public void stop(Entity actor) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        if (refresh.remove(actor) != null) send(actor, SkillSoundPacket.Action.STOP);
    }

    private void send(Entity actor, SkillSoundPacket.Action action) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var packet = new SkillSoundPacket(level.dimension().identifier(), actor.getId(), sound.getId(), action);
        for (var observer : level.getChunkSource().chunkMap.getPlayersWatching(actor)) {
            if (observer != actor && observer.distanceToSqr(actor) <= 32 * 32) send(observer, packet);
        }
        if (actor instanceof ServerPlayer player) send(player, packet);
    }

    private static void send(ServerPlayer player, SkillSoundPacket packet) {
        if (player.connection != null && player.connection.isAcceptingMessages()) {
            MisakaNetworkServer.send(player, packet);
        }
    }
}
