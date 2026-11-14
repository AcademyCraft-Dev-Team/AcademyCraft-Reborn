package org.academy.internal.server.misaka.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.wireless.EquipmentEnergy;
import org.academy.api.server.wireless.SatelliteEnergyService;
import org.academy.internal.common.misaka.MisakaNetworkPermission;
import org.academy.internal.common.world.item.AbilityControlTabletItem;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.Blocks;
import org.academy.internal.common.world.level.block.entity.EnergyLaserTowerBlockEntity;
import org.academy.internal.server.world.level.storage.MisakaNetworkGovernance;
import org.academy.internal.server.world.level.storage.MisakaRelayEntry;
import org.academy.internal.server.world.level.storage.MisakaRelayRegistry;

import java.util.List;
import java.util.UUID;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class SatelliteEnergyGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("satellite_energy_function");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("satellite_energy"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 100, 0, true,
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
            var receiver = FakePlayerFactory.get(nether, new GameProfile(UUID.randomUUID(), "energy-remote"));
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
                item.setStoredEnergy(tablet, item.getMaxEnergyStored(tablet) - 7);
                item.setStoredEnergy(second, item.getMaxEnergyStored(second));
                int before = fixture.tower().getEnergyStored();
                helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 7,
                        "Partially full equipment requests only its remaining capacity");
                helper.assertTrue(before - fixture.tower().getEnergyStored() == 7, "Only inserted energy is deducted");
                item.setStoredEnergy(tablet, 0);
                var governance = MisakaNetworkGovernance.get(server);
                governance.revoke(fixture.network(), receiver.getUUID(), MisakaNetworkPermission.ENERGY_USE);
                var preferences = org.academy.internal.server.world.level.storage.MisakaEquipmentChargingData.get(server);
                preferences.configure(receiver.getUUID(), fixture.network(), true);
                org.academy.internal.server.misaka.MisakaEquipmentCharging.configure(receiver, fixture.network(), false);
                helper.assertTrue(!preferences.settings(receiver.getUUID()).enabled(),
                        "A player can disable charging after energy permission has been revoked");
                governance.grant(fixture.network(), receiver.getUUID(), receiver.getGameProfile().name(), MisakaNetworkPermission.ACCESS);
                before = fixture.tower().getEnergyStored();
                helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 0,
                        "Compute access does not permit energy withdrawal after revocation");
                helper.assertTrue(fixture.tower().getEnergyStored() == before, "Unauthorized requests do not drain the tower");
                governance.grant(fixture.network(), receiver.getUUID(), receiver.getGameProfile().name(), MisakaNetworkPermission.ENERGY_USE);
                var entry = MisakaRelayRegistry.get(server).get(fixture.satellite());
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
                    helper.assertTrue(SatelliteEnergyService.chargeEquipment(receiver, receiver, fixture.network(), 1000) == 0,
                            "Removed source towers cannot route energy");
                    helper.succeed();
                });
            });
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Satellite energy routing and equipment charging");
        }
    }

    public static int stored(ItemStack stack) {
        return ((AbilityControlTabletItem) stack.getItem()).getEnergyStored(stack);
    }
}
