package org.academy.api.common.ability.pakcet;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.academy.api.common.ability.AbilityCategory;
import org.misaka.api.common.network.packet.Clientbound;

public final class SyncAbilityCategoryPacket implements Clientbound {
    public static final StreamCodec<ByteBuf, SyncAbilityCategoryPacket> CODEC = StreamCodec.composite(
            AbilityCategory.STREAM_CODEC,
            SyncAbilityCategoryPacket::getAbilityCategory,
            SyncAbilityCategoryPacket::new
    );

    private final AbilityCategory abilityCategory;

    public SyncAbilityCategoryPacket(AbilityCategory abilityCategory) {
        this.abilityCategory = abilityCategory;
    }

    public AbilityCategory getAbilityCategory() {
        return abilityCategory;
    }
}
