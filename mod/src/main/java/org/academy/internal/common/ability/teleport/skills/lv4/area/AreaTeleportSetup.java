package org.academy.internal.common.ability.teleport.skills.lv4.area;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.ability.teleport.area.AreaTeleportState;
import org.academy.internal.common.sounds.SkillSounds;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;

public final class AreaTeleportSetup {
    private AreaTeleportSetup() {
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(MarkPacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (!Skills.AREA_TELEPORT_SELECT.get().isEnabled(player)
                    || AreaTeleportState.selected(player.getUUID()) == null) return;
            var skill = Skills.AREA_TELEPORT_SELECT.get();
            var milestone = skill.getEffectiveProficiencyMilestone(player);
            var policy = ProficiencyPolicy.server(player);
            if (packet.action == MarkPacket.ACTION_SWAP) {
                if (milestone >= 3 && policy.allowAreaTeleportSwap()) {
                    var enabled = AreaTeleportState.toggleSwap(player.getUUID());
                    player.displayClientMessage(Component.translatable(
                            enabled
                                    ? "message.academy.area_teleport.swap_enabled"
                                    : "message.academy.area_teleport.swap_disabled"), true);
                    AreaTeleportSelect.Server.sync(player);
                }
                return;
            }
            if (packet.action == MarkPacket.ACTION_TRANSFORM) {
                if (milestone < 2 || !policy.allowAreaTeleportTransforms()) return;
                AreaTeleportState.cycleTransform(player.getUUID(), milestone >= 3);
                AreaTeleportSelect.Server.sync(player);
                return;
            }
            var pos = AreaTeleportSelect.Server.pickBlock(player);
            if (pos == null) return;
            AreaTeleportState.setDestination(player.getUUID(), player.level().dimension(), pos);
            SkillSounds.AREA_TELEPORT_SELECT_ANCHOR.play(player);
            AreaTeleportSelect.Server.sync(player);
        }
    }

    public static final class MarkPacket implements Serverbound {
        private static final int ACTION_MARK = 0;
        public static final MarkPacket MARK = new MarkPacket(ACTION_MARK);
        private static final int ACTION_TRANSFORM = 1;
        public static final MarkPacket TRANSFORM = new MarkPacket(ACTION_TRANSFORM);
        private static final int ACTION_SWAP = 2;
        public static final MarkPacket TOGGLE_SWAP = new MarkPacket(ACTION_SWAP);
        public static final StreamCodec<ByteBuf, MarkPacket> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeByte(packet.action),
                buf -> switch (buf.readUnsignedByte()) {
                    case ACTION_TRANSFORM -> TRANSFORM;
                    case ACTION_SWAP -> TOGGLE_SWAP;
                    default -> MARK;
                });
        private final int action;

        private MarkPacket(int action) {
            this.action = action;
        }
    }
}
