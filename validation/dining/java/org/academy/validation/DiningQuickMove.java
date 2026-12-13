package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import org.academy.AcademyCraft;

import java.util.concurrent.CompletableFuture;

final class DiningQuickMove {
    private static final int TABLE_SLOTS = 9;

    static void click(Minecraft mc, boolean refill) {
        var menu = mc.player.containerMenu;
        int source = refill ? playerSlot(menu) : 0;
        if (source < 0 || !matches(menu, !refill)) throw new IllegalStateException("No four-item stack to transfer");
        mc.gameMode.handleContainerInput(menu.containerId, source, 0, ContainerInput.QUICK_MOVE, mc.player);
    }

    static boolean synchronizedOnClient(Minecraft mc, BlockPos pos, boolean stocked) {
        var table = mc.level.getBlockEntity(pos);
        return table != null && matches(mc.player.containerMenu, stocked)
                && table.getUpdateTag(mc.level.registryAccess()).getBooleanOr("food_visible", !stocked) == stocked;
    }

    // Wait for the block-entity update before examining the authoritative slots, not just click prediction.
    static CompletableFuture<Void> verifyServer(Minecraft mc, BlockPos pos, boolean stocked) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        int menuId = mc.player.containerMenu.containerId;
        return server.submit(() -> {
            var player = server.getPlayerList().getPlayer(id);
            var menu = player.containerMenu;
            if (menu.containerId != menuId || !matches(menu, stocked)
                    || !(player.level().getBlockEntity(pos) instanceof Container table)
                    || table.isEmpty() == stocked || table.getItem(0).getCount() != (stocked ? 4 : 0)) {
                throw new IllegalStateException("Server rejected table transfer; expected stocked=" + stocked);
            }
            AcademyCraft.LOGGER.info("DINING_QUICK_MOVE serverSlot0={} playerTowers={} clientFoodVisible={}",
                    table.getItem(0).getCount(), stocked ? 0 : 4, stocked);
        });
    }

    private static boolean matches(AbstractContainerMenu menu, boolean stocked) {
        if (menu.slots.size() != 45 || !menu.getCarried().isEmpty()) return false;
        var tower = DiningScene.stack(DiningScene.TOWER).getItem();
        int playerCount = 0;
        for (int i = 0; i < menu.slots.size(); ++i) {
            var stack = menu.getSlot(i).getItem();
            if (i == 0 && stocked) {
                if (!stack.is(tower) || stack.getCount() != 4) return false;
            } else if (i < TABLE_SLOTS) {
                if (!stack.isEmpty()) return false;
            } else if (stack.is(tower)) playerCount += stack.getCount();
        }
        return playerCount == (stocked ? 0 : 4);
    }

    private static int playerSlot(AbstractContainerMenu menu) {
        var tower = DiningScene.stack(DiningScene.TOWER).getItem();
        for (int i = TABLE_SLOTS; i < menu.slots.size(); ++i) {
            var stack = menu.getSlot(i).getItem();
            if (stack.is(tower) && stack.getCount() == 4) return i;
        }
        return -1;
    }
}
