package org.academy.internal.common.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record TemporalEntityState(
        Identifier dimension, int entityId, UUID uuid, double scale, @Nullable Anchor anchor
) implements CustomPacketPayload {
    public static final Type<TemporalEntityState> TYPE = new Type<>(AcademyCraft.academy("temporal_entity_state"));
    public static final StreamCodec<FriendlyByteBuf, TemporalEntityState> CODEC =
            StreamCodec.of((buf, state) -> state.write(buf), TemporalEntityState::read);

    public record Anchor(Vec3 position, float yaw, float pitch, float bodyYaw, float headYaw) {}

    public TemporalEntityState {
        if (!Double.isFinite(scale) || scale < 0.0D || scale > 8.0D || (scale == 0.0D) != (anchor != null)) {
            throw new IllegalArgumentException("Invalid temporal entity state");
        }
    }

    public static TemporalEntityState of(Entity entity, double scale, @Nullable Anchor anchor) {
        return new TemporalEntityState(entity.level().dimension().identifier(), entity.getId(), entity.getUUID(), scale, anchor);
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
        if (anchor == null) return;
        buf.writeDouble(anchor.position().x);
        buf.writeDouble(anchor.position().y);
        buf.writeDouble(anchor.position().z);
        buf.writeFloat(anchor.yaw());
        buf.writeFloat(anchor.pitch());
        buf.writeFloat(anchor.bodyYaw());
        buf.writeFloat(anchor.headYaw());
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
        return new TemporalEntityState(dimension, id, uuid, scale, anchor);
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToClient(TYPE, CODEC)
                    .playToClient(TemporalVisualFields.TYPE, TemporalVisualFields.CODEC);
        }
    }
}
