package org.academy.internal.client.validation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.server.ability.darkmatter.RealShaping;
import org.academy.internal.common.world.item.DarkmatterBlockItem;
import org.academy.internal.common.world.level.block.entity.RealShapingOrigins;

import java.util.*;

final class RealShapingSmoke {
    private static BlockPos bed, furnace, machine;
    private static BlockPos landed, pushed;
    private static final Map<BlockPos, List<BlockPos>> parts = new LinkedHashMap<>();
    private static final String MACHINE = "academy:omni_crafting_table";

    private static DarkmatterBlockProfile profile(String id) {
        var b = DarkmatterBlockBehavior.NONE;
        return new DarkmatterBlockProfile(1, 1, false, new DarkmatterBlockBehavior(Optional.of(Identifier.parse(id)),
                b.range(), b.packageName(), b.triggers(), b.delayTicks(), b.effect(), b.passage(), b.visibility(),
                b.funding(), false, true, true));
    }

    static void placeAndOpen(ServerPlayer p, BlockPos center, Map<String, Object> report) {
        bed = center.west(5);
        furnace = center.north(3);
        machine = center.east(3);
        check(RealShaping.allowed(p, profile(MACHINE)), "Server config did not allow " + MACHINE);
        check(!RealShaping.allowed(p, profile("academy:ability_developer")) &&
                !RealShaping.allowed(p, profile("minecraft:command_block")), "Allowlist did not reject forbidden template");
        for (var pos : List.of(bed, furnace, machine)) {
            for (var offset : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 1, 1))) {
                p.level().setBlockAndUpdate(offset, Blocks.AIR.defaultBlockState());
                if (offset.getY() == pos.getY()) p.level().setBlockAndUpdate(offset.below(), Blocks.STONE.defaultBlockState());
            }
            check(org.academy.api.server.ability.AbilitySystemServer.getSystem(p).getDarkmatterResourceManager()
                    .debugSetPools(p, 50, 0, 0, 0), "Could not supply matter");
            if (pos.equals(furnace)) RealShapingClientSmoke.shape(p, pos, profile("minecraft:furnace"));
            else RealShapingClientSmoke.construct(p, pos, pos.equals(bed) ? "minecraft:red_bed" : MACHINE);
            var origin = Objects.requireNonNull(RealShapingOrigins.get(p.level(), pos), "Missing origin at " + pos);
            var found = new ArrayList<BlockPos>();
            for (var part : BlockPos.betweenClosed(pos.offset(-1,0,-1), pos.offset(1,1,1))) {
                if (origin.equals(RealShapingOrigins.get(p.level(), part))) found.add(part.immutable());
            }
            check(found.size() == (pos.equals(bed) ? 2 : pos.equals(furnace) ? 1 : 4), "Incorrect footprint " + found);
            parts.put(pos, found);
        }
        report.put("footprints", List.of(parts.get(bed).size(), parts.get(furnace).size(), parts.get(machine).size()));
        landed = center.south(5);
        p.level().setBlockAndUpdate(landed.below(), Blocks.STONE.defaultBlockState());
        check(RealShaping.placeAt(p, landed.above(3), Direction.UP, profile("minecraft:sand"), () -> true), "Falling placement");
        pushed = center.south(8).east(2);
        var piston = pushed.west(2);
        p.level().setBlockAndUpdate(piston, Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        check(RealShaping.placeAt(p, pushed.west(), Direction.UP, profile("minecraft:stone"), () -> true), "Piston placement");
        p.level().setBlockAndUpdate(piston.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        for (var pos : parts.keySet()) {
            var marker = Map.of(pos.asLong(), Objects.requireNonNull(RealShapingOrigins.get(p.level(), pos)));
            var ops = net.minecraft.nbt.NbtOps.INSTANCE;
            var saved = RealShapingOrigins.CODEC.encodeStart(ops, marker).getOrThrow();
            check(marker.equals(RealShapingOrigins.CODEC.parse(ops, saved).getOrThrow()), "Chunk origin did not round-trip");
        }
        var kiln = (Container) p.level().getBlockEntity(furnace);
        check(!HopperBlockEntity.addItem(null, kiln, new ItemStack(Items.RAW_IRON), Direction.NORTH).isEmpty(), "Ore entered fuel slot");
        check(HopperBlockEntity.addItem(null, kiln, new ItemStack(Items.RAW_IRON, 3), Direction.UP).isEmpty(), "Upper input refused ore");
        check(HopperBlockEntity.addItem(null, kiln, new ItemStack(Items.COAL, 3), Direction.NORTH).isEmpty(), "Side input refused fuel");
        open(p, furnace);
    }

    private static void extractBelow(ServerPlayer p, BlockPos pos, net.minecraft.world.item.Item expected) {
        var below = pos.below();
        p.level().setBlockAndUpdate(below, Blocks.HOPPER.defaultBlockState().setValue(BlockStateProperties.ENABLED, false));
        var hopper = (HopperBlockEntity) p.level().getBlockEntity(below);
        check(HopperBlockEntity.suckInItems(p.level(), hopper) && hopper.getItem(0).is(expected), "Bottom extraction failed at " + pos);
        hopper.clearContent();
        p.level().setBlockAndUpdate(below, Blocks.STONE.defaultBlockState());
    }

    static void openMachine(ServerPlayer p) {
        p.closeContainer();
        extractBelow(p, furnace, Items.IRON_INGOT);
        var machinePart = machine.above();
        var inventory = (Container) p.level().getBlockEntity(machinePart);
        check(HopperBlockEntity.addItem(null, inventory, new ItemStack(Items.DIAMOND, 5), Direction.WEST).isEmpty(), "Machine side input");
        extractBelow(p, machine, Items.DIAMOND);
        check(inventory.getItem(0).getCount() == 4, "Machine parts did not share inventory");
        open(p, machinePart);
    }

    private static void open(ServerPlayer p, BlockPos pos) {
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        check(p.gameMode.useItemOn(p, p.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit).consumesAction(), "Right click failed " + pos);
    }

    static void breakAndCount(ServerPlayer p, Map<String, Object> report) {
        p.closeContainer();
        check(p.level().getBlockState(landed).is(Blocks.SAND) && RealShapingOrigins.get(p.level(), landed) != null, "Falling sand lost its origin");
        check(p.level().getBlockState(pushed).is(Blocks.STONE) && RealShapingOrigins.get(p.level(), pushed) != null, "Pushed stone lost its origin");
        report.put("fall_and_piston", true);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
        for (var pos : List.of(bed, furnace, machine)) {
            var level = p.level();
            var target = pos.equals(furnace) ? pos : parts.get(pos).stream().filter(part -> !part.equals(pos)).findFirst().orElseThrow();
            var template = level.getBlockState(target).getBlock().asItem();
            var expected = new HashMap<net.minecraft.world.item.Item, Integer>();
            if (level.getBlockEntity(pos) instanceof Container inventory)
                for (int i = 0; i < inventory.getContainerSize(); i++) {
                    var stack = inventory.getItem(i);
                    if (!stack.isEmpty()) expected.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            var actual = new HashMap<net.minecraft.world.item.Item, Integer>();
            var origin = Objects.requireNonNull(RealShapingOrigins.get(level, target));
            check(p.gameMode.destroyBlock(target), "Survival break failed " + target);
            for (var part : parts.get(pos)) check(level.getBlockState(part).isAir() && RealShapingOrigins.get(level, part) == null, "Orphan part " + part);
            int bodies = 0;
            for (var entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.2))) {
                var stack = entity.getItem();
                if (stack.getItem() instanceof DarkmatterBlockItem) {
                    check(DarkmatterBlockItem.profile(stack).equals(origin.profile()), "Wrong refund profile");
                    bodies += stack.getCount();
                } else actual.merge(stack.getItem(), stack.getCount(), Integer::sum);
                entity.discard();
            }
            check(bodies == 1 && !actual.containsKey(template) && actual.equals(expected),
                    "Drop mismatch " + template + " shaped=" + bodies + " inventory=" + actual + " expected=" + expected);
            report.put(origin.profile().behavior().template().orElseThrow().toString(), Map.of("shaped_bodies", bodies, "inventory", actual.toString()));
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
