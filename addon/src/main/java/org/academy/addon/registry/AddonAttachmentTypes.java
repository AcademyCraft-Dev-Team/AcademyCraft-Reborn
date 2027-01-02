package org.academy.addon.registry;

import net.minecraft.nbt.NbtAccounter;
import org.academy.addon.common.world.level.block.entity.RealShapingOrigins;
import org.academy.addon.common.darkmatter.skills.lv5.SixWingFlightState;
import java.util.Map;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonAttachmentTypes {
    public static final DeferredRegister<AttachmentType<?>> REGISTER =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MOD_ID);

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> COORDINATED_TARGET =
            REGISTER.register("coordinated_target", () -> AttachmentType.builder(() -> -1)
                    .sync((holder, player) -> holder == player, ByteBufCodecs.VAR_INT).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> DARKMATTER_SIX_WINGS =
            REGISTER.register("darkmatter_six_wings",
                    () -> AttachmentType
                            .builder(() -> false)
                            .sync(ByteBufCodecs.BOOL)
                            .build()
            );

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Map<Long, RealShapingOrigins.Origin>>> REAL_SHAPES =
            REGISTER.register("real_shapes", () -> AttachmentType.<Map<Long, RealShapingOrigins.Origin>>builder(Map::of)
                    .serialize(RealShapingOrigins.CODEC.fieldOf("origins"))
                    .sync(ByteBufCodecs.fromCodec(RealShapingOrigins.CODEC, NbtAccounter::defaultQuota)).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<SixWingFlightState>> SIX_WING_FLIGHT =
            REGISTER.register("six_wing_flight", () -> AttachmentType.builder(() -> SixWingFlightState.GROUND)
                    .sync(ByteBufCodecs.idMapper(i -> SixWingFlightState.values()[i], Enum::ordinal)).build());

    private AddonAttachmentTypes() {
    }
}
