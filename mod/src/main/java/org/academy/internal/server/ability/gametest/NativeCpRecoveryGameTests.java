package org.academy.internal.server.ability.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.SyncTypes;
import org.academy.api.common.data.AbilityData;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.api.common.gametest.GameTestData;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.PlayerCPManager;

import java.util.List;
import java.util.UUID;

@EventBusSubscriber
public final class NativeCpRecoveryGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("native_cp_recovery_function");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        for (var scenario : List.of("unregistered_player", "category_return", "occupation_recovery", "overload_recovery", "missing_category")) {
            var environment = event.registerEnvironment(AcademyCraft.academy("native_cp/" + scenario),
                    new TestEnvironmentDefinition.AllOf(List.of()));
            event.registerTest(AcademyCraft.academy("native_cp_" + scenario), new Instance(GameTestData.of(
                    environment, Identifier.withDefaultNamespace("empty"), 40, 0, true,
                    Rotation.NONE, false, 1, 1, false, 16), scenario));
        }
    }

    private static ServerPlayer createPlayer(GameTestHelper helper, boolean tickBeforeLogin) {
        var profile = new GameProfile(UUID.randomUUID(), "cp-regression");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), profile,
                cookie.clientInformation());
        if (tickBeforeLogin) {
            checkUnregisteredPlayer(helper, player);
            var fake = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "fake-regression"));
            checkUnregisteredPlayer(helper, fake);
        }
        var connection = new Connection(PacketFlow.SERVERBOUND);
        GameTestData.connect(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void checkUnregisteredPlayer(GameTestHelper helper, ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var uuid = player.getUUID();
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Pre(player));
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
        var shield = Skills.LIGHT_SHIELD.get();
        helper.assertTrue(shield.getRuntimeData(player).isEmpty() && !system.isSkillLearned(uuid, shield.getKeyString()),
                "Unregistered players must have no runtime skills");
        helper.assertTrue(PvpSetting.isPvpEnabled(player) && FriendlyFireSetting.isFriendlyFireEnabled(player)
                        && DestroyBlocksSetting.isSkillDestroyBlocksEnabled(player, shield)
                        && AbilitySystemServer.getSPReductionRate(player) == 1.0f,
                "Unregistered players must use attachment defaults");
        helper.assertTrue(system.findPlayerData(uuid).isEmpty(), "Player events must not create saved data");
    }

    private static PlayerCPManager manager() {
        return (PlayerCPManager) AbilitySystemServer.SubsystemRegistry.getHandler(SyncTypes.CP_DATA).orElseThrow();
    }

    private static void runScenario(GameTestHelper helper, String scenario) {
        var player = createPlayer(helper, scenario.equals("unregistered_player"));
        try {
            var system = AbilitySystemServer.getSystem(player);
            var uuid = player.getUUID();
            if (scenario.equals("unregistered_player")) {
                var skills = system.getPlayerData(uuid).getMutableSkillDataMap();
                var shield = Skills.LIGHT_SHIELD.get();
                skills.put("academy:electron_barrier", shield.createData());
                NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
                helper.assertTrue(!skills.containsKey("academy:electron_barrier") && shield.getRuntimeData(player).isPresent(),
                        "Legacy skills must still migrate after login");
                helper.succeed();
                return;
            }
            system.setPlayerAbilityCategory(uuid, AbilityCategories.ELECTROMASTER.get());
            system.setPlayerLevel(uuid, 5);
            var data = system.getPlayerData(uuid);
            data.setAcademyMaxCp(600);
            data.setAppliedCommonSkillMaxCpBonus(500);
            data.getCpData().setMaxCP(600);
            data.getCpData().setAvailableCP(600);
            if (scenario.equals("missing_category")) {
                system.onPlayerLogout(player);
                data.setAbilityCategory("removed_addon:category");
                data.getCpData().setAbilityExp(31.5f);
                data.getMutableCpOccupations().add(new AbilityData.CpOccupationData(
                        50, 999, "removed_addon:skill", true));
                system.onPlayerLogin(player);
                manager().tick(player);
                system.replacePlayerAbilityCategory(uuid, AbilityCategories.TELEPORT.get());
                system.setPlayerLevel(uuid, 0);
                helper.assertTrue("removed_addon:category".equals(data.getAbilityCategory())
                                && system.getPlayerLevel(uuid) == 5 && system.getPlayerAbilityExp(uuid) == 31.5f,
                        "Missing category must preserve level and progress across login and replacement");
                helper.assertTrue(data.getCpData().getMaxCP() == 600 && data.getCpOccupations().size() == 1,
                        "Missing category must preserve resource capacity and debt");
            } else if (scenario.equals("category_return")) {
                system.setPlayerAbilityCategory(uuid, AbilityCategories.TELEPORT.get());
                data.getCpData().setMaxCP(400);
                data.getCpData().setAvailableCP(350);
                data.getMutableCpOccupations().add(new AbilityData.CpOccupationData(
                        50, 999, "removed_addon:skill", true));
                system.setPlayerAbilityCategory(uuid, AbilityCategories.ELECTROMASTER.get());
                helper.assertTrue(system.getPlayerMaxCP(uuid) == 600,
                        "Returning to a built-in category must recover the persisted maximum");
                helper.assertTrue(system.getPlayerAvailableCP(uuid) == 600 && data.getCpOccupations().isEmpty(),
                        "Category switching must release old occupations and refill the repaired maximum");
            } else {
                var cp = data.getCpData();
                cp.setStatus(AbilityData.Status.NORMAL);
                cp.setAvailableCP(500);
                cp.setCurrSP(1000);
                var occupations = data.getMutableCpOccupations();
                occupations.clear();
                if (scenario.equals("occupation_recovery")) {
                    var valid = new AbilityData.CpOccupationData(20, 1, Skills.ARC_GENERATE.get().getKeyString(), false);
                    occupations.add(valid);
                    occupations.add(new AbilityData.CpOccupationData(30, 0, "removed_addon:skill", true));
                    occupations.add(new AbilityData.CpOccupationData(50, 100,
                            Skills.VECTOR_REFLECTION.get().getKeyString(), false));
                    cp.setCurrMP(25);
                    manager().tick(player);
                    helper.assertTrue(occupations.size() == 1 && occupations.getFirst() == valid,
                            "Tick must remove foreign debt while retaining the current category's timed occupation");
                    helper.assertTrue(cp.getAvailableCP() == 580, "Only invalid occupations should be refunded immediately");
                    for (var tick = 1; tick < 20; tick++) manager().tick(player);
                    helper.assertTrue(occupations.isEmpty() && cp.getAvailableCP() == 600,
                            "Native timed recovery must complete even when an addon vetoes processOccupations");
                    helper.assertTrue(cp.getCurrSP() == 998, "Valid recovery must still pay the normal SP cost");
                } else {
                    cp.setAvailableCP(0);
                    cp.setStatus(AbilityData.Status.OVERLOAD);
                    cp.setStateTimer(1);
                    occupations.add(new AbilityData.CpOccupationData(600, 100,
                            Skills.ARC_GENERATE.get().getKeyString(), false));
                    manager().tick(player);
                    helper.assertTrue(cp.getStatus() == AbilityData.Status.NORMAL && cp.getAvailableCP() == 600,
                            "Native overload recovery must restore CP even when an addon vetoes tickOverload");
                    helper.assertTrue(occupations.isEmpty(), "Overload recovery must release its occupations");
                }
            }
            helper.succeed();
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                TestData.CODEC.forGetter(Instance::info),
                Codec.STRING.fieldOf("scenario").forGetter(value -> value.scenario)
        ).apply(instance, Instance::new));
        private final String scenario;

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info, String scenario) {
            super(info);
            this.scenario = scenario;
        }

        @Override
        public void run(GameTestHelper helper) {
            runScenario(helper, scenario);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Native CP recovery regression");
        }
    }
}
