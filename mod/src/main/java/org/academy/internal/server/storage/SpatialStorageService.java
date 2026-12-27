package org.academy.internal.server.storage;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.api.server.ability.ServerAddonHooks;
import org.academy.internal.common.compatibility.BeyondDimensionsSpatialCompat;
import org.academy.internal.common.compatibility.SpatialStorageCuriosCompat;
import org.academy.internal.common.world.item.ItemDataComponents;
import org.academy.internal.common.world.item.SpatialStorageUnitItem;
import org.academy.internal.server.ability.AbilityBlockDrops;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@EventBusSubscriber
public final class SpatialStorageService {
    private SpatialStorageService() {
    }

    public static List<ItemStack> carriedUnits(ServerPlayer player) {
        var units = new ArrayList<ItemStack>();
        addUnit(units, player.getMainHandItem());
        addUnit(units, player.getOffhandItem());
        var inventory = player.getInventory();
        for (var slot = 0; slot < inventory.getContainerSize(); slot++) addUnit(units, inventory.getItem(slot));
        if (ModList.get().isLoaded("curios")) units.addAll(SpatialStorageCuriosCompat.equipped(player));
        return units;
    }

    private static void addUnit(List<ItemStack> units, ItemStack stack) {
        if (stack.getItem() instanceof SpatialStorageUnitItem) units.add(stack);
    }

    public static boolean hasEnabledUnit(ServerPlayer player) {
        return carriedUnits(player).stream().anyMatch(SpatialStorageUnitItem::isEnabled);
    }

    public static UUID id(ItemStack unit) {
        var id = unit.get(ItemDataComponents.SPATIAL_STORAGE_ID.get());
        if (id == null) {
            id = UUID.randomUUID();
            unit.set(ItemDataComponents.SPATIAL_STORAGE_ID.get(), id);
        }
        return id;
    }

    /**
     * Does not mutate the supplied drop; the caller must consume it when true is returned.
     */
    public static boolean collect(ServerPlayer player, ItemStack drop) {
        if (drop.isEmpty()) return false;
        for (var unit : carriedUnits(player)) {
            if (!SpatialStorageUnitItem.isEnabled(unit)) continue;
            SpatialStorageSavedData.get(player.serverLevel().getServer()).store(id(unit), drop);
            return true;
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    private static void captureDrop(EntityJoinLevelEvent event) {
        var player = AbilityBlockDrops.currentBreaker();
        if (player == null || event.loadedFromDisk() || event.getLevel().isClientSide()
                || event.getLevel() != player.serverLevel() || !(event.getEntity() instanceof ItemEntity item)) return;
        if (collect(player, item.getItem())) event.setCanceled(true);
    }

    @SubscribeEvent
    static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0) return;
        var destination = ServerAddonHooks.spatialDestination(player);
        if (destination == null && ModList.get().isLoaded("beyonddimensions")) {
            destination = BeyondDimensionsSpatialCompat.destination(player);
        }
        if (destination == null) return;
        var visited = new HashSet<UUID>();
        var data = SpatialStorageSavedData.get(player.serverLevel().getServer());
        for (var unit : carriedUnits(player)) {
            var id = unit.get(ItemDataComponents.SPATIAL_STORAGE_ID.get());
            if (id != null && visited.add(id)) data.transfer(id, 128, destination);
        }
    }
}
