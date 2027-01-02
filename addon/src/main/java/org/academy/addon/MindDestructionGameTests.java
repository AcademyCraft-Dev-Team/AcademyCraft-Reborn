package org.academy.addon;

import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.AcademyCraft;
import org.academy.addon.common.mentalout.skills.lv5.MindDestruction;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import java.util.Collection;
import java.util.Objects;
import static org.academy.AcademyServices.ABILITY_TESTS;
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
        var environment = event.registerEnvironment(AcademyCraft.academy("time/mind_destruction"));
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
        var controlled = createPlayer(helper);
        ServerPlayer reference;
        try {
            reference = createPlayer(helper);
        } catch (RuntimeException | Error failure) {
            removePlayer(controlled);
            throw failure;
        }
        new Session(helper, controlled, reference).start();
    }

    private static ServerPlayer createPlayer(GameTestHelper helper) {
        var player = ABILITY_TESTS.player(helper, 2);
        var position = helper.absoluteVec(new Vec3(2.5D, 2.0D, 2.5D));
        player.moveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        helper.getLevel().getServer().getConnection().getConnections().add(player.connection.getConnection());
        return player;
    }

    private static void removePlayer(ServerPlayer player) {
        var server = player.level().getServer();
        server.getConnection().getConnections().remove(player.connection.getConnection());
        var players = server.getPlayerList();
        if (players.getPlayer(player.getUUID()) == player) players.remove(player);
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
                    MindDestruction.releaseEntity(reference.getUUID());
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
            removePlayer(controlled);
            removePlayer(reference);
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
