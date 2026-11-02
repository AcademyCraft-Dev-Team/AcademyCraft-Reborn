package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import org.academy.internal.client.misaka.MisakaClientLifecycleGuard;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ClientPacketListener.class)
public abstract class MixinMisakaClientPacketListener {
    @WrapMethod(method = "handleAddEntity")
    private void academy$receiveSister(ClientboundAddEntityPacket packet, Operation<Void> original) {
        MisakaClientLifecycleGuard.add((ClientPacketListener) (Object) this, packet, () -> original.call(packet));
    }

    @WrapMethod(method = "handleRemoveEntities")
    private void academy$removeSister(ClientboundRemoveEntitiesPacket packet, Operation<Void> original) {
        MisakaClientLifecycleGuard.remove((ClientPacketListener) (Object) this, packet, () -> original.call(packet));
    }

    @WrapMethod(method = "handleSetEntityData")
    private void academy$receiveSisterData(ClientboundSetEntityDataPacket packet, Operation<Void> original) {
        MisakaClientLifecycleGuard.update((ClientPacketListener) (Object) this, packet, packet.id(), false,
                () -> original.call(packet));
    }

    @WrapMethod(method = "handleUpdateAttributes")
    private void academy$receiveSisterAttributes(ClientboundUpdateAttributesPacket packet, Operation<Void> original) {
        MisakaClientLifecycleGuard.update((ClientPacketListener) (Object) this, packet, packet.getEntityId(), true,
                () -> original.call(packet));
    }

    @WrapMethod(method = "handleForgetLevelChunk")
    private void academy$forgetSisterChunk(ClientboundForgetLevelChunkPacket packet, Operation<Void> original) {
        MisakaClientLifecycleGuard.forgetChunk((ClientPacketListener) (Object) this, packet, () -> original.call(packet));
    }
}
