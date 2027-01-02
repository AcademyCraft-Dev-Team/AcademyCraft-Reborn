package org.academy.internal.server.ability.gametest;

import com.mojang.serialization.MapCodec;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.ability.PortableAbilityResources;
import org.academy.api.server.entity.ShieldSuppressionService;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.server.world.level.storage.TicketListRecovery;

import java.util.List;

import static org.academy.internal.server.ability.gametest.HostileTargetGameTests.check;

@EventBusSubscriber
public final class CombatResourceGameTests {
    private CombatResourceGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, AcademyCraft.academy("combat_resources_function"), () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var id = AcademyCraft.academy("combat_resources");
        var environment = event.registerEnvironment(id, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(id, new Instance(GameTestData.of(environment, AcademyCraft.vanilla("empty"),
                80, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            var first = new Ticket(TicketType.PLAYER_SPAWN, 30);
            var second = new Ticket(TicketType.PLAYER_SPAWN, 31);
            var tickets = ObjectArrayList.wrap(new Ticket[]{first, second}, 1);
            var map = new Long2ObjectOpenHashMap<List<Ticket>>();
            map.put(4L, tickets);
            var entry = map.long2ObjectEntrySet().iterator().next();
            var iterator = tickets.listIterator();
            check(helper, iterator.next() == first, "Initial ticket missing");
            var resumed = TicketListRecovery.afterFailedRemoval(entry, iterator, first, new ArrayIndexOutOfBoundsException());
            check(helper, resumed.next() == second && !resumed.hasNext() && entry.getValue().equals(List.of(second)),
                    "Ticket recovery lost the next entry");
            var packets = List.of(PacketTypes.ENTITY_EXECUTION_STATE, PacketTypes.ENTITY_EXECUTION_ACK,
                    PacketTypes.WHITE_WING_STATE, PacketTypes.WHITE_WING_ACTION, PacketTypes.ACCELERATOR_VISUAL,
                    PacketTypes.VECTOR_REDIRECT_EFFECT, PacketTypes.CHUNK_LEAP_TRAVEL,
                    PacketTypes.CROSSING_THE_ABYSS_SEPARATE, PacketTypes.VACUUM_VISUAL);
            for (var packet : packets)
                check(helper, packet.getPacketId() >= 0, "Missing packet " + packet.packetClass());
            check(helper, Items.ACADEMY_CONTROL_TERMINAL.isBound(), "Missing control terminal");
            var subject = helper.spawn(EntityTypes.COW, 1, 2, 1);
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

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Combat and portable ability resources");
        }
    }
}
