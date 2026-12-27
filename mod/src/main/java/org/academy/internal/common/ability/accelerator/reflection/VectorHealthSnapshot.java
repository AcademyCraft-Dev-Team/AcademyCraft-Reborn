package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.attachment.AttachmentSyncHandler;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public record VectorHealthSnapshot(UUID owner, int entityId, ResourceLocation dimension, long generation, long revision,
                                   boolean active, float health, float maximum, int tick) {
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final int CALIBRATION_INTERVAL = 20;
    public static final VectorHealthSnapshot EMPTY = new VectorHealthSnapshot(new UUID(0, 0), -1,
            ResourceLocation.withDefaultNamespace("overworld"), 0, 0, false, 0, 0, 0);

    public boolean newerThan(VectorHealthSnapshot previous, boolean sameInstance) {
        if (generation <= 0 || revision <= 0 || !Float.isFinite(maximum) || maximum <= 0
                || !Float.isFinite(health) || health < 0 || health > maximum || active && health == 0) return false;
        return generation > previous.generation || sameInstance && generation == previous.generation
                && revision > previous.revision && owner.equals(previous.owner) && entityId == previous.entityId
                && dimension.equals(previous.dimension) && (previous.active || !active);
    }

    public boolean fresh(int now) {
        int age = now - tick;
        return generation > 0 && age >= 0 && age <= 3 * CALIBRATION_INTERVAL;
    }

    private boolean matches(LivingEntity entity) {
        return entity.getId() == entityId && entity.getUUID().equals(owner)
                && entity.level().dimension().location().equals(dimension);
    }

    public static VectorHealthSnapshot current(LivingEntity entity) {
        if (!(entity instanceof Receiver receiver)) return EMPTY;
        var session = receiver.academy$vectorSession();
        if (session == null) return EMPTY;
        var snapshot = session.academy$vectorSnapshot(entity);
        return snapshot.fresh(entity.tickCount) && snapshot.matches(entity) ? snapshot : EMPTY;
    }

    static void publish(ServerPlayer player, float health, boolean active) {
        if (player.connection == null || player.connection.player != player || player.hasDisconnected()) return;
        var type = AttachmentTypes.VECTOR_OWNER_HEALTH.get();
        var previous = player.getExistingDataOrNull(type);
        if (!active && (previous == null || !previous.active)) return;
        float maximum = player.getMaxHealth();
        if (!Float.isFinite(maximum) || maximum <= 0 || !Float.isFinite(health) || health < 0) return;
        health = Math.min(health, maximum);
        boolean continuing = previous != null && previous.active && previous.matches(player);
        int now = player.tickCount;
        if (continuing && active && previous.health == health && previous.maximum == maximum
                && now - previous.tick >= 0 && now - previous.tick < CALIBRATION_INTERVAL) return;
        player.setData(type, new VectorHealthSnapshot(player.getUUID(), player.getId(), player.serverLevel().dimension().location(),
                continuing ? previous.generation : NEXT_GENERATION.incrementAndGet(),
                continuing ? previous.revision + 1 : 1, active && health > 0, health, maximum, now));
    }

    public static void endForDeath(ServerPlayer player) {
        publish(player, 0, false);
    }

    public interface Receiver {
        @Nullable Session academy$vectorSession();
    }

    public interface Session {
        VectorHealthSnapshot academy$vectorSnapshot(LivingEntity player);

        boolean academy$advanceVectorSnapshot(LivingEntity player, VectorHealthSnapshot snapshot);
    }

    public static final AttachmentSyncHandler<VectorHealthSnapshot> SYNC = new AttachmentSyncHandler<>() {
        @Override
        public boolean sendToPlayer(IAttachmentHolder holder, ServerPlayer to) {
            return holder == to;
        }

        @Override
        public void write(RegistryFriendlyByteBuf buf, VectorHealthSnapshot value, boolean initialSync) {
            buf.writeUUID(value.owner);
            buf.writeVarInt(value.entityId);
            buf.writeResourceLocation(value.dimension);
            buf.writeVarLong(value.generation);
            buf.writeVarLong(value.revision);
            buf.writeBoolean(value.active);
            buf.writeFloat(value.health);
            buf.writeFloat(value.maximum);
        }

        @Override
        public @Nullable VectorHealthSnapshot read(IAttachmentHolder holder, RegistryFriendlyByteBuf buf,
                                                   @Nullable VectorHealthSnapshot previous) {
            var value = new VectorHealthSnapshot(buf.readUUID(), buf.readVarInt(), buf.readResourceLocation(),
                    buf.readVarLong(), buf.readVarLong(), buf.readBoolean(), buf.readFloat(), buf.readFloat(),
                    holder instanceof LivingEntity entity ? entity.tickCount : 0);
            if (!(holder instanceof LivingEntity player) || !(player instanceof Receiver receiver)
                    || !value.matches(player)) return previous;
            var session = receiver.academy$vectorSession();
            if (session == null || !session.academy$advanceVectorSnapshot(player, value)) return previous;
            VectorHealthLedger.receive(player, value);
            return value;
        }
    };
}
