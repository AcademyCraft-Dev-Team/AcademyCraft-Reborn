package org.academy.addon;

import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.AcademyCraft;
import org.academy.addon.common.mentalout.skills.lv5.MindDestruction;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.*;

import java.util.Collection;
import java.util.Objects;
import java.util.UUID;

import static org.academy.AcademyServices.COMBAT;

@GameTestHolder("academy")
public final class MindDestructionGameTests {

    private MindDestructionGameTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        return GameTestData.suite(MindDestructionGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(
                AcademyCraft.academy("time/mind_destruction"));
        var data = GameTestData.of(
                environment,
                ResourceLocation.withDefaultNamespace("empty"),
                620,
                0,
                true,
                Rotation.NONE,
                false,
                1,
                1,
                false,
                16
        );
        event.registerTest(
                AcademyCraft.academy("time_mind_destruction"),
                new MindDestructionTestInstance(data)
        );
    }

    private static void runPlayerTickTest(GameTestHelper helper) {
        new Session(
                helper,
                createPlayer(helper, "time-a-"),
                createPlayer(helper, "time-b-")
        ).start();
    }

    private static ServerPlayer createPlayer(GameTestHelper helper, String prefix) {
        var profile = new GameProfile(
                UUID.randomUUID(),
                prefix + UUID.randomUUID().toString().substring(0, 8)
        );
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(
                helper.getLevel().getServer(),
                helper.getLevel(),
                profile,
                cookie.clientInformation()
        );
        var connection = new Connection(PacketFlow.SERVERBOUND);
        GameTestData.connect(connection);
        var server = helper.getLevel().getServer();
        server.getConnection().getConnections().add(connection);
        try {
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            player.spawnInvulnerableTime = 0;
        } catch (RuntimeException | Error throwable) {
            server.getConnection().getConnections().remove(connection);
            throw throwable;
        }
        player.setGameMode(GameType.SURVIVAL);
        var position = helper.absoluteVec(new Vec3(2.5D, 2.0D, 2.5D));
        player.moveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        player.setNoGravity(true);
        return player;
    }

    private record Session(GameTestHelper helper, ServerPlayer controlled, ServerPlayer reference) {
        private void start() {
            guarded(this::validate);
        }

        private void validate() {
            beginMindDestruction();
            helper.runAfterDelay(21L, () -> guarded(() ->
                    helper.assertTrue(Math.abs(TemporalApi.get(controlled).effectiveScale(
                                    controlled, TemporalChannel.ENTITY) - 2.0D / 3.0D) < 1.0E-9,
                            "Mind Destruction must slow its target after the first damaging pulse")));
            helper.runAfterDelay(201L, () -> guarded(() -> {
                helper.assertTrue(TemporalApi.get(controlled).effectiveScale(
                                controlled, TemporalChannel.ENTITY) == 1.0D,
                        "Mind Destruction must release its clock at skill expiry");
                beginMindDestruction();
                helper.runAfterDelay(21L, () -> guarded(() -> {
                    MindDestruction
                            .releaseEntity(reference.getUUID());
                    helper.assertTrue(TemporalApi.get(controlled).effectiveScale(
                                    controlled, TemporalChannel.ENTITY) == 1.0D,
                            "Cancelling Mind Destruction must immediately release its clock");
                    cleanup();
                    helper.succeed();
                }));
            }));
        }

        private void beginMindDestruction() {
            COMBAT.trySetPvpEnabled(controlled, true);
            COMBAT.trySetPvpEnabled(reference, true);
            Objects.requireNonNull(controlled.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(1000);
            controlled.setHealth(1000);
            try {
                var start = MindDestruction.class
                        .getDeclaredMethod("start", ServerPlayer.class, LivingEntity.class, boolean.class);
                start.setAccessible(true);
                start.invoke(null, reference, controlled, false);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not start the actual Mind Destruction effect", error);
            }
        }

        private void guarded(Runnable action) {
            try {
                action.run();
            } catch (RuntimeException | Error throwable) {
                cleanup();
                throw throwable;
            }
        }

        private void cleanup() {
            var server = helper.getLevel().getServer();
            var players = server.getPlayerList();
            server.getConnection().getConnections().remove(
                    controlled.connection.getConnection()
            );
            server.getConnection().getConnections().remove(
                    reference.connection.getConnection()
            );
            if (players.getPlayer(controlled.getUUID()) == controlled) {
                players.remove(controlled);
            }
            if (players.getPlayer(reference.getUUID()) == reference) {
                players.remove(reference);
            }
        }
    }

    private static final class MindDestructionTestInstance
            extends GameTestData.Instance {
        private MindDestructionTestInstance(
                GameTestData info
        ) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            runPlayerTickTest(helper);
        }

    }
}
