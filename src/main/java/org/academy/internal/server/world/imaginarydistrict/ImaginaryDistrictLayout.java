package org.academy.internal.server.world.imaginarydistrict;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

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

        final Identifier id;
        final int width;
        final int height;
        final int length;
        final int floor;
        final int rise;

        Module(String name, int width, int height, int length, int floor, int rise) {
            id = academy("imaginary_district/" + name);
            this.width = width;
            this.height = height;
            this.length = length;
            this.floor = floor;
            this.rise = rise;
        }
    }

    record Piece(Module module, BlockPos front, Rotation rotation) {
        BlockPos placementOrigin() {
            return front.offset(new BlockPos(-module.width / 2, -module.floor, 0).rotate(rotation));
        }

        BlockPos at(int x, int y, int z) {
            return front.offset(new BlockPos(x, y, z).rotate(rotation));
        }
    }

    record Plan(List<Piece> pieces, List<BlockPos> pods, Direction podFacing) {
    }

    private ImaginaryDistrictLayout() {
    }

    static Plan plan(BlockPos base, long seed) {
        var random = RandomSource.create(seed);
        Rotation rotation = Rotation.values()[random.nextInt(Rotation.values().length)];
        var pieces = new ArrayList<Piece>();
        int z = 0;
        int y = 0;
        Module connector = switch (random.nextInt(3)) {
            case 0 -> Module.RAMP;
            case 1 -> Module.STAIR;
            default -> null;
        };
        for (Module module : new Module[]{Module.ENTRANCE, Module.HALL, connector, Module.FIELD, Module.DORMITORY}) {
            if (module == null) continue;
            pieces.add(new Piece(module, base.offset(new BlockPos(0, y, z).rotate(rotation)), rotation));
            z += module.length;
            y += module.rise;
        }
        Piece hall = pieces.get(1);
        Piece dormitory = pieces.getLast();
        int branches = random.nextInt(4);
        if ((branches & 1) != 0) {
            pieces.add(new Piece(Module.OBSERVATION, hall.at(12, 0, 8),
                    rotation.getRotated(Rotation.COUNTERCLOCKWISE_90)));
        }
        if ((branches & 2) != 0) {
            pieces.add(new Piece(Module.MAINTENANCE, hall.at(-12, 0, 8),
                    rotation.getRotated(Rotation.CLOCKWISE_90)));
        }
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
