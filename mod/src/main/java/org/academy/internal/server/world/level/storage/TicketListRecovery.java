package org.academy.internal.server.world.level.storage;

import net.minecraft.server.level.Ticket;
import org.jspecify.annotations.Nullable;

public final class TicketListRecovery {
    private TicketListRecovery() {}

    public static int recoverSize(@Nullable Object[] contents, int size) {
        if (size >= 0 && size <= contents.length && (size == 0 || contents[size - 1] != null)
                && (size == contents.length || contents[size] == null)) return size;

        Ticket<?> previous = null;
        int count = 0;
        for (int i = 0; i < contents.length; i++) {
            var value = contents[i];
            if (value == null) continue;
            if (i != count || !(value instanceof Ticket<?> ticket)
                    || previous != null && previous.compareTo(ticket) >= 0) {
                throw new IllegalStateException("Invalid chunk ticket sequence at slot " + i);
            }
            previous = ticket;
            count++;
        }
        if (count == 0) throw new IllegalStateException("Missing chunk ticket data");
        return count;
    }
}
