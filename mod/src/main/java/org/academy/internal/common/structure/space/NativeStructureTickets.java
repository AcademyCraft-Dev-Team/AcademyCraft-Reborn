package org.academy.internal.common.structure.space;

import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.Comparator;

public final class NativeStructureTickets {
    public static final TicketType<ChunkPos> ACTIVE = type("native_structure_active");
    public static final TicketType<ChunkPos> SUBLEVEL_COLLISION = type("sublevel_collision");
    public static final TicketType<ChunkPos> RESTORATION = type("sublevel_restoration");
    public static final int TICKET_LEVEL = ChunkLevel.byStatus(FullChunkStatus.ENTITY_TICKING);
    public static final int COLLISION_TICKET_LEVEL = ChunkLevel.byStatus(FullChunkStatus.FULL);

    private NativeStructureTickets() {
    }

    private static TicketType<ChunkPos> type(String name) {
        return TicketType.create("academy:" + name, Comparator.comparingLong(ChunkPos::toLong));
    }

    public static boolean acquire(ServerLevel level, ChunkPos position) {
        return update(level, position, ACTIVE, TICKET_LEVEL, true);
    }

    public static boolean release(ServerLevel level, ChunkPos position) {
        return update(level, position, ACTIVE, TICKET_LEVEL, false);
    }

    public static boolean acquireCollision(ServerLevel level, ChunkPos position) {
        return update(level, position, SUBLEVEL_COLLISION, COLLISION_TICKET_LEVEL, true);
    }

    public static boolean releaseCollision(ServerLevel level, ChunkPos position) {
        return update(level, position, SUBLEVEL_COLLISION, COLLISION_TICKET_LEVEL, false);
    }

    public static void restoration(ServerLevel level, ChunkPos position, boolean acquire) {
        update(level, position, RESTORATION, COLLISION_TICKET_LEVEL, acquire);
    }

    private static boolean update(ServerLevel level, ChunkPos position, TicketType<ChunkPos> type,
                                  int ticketLevel, boolean acquire) {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("Native structure tickets must be changed on the server thread");
        }
        if (type == ACTIVE && !NativeStructureDimensions.isStorageLevel(level.dimension())) {
            throw new IllegalArgumentException("Native structure tickets require a reserved dimension");
        }
        var source = level.getChunkSource();
        var tickets = source.distanceManager.tickets.get(position.toLong());
        boolean present = tickets != null && tickets.stream().anyMatch(ticket -> ticket.getType() == type);
        if (present == acquire) return false;
        int radius = COLLISION_TICKET_LEVEL - ticketLevel;
        if (acquire) source.addRegionTicket(type, position, radius, position, type == ACTIVE);
        else source.removeRegionTicket(type, position, radius, position, type == ACTIVE);
        return true;
    }
}
