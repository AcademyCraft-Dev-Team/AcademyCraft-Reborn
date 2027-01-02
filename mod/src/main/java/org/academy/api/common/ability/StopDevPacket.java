package org.academy.api.common.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.InteractionHand;
import org.misaka.api.common.network.packet.Serverbound;

public class StopDevPacket implements Serverbound {
    public static final StreamCodec<ByteBuf, StopDevPacket> CODEC = StreamCodec.composite(
            DevelopmentSource.CODEC,
            StopDevPacket::getSource,
            StopDevPacket::new
    );

    private final DevelopmentSource source;

    public StopDevPacket(BlockPos userPos) {
        this(DevelopmentSource.block(userPos));
    }

    public StopDevPacket(InteractionHand hand) {
        this(DevelopmentSource.tablet(hand));
    }

    public StopDevPacket(DevelopmentSource source) {
        this.source = source;
    }

    public BlockPos getUserPos() {
        return source instanceof DevelopmentSource.BlockDevelopmentSource(var pos) ? pos : BlockPos.ZERO;
    }

    public DevelopmentSource getSource() {
        return source;
    }
}
