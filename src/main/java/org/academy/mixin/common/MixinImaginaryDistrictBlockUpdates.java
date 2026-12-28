package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.internal.server.world.imaginarydistrict.ImaginaryDistrictVisibility;
import org.academy.internal.server.ability.DarkmatterBlockViews;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class MixinImaginaryDistrictBlockUpdates {
    @WrapMethod(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V")
    private void academy$send(Packet<?> packet, @Nullable ChannelFutureListener listener, Operation<Void> original) {
        var visible = packet;
        if (ServerCommonPacketListenerImpl.class.cast(this) instanceof ServerGamePacketListenerImpl game) {
            visible = ImaginaryDistrictVisibility.filter(game.player, packet);
            if (visible != null) visible = DarkmatterBlockViews.forObserver(game.player, visible);
        }
        if (visible != null) original.call(visible, listener);
    }
}
