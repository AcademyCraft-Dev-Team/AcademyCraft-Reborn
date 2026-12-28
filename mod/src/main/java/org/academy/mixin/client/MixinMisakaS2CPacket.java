package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.academy.internal.client.misaka.MisakaClientLifecycleGuard;
import org.misaka.api.common.network.NetworkManager;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.S2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = S2CPacket.class, remap = false)
public abstract class MixinMisakaS2CPacket {
    @WrapOperation(method = "lambda$handle$0", at = @At(value = "INVOKE",
            target = "Lorg/misaka/api/common/network/NetworkManager;dispatchPacket(Lorg/misaka/api/common/network/packet/Packet;)V"))
    private void academy$authenticateLifecycle(NetworkManager manager, Packet<?, ?> packet, Operation<Void> original) {
        if (!MisakaClientLifecycleGuard.decoded(S2CPacket.class.cast(this), packet)) original.call(manager, packet);
    }
}
