package org.academy.internal.common.ability.darkmatter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.darkmatter.DarkmatterModifiers;
import org.academy.api.common.ability.darkmatter.DarkmatterShapingProfile;
import org.academy.internal.common.world.item.DarkmatterItemUtil;
import org.academy.internal.common.world.item.crafting.DarkmatterCoatingRecipe;

import java.util.List;
import java.util.Map;

import static org.academy.internal.common.world.item.Items.DARKMATTER_COATING;
import static org.academy.internal.common.world.item.Items.DARKMATTER_SWORD;

public final class CoatingTillSmoke {
    private CoatingTillSmoke() {}

    public static void verify(ServerPlayer player) {
        var level = player.level();
        var abilities = player.getAbilities();
        check(abilities.mayBuild && !player.isSpectator(), "Till smoke requires a player allowed to build");
        var origin = player.blockPosition();
        var pos = BlockPos.betweenClosedStream(origin.offset(-2, 2, -2), origin.offset(2, 5, 2))
                .filter(p -> player.mayInteract(level, p) && player.mayInteract(level, p.east()))
                .filter(p -> BlockPos.betweenClosedStream(p.offset(-1, -1, -1), p.offset(2, 2, 1))
                        .allMatch(cell -> level.hasChunkAt(cell) && level.getBlockState(cell).is(Blocks.AIR)))
                .findFirst().orElseThrow(() -> new IllegalStateException("No empty till smoke site")).immutable();
        var original = player.getMainHandItem();
        var instabuild = abilities.instabuild;
        var mayBuild = abilities.mayBuild;
        try {
            abilities.instabuild = false;
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(pos.east(), Blocks.DIRT.defaultBlockState());
            var pickaxe = coated(Items.IRON_PICKAXE);
            player.setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
            abilities.mayBuild = false;
            click(player, pos);
            check(level.getBlockState(pos).is(Blocks.DIRT) && !pickaxe.isDamaged(),
                    "Coating bypassed build permission or spent durability");
            abilities.mayBuild = mayBuild;
            level.setBlockAndUpdate(pos.above(), Blocks.STONE.defaultBlockState());
            click(player, pos);
            check(level.getBlockState(pos).is(Blocks.DIRT) && !pickaxe.isDamaged(),
                    "Coating tilled covered soil or spent durability");
            level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
            check(click(player, pos) && level.getBlockState(pos).is(Blocks.FARMLAND)
                            && level.getBlockState(pos.east()).is(Blocks.DIRT),
                    "Till I should convert only the clicked dirt");
            check(player.getMainHandItem() == pickaxe && pickaxe.getDamageValue() == 1,
                    "Coated pickaxe was replaced or charged incorrectly");

            var hoe = coated(Items.IRON_HOE);
            player.setItemInHand(InteractionHand.MAIN_HAND, hoe);
            check(click(player, pos.east()) && level.getBlockState(pos.east()).is(Blocks.FARMLAND)
                            && hoe.getDamageValue() == 1, "Coated hoe did not spend exactly one durability");

            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
            var sword = coated(DARKMATTER_SWORD.get());
            player.setItemInHand(InteractionHand.MAIN_HAND, sword);
            check(click(player, pos) && level.getBlockState(pos).is(Blocks.FARMLAND)
                            && DarkmatterItemUtil.integrity(sword) < 1.0f && !sword.isDamaged(),
                    "Native equipment should spend integrity instead of vanilla durability");
        } finally {
            abilities.mayBuild = mayBuild;
            abilities.instabuild = instabuild;
            player.setItemInHand(InteractionHand.MAIN_HAND, original);
            level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos.east(), Blocks.AIR.defaultBlockState());
        }
    }

    private static ItemStack coated(Item item) {
        var coating = new ItemStack(DARKMATTER_COATING.get());
        DarkmatterItemUtil.setShapingProfile(coating, DarkmatterShapingProfile.balanced(
                5, Map.of(DarkmatterModifiers.TILL, 1)));
        var input = CraftingInput.of(2, 1, List.of(coating, new ItemStack(item)));
        var result = new DarkmatterCoatingRecipe().assemble(input);
        check(result.is(item) && DarkmatterItemUtil.hasCoating(result), "Coating recipe failed");
        return result;
    }

    private static boolean click(ServerPlayer player, BlockPos pos) {
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false);
        return player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(),
                InteractionHand.MAIN_HAND, hit).consumesAction();
    }

    private static void check(boolean result, String message) {
        if (!result) throw new IllegalStateException(message);
    }
}
