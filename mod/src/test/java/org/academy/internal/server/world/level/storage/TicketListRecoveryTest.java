package org.academy.internal.server.world.level.storage;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.server.level.Ticket;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TicketListRecoveryTest {
    @Test
    void rejectsMissingTicketData() {
        var map = new Long2ObjectOpenHashMap<List<Ticket>>();
        var tickets = new ObjectArrayList<Ticket>(3);
        map.put(4L, tickets);
        var entry = map.long2ObjectEntrySet().iterator().next();
        tickets.add(null);
        assertThrows(IllegalStateException.class, () -> TicketListRecovery.beforeIteration(entry, tickets));
        assertSame(tickets, entry.getValue());
    }

    @Test
    void preservesUnrelatedRemovalFailures() {
        var tickets = new ObjectArrayList<Ticket>();
        var map = new Long2ObjectOpenHashMap<List<Ticket>>();
        map.put(4L, tickets);
        var entry = map.long2ObjectEntrySet().iterator().next();
        var failure = new ArrayIndexOutOfBoundsException();
        assertSame(failure, assertThrows(ArrayIndexOutOfBoundsException.class, () ->
                TicketListRecovery.afterFailedRemoval(entry, tickets.listIterator(), null, failure)));
        assertSame(tickets, entry.getValue());
    }
}
