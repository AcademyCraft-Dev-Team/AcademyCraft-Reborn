package org.academy.internal.server.misaka;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.misaka.MisakaComputeAccess;
import org.academy.api.common.misaka.MisakaComputeDevices;
import org.academy.api.common.misaka.MisakaComputePresence;
import org.academy.api.common.misaka.MisakaComputeSpendMode;

import java.util.*;

@EventBusSubscriber
public final class MisakaComputeGrantGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("misaka_compute_grants_function");
    private static final UUID PLAYER = UUID.randomUUID();
    private static final Identifier A = AcademyCraft.academy("test_compute_first");
    private static final Identifier B = AcademyCraft.academy("test_compute_second");
    private static final Map<Identifier, List<MisakaComputeAccess.FinalGrant>> RECEIPTS = new HashMap<>();

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("misaka_compute_grants"), new Instance(new TestData<>(
                environment, Level.OVERWORLD, Identifier.withDefaultNamespace("empty"), 100, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void install(Identifier id, Item item) {
        if (MisakaComputeDevices.get(id) != null) return;
        MisakaComputeDevices.register(MisakaComputeDevices.builder(id)
                .displayName(Component.literal(id.toString()))
                .presence(MisakaComputePresence.LOADED)
                .spendMode(MisakaComputeSpendMode.ACTUAL)
                .matches(stack -> stack.is(item))
                .isLoaded((player, stack) -> PLAYER.equals(player.getUUID()))
                .onFinalGrant((player, grant) -> RECEIPTS.computeIfAbsent(id, ignored -> new ArrayList<>()).add(grant))
                .build());
    }

    public static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        public Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) {
            super(data);
        }

        @Override
        public void run(GameTestHelper helper) {
            var level = helper.getLevel();
            var player = FakePlayerFactory.get(level, new GameProfile(PLAYER, "grant-runtime"));
            player.setGameMode(GameType.SURVIVAL);
            var ability = level.getServer().getAcademyCraftServer().getAbilitySystemServer();
            ability.onPlayerLogin(player);
            try {
                install(A, Items.PAPER);
                install(B, Items.BOOK);
                MisakaComputeUsageTracker.clearPlayer(PLAYER);
                player.getInventory().setItem(0, new ItemStack(Items.PAPER));
                player.getInventory().setItem(1, new ItemStack(Items.BOOK));
                player.getInventory().setItem(2, new ItemStack(Items.PAPER));
                var access = ServerMisakaComputeAccess.INSTANCE;
                var network = UUID.randomUUID();
                access.setPlayerBudget(PLAYER, network, 10);
                access.setDeviceAllocations(player, Map.of(A, 40, B, 60));
                float first = access.consumeRate(player, A, 200);
                access.consumeRate(player, B, 200);
                helper.assertTrue(first == 10 && RECEIPTS.isEmpty(), "Provisional grants must not generate receipts");
                access.tickPlayer(player);
                access.tickPlayer(player);
                helper.assertTrue(RECEIPTS.size() == 2 && RECEIPTS.get(A).size() == 1 && RECEIPTS.get(B).size() == 1,
                        "Each requesting device must receive one receipt, even with duplicate stacks");
                var a = RECEIPTS.get(A).getFirst();
                var b = RECEIPTS.get(B).getFirst();
                helper.assertTrue(a.msk() == 4 && b.msk() == 6 && MisakaComputeUsageTracker.chargeUsed(PLAYER) == 10,
                        "Only weighted final grants count towards billing");
                helper.assertTrue(a.network().equals(network) && b.network().equals(network)
                                && a.revision() > 0 && a.revision() == b.revision()
                                && a.tick() == level.getServer().getTickCount() && a.tick() == b.tick(),
                        "Devices must see the same allocation and server tick");

                RECEIPTS.clear();
                access.reopenWindow(player);
                access.consumeRate(player, A, 200);
                access.reopenWindow(player);
                access.tickPlayer(player);
                helper.assertTrue(RECEIPTS.isEmpty() && MisakaComputeUsageTracker.chargeUsed(PLAYER) == 10,
                        "An invalidated request must neither issue a receipt nor charge the new window");

                helper.assertTrue(access.consumeRate(player, A, 100) == 5, "Expected a pending grant before logout");
                ability.onPlayerLogout(player);
                helper.assertTrue(access.playerBudgetMskPerSecond(player) == 0 && access.grantedThisTick(player, A) == 0
                                && access.effectiveSnapshot(player).isEmpty(),
                        "Logout must discard unsettled grants and the remaining budget");
                ability.onPlayerLogin(player);
                helper.assertTrue(access.effectivePercent(player, A) == 40 && access.effectivePercent(player, B) == 60,
                        "Reconnect must retain the player's saved device allocations");
                helper.assertTrue(access.consumeRate(player, A, 200) == 0, "Reconnect must not refill the old pool");
                access.tickPlayer(player);
                helper.assertTrue(RECEIPTS.isEmpty() && MisakaComputeUsageTracker.chargeUsed(PLAYER) == 0,
                        "Login must not bill or deliver the disconnected session's pending request");

                var nextNetwork = UUID.randomUUID();
                access.setPlayerBudget(PLAYER, nextNetwork, 3);
                access.reopenWindow(player);
                access.consumeRate(player, B, 200);
                access.tickPlayer(player);
                helper.assertTrue(RECEIPTS.size() == 1 && RECEIPTS.getOrDefault(B, List.of()).size() == 1
                                && RECEIPTS.get(B).getFirst().network().equals(nextNetwork)
                                && RECEIPTS.get(B).getFirst().revision() > b.revision()
                                && MisakaComputeUsageTracker.chargeUsed(PLAYER) == 3,
                        "Only the newly funded window can pay after reconnect");
            } finally {
                RECEIPTS.clear();
                MisakaComputeUsageTracker.clearPlayer(PLAYER);
                ability.onPlayerLogout(player);
            }
            helper.succeed();
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Misaka ACTUAL final grants");
        }
    }
}
