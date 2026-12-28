package org.academy.mixin.client;

import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.PacketBundlePacker;
import net.minecraft.network.protocol.Packet;
import org.academy.internal.client.misaka.MisakaClientLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(PacketBundlePacker.class)
public abstract class MixinMisakaPacketBundleIngress {
    @Inject(method = "decode(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;Ljava/util/List;)V",
            at = @At("RETURN"))
    private void academy$recordReceivedLifecycle(ChannelHandlerContext context, Packet<?> ignoredInput, List<Object> output, CallbackInfo ignoredCi) {
        if (output.size() == 1 && output.getFirst() instanceof Packet<?> packet) {
            MisakaClientLifecycleGuard.received(PacketBundlePacker.class.cast(this), context, packet);
        }
    }
}
