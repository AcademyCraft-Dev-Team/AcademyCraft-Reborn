package org.academy.api.common.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.common.network.AcademyStreamCodecs;
import org.misaka.api.common.network.packet.ServerboundRequest;

public class LearnSkillPacket implements ServerboundRequest<LearnSkillPacket.Response> {
    public static final StreamCodec<ByteBuf, LearnSkillPacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            LearnSkillPacket::getSkillName,
            AcademyStreamCodecs.LONG,
            LearnSkillPacket::getUserPos,
            LearnSkillPacket::new
    );

    private final String skillName;
    private final long userPos;

    public LearnSkillPacket(String newSkillName, long newUserPos) {
        skillName = newSkillName;
        userPos = newUserPos;
    }

    public String getSkillName() {
        return skillName;
    }

    public long getUserPos() {
        return userPos;
    }

    public static class Response {
        public static final StreamCodec<ByteBuf, Response> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Response::isSuccess,
                Response::new
        );

        private final boolean success;

        public Response(boolean newSuccess) {
            success = newSuccess;
        }

        public boolean isSuccess() {
            return success;
        }
    }
}
