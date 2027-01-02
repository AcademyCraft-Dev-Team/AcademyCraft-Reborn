package org.academy.internal.server.ability.gametest;

import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.SortedArraySet;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.ability.PortableAbilityResources;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.item.Items;
import java.util.Collection;
import java.util.List;
import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;

@GameTestHolder("academy")
public final class CombatResourceGameTests {
    private CombatResourceGameTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(CombatResourceGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var id = AcademyCraft.academy("combat_resources");
        var environment = event.registerEnvironment(id);
        event.registerTest(id, new Instance(GameTestData.of(environment, AcademyCraft.vanilla("empty"),
                80, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static final class Instance extends GameTestData.Instance {

        private Instance(GameTestData info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            var first = new Ticket<>(TicketType.START, 30, Unit.INSTANCE, false);
            var second = new Ticket<>(TicketType.START, 31, Unit.INSTANCE, false);
            var tickets = SortedArraySet.<Ticket<?>>create(2);
            tickets.add(first);
            tickets.add(second);
            try {
                var size = SortedArraySet.class.getDeclaredField("size");
                size.setAccessible(true);
                size.setInt(tickets, 3);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Could not prepare damaged chunk tickets", failure);
            }
            var iterator = tickets.iterator();
            check(helper, tickets.size() == 2 && iterator.next() == first, "Initial ticket missing");
            iterator.remove();
            check(helper, iterator.next() == second && !iterator.hasNext() && tickets.size() == 1,
                    "Ticket recovery lost the next entry");
            var packets = List.of(PacketTypes.ENTITY_EXECUTION_STATE, PacketTypes.ENTITY_EXECUTION_ACK,
                    PacketTypes.WHITE_WING_STATE, PacketTypes.WHITE_WING_ACTION, PacketTypes.ACCELERATOR_VISUAL,
                    PacketTypes.VECTOR_REDIRECT_EFFECT, PacketTypes.CHUNK_LEAP_TRAVEL,
                    PacketTypes.CROSSING_THE_ABYSS_SEPARATE, PacketTypes.VACUUM_VISUAL);
            for (var packet : packets)
                check(helper, packet.getPacketId() >= 0, "Missing packet " + packet.packetClass());
            check(helper, Items.ACADEMY_CONTROL_TERMINAL.isBound(), "Missing control terminal");
            var subject = helper.spawn(EntityType.COW, 1, 2, 1);
            for (var item : List.of(Items.COMPRESSED_AIR_CANISTER.get(), Items.IRON_SAND_UNIT.get())) {
                var stack = new ItemStack(item);
                subject.setItemInHand(InteractionHand.MAIN_HAND, stack);
                check(helper, item.receiveResource(stack, 8, false) == 8, "Resource insertion failed");
                check(helper, PortableAbilityResources.reservoirs(subject, item.resourceType()).contains(stack), "Missing reservoir");
                check(helper, item.extractResource(stack, 3, false) == 3 && item.getResourceStored(stack) == 5, "MP accounting failed");
            }
            var source = AcademyCraft.academy("combat_resources");
            try (var health = VitalSuppressionService.acquireExpected(subject, source, 20, 4);
                 var shield = ShieldSuppressionService.acquireExpected(subject, source, 20, ShieldSuppressionService.ABSORPTION, 0)) {
                subject.setHealth(9);
                check(helper, health.isActive() && subject.getHealth() <= 4, "Health suppression failed");
                check(helper, shield.isActive() && ShieldSuppressionService.projectedAbsorption(subject, 6) == 0, "Shield suppression failed");
            }
            subject.setHealth(9);
            check(helper, subject.getHealth() == 9, "Suppression lease survived close");
            helper.succeed();
        }

    }
}
