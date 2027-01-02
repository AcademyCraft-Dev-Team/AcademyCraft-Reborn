package org.academy.internal.server.world.level.storage;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.level.ChunkPos;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;

public final class TicketListRecovery {
    private TicketListRecovery() {
    }

    public static List<Ticket> beforeIteration(Long2ObjectMap.Entry<List<Ticket>> entry, ObjectArrayList<?> list) {
        var recovered = readTickets(list);
        if (recovered.isEmpty() || entry.getValue() != list) {
            throw new IllegalStateException("Invalid chunk ticket storage at " + ChunkPos.unpack(entry.getLongKey()));
        }
        replace(entry, list, recovered);
        return recovered;
    }

    public static Iterator<Ticket> afterFailedRemoval(Long2ObjectMap.Entry<List<Ticket>> entry,
                                                      Iterator<Ticket> iterator, Ticket current,
                                                      ArrayIndexOutOfBoundsException failure) {
        if (!(entry.getValue() instanceof ObjectArrayList<?> list) || !(iterator instanceof ListIterator<?> cursor)) {
            throw failure;
        }

        var index = cursor.previousIndex();
        var recovered = readTickets(list);
        if (index < 0 || index >= recovered.size() || recovered.get(index) != current
                || (list.size() <= list.elements().length && list.size() != recovered.size() - 1)) {
            throw failure;
        }
        recovered.remove(index);
        replace(entry, list, recovered);
        return recovered.listIterator(index);
    }

    private static ObjectArrayList<Ticket> readTickets(ObjectArrayList<?> list) {
        if (list.getClass() != ObjectArrayList.class) return new ObjectArrayList<>(0);

        @Nullable Object[] slots = list.elements();
        var result = new ObjectArrayList<Ticket>(slots.length);
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == null) continue;
            if (i != result.size() || !(slots[i] instanceof Ticket ticket)) return new ObjectArrayList<>(0);
            result.add(ticket);
        }
        return result;
    }

    private static void replace(Long2ObjectMap.Entry<List<Ticket>> entry, ObjectArrayList<?> previous,
                                ObjectArrayList<Ticket> recovered) {
        entry.setValue(recovered);
        AcademyCraft.LOGGER.warn("Recovered chunk tickets at {}: invalid size={}, capacity={}, remaining={}",
                ChunkPos.unpack(entry.getLongKey()), previous.size(), previous.elements().length, recovered);
    }
}
