package org.academy.internal.server.misaka.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.energy.ItemAccessEnergyHandler;
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.academy.AcademyCraft;
import org.academy.api.server.wireless.EquipmentEnergy;
import org.academy.api.server.wireless.SatelliteEnergyService;
import org.academy.internal.common.misaka.MisakaNetworkPermission;
import org.academy.internal.common.world.item.AbilityControlTabletItem;
import org.academy.internal.common.world.item.ItemDataComponents;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.entity.EnergyLaserTowerBlockEntity;
import org.academy.internal.common.world.level.block.entity.SolarGenBlockEntity;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity.FaceMode;
import org.academy.internal.server.misaka.MisakaEquipmentCharging;
import org.academy.internal.server.misaka.MisakaOrbitalStrikeSupport;
import org.academy.internal.server.world.level.storage.MisakaEquipmentChargingData;
import org.academy.internal.server.world.level.storage.MisakaNetworkGovernance;
import org.academy.internal.server.world.level.storage.MisakaRelayEntry;
import org.academy.internal.server.world.level.storage.MisakaRelayRegistry;
import org.academy.internal.server.world.level.storage.WirelessNetworkData;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class SatelliteEnergyGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("satellite_energy_function");
    private static final Map<BlockEntity, SimpleEnergyHandler> FE_RECEIVERS = new WeakHashMap<>();

    @SubscribeEvent
    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.Energy.ITEM,
                (_, access) -> new ItemAccessEnergyHandler(access, ItemDataComponents.ENERGY.get(), 150, 150, 150),
                net.minecraft.world.item.Items.SNOWBALL);
        event.registerBlock(Capabilities.Energy.BLOCK, (level, pos, state, furnace, side) ->
                        furnace != null && side == Direction.WEST
                                ? FE_RECEIVERS.computeIfAbsent(furnace, key -> new SimpleEnergyHandler(4000)) : null,
                net.minecraft.world.level.block.Blocks.FURNACE);
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("satellite_energy"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 200, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    public record Fixture(UUID network, UUID satellite, ServerLevel sourceLevel,
                          EnergyLaserTowerBlockEntity tower) {
        public void feed() {
            EnergyLaserTowerBlockEntity.tick(sourceLevel, tower.getBlockPos(), tower.getBlockState(), tower);
            MisakaRelayRegistry.get(sourceLevel.getServer()).endTick(sourceLevel.getServer());
        }
    }

    public static Fixture prepare(ServerLevel sourceLevel, BlockPos position, ServerPlayer receiver) {
        sourceLevel.setBlockAndUpdate(position, Blocks.ENERGY_LASER_TOWER.get().defaultBlockState());
        var tower = (EnergyLaserTowerBlockEntity) sourceLevel.getBlockEntity(position);
        if (tower == null || !tower.hasClearSky()) throw new IllegalStateException("Fixture requires a loaded open-sky tower");
        var network = UUID.randomUUID();
        var satellite = UUID.randomUUID();
        var entry = new MisakaRelayEntry(satellite, network, sourceLevel.dimension(), false,
                position, sourceLevel.dimension(), position.offset(2, 0, 0), null, MisakaRelayEntry.Phase.ORBIT);
        MisakaRelayRegistry.get(sourceLevel.getServer()).testingPutOrbit(entry);
        MisakaNetworkGovernance.get(sourceLevel.getServer()).grant(network, receiver.getUUID(),
                receiver.getGameProfile().name(), MisakaNetworkPermission.ENERGY_USE);
        tower.setEnergyStored(200_000);
        return new Fixture(network, satellite, sourceLevel, tower);
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) {
            super(data);
        }

        @Override
        public void run(GameTestHelper helper) {
            var sourceLevel = helper.getLevel();
            var server = sourceLevel.getServer();
            var nether = server.getLevel(Level.NETHER);
            helper.assertTrue(nether != null, "The remote receiver uses the real Nether dimension");
            var receiver = FakePlayerFactory.get(Objects.requireNonNull(nether), new GameProfile(UUID.randomUUID(), "energy-remote"));
            receiver.snapTo(1_000_000, 100, -1_000_000, 0, 0);
            var tablet = new ItemStack(Items.ABILITY_CONTROL_TABLET.get());
            var second = new ItemStack(Items.ABILITY_CONTROL_TABLET.get());
            receiver.setItemSlot(EquipmentSlot.HEAD, tablet);
            receiver.getInventory().setItem(20, second);
            var fixture = prepare(sourceLevel, helper.absolutePos(new BlockPos(2, 3, 2)), receiver);
            int start = fixture.tower().getEnergyStored();
            fixture.feed();
            int maintenance = start - fixture.tower().getEnergyStored();
            helper.assertTrue(maintenance > 0, "Satellite maintenance is charged first");
            helper.assertTrue(EquipmentEnergy.snapshot(receiver).size() == 2, "Equipment slots are not counted twice");
            int first = SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 600);
            int repeat = SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 600);
            helper.assertTrue(first == 600 && repeat == 400, "Repeated calls share one player receive limit");
            helper.assertTrue(stored(tablet) + stored(second) == 1000, "Two real item components receive exactly the paid energy");
            helper.assertTrue(stored(tablet) > 0 && stored(second) > 0, "Armor and inventory both charge");
            helper.assertTrue(start - fixture.tower().getEnergyStored() == maintenance + 1000,
                    "Cross-dimension charging conserves energy after maintenance");
            int shared = 1000;
            for (int index = 0; index < 5; index++) {
                var other = FakePlayerFactory.get(nether, new GameProfile(UUID.randomUUID(), "energy-peer" + index));
                other.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ABILITY_CONTROL_TABLET.get()));
                MisakaNetworkGovernance.get(server).grant(fixture.network(), other.getUUID(),
                        other.getGameProfile().name(), MisakaNetworkPermission.ENERGY_USE);
                shared += SatelliteEnergyService.chargeEquipment(other, other, fixture.network(), 1000);
            }
            helper.assertTrue(shared == 4000, "All receivers share the satellite's output cap");
            helper.runAfterDelay(2, () -> {
                fixture.tower().setEnergyStored(200_000);
                fixture.feed();
                var item = (AbilityControlTabletItem) tablet.getItem();
                AbilityControlTabletItem.setStoredEnergy(tablet, item.getMaxEnergyStored(tablet) - 7);
                AbilityControlTabletItem.setStoredEnergy(second, item.getMaxEnergyStored(second));
                int before = fixture.tower().getEnergyStored();
                helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 7,
                        "Partially full equipment requests only its remaining capacity");
                helper.assertTrue(before - fixture.tower().getEnergyStored() == 7, "Only inserted energy is deducted");
                receiver.getInventory().setItem(21, new ItemStack(net.minecraft.world.item.Items.SNOWBALL, 2));
                before = fixture.tower().getEnergyStored();
                helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 300,
                        "A stack exposing only FE can receive paid satellite energy");
                var chargedStack = receiver.getInventory().getItem(21);
                var fe = ItemAccess.forStack(chargedStack).getCapability(Capabilities.Energy.ITEM);
                helper.assertTrue(chargedStack.getCount() == 2 && fe != null && fe.getAmountAsInt() == 300
                                && before - fixture.tower().getEnergyStored() == 300,
                        "FE is written back to the inventory slot without losing items or energy");
                receiver.getInventory().setItem(21, ItemStack.EMPTY);
                AbilityControlTabletItem.setStoredEnergy(tablet, 0);
                var governance = MisakaNetworkGovernance.get(server);
                governance.revoke(fixture.network(), receiver.getUUID(), MisakaNetworkPermission.ENERGY_USE);
                var preferences = MisakaEquipmentChargingData.get(server);
                preferences.configure(receiver.getUUID(), fixture.network(), true);
                MisakaEquipmentCharging.configure(receiver, fixture.network(), false);
                helper.assertTrue(!preferences.settings(receiver.getUUID()).enabled(),
                        "A player can disable charging after energy permission has been revoked");
                governance.grant(fixture.network(), receiver.getUUID(), receiver.getGameProfile().name(), MisakaNetworkPermission.ACCESS);
                before = fixture.tower().getEnergyStored();
                helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 0,
                        "Compute access does not permit energy withdrawal after revocation");
                helper.assertTrue(fixture.tower().getEnergyStored() == before, "Unauthorized requests do not drain the tower");
                governance.grant(fixture.network(), receiver.getUUID(), receiver.getGameProfile().name(), MisakaNetworkPermission.ENERGY_USE);
                var entry = MisakaRelayRegistry.get(server).get(fixture.satellite());
                if (entry == null) throw helper.assertionException(Component.literal("Fixture satellite was not registered"));
                entry.phase = MisakaRelayEntry.Phase.LAUNCHING;
                helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 0,
                        "Launching satellites cannot route energy");
                entry.phase = MisakaRelayEntry.Phase.CRASHING;
                helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 0,
                        "Crashing satellites cannot route energy");
                entry.phase = MisakaRelayEntry.Phase.ORBIT;
                fixture.tower().setEnergyStored(0);
                helper.runAfterDelay(2, () -> {
                    fixture.feed();
                    helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 0,
                            "Unpowered satellites cannot use remembered powered state");
                    helper.assertTrue(stored(tablet) == 0, "Power loss leaves the equipment battery unchanged");
                    sourceLevel.removeBlock(fixture.tower().getBlockPos(), false);
                    helper.assertTrue(!entry.laserBound, "Replacing the tower clears its binding immediately");
                    helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 0,
                            "Removed source towers cannot route energy");
                    verifyWirelessFe(helper);
                    verifyUnloadedTower(helper, receiver);
                });
            });
        }

        @Override
        public @NonNull MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected @NonNull MutableComponent typeDescription() {
            return Component.literal("Satellite energy routing and equipment charging");
        }
    }

    private static void verifyWirelessFe(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(5, 3, 2));
        level.setBlockAndUpdate(pos, Blocks.WIRELESS_NODE.get().defaultBlockState());
        level.setBlockAndUpdate(pos.east(), net.minecraft.world.level.block.Blocks.FURNACE.defaultBlockState());
        var node = (WirelessNodeBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
        node.setEnergyStored(30_000);
        var top = level.getCapability(Capabilities.Energy.BLOCK, pos, Direction.UP);
        var bottom = level.getCapability(Capabilities.Energy.BLOCK, pos, Direction.DOWN);
        if (top == null || bottom == null) {
            throw helper.assertionException(Component.literal("Default node faces expose FE output"));
        }
        try (var transaction = Transaction.openRoot()) {
            helper.assertTrue(top.extract(20_000, transaction) == 20_000, "Pipes can extract through a face");
        }
        helper.assertTrue(node.getEnergyStored() == 30_000, "Aborted pipe extraction restores energy");
        try (var transaction = Transaction.openRoot()) {
            helper.assertTrue(top.extract(6000, transaction) == 6000, "Aborted extraction also restores the output budget");
            transaction.commit();
        }
        node.serverTick(level, pos);
        var receiver = level.getCapability(Capabilities.Energy.BLOCK, pos.east(), Direction.WEST);
        helper.assertTrue(receiver != null && receiver.getAmountAsInt() == 4000,
                "The node pushes FE through the adjacent receiver's touching face");
        try (var transaction = Transaction.openRoot()) {
            helper.assertTrue(bottom.extract(20_000, transaction) == 10_000, "Push and pull share one per-tick cap");
            transaction.commit();
        }
        helper.assertTrue(node.getEnergyStored() == 10_000, "All committed FE output is deducted exactly once");
        node.setFaceMode(Direction.UP, FaceMode.INPUT);
        node.setFaceMode(Direction.DOWN, FaceMode.INPUT);
        node.setEnergyStored(node.getMaxEnergyStorage() - 123);
        try (var transaction = Transaction.openRoot()) {
            helper.assertTrue(top.insert(20_000, transaction) == 123, "Insertion respects capacity");
        }
        helper.assertTrue(node.getEnergyStored() == node.getMaxEnergyStorage() - 123, "Abort restores energy");
        node.setEnergyStored(10_000);
        try (var transaction = Transaction.openRoot()) {
            helper.assertTrue(top.insert(12_000, transaction) == 12_000, "Aborted input restores its budget");
            helper.assertTrue(bottom.insert(12_000, transaction) == 8000, "All inputs share the same limit");
            transaction.commit();
        }
        helper.assertTrue(node.getEnergyStored() == 30_000, "Input and output are independent");
        long now = level.getGameTime() + 1;
        helper.assertTrue(node.inputRate.total(now) == 20_000 && node.outputRate.total(now) == 20_000,
                "Only committed transfers count, including simultaneous input and output");
        node.setFaceMode(Direction.DOWN, FaceMode.DISABLED);
        helper.assertTrue(level.getCapability(Capabilities.Energy.BLOCK, pos, Direction.DOWN) == null,
                "Disabled faces withdraw their capability");
        var saved = node.saveWithoutMetadata(level.registryAccess());
        var restored = new WirelessNodeBlockEntity(pos, node.getBlockState());
        restored.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
        helper.assertTrue(restored.faceMode(Direction.UP) == FaceMode.INPUT
                        && restored.faceMode(Direction.DOWN) == FaceMode.DISABLED
                        && restored.faceMode(Direction.EAST) == FaceMode.OUTPUT,
                "All three face modes survive reload");
        helper.assertTrue(restored.inputRate.total(now) == 0 && restored.outputRate.total(now) == 0,
                "Restoring stored energy is not a transfer");
        verifyAdjacentNodes(helper, pos.south(2));
        verifyGeothermalCharging(helper, pos.south(4));
    }

    private static void verifyAdjacentNodes(GameTestHelper helper, BlockPos pos) {
        var level = helper.getLevel();
        level.setBlockAndUpdate(pos, Blocks.WIRELESS_NODE.get().defaultBlockState());
        level.setBlockAndUpdate(pos.east(), Blocks.WIRELESS_NODE.get().defaultBlockState());
        var source = (WirelessNodeBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
        var target = (WirelessNodeBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos.east()));
        source.setEnergyStored(800);
        target.setEnergyStored(0);
        source.serverTick(level, pos);
        helper.assertTrue(target.getEnergyStored() == 0, "Default output faces cannot feed each other");
        target.setFaceMode(Direction.WEST, FaceMode.INPUT);
        source.serverTick(level, pos);
        target.serverTick(level, pos.east());
        helper.assertTrue(source.getEnergyStored() == 0 && target.getEnergyStored() == 800,
                "An adjacent input receives power and cannot push it back");
    }

    private static void verifyGeothermalCharging(GameTestHelper helper, BlockPos pos) {
        var level = helper.getLevel();
        var source = pos.west();
        level.setBlockAndUpdate(pos, Blocks.WIRELESS_NODE.get().defaultBlockState());
        level.setBlockAndUpdate(source, Blocks.GEOTHERMAL_GEN.get().defaultBlockState());
        level.setBlockAndUpdate(source.above(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var node = (WirelessNodeBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
        var generator = (SolarGenBlockEntity) Objects.requireNonNull(level.getBlockEntity(source));
        node.setEnergyStored(0);
        generator.setConnectedNodePosition(pos);
        var network = WirelessNetworkData.get(level);
        network.ensureNodeRegistered(pos);
        helper.assertTrue(network.connectUserToNode(pos, source), "Connect geothermal generator to empty node");
        level.setBlockAndUpdate(source.below(), net.minecraft.world.level.block.Blocks.MAGMA_BLOCK.defaultBlockState());
        SolarGenBlockEntity.tick(level, source, generator.getBlockState(), generator);
        node.serverTick(level, pos);
        helper.assertTrue(node.getEnergyStored() == 128 && generator.getEnergyStored() == 0, "Magma powers a covered generator");
        level.setBlockAndUpdate(source.below(), net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState());
        SolarGenBlockEntity.tick(level, source, generator.getBlockState(), generator);
        node.serverTick(level, pos);
        helper.assertTrue(node.getEnergyStored() == 384, "Lava source adds 256 E");
        long now = level.getGameTime() + 1;
        helper.assertTrue(generator.generation.total(now) == 384 && node.inputRate.total(now) == 384,
                "Generation is measured before wireless delivery");
        level.setBlockAndUpdate(source.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        SolarGenBlockEntity.tick(level, source, generator.getBlockState(), generator);
        helper.assertTrue(generator.getEnergyStored() == 0, "No generation after heat is removed");
        for (int slot = 0; slot < 2; slot++) {
            node.setEnergyStored(384);
            node.setItem(slot, new ItemStack(Items.ABILITY_CONTROL_TABLET.get()));
            node.serverTick(level, pos);
            helper.assertTrue(stored(node.getItem(slot)) == 384 && node.getEnergyStored() == 0,
                    "Charge tablet from stored node energy in slot " + slot);
            node.removeItemNoUpdate(slot);
        }
        helper.assertTrue(node.outputRate.total(now) == 768, "Both item slots count as output");
    }

    private static void verifyUnloadedTower(GameTestHelper helper, ServerPlayer receiver) {
        var level = helper.getLevel();
        var server = level.getServer();
        var registry = MisakaRelayRegistry.get(server);
        var pos = new BlockPos(100_000, 80, 100_000);
        var fixture = prepare(level, pos, receiver);
        fixture.feed();
        var entry = registry.get(fixture.satellite());
        if (entry == null) throw helper.assertionException(Component.literal("Fixture satellite was not registered"));
        helper.assertTrue(registry.isReceivingLivePower(entry.satelliteId), "The tower paid a real maintenance pulse");
        entry.unpoweredTicks = server.getAcademyCraftServer().getGenericConfig().misakaRelayCrashTicks - 1;
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(
                level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null,
                "The distant tower chunk should unload")).thenExecute(() -> {
                    registry.endTick(server);
                    helper.assertTrue(entry.phase == MisakaRelayEntry.Phase.ORBIT && entry.powered,
                            "An unloaded, previously powered tower keeps its satellite in orbit");
                    helper.assertTrue(!registry.isReceivingLivePower(entry.satelliteId)
                                    && MisakaOrbitalStrikeSupport.validateBegin(server, entry.satelliteId, null)
                                    == MisakaOrbitalStrikeSupport.BeginResult.NO_POWER,
                            "Unloaded maintenance has no live output");
                    helper.assertTrue(!SatelliteEnergyService.hasOnlineSource(receiver, fixture.network()),
                            "Unloaded maintenance is not a free FE source");
                    helper.assertTrue(level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null,
                            "Maintenance never reloads the tower chunk");
                }).thenSucceed();
    }

    public static int stored(ItemStack stack) {
        return ((AbilityControlTabletItem) stack.getItem()).getEnergyStored(stack);
    }
}
