package org.academy.internal.common.ability.accelerator.skills.lv5.wing;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.channel.embedded.EmbeddedChannel;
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
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.flight.WingControlIntent;
import org.academy.internal.common.ability.accelerator.flight.WingFlightMotion;
import org.academy.internal.common.ability.accelerator.flight.WingFlightRuntime;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.server.ability.AbilitySystemServer;

import java.util.List;
import java.util.UUID;

/**
 * Live server motion regression: packet aggregation must preserve every former directional push.
 */
@EventBusSubscriber
public final class WingFlightNetworkGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("wing_network_function");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("wing_network"), new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("wing_network_motion"), new Instance(GameTestData.of(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16), "motion"));
        event.registerTest(AcademyCraft.academy("wing_maintenance_exchange"), new Instance(GameTestData.of(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16), "exchange"));
    }

    private static void runScenario(GameTestHelper helper, String scenario) {
        var profile = new GameProfile(UUID.randomUUID(), "wing-network");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var players = helper.getLevel().getServer().getPlayerList();
        players.placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        try {
            var system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(player.getUUID(), 5);
            if (scenario.equals("exchange")) {
                verifyExchange(helper, player, system);
                helper.succeed();
                return;
            }
            var skill = Skills.BLACK_WING.get();
            system.addPlayerSkill(player, skill.getKeyString());
            var data = system.getPlayerData(player.getUUID());
            data.setAcademyMaxCp(1_000_000);
            data.getCpData().setMaxCP(1_000_000);
            data.getCpData().setAvailableCP(1_000_000);
            if (!skill.isEnabled(player)) skill.toggle(player);
            for (var buttons : new int[]{0, 1, 2, 4, 8, 5, 9, 6, 10, 16}) {
                var input = new WingControlIntent(buttons, 123, 0);
                var initial = new Vec3(.3, .1, -.7);
                player.setDeltaMovement(initial);
                WingFlightRuntime.clear(player, skill);
                for (var packet = 0; packet < 100; packet++) {
                    WingFlightRuntime.accept(player, skill, input);
                }
                helper.assertTrue(player.getDeltaMovement().equals(initial), "Packets must not apply movement");
                player.tickCount++;
                WingFlightRuntime.tick(player, skill);
                var once = player.getDeltaMovement();
                WingFlightRuntime.tick(player, skill);
                helper.assertTrue(once.equals(player.getDeltaMovement()), "Duplicate tick must not apply another thrust");
                var expected = WingFlightMotion.step(
                        initial.multiply(.91, .98, .91), input, 0, 1, 1);
                helper.assertTrue(expected.distanceToSqr(player.getDeltaMovement()) < 1e-16,
                        "A stalled server must consume the newest input only once");
                WingFlightRuntime.accept(
                        player, skill, new WingControlIntent(0, 0, 0, 0));
                player.tickCount++;
                WingFlightRuntime.tick(player, skill);
                helper.assertTrue(player.getDeltaMovement().equals(Vec3.ZERO), "Zero momentum must stop immediately");
            }
            helper.succeed();
        } finally {
            players.remove(player);
        }
    }

    private static void verifyExchange(GameTestHelper helper, ServerPlayer player, AbilitySystemServer system) {
        var uuid = player.getUUID();
        var data = system.getPlayerData(uuid);
        var black = Skills.BLACK_WING.get();
        var white = Skills.WHITE_WING.get();
        var platinum = Skills.PLATINUM_WING.get();
        var abyss = Skills.CROSSING_THE_ABYSS.get();
        for (var skill : List.of(black, white, platinum, abyss)) system.addPlayerSkill(player, skill.getKeyString());
        data.setAcademyMaxCp(10_000);
        data.getCpData().setMaxCP(10_000);
        data.getCpData().setAvailableCP(10_000);
        player.setGameMode(GameType.SURVIVAL);

        helper.assertValueEqual(abyss.getIterationTicks(player), 80, "Separation iteration points");
        helper.assertValueEqual(Skills.ZERO_DIMENSION_POINT.get().getIterationTicks(player), 50, "Zero dimension iteration points");
        var target = helper.spawn(EntityTypes.COW, 2, 3, 2);
        player.snapTo(target.getX() + 1, target.getY(), target.getZ());
        var cast = CrossingTheAbyss.Server.tryProgramSeparation(player, target, 1);
        helper.assertTrue(cast != null && !abyss.isEnabled(player), "Precision cast must not require maintenance mode");
        var paid = data.getCpOccupations().stream().filter(entry -> !entry.isPermanent()).findFirst().orElseThrow();

        var activate = BlackWing.TogglePacket.INSTANCE;
        activate.setPacketListener(player.connection);
        BlackWing.Server.handleToggle(activate);
        helper.assertTrue(black.isEnabled(player), "Black wing activation failed");
        var intensity = system.getPlayerCalculationIntensity(uuid);
        var released = black.getMaintenanceCost(player) * intensity;
        var required = white.getMaintenanceCost(player) * intensity;
        system.setPlayerAvailableCP(uuid, required - released / 2);
        var upgrade = WhiteWing.TogglePacket.INSTANCE;
        upgrade.setPacketListener(player.connection);
        WhiteWing.Server.handleToggle(upgrade);
        helper.assertTrue(!black.isEnabled(player) && white.isEnabled(player), "Old maintenance was not credited");
        var remaining = system.getPlayerAvailableCP(uuid);
        helper.assertTrue(Math.abs(remaining - released / 2) < 0.0001f, "Incorrect maintenance balance");

        var expensive = PlatinumWing.TogglePacket.INSTANCE;
        expensive.setPacketListener(player.connection);
        PlatinumWing.Server.handleToggle(expensive);
        helper.assertTrue(white.isEnabled(player) && !platinum.isEnabled(player), "Unaffordable upgrade lost the active wing");
        helper.assertValueEqual(system.getPlayerAvailableCP(uuid), remaining, "Rejected exchange changed CP");
        helper.assertTrue(data.getCpOccupations().size() == 2 && data.getCpOccupations().contains(paid),
                "Wing exchange must preserve independent attacks");
    }

    private static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                TestData.CODEC.forGetter(Instance::info), Codec.STRING.fieldOf("scenario").forGetter(value -> value.scenario)
        ).apply(instance, Instance::new));
        final String scenario;

        Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info, String scenario) {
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
            return Component.literal("Wing input aggregation regression");
        }
    }
}
