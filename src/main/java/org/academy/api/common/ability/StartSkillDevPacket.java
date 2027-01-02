package org.academy.api.common.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.InteractionHand;
import org.misaka.api.common.network.packet.ServerboundRequest;

public class StartSkillDevPacket implements ServerboundRequest<StartSkillDevPacket.Response> {
    public static final StreamCodec<ByteBuf, StartSkillDevPacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            StartSkillDevPacket::getSkillName,
            DevelopmentSource.CODEC,
            StartSkillDevPacket::getSource,
            StartSkillDevPacket::new
    );

    private final String skillName;
    private final DevelopmentSource source;

    public StartSkillDevPacket(String skillName, long userPos) {
        this(skillName, DevelopmentSource.block(BlockPos.of(userPos)));
    }

    public StartSkillDevPacket(String skillName, InteractionHand hand) {
        this(skillName, DevelopmentSource.tablet(hand));
    }

    public StartSkillDevPacket(String skillName, DevelopmentSource source) {
        this.skillName = skillName;
        this.source = source;
    }

    public String getSkillName() {
        return skillName;
    }

    public long getUserPos() {
        return source instanceof DevelopmentSource.BlockDevelopmentSource(var pos) ? pos.asLong() : 0L;
    }

    public DevelopmentSource getSource() {
        return source;
    }

    public static class Response {
        public static final StreamCodec<ByteBuf, Response> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Response::isSuccess,
                ByteBufCodecs.STRING_UTF8,
                Response::getMessage,
                Response::new
        );

        private final boolean success;
        private final String message;

        public Response(boolean success, String message) {
            this.success = success;
            this.message = message;
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }
    }
}
