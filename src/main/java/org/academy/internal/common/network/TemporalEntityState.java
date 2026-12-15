package org.academy.internal.common.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record TemporalEntityState(
        Identifier dimension, int entityId, UUID uuid, double scale, @Nullable Anchor anchor, @Nullable Sample sample
) implements CustomPacketPayload {
    public static final Type<TemporalEntityState> TYPE = new Type<>(AcademyCraft.academy("temporal_entity_state"));
    public static final StreamCodec<FriendlyByteBuf, TemporalEntityState> CODEC =
            StreamCodec.of((buf, state) -> state.write(buf), TemporalEntityState::read);

    public record Anchor(Vec3 position, float yaw, float pitch, float bodyYaw, float headYaw) {}

    public record Sample(@Nullable Vec3 itemPosition, @Nullable Look look, int deathTime) {}

    public record Look(float bodyYaw, float headYaw, float pitch) {
        public static Look capture(LivingEntity entity) {
            return new Look(Mth.wrapDegrees(entity.yBodyRot), Mth.wrapDegrees(entity.yHeadRot), entity.getXRot());
        }
    }

    public TemporalEntityState {
        if (!Double.isFinite(scale) || scale < 0.0D || scale > 8.0D || (scale == 0.0D) != (anchor != null)
                || sample != null && (scale == 0.0D || scale == 1.0D)) {
            throw new IllegalArgumentException("Invalid temporal entity state");
        }
    }

    public static TemporalEntityState of(Entity entity, double scale, @Nullable Anchor anchor, @Nullable Sample sample) {
        return new TemporalEntityState(entity.level().dimension().identifier(), entity.getId(), entity.getUUID(), scale, anchor, sample);
    }

    public static @Nullable Sample capture(Entity entity, double scale) {
        if (scale == 0.0D || scale == 1.0D || entity instanceof Player || entity.isPassenger()) return null;
        if (entity instanceof LivingEntity living) return new Sample(null, Look.capture(living), living.deathTime);
        if (entity instanceof ItemEntity) return new Sample(entity.position(), null, 0);
        return null;
    }

    @Override
    public Type<TemporalEntityState> type() {
        return TYPE;
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeIdentifier(dimension);
        buf.writeVarInt(entityId);
        UUIDUtil.STREAM_CODEC.encode(buf, uuid);
        buf.writeDouble(scale);
        if (anchor != null) {
            buf.writeDouble(anchor.position().x);
            buf.writeDouble(anchor.position().y);
            buf.writeDouble(anchor.position().z);
            buf.writeFloat(anchor.yaw());
            buf.writeFloat(anchor.pitch());
            buf.writeFloat(anchor.bodyYaw());
            buf.writeFloat(anchor.headYaw());
        } else if (scale != 1.0D) {
            var position = sample == null ? null : sample.itemPosition();
            buf.writeBoolean(position != null);
            if (position != null) {
                buf.writeDouble(position.x);
                buf.writeDouble(position.y);
                buf.writeDouble(position.z);
            }
            var look = sample == null ? null : sample.look();
            buf.writeBoolean(look != null);
            if (look != null) {
                buf.writeFloat(look.bodyYaw());
                buf.writeFloat(look.headYaw());
                buf.writeFloat(look.pitch());
                buf.writeVarInt(sample.deathTime());
            }
        }
    }

    private static TemporalEntityState read(FriendlyByteBuf buf) {
        var dimension = buf.readIdentifier();
        int id = buf.readVarInt();
        var uuid = UUIDUtil.STREAM_CODEC.decode(buf);
        double scale = buf.readDouble();
        var anchor = scale == 0.0D
                ? new Anchor(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat())
                : null;
        boolean sampled = scale > 0.0D && scale != 1.0D;
        var pos = sampled && buf.readBoolean() ? new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()) : null;
        var look = sampled && buf.readBoolean()
                ? new Look(buf.readFloat(), buf.readFloat(), buf.readFloat()) : null;
        return new TemporalEntityState(dimension, id, uuid, scale, anchor,
                pos == null && look == null ? null : new Sample(pos, look, look == null ? 0 : buf.readVarInt()));
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("3").playToClient(TYPE, CODEC);
            // A v1 client rejects dimension cursors and replaces the active track on each new UUID.
            event.registrar("2").playToClient(TemporalReplayState.TYPE, TemporalReplayState.CODEC);
            event.registrar("1").playToClient(TemporalVisualFields.TYPE, TemporalVisualFields.CODEC)
                    .playToClient(TemporalClockState.TYPE, TemporalClockState.CODEC);
        }
    }
}
