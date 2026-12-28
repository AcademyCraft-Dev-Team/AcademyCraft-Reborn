package org.academy.mixin.common;

import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.api.common.network.OrderedPlayerInput;
import org.academy.internal.common.network.PacketTypes;
import org.misaka.api.common.network.packet.C2SPacket;
import org.misaka.api.common.registries.MisakaNetworkRegistries;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep structure interactions, zero-dimension actions and opted-in gestures ordered with player input. */
@Mixin(C2SPacket.class)
public abstract class MixinC2SPacketNativeStructureOrder {
    @Shadow @Final private int id;

    @Inject(method = "handle(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;)V", at = @At("HEAD"))
    private void academy$orderNativeStructureUse(ServerGamePacketListenerImpl listener, CallbackInfo ignoredCallback) {
        var type = MisakaNetworkRegistries.PACKET_TYPES.byId(id);
        if (id == PacketTypes.NATIVE_STRUCTURE_USE.get().getPacketId()
                || id == PacketTypes.NATIVE_STRUCTURE_MINE.get().getPacketId()
                || id == PacketTypes.ZERO_DIMENSION_POINT_USE.get().getPacketId()
                || id == PacketTypes.ZERO_DIMENSION_TRANSFER_REQUEST.get().getPacketId()
                || type != null && OrderedPlayerInput.class.isAssignableFrom(type.packetClass())) {
            // In 26.2 vanilla uses PacketProcessor, while the wrapper uses server.execute.
            // Route this wrapper into the same ordered queue before its normal decode/dispatch.
            PacketUtils.ensureRunningOnSameThread(C2SPacket.class.cast(this), listener, listener.player.level());
        }
    }
}
