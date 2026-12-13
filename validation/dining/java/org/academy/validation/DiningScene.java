package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

final class DiningScene {
    static final String KEY = "academy_inverse_reasoning:phase_key";
    static final String PRISM = "academy_inverse_reasoning:observation_prism";
    static final String TABLE = "academy:misaka_dining_table";
    static final String TOWER = "academy:misaka_tower";
    static final String NODE = "academy:wireless_node";
    // Keep the four servings on the table as the only towers available for Shift-click.
    private static final List<String> HOTBAR = List.of(KEY, PRISM, TABLE, NODE);

    // x offsets run west to east. The player stands south of the display, facing north.
    enum View {
        OVERVIEW("01-overview", 0, 0, 6.15, .72),
        HOTBAR("02-hotbar", 0, 0, 6.15, .72),
        PRISM("03-observation-prism", -3, .92, 1.70, .52),
        NODE("04-wireless-node", 3, -.85, 1.82, .60),
        TABLES("05-dining-tables", 0, .38, 2.95, .68),
        FOOD("06-misaka-tower", 1, .62, 1.81, .72);

        final String name;
        private final double x, z;
        private final float yaw, pitch;

        View(String name, int subject, double dx, double dz, double height) {
            this.name = name;
            x = subject + .5 + dx;
            z = .5 + dz;
            yaw = (float) Math.toDegrees(Math.atan2(dx, -dz));
            pitch = (float) Math.toDegrees(Math.atan2(1.62 - height, Math.hypot(dx, dz)));
        }

        void move(ServerPlayer player, BlockPos origin) {
            player.connection.teleport(origin.getX() + x, origin.getY(), origin.getZ() + z, yaw, pitch);
        }

        void aim(Minecraft mc) {
            boolean hideHud = this != HOTBAR;
            if (mc.gui.hud.isHidden() != hideHud) mc.gui.hud.toggle();
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            mc.player.yRotO = yaw;
            mc.player.xRotO = pitch;
        }
    }

    static ItemStack stack(String id) {
        var result = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id)));
        if (result.isEmpty()) throw new IllegalStateException("Missing item: " + id);
        return result;
    }

    static BlockPos prepare(ServerPlayer player) {
        var level = player.level();
        level.getServer().setWeatherParameters(12000, 0, false, false);
        int time = Boolean.getBoolean("academy.diningNight") ? 18000 : 6000;
        level.dimensionType().defaultClock().ifPresent(clock -> level.getServer().clockManager().setTotalTicks(clock, time));
        var center = new BlockPos((player.getBlockX() & -16) + 8, 280, (player.getBlockZ() & -16) + 8);
        var backdrop = BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:cyan_terracotta"));
        for (int x = -7; x <= 7; ++x) {
            for (int z = -4; z <= 7; ++z) {
                var tile = z == -3 || z == 2 ? Blocks.POLISHED_ANDESITE : Blocks.SMOOTH_QUARTZ;
                level.setBlockAndUpdate(center.offset(x, -1, z), tile.defaultBlockState());
            }
            for (int y = 0; y < 5; ++y) {
                var wall = y == 0 ? Blocks.POLISHED_DEEPSLATE
                        : Math.abs(x) == 5 ? Blocks.SEA_LANTERN : backdrop;
                level.setBlockAndUpdate(center.offset(x, y, -4), wall.defaultBlockState());
            }
        }
        place(player, center.west(3), PRISM);
        place(player, center.west(), TABLE);
        place(player, center.east(), TABLE);
        place(player, center.east(3), NODE);
        if (!(level.getBlockEntity(center.west()) instanceof Container empty) || !empty.isEmpty()
                || !(level.getBlockEntity(center.east()) instanceof Container full)) {
            throw new IllegalStateException("Missing or non-empty dining table inventory");
        }
        full.setItem(0, stack(TOWER).copyWithCount(4));
        full.setChanged();
        if (!full.getItem(0).is(stack(TOWER).getItem())) throw new IllegalStateException("Dining table rejected normal tower");
        var inventory = player.getInventory();
        inventory.setSelectedSlot(0);
        inventory.setItem(0, ItemStack.EMPTY);
        for (int i = 0; i < HOTBAR.size(); ++i) inventory.setItem(i + 1, stack(HOTBAR.get(i)));
        player.inventoryMenu.broadcastChanges();
        View.OVERVIEW.move(player, center);
        return center;
    }

    private static void place(ServerPlayer player, BlockPos pos, String id) {
        var item = stack(id);
        var block = ((BlockItem) item.getItem()).getBlock();
        var state = block.defaultBlockState();
        if (!player.level().setBlockAndUpdate(pos, state)) throw new IllegalStateException("Placement failed: " + id);
        block.setPlacedBy(player.level(), pos, state, player, item);
    }

    static void checkSync(Minecraft mc, BlockPos center) {
        for (int i = 0; i < HOTBAR.size(); ++i) {
            var id = HOTBAR.get(i);
            if (!mc.player.getInventory().getItem(i + 1).is(stack(id).getItem())) {
                throw new IllegalStateException("Missing hotbar item: " + id);
            }
        }
        var blocks = List.of(PRISM, TABLE, TABLE, NODE);
        for (int i = 0; i < blocks.size(); ++i) {
            var pos = center.offset(i * 2 - 3, 0, 0);
            if (!mc.level.getBlockState(pos).is(((BlockItem) stack(blocks.get(i)).getItem()).getBlock())) {
                throw new IllegalStateException("Missing client block: " + blocks.get(i) + " at " + pos);
            }
        }
        for (var pos : List.of(center.west(), center.east())) {
            var table = mc.level.getBlockEntity(pos);
            var expected = pos.equals(center.east());
            if (table == null || table.getUpdateTag(mc.level.registryAccess()).getBooleanOr("food_visible", !expected) != expected) {
                throw new IllegalStateException("Incorrect client food visibility at " + pos);
            }
        }
    }

    static void useTable(Minecraft mc, BlockPos center) {
        if (mc.gui.hud.isHidden()) mc.gui.hud.toggle();
        mc.player.getInventory().setSelectedSlot(0);
        if (!mc.player.getMainHandItem().isEmpty()) throw new IllegalStateException("Expected empty hand");
        var pos = center.east();
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, .25, .5), Direction.SOUTH, pos, false);
        var result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        if (!result.consumesAction()) throw new IllegalStateException("Table interaction failed: " + result);
    }
}
