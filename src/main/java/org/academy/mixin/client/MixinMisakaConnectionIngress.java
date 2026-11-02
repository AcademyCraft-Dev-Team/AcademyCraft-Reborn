package org.academy.mixin.client;

import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.academy.internal.client.misaka.MisakaClientLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class MixinMisakaConnectionIngress {
    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"))
    private void academy$recordReceivedLifecycle(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        MisakaClientLifecycleGuard.received((Connection) (Object) this, context, packet);
    }
}
