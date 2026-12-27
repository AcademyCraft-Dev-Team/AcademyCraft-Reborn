package org.academy.internal.common.world.item;

import net.minecraft.resources.ResourceLocation;
import org.academy.internal.common.network.misaka.MisakaPacketCodecs;
import org.academy.internal.server.world.level.storage.MisakaSavedDataCodecs;
import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.UUID;

import static org.academy.AcademyCraft.MOD_ID;

public final class ItemDataComponents {
    public static final DeferredRegister.DataComponents DATA_COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Float>> STORED_MP =
            DATA_COMPONENTS.registerComponentType("stored_mp", builder -> builder
                    .persistent(Codec.FLOAT).networkSynchronized(ByteBufCodecs.FLOAT));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> ENERGY =
            DATA_COMPONENTS.registerComponentType("energy", builder -> builder
                    .persistent(Codec.INT)
                    .networkSynchronized(ByteBufCodecs.VAR_INT));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<UUID>> SPATIAL_STORAGE_ID =
            DATA_COMPONENTS.registerComponentType("spatial_storage_id", builder -> builder
                    .persistent(UUIDUtil.CODEC)
                    .networkSynchronized(UUIDUtil.STREAM_CODEC));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> SPATIAL_STORAGE_ENABLED =
            DATA_COMPONENTS.registerComponentType("spatial_storage_enabled", builder -> builder
                    .persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> EQUIPMENT_ENABLED =
            DATA_COMPONENTS.registerComponentType("equipment_enabled", builder -> builder
                    .persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<UUID>>
            DESIGNATOR_SATELLITE_ID = DATA_COMPONENTS.registerComponentType(
            "designator_satellite_id", builder -> builder
                    .persistent(MisakaSavedDataCodecs.UUID_STRING_CODEC)
                    .networkSynchronized(MisakaPacketCodecs.UUID_STREAM_CODEC));

    private ItemDataComponents() {
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ResourceLocation>>
            RELAY_TARGET_DIMENSION = DATA_COMPONENTS.registerComponentType(
            "relay_target_dimension", builder -> builder
                    .persistent(ResourceLocation.CODEC)
                    .networkSynchronized(ResourceLocation.STREAM_CODEC));

}
