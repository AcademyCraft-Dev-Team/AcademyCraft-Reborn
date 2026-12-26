package org.academy.internal.server.world.level.storage;

import com.mojang.serialization.MapCodec;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;

/** Exercise the transformed vanilla purge, never the running world's ticket table. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TicketStorageGameTest {
    private static final Identifier ID = AcademyCraft.academy("ticket_storage_recovery");
    private static final long KEY = ChunkPos.pack(41, 103);

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, ID, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTest(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(ID, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(ID, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void corruptCount(List<Ticket> list) {
        try {
            var size = ObjectArrayList.class.getDeclaredField("size");
            size.setAccessible(true);
            size.setInt(list, list.size() + 1024);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void purge(GameTestHelper helper) {
        var storage = new TicketStorage();
        var transientType = new TicketType(1, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION
                | TicketType.FLAG_CAN_EXPIRE_IF_UNLOADED);
        var expired = new Ticket(transientType, 29);
        expired.decreaseTicksLeft();
        var forced = new Ticket(TicketType.FORCED, 31);
        storage.addTicket(KEY, expired);
        storage.addTicket(KEY, forced);
        var neighbor = KEY + 1;
        var later = new Ticket(transientType, 30);
        storage.addTicket(neighbor, later);
        var updates = new ArrayList<String>();
        storage.setLoadingChunkUpdatedListener((key, level, adding) -> updates.add("load:" + key + ":" + level + ":" + adding));
        storage.setSimulationChunkUpdatedListener((key, level, adding) -> updates.add("sim:" + key + ":" + level + ":" + adding));
        corruptCount(storage.getTickets(KEY));
        var chunkMap = helper.getLevel().getChunkSource().chunkMap;
        storage.purgeStaleTickets(chunkMap);
        helper.assertTrue(storage.getTickets(KEY).equals(List.of(forced)), "Only the expired ticket should be removed");
        helper.assertTrue(updates.equals(List.of("load:" + KEY + ":31:false", "sim:" + KEY + ":31:false")),
                "Both ticket levels must update exactly once");
        helper.assertTrue(!later.isTimedOut() && storage.getTickets(neighbor).contains(later), "Neighbor ticked twice");
        storage.purgeStaleTickets(chunkMap);
        helper.assertTrue(storage.getTickets(neighbor).isEmpty(), "Neighbor did not expire on its original schedule");
        helper.assertTrue(storage.removeTicket(KEY, forced) && !storage.hasTickets(), "Repaired list must remain mutable");
    }

    private static void duringRemoval(GameTestHelper helper) {
        var storage = new TicketStorage();
        var keep = new Ticket(TicketType.PLAYER_LOADING, 31);
        var remove = new Ticket(TicketType.UNKNOWN, 33);
        var next = new Ticket(TicketType.PLAYER_SIMULATION, 32);
        storage.addTicket(KEY, keep);
        storage.addTicket(KEY, remove);
        storage.addTicket(KEY, next);
        var removed = new Long2ObjectOpenHashMap<List<Ticket>>();
        var visits = new ArrayList<Ticket>();
        storage.removeTicketIf((ticket, key) -> {
            visits.add(ticket);
            if (ticket == remove) corruptCount(storage.getTickets(key));
            return ticket != keep;
        }, removed);
        helper.assertTrue(visits.equals(List.of(keep, remove, next)), "Do not repeat or skip predicates");
        helper.assertTrue(removed.get(KEY).equals(List.of(remove, next)), "Each removal must be recorded once");
        helper.assertTrue(storage.getTickets(KEY).equals(List.of(keep)), "Retain the original survivor");
    }

    private static void healthy(GameTestHelper helper) {
        var storage = new TicketStorage();
        for (int i = 0; i < 7; i++) storage.addTicket(KEY, new Ticket(TicketType.PLAYER_LOADING, 25 + i));
        var original = storage.getTickets(KEY);
        storage.removeTicketIf((ticket, key) -> false, null);
        helper.assertTrue(storage.getTickets(KEY) == original && original.size() == 7, "Do not replace healthy lists");
    }

    private static void ambiguous(GameTestHelper helper) {
        var storage = new TicketStorage();
        storage.addTicket(KEY, new Ticket(TicketType.PLAYER_LOADING, 30));
        storage.addTicket(KEY, new Ticket(TicketType.FORCED, 31));
        var tickets = storage.getTickets(KEY);
        tickets.set(0, null);
        corruptCount(tickets);
        try {
            storage.removeTicketIf((ticket, key) -> true, null);
            helper.fail("A gap in the backing array must not be silently discarded");
        } catch (IllegalStateException expected) {
            helper.assertTrue(expected.getMessage().contains("Invalid chunk ticket storage")
                    && storage.getTickets(KEY) == tickets, "Ambiguous storage was replaced");
        }
    }

    public static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        public Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) {
            super(data);
        }

        @Override public void run(@NonNull GameTestHelper helper) {
            purge(helper);
            duringRemoval(helper);
            healthy(helper);
            ambiguous(helper);
            helper.succeed();
        }

        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Chunk ticket recovery"); }
    }
}
