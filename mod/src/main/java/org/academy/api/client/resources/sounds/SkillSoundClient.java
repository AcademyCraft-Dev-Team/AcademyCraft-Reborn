package org.academy.api.client.resources.sounds;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.api.common.ability.SkillSoundPacket;
import org.academy.api.server.ability.SkillSound;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.HashMap;
import java.util.Map;

@EventBusSubscriber(Dist.CLIENT)
public final class SkillSoundClient {
    private static final int TIMEOUT_TICKS = 16;
    private static final Map<Key, AttachedSound> ACTIVE = new HashMap<>();

    private SkillSoundClient() {
    }

    public static void init() {
        MisakaNetworkClient.NETWORK_MANAGER.register(SkillSoundClient.class);
    }

    public static void playLocal(SkillSound sound) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                sound.event(), SoundSource.PLAYERS, 1.0f, 1.0f, false);
    }

    @SubscribePacket
    public static void onPacket(SkillSoundPacket packet) {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(() -> onPacket(packet));
            return;
        }
        var level = minecraft.level;
        if (level == null || !level.dimension().location().equals(packet.dimension)) return;
        var key = new Key(packet.entityId, packet.sound);
        var previous = ACTIVE.get(key);
        var manager = minecraft.getSoundManager();
        var actor = level.getEntity(packet.entityId);
        boolean loop = packet.action == SkillSoundPacket.Action.LOOP;
        if (previous != null) {
            if (loop && previous.actor == actor && !previous.isStopped() && manager.isActive(previous)) {
                previous.remaining = TIMEOUT_TICKS;
                return;
            }
            previous.finish();
            manager.stop(previous);
            ACTIVE.remove(key);
        }
        if (packet.action == SkillSoundPacket.Action.STOP || actor == null || actor.isRemoved()) return;
        var sound = new AttachedSound(actor, packet.sound, loop);
        ACTIVE.put(key, sound);
        manager.play(sound);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (ACTIVE.isEmpty()) return;
        var minecraft = Minecraft.getInstance();
        var manager = minecraft.getSoundManager();
        ACTIVE.values().removeIf(sound -> {
            if (sound.actor.level() != minecraft.level || sound.actor.isRemoved()) {
                sound.finish();
                manager.stop(sound);
                return true;
            }
            return sound.isStopped() || !manager.isActive(sound);
        });
    }

    private record Key(int entityId, ResourceLocation sound) {
    }

    private static final class AttachedSound extends AbstractTickableSoundInstance {
        private final Entity actor;
        private int remaining = TIMEOUT_TICKS;

        private AttachedSound(Entity actor, ResourceLocation id, boolean loop) {
            super(SoundEvent.createVariableRangeEvent(id), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.actor = actor;
            looping = loop;
            follow();
        }

        @Override
        public void tick() {
            if (actor.isRemoved() || actor.level() != Minecraft.getInstance().level || (looping && --remaining <= 0)) {
                stop();
                return;
            }
            follow();
        }

        private void follow() {
            x = actor.getX();
            y = actor.getY();
            z = actor.getZ();
        }

        private void finish() {
            stop();
        }
    }
}
