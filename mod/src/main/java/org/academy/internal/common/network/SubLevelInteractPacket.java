package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.network.OrderedPlayerInput;
import org.academy.api.common.structure.StructureInteractionController;
import org.academy.internal.common.sublevel.SubLevelEnhancementBootstrap;
import org.academy.internal.common.sublevel.SubLevelId;
import org.academy.internal.common.util.ServerHost;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.Objects;
import java.util.UUID;

public final class SubLevelInteractPacket implements Serverbound, OrderedPlayerInput {
    public static final StreamCodec<ByteBuf, SubLevelInteractPacket> CODEC = new StreamCodec<>() {
        @Override
        public SubLevelInteractPacket decode(ByteBuf input) {
            var id = new SubLevelId(new UUID(input.readLong(), input.readLong()));
            var local = new BlockPos(input.readInt(), input.readInt(), input.readInt());
            int face = input.readUnsignedByte();
            var point = new Vec3(input.readDouble(), input.readDouble(), input.readDouble());
            var version = SubLevelViewVersion.read(input);
            int hand = input.readUnsignedByte();
            int action = input.readUnsignedByte();
            if (face >= Direction.values().length || hand > 1 || action >= Action.values().length
                    || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
                    || input.isReadable()) {
                throw new IllegalArgumentException("Invalid SubLevel interaction payload");
            }
            return new SubLevelInteractPacket(id, local, Direction.values()[face], point,
                    hand == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND, Action.values()[action], version);
        }

        @Override
        public void encode(ByteBuf output, SubLevelInteractPacket packet) {
            output.writeLong(packet.id.value().getMostSignificantBits());
            output.writeLong(packet.id.value().getLeastSignificantBits());
            output.writeInt(packet.local.getX());
            output.writeInt(packet.local.getY());
            output.writeInt(packet.local.getZ());
            output.writeByte(packet.face.ordinal());
            output.writeDouble(packet.point.x);
            output.writeDouble(packet.point.y);
            output.writeDouble(packet.point.z);
            packet.version.write(output);
            output.writeByte(packet.hand == InteractionHand.MAIN_HAND ? 0 : 1);
            output.writeByte(packet.action.ordinal());
        }
    };
    private static boolean initialized;
    private final SubLevelId id;
    private final BlockPos local;
    private final Direction face;
    private final Vec3 point;
    private final InteractionHand hand;
    private final Action action;
    private final SubLevelViewVersion version;
    public SubLevelInteractPacket(SubLevelId id, BlockPos local, Direction face, Vec3 point,
                                  InteractionHand hand, Action action) {
        this(id, local, face, point, hand, action, SubLevelViewVersion.EMPTY);
    }

    public SubLevelInteractPacket(SubLevelId id, BlockPos local, Direction face, Vec3 point,
                                  InteractionHand hand, Action action, SubLevelViewVersion version) {
        this.version = version;
        this.id = Objects.requireNonNull(id, "id");
        this.local = Objects.requireNonNull(local, "local").immutable();
        this.face = Objects.requireNonNull(face, "face");
        this.point = Objects.requireNonNull(point, "point");
        this.hand = Objects.requireNonNull(hand, "hand");
        this.action = Objects.requireNonNull(action, "action");
    }

    public static void send(SubLevelInteractPacket packet) {
        MisakaNetworkClient.send(packet);
    }

    public static synchronized void initServer() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public SubLevelId id() {
        return id;
    }

    public BlockPos local() {
        return local;
    }

    public Direction face() {
        return face;
    }

    public Vec3 point() {
        return point;
    }

    public InteractionHand hand() {
        return hand;
    }

    public SubLevelViewVersion version() {
        return version;
    }

    public Action action() {
        return action;
    }

    public enum Action {USE, PICK, PICK_DATA}

    public static final class Server {
        @SubscribePacket
        public static void handle(SubLevelInteractPacket packet, ServerReceiveContext received) {
            ServerPlayer player = received.player();
            if (player == null || player.isSpectator()) return;
            if (ServerHost.isOffServerThread(player.level())) return;
            var hit = packet.version.observation(player, packet.id, packet.local, packet.face, packet.point, false);
            var controller = SubLevelEnhancementBootstrap.INTERACTIONS;
            if (packet.action() != Action.USE) {
                if (hit != null) controller.pick(player, hit, packet.action() == Action.PICK_DATA);
                return;
            }
            var hand = packet.hand();
            var receipt = hit == null ? null : controller.use(player, new StructureInteractionController.ActionRequest(
                    controller.nextRequestId(), hit, hand));
            if (receipt == null || receipt.status() != StructureInteractionController.ActionStatus.APPLIED) {
                var inventory = player.getInventory();
                int slot = hand == InteractionHand.MAIN_HAND ? inventory.selected : Inventory.SLOT_OFFHAND;
                player.connection.send(new ClientboundContainerSetSlotPacket(
                        ClientboundContainerSetSlotPacket.PLAYER_INVENTORY, 0, slot, inventory.getItem(slot)));
            } else player.inventoryMenu.broadcastChanges();
        }
    }
}
