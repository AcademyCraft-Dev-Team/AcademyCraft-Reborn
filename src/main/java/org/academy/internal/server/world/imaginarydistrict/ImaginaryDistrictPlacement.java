package org.academy.internal.server.world.imaginarydistrict;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.academy.internal.common.world.level.block.HibernationPodBlock;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.block.entity.HibernationPodBlockEntity;

import java.util.EnumMap;
import java.util.List;

import static org.academy.internal.server.world.imaginarydistrict.ImaginaryDistrictLayout.Module;
import static org.academy.internal.server.world.imaginarydistrict.ImaginaryDistrictLayout.Piece;

final class ImaginaryDistrictPlacement {
    private ImaginaryDistrictPlacement() {
    }

    static boolean place(ServerLevel level, ImaginaryDistrictLayout.Plan plan) {
        var templates = new EnumMap<Module, StructureTemplate>(Module.class);
        for (Piece piece : plan.pieces()) {
            Module module = piece.module();
            var template = level.getStructureManager().get(module.id).orElse(null);
            if (template == null || !template.getSize().equals(new BlockPos(module.width, module.height, module.length))) {
                return false;
            }
            templates.put(module, template);
        }
        for (Piece piece : plan.pieces()) {
            var settings = new StructurePlaceSettings().setRotation(piece.rotation()).setIgnoreEntities(true);
            BlockPos origin = piece.placementOrigin();
            if (!templates.get(piece.module()).placeInWorld(level, origin, origin, settings,
                    RandomSource.create(origin.asLong()), Block.UPDATE_CLIENTS)) return false;
        }
        Piece hall = plan.pieces().get(1);
        for (Piece piece : plan.pieces()) {
            if (piece.module() == Module.OBSERVATION) branch(level, hall, 1);
            if (piece.module() == Module.MAINTENANCE) branch(level, hall, -1);
        }
        Piece entrance = plan.pieces().getFirst();
        for (int x = -1; x <= 1; x++) {
            for (int y = 1; y <= 3; y++) {
                put(level, entrance.at(x, y, 0), Blocks.STAINED_GLASS.cyan());
            }
        }
        put(level, entrance.at(0, 1, 0), Blocks.LODESTONE);

        var podBlock = org.academy.internal.common.world.level.block.Blocks.HIBERNATION_POD.get();
        var podState = podBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, plan.podFacing());
        for (BlockPos pos : plan.pods()) {
            var parts = MultiBlock.getRotatedSubjectBlocks(pos, plan.podFacing(), HibernationPodBlock.SUBJECT_BLOCKS);
            if (!canPlacePod(level, pos, parts, podBlock)) return false;
        }
        for (BlockPos pos : plan.pods()) {
            level.setBlock(pos, podState, Block.UPDATE_CLIENTS);
            if (!(level.getBlockEntity(pos) instanceof HibernationPodBlockEntity)) return false;
            var subjects = MultiBlock.getRotatedSubjectBlocks(pos, plan.podFacing(), HibernationPodBlock.SUBJECT_BLOCKS);
            MultiBlock.setSubBlocks(level, pos, podState, subjects);
        }
        return true;
    }

    private static boolean canPlacePod(ServerLevel level, BlockPos base, List<BlockPos> parts, Block pod) {
        if (!available(level, base, pod)) return false;
        for (BlockPos part : parts) {
            if (!available(level, part, pod)) return false;
        }
        return true;
    }

    private static boolean available(ServerLevel level, BlockPos pos, Block pod) {
        var state = level.getBlockState(pos);
        return state.isAir() || state.is(pod);
    }

    private static void branch(ServerLevel level, Piece hall, int side) {
        for (int x = 4; x < 12; x++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = 0; y <= 5; y++) {
                    if (x == 4 && (Math.abs(dz) == 2 || y == 0 || y >= 4)) continue;
                    Block block = y == 0 ? Blocks.POLISHED_DEEPSLATE
                            : y == 5 && x == 8 && dz == 0 ? Blocks.PEARLESCENT_FROGLIGHT
                            : Math.abs(dz) == 2 || y >= 4 ? Blocks.CONCRETE.gray()
                            : Blocks.AIR;
                    put(level, hall.at(x * side, y, 8 + dz), block);
                }
            }
        }
    }

    private static void put(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
    }
}
