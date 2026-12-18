package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.AcademyCraft;

public final class ImaginaryDistrictStructures {
    private static final DeferredRegister<StructureType<?>> TYPES =
            DeferredRegister.create(Registries.STRUCTURE_TYPE, AcademyCraft.MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES =
            DeferredRegister.create(Registries.STRUCTURE_PIECE, AcademyCraft.MOD_ID);

    static final DeferredHolder<StructureType<?>, StructureType<ImaginaryDistrictFragmentStructure>> FRAGMENT =
            TYPES.register("imaginary_district_fragment", () -> () -> ImaginaryDistrictFragmentStructure.CODEC);
    static final DeferredHolder<StructurePieceType, StructurePieceType> FRAGMENT_PIECE =
            PIECES.register("imaginary_district_fragment", () -> (context, tag) -> new ImaginaryDistrictFragmentPiece(tag));
    static final DeferredHolder<StructurePieceType, StructurePieceType> COMPLEX_PIECE =
            PIECES.register("imaginary_district_complex", () -> (context, tag) -> new ImaginaryDistrictComplexPiece(tag));
    static final DeferredHolder<StructurePieceType, StructurePieceType> TEMPLATE_PIECE =
            PIECES.register("imaginary_district_templates", () -> (context, tag) -> new ImaginaryDistrictTemplatePiece(tag));

    private ImaginaryDistrictStructures() {
    }

    public static void register(IEventBus eventBus) {
        TYPES.register(eventBus);
        PIECES.register(eventBus);
    }
}
