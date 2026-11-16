package org.academy.internal.common.ability.meltdowner.gametest;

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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.skills.lv4.JetStrike;
import org.academy.internal.common.ability.meltdowner.targeting.MeltdownerTargeting;
import org.academy.internal.common.ability.program.CapturedProgramPlayer;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;

import java.util.List;
import java.util.UUID;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class JetStrikeGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("jet_strike_regression_function");

    private JetStrikeGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> JetStrikeTest.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("jet_strike_regression"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("jet_strike_no_owner"), new JetStrikeTest(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 100, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    /** Exercises the normal skill packet and beam tick, also with the real client smoke player. */
    public static void verify(ServerPlayer player) {
        var level = player.level();
        var scoreboard = level.getScoreboard();
        var previousTeam = player.getTeam();
        boolean previousFriendlyFire = FriendlyFireSetting.isFriendlyFireEnabled(player);
        var team = scoreboard.addPlayerTeam("jet-" + player.getId());
        var cow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        var wolf = EntityTypes.WOLF.create(level, EntitySpawnReason.COMMAND);
        require(cow != null && wolf != null, "Owner-policy fixtures must be created");
        try {
            scoreboard.addPlayerToTeam(player.getScoreboardName(), team);
            FriendlyFireSetting.setFriendlyFireEnabled(player, false);
            player.setYRot(0);
            player.setXRot(0);
            cow.snapTo(player.getX(), player.getY(), player.getZ() - 4, 0, 0);
            cow.setNoAi(true);
            require(level.addFreshEntity(cow), "Ownerless target must be admitted");
            wolf.snapTo(player.getX() + 4, player.getY(), player.getZ(), 0, 0);
            wolf.setNoAi(true);
            wolf.tame(player);
            require(level.addFreshEntity(wolf), "Owned target must be admitted");

            var system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.MELTDOWNER.get());
            system.setPlayerLevel(player.getUUID(), 4);
            system.setPlayerBaseMaxCP(player.getUUID(), 1000);
            system.setPlayerAvailableCP(player.getUUID(), 1000);
            var skill = Skills.JET_STRIKE.get();
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
            float playerHealth = player.getHealth();
            float cowHealth = cow.getHealth();
            var packet = JetStrike.DashPacket.INSTANCE;
            packet.setPacketListener(player.connection);
            JetStrike.Server.handle(packet);
            var beams = level.getEntitiesOfClass(HighSpeedElectronBeam.class,
                    player.getBoundingBox().inflate(2), beam -> !beam.hasFired());
            require(beams.size() == 1, "Jet Strike must spawn its reverse-thrust beam");
            var beam = beams.getFirst();
            try {
                beam.tick();
                require(beam.hasFired(), "Beam must complete reflection and target scanning");
                require(player.getDeltaMovement().lengthSqr() > 1, "Jet Strike must apply its dash impulse");
                require(player.getHealth() == playerHealth && cow.getHealth() == cowHealth,
                        "The zero-damage thrust beam must preserve caster and target health");
            } finally {
                beam.discard();
            }

            require(!TeamRelations.areTeammates(player, null)
                            && !TeamRelations.areTeammates(null, player)
                            && !TeamRelations.areTeammates(null, null),
                    "Absent owners must never form a team relation");
            require(!TeamRelations.areAllied(player, null) && !TeamRelations.areAllied(null, player),
                    "Absent owners must never form an alliance");
            require(TeamRelations.areTeammates(player, player), "Self relation must remain available");
            require(!FriendlyFireSetting.shouldPrevent(player, cow), "Ownerless target must remain targetable");
            require(FriendlyFireSetting.shouldPrevent(player, wolf), "Owned target must retain friendly-fire protection");
            scoreboard.addPlayerToTeam(cow.getScoreboardName(), team);
            require(TeamRelations.areTeammates(player, cow) && TeamRelations.areTeammates(cow, player),
                    "Vanilla team membership must remain symmetric");
            require(!MeltdownerTargeting.canAffectNegatively(player, cow),
                    "Allied non-player targets must retain their targeting protection");
            FriendlyFireSetting.setFriendlyFireEnabled(player, true);
            require(!FriendlyFireSetting.shouldPrevent(player, wolf), "Enabled friendly fire must permit owned targets");
        } finally {
            cow.discard();
            wolf.discard();
            player.setDeltaMovement(Vec3.ZERO);
            scoreboard.removePlayerTeam(team);
            if (previousTeam != null) scoreboard.addPlayerToTeam(player.getScoreboardName(), previousTeam);
            FriendlyFireSetting.setFriendlyFireEnabled(player, previousFriendlyFire);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static final class JetStrikeTest extends GameTestInstance {
        private static final MapCodec<JetStrikeTest> CODEC = TestData.CODEC.xmap(JetStrikeTest::new, JetStrikeTest::info);

        private JetStrikeTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            try (var fixture = CapturedProgramPlayer.create(helper.getLevel(), UUID.randomUUID(), "jet-strike-test",
                    helper.absoluteVec(new Vec3(8, 3, 8)))) {
                verify(fixture.player());
                helper.succeed();
            }
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Jet Strike ownerless-target regression");
        }
    }
}
