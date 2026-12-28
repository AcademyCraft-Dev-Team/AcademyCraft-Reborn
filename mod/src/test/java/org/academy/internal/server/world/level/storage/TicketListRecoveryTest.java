package org.academy.internal.server.world.level.storage;

import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TicketListRecoveryTest {
    @Test
    void rejectsMissingTicketData() {
        assertThrows(IllegalStateException.class, () -> TicketListRecovery.recoverSize(new Object[3], 4));
    }

    @Test
    void recoversOnlyContiguousSortedTickets() {
        var first = new Ticket<>(TicketType.START, 30, Unit.INSTANCE, false);
        var second = new Ticket<>(TicketType.START, 31, Unit.INSTANCE, false);
        var tickets = new @Nullable Object[]{first, second, null};
        assertEquals(2, TicketListRecovery.recoverSize(tickets, 4));
        assertEquals(2, TicketListRecovery.recoverSize(tickets, 1));
        assertEquals(2, TicketListRecovery.recoverSize(tickets, 2));
        assertSame(first, tickets[0]);
        assertSame(second, tickets[1]);
        assertThrows(IllegalStateException.class, () -> TicketListRecovery.recoverSize(new @Nullable Object[]{first, null, second}, 4));
        assertThrows(IllegalStateException.class, () -> TicketListRecovery.recoverSize(new Object[]{first, "other"}, 3));
        assertThrows(IllegalStateException.class, () -> TicketListRecovery.recoverSize(new Object[]{second, first}, 3));
    }
}
