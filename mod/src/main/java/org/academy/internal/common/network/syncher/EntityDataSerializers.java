package org.academy.internal.common.network.syncher;

import org.academy.internal.common.structure.space.NativeStructureView;
import org.academy.internal.common.structure.space.NativeStructureViewState;
import org.academy.internal.common.structure.space.NativeStructureLidTargets;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.BlockStructureSnapshot;

public final class EntityDataSerializers {
    public static final DeferredRegister<EntityDataSerializer<?>> ENTITY_DATA_SERIALIZERS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS, AcademyCraft.MOD_ID);
    public static final DeferredHolder<EntityDataSerializer<?>, EntityDataSerializer<byte[]>> BYTE_ARRAY =
            ENTITY_DATA_SERIALIZERS.register("byte_array", () -> EntityDataSerializer.forValueType(ByteBufCodecs.BYTE_ARRAY));
    public static final DeferredHolder<EntityDataSerializer<?>, EntityDataSerializer<BlockStructureSnapshot>> BLOCK_STRUCTURE =
            ENTITY_DATA_SERIALIZERS.register(
                    "block_structure",
                    () -> EntityDataSerializer.forValueType(BlockStructureSnapshot.STREAM_CODEC)
            );

    private EntityDataSerializers() {
    }

    public static final DeferredHolder<EntityDataSerializer<?>, EntityDataSerializer<NativeStructureView>> NATIVE_STRUCTURE_VIEW =
            ENTITY_DATA_SERIALIZERS.register("native_structure_view",
                    () -> EntityDataSerializer.forValueType(NativeStructureView.STREAM_CODEC));
    public static final DeferredHolder<EntityDataSerializer<?>, EntityDataSerializer<NativeStructureViewState>> NATIVE_STRUCTURE_VIEW_STATE =
            ENTITY_DATA_SERIALIZERS.register("native_structure_view_state",
                    () -> EntityDataSerializer.forValueType(NativeStructureViewState.STREAM_CODEC));
    public static final DeferredHolder<EntityDataSerializer<?>, EntityDataSerializer<NativeStructureLidTargets>> NATIVE_STRUCTURE_LID_TARGETS =
            ENTITY_DATA_SERIALIZERS.register("native_structure_lid_targets",
                    () -> EntityDataSerializer.forValueType(NativeStructureLidTargets.STREAM_CODEC));
}
