package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.Comparator;

public final class ChunkLeapTickets {
    public static final TicketType<ChunkPos> MAP_VIEW =
            TicketType.create("academy:chunk_leap_view", Comparator.comparingLong(ChunkPos::toLong));
    public static final TicketType<ChunkPos> SPATIAL_TRANSFER =
            TicketType.create("academy:spatial_transfer", Comparator.comparingLong(ChunkPos::toLong));

    private ChunkLeapTickets() {
    }
}
