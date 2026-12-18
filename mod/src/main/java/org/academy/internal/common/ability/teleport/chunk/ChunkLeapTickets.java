package org.academy.internal.common.ability.teleport.chunk;

import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.TicketType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.AcademyCraft;

public final class ChunkLeapTickets {
    public static final DeferredRegister<TicketType> TICKET_TYPES =
            DeferredRegister.create(Registries.TICKET_TYPE, AcademyCraft.MOD_ID);

    public static final DeferredHolder<TicketType, TicketType> MAP_VIEW = TICKET_TYPES.register(
            "chunk_leap_view",
            () -> new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING));

    private ChunkLeapTickets() {
    }

    public static final DeferredHolder<TicketType, TicketType> SPATIAL_TRANSFER = TICKET_TYPES.register(
            "spatial_transfer", () -> new TicketType(TicketType.NO_TIMEOUT,
                    TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE));
}
