package org.academy.internal.server.misaka.gametest;

import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.AcademyCraft;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.common.misaka.MisakaEquipmentSlots;
import org.academy.api.server.ability.EquipmentEffects;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.item.MisakaEquipmentItem;
import org.academy.internal.server.misaka.MisakaDevicePresence;
import org.academy.internal.server.misaka.ServerMisakaComputeAccess;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("academy")
public final class MisakaEquipmentGameTests {
    private static final ResourceLocation TYPE = AcademyCraft.academy("misaka_equipment_function");

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(MisakaEquipmentGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(TYPE);
        event.registerTest(AcademyCraft.academy("misaka_equipment"), new Instance(GameTestData.of(environment, ResourceLocation.withDefaultNamespace("empty"), 100, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    public static final class Instance extends GameTestData.Instance {

        public Instance(GameTestData data) {
            super(data);
        }

        @Override
        public void run(GameTestHelper helper) {
            var level = helper.getLevel();
            var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "gear-runtime"));
            player.setGameMode(GameType.SURVIVAL);
            var ability = level.getServer().getAcademyCraftServer().getAbilitySystemServer();
            ability.onPlayerLogin(player);
            var access = ServerMisakaComputeAccess.INSTANCE;
            var heldElectrode = new ItemStack(Items.CALCULATION_ASSIST_ELECTRODE.get());
            var bandage = new ItemStack(Items.CLOCKWORK_BANDAGE.get());
            Items.CALCULATION_ASSIST_ELECTRODE.get().receiveEnergy(heldElectrode, 1000, false);
            Items.CLOCKWORK_BANDAGE.get().receiveEnergy(bandage, 1000, false);
            player.setItemSlot(EquipmentSlot.MAINHAND, heldElectrode);
            Items.CALCULATION_ASSIST_ELECTRODE.get().use(level, player, InteractionHand.MAIN_HAND);
            helper.assertTrue(player.getItemBySlot(EquipmentSlot.HEAD).is(Items.CALCULATION_ASSIST_ELECTRODE.get()),
                    "The normal use entry point equips the electrode in its vanilla armor slot");
            var electrode = player.getItemBySlot(EquipmentSlot.HEAD);
            player.setItemSlot(EquipmentSlot.LEGS, bandage);
            player.getInventory().setItem(20, electrode.copy());
            helper.assertTrue(MisakaDevicePresence.presentDevices(player).size() == 2,
                    "Vanilla armor contributes one presence per kind, inventory duplicates do not");
            access.setDeviceAllocations(player, Map.of(MisakaEquipmentItem.Kind.ELECTRODE.id, 50,
                    MisakaEquipmentItem.Kind.BANDAGE.id, 50));
            Runnable settleFundedTick = () -> {
                access.setPlayerBudget(player.getUUID(), 1000);
                access.reopenWindow(player);
                access.tickPlayer(player);
            };
            helper.runAfterDelay(1, () -> {
                settleFundedTick.run();
                helper.assertTrue(Items.CALCULATION_ASSIST_ELECTRODE.get().getEnergyStored(electrode) == 1000,
                        "Disabled equipment does not spend electricity");
                MisakaEquipmentItem.setEnabled(electrode, true);
                MisakaEquipmentItem.setEnabled(bandage, true);
                helper.runAfterDelay(1, () -> {
                    float baseline = ability.getPlayerMaxCP(player.getUUID());
                    double speed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
                    settleFundedTick.run();
                    helper.assertTrue(ability.getPlayerMaxCP(player.getUUID()) > baseline + 100,
                            "Final grants expand CP capacity from both devices");
                    helper.assertTrue(player.getAttributeValue(PlayerAttributes.MUSCLE_STRENGTH) > 0
                                    && player.getAttributeValue(Attributes.MOVEMENT_SPEED) > speed,
                            "Bandage feeds the existing P.R.O.P.S physical-effect pipeline");
                    helper.assertTrue(Items.CALCULATION_ASSIST_ELECTRODE.get().getEnergyStored(electrode) == 980
                                    && Items.CLOCKWORK_BANDAGE.get().getEnergyStored(bandage) == 970,
                            "Exactly one operating energy payment is made per active device");
                    access.tickPlayer(player);
                    helper.assertTrue(Items.CALCULATION_ASSIST_ELECTRODE.get().getEnergyStored(electrode) == 980,
                            "Repeated settlement within a server tick cannot duplicate energy costs");
                    Items.CALCULATION_ASSIST_ELECTRODE.get().extractEnergy(electrode, 120_000, false);
                    player.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
                    helper.runAfterDelay(1, () -> {
                        settleFundedTick.run();
                        helper.assertTrue(ability.getPlayerMaxCP(player.getUUID()) == baseline,
                                "Empty battery and unequipping remove only equipment CP capacity");
                        helper.assertTrue(player.getAttributeValue(PlayerAttributes.MUSCLE_STRENGTH) == 0
                                        && player.getAttributeValue(Attributes.MOVEMENT_SPEED) == speed,
                                "Physical modifiers are removed without changing natural stats");
                        helper.assertTrue(MisakaEquipmentSlots.equipped(player, MisakaEquipmentItem.Kind.BANDAGE).isEmpty(),
                                "Inventory storage is not an equipped slot");
                        verifyOccupiedCp(helper, player);
                        ability.onPlayerLogout(player);
                        helper.succeed();
                    });
                });
            });
        }

        private static void verifyOccupiedCp(GameTestHelper helper, ServerPlayer player) {
            var ability = player.serverLevel().getServer().getAcademyCraftServer().getAbilitySystemServer();
            var source = AcademyCraft.academy("equipment_test");
            float base = ability.getPlayerMaxCP(player.getUUID());
            EquipmentEffects.setCpCapacity(player, source, 200);
            var data = ability.getPlayerData(player.getUUID());
            data.getMutableCpOccupations().add(new AbilityData.CpOccupationData(140, 20, "academy:test", false));
            data.getCpData().setAvailableCP(base + 200 - 140, base + 200);
            EquipmentEffects.setCpCapacity(player, source, 0);
            EquipmentEffects.setCpCapacity(player, source, 200);
            helper.assertTrue(ability.getPlayerAvailableCP(player.getUUID()) <= base + 200 - 140,
                    "Switching capacity off and on preserves occupied CP without minting free CP");
            helper.assertTrue(data.getMutableCpOccupations().size() == 1,
                    "Withdrawing capacity retains existing occupations");
            EquipmentEffects.setCpCapacity(player, source, 0);
            data.getMutableCpOccupations().clear();
            data.getCpData().setStatus(AbilityData.Status.NORMAL);
            data.getCpData().setAvailableCP(base, base);
            var otherSource = AcademyCraft.academy("other_equipment_test");
            EquipmentEffects.setCpCapacity(player, source, 200);
            data.getMutableCpOccupations().add(new AbilityData.CpOccupationData(140, 20, "academy:test", false));
            data.getCpData().setAvailableCP(base + 200 - 140, base + 200);
            EquipmentEffects.setCpCapacities(player, Map.of(source, 0f, otherSource, 200f));
            helper.assertTrue(data.getCpData().getStatus() == AbilityData.Status.NORMAL,
                    "Redistributing equal capacity between sources never causes an intermediate overload");
            EquipmentEffects.setCpCapacity(player, otherSource, 0);
            data.getMutableCpOccupations().clear();
        }

    }
}
