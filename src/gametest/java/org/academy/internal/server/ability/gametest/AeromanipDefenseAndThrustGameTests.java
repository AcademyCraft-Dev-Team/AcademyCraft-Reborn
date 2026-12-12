package org.academy.internal.server.ability.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.movement.HighSpeedJetThrust;
import org.academy.internal.common.ability.aeromanip.skills.lv3.AtmosphereShield;
import org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AeromanipDefenseAndThrustGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("aeromanip_shield_and_stacked_jets");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(TYPE, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                80, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "air-defense-test");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var players = level.getServer().getPlayerList();
        players.placeNewPlayer(connection, player, cookie);
        try {
            player.connection.markClientLoaded();
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 3, 1))));
            player.setInvulnerable(false);
            player.invulnerableTime = 0;
            var system = AbilitySystemServer.getSystem(player);
            var id = player.getUUID();
            system.setPlayerAbilityCategory(id, AbilityCategories.AEROMANIP.get());
            system.setPlayerLevel(id, 5);
            system.setPlayerBaseMaxCP(id, 500);
            system.setPlayerAvailableCP(id, 500);
            for (var skill : List.of(Skills.ATMOSPHERE_SHIELD.get(), Skills.HIGH_SPEED_JET.get())) {
                system.addPlayerSkill(player, skill.getKeyString());
                system.getPlayerData(id).getSkillDataMap().get(skill.getKeyString()).setEnabled(true);
            }
            AtmosphereShield.Events.onPlayerTick(new PlayerTickEvent.Post(player));
            helper.assertTrue(AtmosphereShield.Server.isActive(player), "Shield must be active");
            verifyJets(helper, player);
            verifyShield(helper, player);
        } finally {
            players.remove(player);
        }
        helper.succeed();
    }

    private static void verifyJets(GameTestHelper helper, ServerPlayer player) {
        var level = helper.getLevel();
        var target = helper.spawn(EntityTypes.ARMOR_STAND, 4, 3, 3);
        var support = helper.absolutePos(new BlockPos(1, 3, 3));
        target.setDeltaMovement(5.95, 0, 0);
        for (var position : List.of(support, support.north())) {
            level.setBlockAndUpdate(position, Blocks.STONE.defaultBlockState());
            var nozzle = new HighSpeedJetNozzle(
                    org.academy.internal.common.world.entity.EntityTypes.HIGH_SPEED_JET_NOZZLE.get(), level);
            nozzle.attach(player.getUUID(), position, Direction.EAST);
            nozzle.activate(1);
            nozzle.tick();
        }
        HighSpeedJetThrust.afterEntities(new LevelTickEvent.Post(() -> true, level));
        helper.assertTrue(Math.abs(target.getDeltaMovement().x - 6.19) < 1.0e-5,
                "Both jets must accelerate past the single-nozzle limit: " + target.getDeltaMovement());
        target.discard();
    }

    private static void verifyShield(GameTestHelper helper, ServerPlayer player) {
        var level = helper.getLevel();
        var events = new AtomicInteger();
        Consumer<LivingIncomingDamageEvent> incoming = event -> {
            if (event.getEntity() == player) events.incrementAndGet();
        };
        Consumer<LivingDamageEvent.Post> applied = event -> {
            if (event.getEntity() == player) events.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, incoming);
        NeoForge.EVENT_BUS.addListener(applied);
        try {
            var shield = Skills.ATMOSPHERE_SHIELD.get();
            var cp = AbilitySystemServer.resourceAccount(player, shield);
            double before = cp.current();
            float health = player.getHealth();
            int charges = (int) Math.floor(cp.capacity() * 0.4 / 5);
            helper.assertTrue(charges > 0 && before >= charges * 5, "Insufficient CP for the budget fixture");
            for (int hit = 1; hit <= charges + 3; hit++) {
                helper.assertTrue(!player.hurtServer(level, player.damageSources().generic(), 1),
                        "Shield must cancel hurtServer");
                helper.assertTrue(cp.current() == before - 5 * Math.min(hit, charges), "Unexpected fee on hit " + hit);
            }
            helper.assertTrue(player.getHealth() == health && player.hurtTime == 0 && player.invulnerableTime == 0
                    && events.get() == 0, "Negated damage published hurt feedback or a damage event");
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID())
                    .getSkillDataMap().get(shield.getKeyString()).setEnabled(false);
            AtmosphereShield.Events.onPlayerTick(new PlayerTickEvent.Post(player));
            helper.assertTrue(player.hurtServer(level, player.damageSources().generic(), 1) && events.get() > 0,
                    "Positive control must reach vanilla hurtServer with the shield off");
        } finally {
            NeoForge.EVENT_BUS.unregister(incoming);
            NeoForge.EVENT_BUS.unregister(applied);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override public void run(GameTestHelper helper) { verify(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Atmosphere shield and jet thrust"); }
    }
}
