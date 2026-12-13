package org.academy.internal.common.ability.darkmatter.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterLiquid;
import org.academy.api.common.ability.darkmatter.DarkmatterModifiers;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping.Result;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping.Server;
import org.academy.internal.common.world.item.DarkmatterBlockItem;
import org.academy.internal.common.world.item.DarkmatterItemUtil;
import org.academy.internal.common.world.item.Items;

import java.util.List;
import java.util.Map;

final class DarkmatterShapingBatchGameTest {
    static void verify(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var skill = Skills.DARKMATTER_SHAPING.get();
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        var matter = system.getDarkmatterResourceManager();
        helper.assertTrue(matter.debugSetPools(player, 100, 0, 0, 0), "Failed to fund shaping");
        var inventory = player.getInventory();
        var profile = DarkmatterBlockProfile.DEFAULT;
        for (int invalid : new int[]{-1, 0, 65, Integer.MAX_VALUE}) {
            helper.assertTrue(Server.createShapedResult(player, DarkmatterShape.ARROW, 80, Map.of(), profile, invalid)
                    == Result.INVALID_BATCHES && Server.fillBucket(player, DarkmatterLiquid.WATER, invalid)
                    == Result.INVALID_BATCHES, "Invalid batch size reached settlement");
        }
        helper.assertTrue(Server.createShapedResult(player, DarkmatterShape.ARROW, 80, Map.of(), profile, 5)
                == Result.SHAPED && inventory.countItem(Items.DARKMATTER_ARROW.get()) == 80,
                "Five arrow recipes must produce 80 arrows");
        for (var stack : inventory.getNonEquipmentItems()) {
            if (stack.is(Items.DARKMATTER_ARROW.get())) helper.assertTrue(stack.getCount() <= 64
                    && DarkmatterItemUtil.shapingProfile(stack).alphaPoints() == 200, "Invalid split arrow stack");
        }
        helper.assertTrue(Server.createShapedResult(player, DarkmatterShape.ARMOR, 50, Map.of(), profile, 2)
                == Result.SHAPED, "Two armor sets rejected");
        for (var piece : List.of(Items.DARK_MATTER_HELMET.get(), Items.DARK_MATTER_CHESTPLATE.get(),
                Items.DARK_MATTER_LEGGINGS.get(), Items.DARK_MATTER_BOOTS.get())) {
            helper.assertTrue(inventory.countItem(piece) == 2, "Missing armor piece: " + piece);
        }
        helper.assertTrue(Server.createShapedResult(player, DarkmatterShape.TOOL, 50,
                        Map.of(DarkmatterModifiers.HARVEST, 1), profile, 2) == Result.SHAPED
                        && inventory.countItem(Items.DARKMATTER_TOOL.get()) == 2
                        && Math.abs(matter.getView(player).totalMatter() - 39) < .001,
                "Batch pricing must include modifier points once per recipe");
        verifyCapacity(helper, player);
        verifyBuckets(helper, player);
    }

    private static void verifyCapacity(GameTestHelper helper, ServerPlayer player) {
        var inventory = player.getInventory();
        var matter = AbilitySystemServer.getSystem(player).getDarkmatterResourceManager();
        inventory.clearContent();
        var profile = new DarkmatterBlockProfile(12.5f, 24, false);
        helper.assertTrue(Server.createShaped(player, DarkmatterShape.BLOCK, 50, Map.of(), profile),
                "Single shape failed");
        var partial = inventory.getItem(0);
        partial.setCount(62);
        for (int i = 1; i < inventory.getNonEquipmentItems().size(); i++) {
            inventory.setItem(i, new ItemStack(net.minecraft.world.item.Items.STONE));
        }
        helper.assertTrue(Server.createShapedResult(player, DarkmatterShape.BLOCK, 50, Map.of(),
                        DarkmatterBlockProfile.DEFAULT, 2) == Result.INVENTORY_FULL
                        && partial.getCount() == 62 && Math.abs(matter.getView(player).totalMatter() - 31) < .001,
                "An incompatible block profile must not merge or charge MP");
        helper.assertTrue(Server.createShapedResult(player, DarkmatterShape.BLOCK, 50, Map.of(), profile, 2)
                        == Result.SHAPED && partial.getCount() == 64 && DarkmatterBlockItem.profile(partial).equals(profile)
                        && Math.abs(matter.getView(player).totalMatter() - 15) < .001,
                "Matching profile should exactly fit in an existing stack");
    }

    private static void verifyBuckets(GameTestHelper helper, ServerPlayer player) {
        var inventory = player.getInventory();
        var matter = AbilitySystemServer.getSystem(player).getDarkmatterResourceManager();
        var bucket = net.minecraft.world.item.Items.BUCKET;
        inventory.setItem(0, new ItemStack(bucket, 2));
        helper.assertTrue(Server.fillBucket(player, DarkmatterLiquid.LAVA, 3) == Result.MISSING_BUCKET
                        && Server.fillBucket(player, DarkmatterLiquid.LAVA, 2) == Result.INVENTORY_FULL,
                "Liquid batch must check buckets and available slots");
        inventory.setItem(1, new ItemStack(bucket));
        inventory.setItem(2, ItemStack.EMPTY);
        helper.assertTrue(Server.fillBucket(player, DarkmatterLiquid.LAVA, 3) == Result.INSUFFICIENT_MP
                        && inventory.countItem(bucket) == 3 && Math.abs(matter.getView(player).totalMatter() - 15) < .001,
                "Rejected batches spent MP or buckets");
        helper.assertTrue(matter.debugSetPools(player, 60, 0, 0, 0), "Failed to refill for liquid batch");
        helper.assertTrue(Server.fillBucket(player, DarkmatterLiquid.LAVA, 3) == Result.SHAPED
                        && inventory.countItem(bucket) == 0 && inventory.countItem(DarkmatterLiquid.LAVA.bucket()) == 3
                        && Math.abs(matter.getView(player).totalMatter() - 12) < .001,
                "Filled buckets should reuse the slots freed by the empty buckets and cost 16 MP each");
    }
}
