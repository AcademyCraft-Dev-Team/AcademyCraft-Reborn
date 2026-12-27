package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import static org.academy.AcademyCraft.academy;

final class ImaginaryDistrictLayout {
    enum Module {
        ENTRANCE("entrance", 15, 6, 13, 0, 0),
        HALL("hall", 9, 6, 17, 0, 0),
        FIELD("field", 19, 10, 19, 4, 0),
        DORMITORY("dormitory", 21, 6, 11, 0, 0),
        OBSERVATION("observation", 19, 6, 19, 0, 0),
        MAINTENANCE("maintenance", 19, 6, 20, 0, 0),
        RAMP("ramp", 13, 8, 17, 0, 2),
        STAIR("stair", 9, 9, 13, 0, 3);

        public final ResourceLocation id;
        public final int width;
        public final int height;
        public final int length;
        final int floor;
        public final int rise;

        Module(String name, int width, int height, int length, int floor, int rise) {
            id = academy("imaginary_district/" + name);
            this.width = width;
            this.height = height;
            this.length = length;
            this.floor = floor;
            this.rise = rise;
        }

        int floorAt(int z) {
            return switch (this) {
                case RAMP -> (z >= 5 ? 1 : 0) + (z >= 11 ? 1 : 0);
                case STAIR -> Math.min(3, z / 3);
                default -> floor;
            };
        }
    }

    record Piece(Module module, BlockPos front, Rotation rotation) {
        public BlockPos placementOrigin() {
            return front.offset(new BlockPos(-module.width / 2, -module.floor, 0).rotate(rotation));
        }

        public BlockPos at(int x, int y, int z) {
            return front.offset(new BlockPos(x, y, z).rotate(rotation));
        }
    }

    record Plan(List<Piece> pieces, List<BlockPos> pods, Direction podFacing) {
    }

    private ImaginaryDistrictLayout() {
    }

    static Plan complex(BlockPos fieldCenter, long seed) {
        var random = RandomSource.create(seed);
        Rotation rotation = Rotation.values()[random.nextInt(Rotation.values().length)];
        Module connector = random.nextBoolean() ? Module.RAMP : Module.STAIR;
        int fieldOffset = Module.ENTRANCE.length + Module.HALL.length + connector.length + Module.FIELD.length / 2;
        BlockPos base = fieldCenter.subtract(new BlockPos(0, connector.rise, fieldOffset).rotate(rotation));
        return assemble(base, rotation, connector, random);
    }

    static void forEachBranchBlock(Piece hall, int side, BiConsumer<BlockPos, BlockState> place) {
        for (int x = 4; x < 12; x++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = 0; y <= 5; y++) {
                    if (x == 4 && (Math.abs(dz) == 2 || y == 0 || y >= 4)) continue;
                    Block block = y == 0 ? Blocks.POLISHED_DEEPSLATE
                            : y == 5 && x == 8 && dz == 0 ? Blocks.PEARLESCENT_FROGLIGHT
                            : Math.abs(dz) == 2 || y >= 4 ? Blocks.GRAY_CONCRETE : Blocks.AIR;
                    place.accept(hall.at(x * side, y, 8 + dz), block.defaultBlockState());
                }
            }
        }
    }

    private static Plan assemble(BlockPos base, Rotation rotation, Module connector, RandomSource random) {
        var pieces = new ArrayList<Piece>();
        int z = 0;
        int y = 0;
        for (Module module : new Module[]{Module.ENTRANCE, Module.HALL, connector, Module.FIELD, Module.DORMITORY}) {
            pieces.add(new Piece(module, base.offset(new BlockPos(0, y, z).rotate(rotation)), rotation));
            z += module.length;
            y += module.rise;
        }
        Piece hall = pieces.get(1);
        Piece dormitory = pieces.getLast();
        pieces.add(new Piece(Module.OBSERVATION, hall.at(12, 0, 8),
                rotation.getRotated(Rotation.COUNTERCLOCKWISE_90)));
        pieces.add(new Piece(Module.MAINTENANCE, hall.at(-12, 0, 8),
                rotation.getRotated(Rotation.CLOCKWISE_90)));
        var candidates = new ArrayList<BlockPos>(List.of(
                dormitory.at(-7, 1, 8), dormitory.at(-3, 1, 8),
                dormitory.at(3, 1, 8), dormitory.at(7, 1, 8)
        ));
        int count = random.nextInt(10) < 6 ? 2 : 3;
        var pods = new ArrayList<BlockPos>(count);
        for (int index = 0; index < count; index++) pods.add(candidates.remove(random.nextInt(candidates.size())));
        return new Plan(List.copyOf(pieces), List.copyOf(pods), rotation.rotate(Direction.NORTH));
    }
}
