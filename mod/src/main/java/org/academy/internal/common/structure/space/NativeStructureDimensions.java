package org.academy.internal.common.structure.space;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.academy.AcademyCraft;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@EventBusSubscriber
public final class NativeStructureDimensions {
    public static final int SLOT_COUNT = 4;
    public static final int MIN_COORDINATE = -32;
    public static final int MAX_COORDINATE_EXCLUSIVE = 32;
    private static final List<ResourceKey<Level>> SLOT_KEYS = IntStream.range(0, SLOT_COUNT)
            .mapToObj(slot -> ResourceKey.create(Registries.DIMENSION,
                    AcademyCraft.academy("structure_space_" + slot)))
            .toList();

    public static final ResourceKey<Level> PLOT_KEY = ResourceKey.create(Registries.DIMENSION,
            AcademyCraft.academy("sublevel_plots"));
    private static final List<ResourceKey<Level>> STORAGE_KEYS = Stream.concat(
            SLOT_KEYS.stream(), Stream.of(PLOT_KEY)).toList();

    private NativeStructureDimensions() {
    }

    public static ResourceKey<Level> slotKey(int slot) {
        return SLOT_KEYS.get(slot);
    }

    public static boolean isStorageLevel(ResourceKey<Level> dimension) {
        return STORAGE_KEYS.contains(dimension);
    }

    public static boolean blocksTravel(Level source, Level destination) {
        return source != destination && isStorageLevel(destination.dimension());
    }

    public static boolean isPlotLevel(ResourceKey<Level> dimension) {
        return PLOT_KEY.equals(dimension);
    }

    public static boolean contains(BlockPos position) {
        return position.getX() >= MIN_COORDINATE && position.getX() < MAX_COORDINATE_EXCLUSIVE
                && position.getZ() >= MIN_COORDINATE && position.getZ() < MAX_COORDINATE_EXCLUSIVE;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onTravelToDimension(EntityTravelToDimensionEvent event) {
        if (isStorageLevel(event.getDimension())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !isStorageLevel(player.serverLevel().dimension())) return;

        try {
            var overworld = player.serverLevel().getServer().overworld();
            var respawn = overworld.getSharedSpawnPos();
            var position = Vec3.atBottomCenterOf(player.adjustSpawnLocation(overworld, respawn));

            if (player.isRemoved() || !isStorageLevel(player.serverLevel().dimension())) return;
            if (player.changeDimension(new DimensionTransition(overworld, position, Vec3.ZERO,
                    overworld.getSharedSpawnAngle(), 0.0F, DimensionTransition.PLACE_PORTAL_TICKET)) == null) {
                AcademyCraft.LOGGER.error("Could not recover player {} from a reserved structure dimension",
                        player.getUUID());
            }
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.error("Failed to recover player {} from a reserved structure dimension",
                    player.getUUID(), failure);
        }
    }
}
