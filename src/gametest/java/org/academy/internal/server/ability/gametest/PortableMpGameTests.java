package org.academy.internal.server.ability.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityResourceItem;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.PortableAbilityResources;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.item.ItemDataComponents;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.item.ResourceContainerItem;

import java.util.List;
import java.util.UUID;

/** Exercises the normal resource/cast entry points against real carried item components. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class PortableMpGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("portable_mp_function");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("portable_mp"), new Instance(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 720, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) { super(data); }

        @Override public void run(GameTestHelper helper) {
            var level = helper.getLevel();
            var profile = new GameProfile(UUID.randomUUID(), "portable-mp-test");
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
            player.connection.markClientLoaded();
            player.setGameMode(GameType.SURVIVAL);
            try {
                verifyAir(helper, player);
                verifyIronSand(helper, player);
                verifyFill(helper, player);
                var system = AbilitySystemServer.getSystem(player);
                var data = system.getPlayerData(player.getUUID());
                data.getCpData().setCurrSP(0);
                float before = system.getPlayerAvailableCP(player.getUUID());
                var stack = new ItemStack(Items.IRON_SAND_UNIT.get());
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                Items.IRON_SAND_UNIT.get().use(level, player, InteractionHand.MAIN_HAND);
                player.stopUsingItem();
                helper.assertTrue(stored(stack) == 16, "Normal right-use entry fills a held unit");
                Items.IRON_SAND_UNIT.get().use(level, player, InteractionHand.MAIN_HAND);
                helper.assertTrue(stored(stack) == 16, "Repeated right-clicks share the item-type fill interval");
                helper.runAfterDelay(1, () -> {
                    try {
                        close(helper, before - 16, system.getPlayerAvailableCP(player.getUUID()),
                                "Item filling CP remains occupied while SP is empty");
                        helper.assertTrue(data.getMutableCpOccupations().stream().anyMatch(occupation ->
                                        PortableAbilityResources.occupationId(Items.IRON_SAND_UNIT.get()).equals(occupation.getSkillId())),
                                "A real item-owned CP receipt survives ordinary CP reconciliation");
                        verifyFullCharge(helper, player, false, () -> verifyFullCharge(helper, player, true, () -> {
                            level.getServer().getPlayerList().remove(player);
                            helper.succeed();
                        }));
                    } catch (Throwable failure) {
                        level.getServer().getPlayerList().remove(player);
                        throw failure;
                    }
                });
            } catch (Throwable failure) {
                level.getServer().getPlayerList().remove(player);
                throw failure;
            }
        }

        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Portable air and iron-sand MP"); }
    }

    private static void verifyAir(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.AEROMANIP.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.addPlayerSkill(player, Skills.LAMINAR_CUTTER.get().getKeyString());
        system.getAeromanipResourceManager().onPlayerLogin(player);
        resetCp(player);
        var first = filled(Items.COMPRESSED_AIR_CANISTER.get(), 20);
        var second = filled(Items.COMPRESSED_AIR_CANISTER.get(), 30);
        var wrong = filled(Items.IRON_SAND_UNIT.get(), 1000);
        player.getInventory().setItem(2, first);
        player.getInventory().setItem(7, second);
        player.getInventory().setItem(10, wrong);
        system.setPlayerCurrMP(player.getUUID(), 3);
        var air = system.getAeromanipResourceManager();
        close(helper, 53, air.getCurrent(player), "Only matching resource reservoirs contribute");
        close(helper, 128 + 2 * 2048, air.getCapacity(player), "Each carried canister adds exactly 2048 MP capacity");
        helper.assertTrue(air.tryConsume(player, 35), "One payment spans personal MP and multiple canisters");
        close(helper, 0, stored(first), "The earlier backpack slot is drained first");
        close(helper, 18, stored(second), "The next slot pays the remainder");
        close(helper, 1000, stored(wrong), "Air use preserves iron-sand contents");
        float beforeCp = system.getPlayerAvailableCP(player.getUUID());
        helper.assertTrue(!air.tryCast(player, Skills.LAMINAR_CUTTER.get(), 5, 19, 1, null, Skill.NO_STACK_LIMIT),
                "Unaffordable combined payment is rejected");
        close(helper, beforeCp, system.getPlayerAvailableCP(player.getUUID()), "MP failure preserves CP");
        close(helper, 18, stored(second), "MP failure preserves stored air");
        helper.assertTrue(air.tryCast(player, Skills.LAMINAR_CUTTER.get(), 5, 10, 1, null, Skill.NO_STACK_LIMIT),
                "The ordinary cast ledger uses stored air");
        close(helper, 8, stored(second), "Cast debits the item reservoir");
        system.getPlayerData(player.getUUID()).getCpData().setAvailableCP(0, system.getPlayerMaxCP(player.getUUID()));
        helper.assertTrue(!air.tryCast(player, Skills.LAMINAR_CUTTER.get(), 5, 2, 1, null, Skill.NO_STACK_LIMIT),
                "Insufficient CP rejects the cast before paying stored MP");
        close(helper, 8, stored(second), "CP failure preserves the reservoir");
        player.getInventory().setItem(2, ItemStack.EMPTY);
        close(helper, 128 + 2048, air.getCapacity(player), "Removing a canister removes its capacity");
        resetCp(player);
    }

    private static void verifyIronSand(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        player.getInventory().clearContent();
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ELECTROMASTER.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.addPlayerSkill(player, Skills.IRON_SAND_ARSENAL.get().getKeyString());
        system.getIronSandResourceManager().reconcileCapacity(player);
        resetCp(player);
        var first = filled(Items.IRON_SAND_UNIT.get(), 7);
        var second = filled(Items.IRON_SAND_UNIT.get(), 13);
        player.getInventory().setItem(1, first);
        player.getInventory().setItem(8, second);
        system.setPlayerCurrMP(player.getUUID(), 2);
        helper.assertTrue(system.getIronSandResourceManager().tryCast(player, Skills.IRON_SAND_ARSENAL.get(),
                        2, 15, 1, null, Skill.NO_STACK_LIMIT), "Iron-sand casts use the same ordered MP storage");
        close(helper, 0, stored(first), "First iron-sand unit drains completely");
        close(helper, 7, stored(second), "Second unit covers the remaining mass");
        helper.assertTrue(system.getIronSandResourceService().account(player).tryConsume(3),
                "Defense and other account consumers can spend the same reservoir");
        close(helper, 4, stored(second), "Direct account consumers update actual item storage");
        var operations = player.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var serialized = ItemStack.CODEC.encodeStart(operations, second).getOrThrow();
        var restored = ItemStack.CODEC.parse(operations, serialized).getOrThrow();
        close(helper, 4, stored(restored), "Stored MP persists through the vanilla item serialization codec");
        resetCp(player);
    }

    private static void verifyFill(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var air = new ItemStack(Items.COMPRESSED_AIR_CANISTER.get());
        float before = system.getPlayerAvailableCP(player.getUUID());
        helper.assertTrue(PortableAbilityResources.fill(player, air, 16) == 0, "The wrong category cannot fill an air canister");
        close(helper, before, system.getPlayerAvailableCP(player.getUUID()), "Rejected filling preserves CP");
        var unit = filled(Items.IRON_SAND_UNIT.get(), 2044);
        close(helper, 4, PortableAbilityResources.fill(player, unit, 16), "Nearly full units accept only the remaining capacity");
        close(helper, before - 4, system.getPlayerAvailableCP(player.getUUID()), "Filling pays exactly one CP per inserted MP");
        close(helper, 0, PortableAbilityResources.fill(player, unit, 16), "A full unit accepts no more MP");
        close(helper, before - 4, system.getPlayerAvailableCP(player.getUUID()), "A full unit consumes no additional CP");
        unit.set(ItemDataComponents.STORED_MP.get(), Float.NaN);
        close(helper, 0, stored(unit), "Invalid legacy component values are normalized");
        resetCp(player);
    }

    private static void verifyFullCharge(GameTestHelper helper, ServerPlayer player, boolean ironSand, Runnable next) {
        var system = AbilitySystemServer.getSystem(player);
        var item = ironSand ? Items.IRON_SAND_UNIT.get() : Items.COMPRESSED_AIR_CANISTER.get();
        system.setPlayerAbilityCategory(player.getUUID(),
                ironSand ? AbilityCategories.ELECTROMASTER.get() : AbilityCategories.AEROMANIP.get());
        system.setPlayerMaxCP(player.getUUID(), 1000);
        var data = system.getPlayerData(player.getUUID());
        data.getCpData().setCurrSP(data.getCpData().getMaxSP());
        resetCp(player);
        close(helper, 1000, system.getPlayerAvailableCP(player.getUUID()), "The player starts with 1000 CP");
        var stack = new ItemStack(item);
        player.getCooldowns().removeCooldown(player.getCooldowns().getCooldownGroup(stack));
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        item.use(player.level(), player, InteractionHand.MAIN_HAND);
        close(helper, 16, stored(stack), "First use charges immediately");
        int duration = item.getUseDuration(stack, player);
        // The embedded connection has no client to drive the player's item-use ticks.
        for (int elapsed = 20; elapsed <= 320; elapsed += 20) {
            int remaining = duration - elapsed;
            helper.runAfterDelay(elapsed, () -> item.onUseTick(player.level(), player, stack, remaining));
        }
        helper.runAfterDelay(318, () -> checkChargeProgress(helper, player, stack, 1936));
        helper.runAfterDelay(322, () -> {
            try {
                checkChargeProgress(helper, player, stack, 2048);
                helper.assertTrue(!player.isUsingItem(), "A full container stops charging");
                helper.assertTrue(data.getCpData().getCurrSP() < data.getCpData().getMaxSP(),
                        "The hold relies on ordinary CP and SP recovery");
                next.run();
            } catch (Throwable failure) {
                player.level().getServer().getPlayerList().remove(player);
                throw failure;
            }
        });
    }

    private static void checkChargeProgress(GameTestHelper helper, ServerPlayer player, ItemStack stack, float expected) {
        try {
            close(helper, expected, stored(stack), stack.getHoverName().getString() + " timed charge");
        } catch (Throwable failure) {
            player.level().getServer().getPlayerList().remove(player);
            throw failure;
        }
    }

    private static void resetCp(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var data = system.getPlayerData(player.getUUID());
        data.getMutableCpOccupations().clear();
        data.getCpData().setStatus(AbilityData.Status.NORMAL);
        data.getCpData().setAvailableCP(system.getPlayerMaxCP(player.getUUID()), system.getPlayerMaxCP(player.getUUID()));
    }

    private static ItemStack filled(ResourceContainerItem item, float amount) {
        var stack = new ItemStack(item);
        item.receiveResource(stack, amount, false);
        return stack;
    }

    private static float stored(ItemStack stack) { return ((AbilityResourceItem) stack.getItem()).getResourceStored(stack); }
    private static void close(GameTestHelper helper, double expected, double actual, String message) {
        helper.assertTrue(Math.abs(expected - actual) < 1.0e-3, message + " expected=" + expected + " actual=" + actual);
    }
}
