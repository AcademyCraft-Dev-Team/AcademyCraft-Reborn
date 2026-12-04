package org.academy.internal.common.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record TemporalEntityState(
        Identifier dimension, int entityId, UUID uuid, double scale, @Nullable Anchor anchor, @Nullable Look look
) implements CustomPacketPayload {
    public static final Type<TemporalEntityState> TYPE = new Type<>(AcademyCraft.academy("temporal_entity_state"));
    public static final StreamCodec<FriendlyByteBuf, TemporalEntityState> CODEC =
            StreamCodec.of((buf, state) -> state.write(buf), TemporalEntityState::read);

    public record Anchor(Vec3 position, float yaw, float pitch, float bodyYaw, float headYaw) {}

    public record Look(float bodyYaw, float headYaw, float pitch) {
        public static Look capture(LivingEntity entity) {
            return new Look(Mth.wrapDegrees(entity.yBodyRot), Mth.wrapDegrees(entity.yHeadRot), entity.getXRot());
        }
    }

    public TemporalEntityState {
        if (!Double.isFinite(scale) || scale < 0.0D || scale > 8.0D || (scale == 0.0D) != (anchor != null)
                || look != null && (scale == 0.0D || scale >= 1.0D)) {
            throw new IllegalArgumentException("Invalid temporal entity state");
        }
    }

    public static TemporalEntityState of(Entity entity, double scale, @Nullable Anchor anchor, @Nullable Look look) {
        return new TemporalEntityState(entity.level().dimension().identifier(), entity.getId(), entity.getUUID(), scale, anchor, look);
    }

    public static @Nullable Look slowLook(Entity entity, double scale) {
        return scale > 0.0D && scale < 1.0D && entity instanceof LivingEntity living
                && !(entity instanceof Player) && !entity.isPassenger() ? Look.capture(living) : null;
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
        } else if (scale < 1.0D) {
            buf.writeBoolean(look != null);
            if (look != null) {
                buf.writeFloat(look.bodyYaw());
                buf.writeFloat(look.headYaw());
                buf.writeFloat(look.pitch());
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
        var look = scale > 0.0D && scale < 1.0D && buf.readBoolean()
                ? new Look(buf.readFloat(), buf.readFloat(), buf.readFloat()) : null;
        return new TemporalEntityState(dimension, id, uuid, scale, anchor, look);
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("2").playToClient(TYPE, CODEC);
            event.registrar("1").playToClient(TemporalVisualFields.TYPE, TemporalVisualFields.CODEC);
        }
    }
}
