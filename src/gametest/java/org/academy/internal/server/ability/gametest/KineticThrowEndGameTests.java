package org.academy.internal.server.ability.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.movement.VectorStructureService;
import org.academy.internal.common.ability.accelerator.skills.lv3.KineticThrow;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.sublevel.SubLevelServer;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Exercises the manual cast, transaction, real plot and native hover in an isolated End. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class KineticThrowEndGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("kinetic_throw_end_low_ceiling");

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(TYPE, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                260, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static final class Fixture {
        private static final BlockPos SEED = new BlockPos(72, 160, 72);
        private final GameTestHelper helper;
        private final ServerLevel end;
        private final List<BlockPos> placed = new ArrayList<>();
        private ServerPlayer player;
        private StructureRef structure;
        private boolean forced;

        private Fixture(GameTestHelper helper) {
            this.helper = helper;
            var server = helper.getLevel().getServer();
            helper.assertTrue(server instanceof GameTestServer, "Only an isolated GameTest server may run the End fixture");
            end = server.getLevel(Level.END);
            helper.assertTrue(end != null && SubLevelServer.runtime(end).isPresent(), "Missing End physics host");
        }

        private void start() {
            try {
                int x = SEED.getX() >> 4, z = SEED.getZ() >> 4;
                forced = end.setChunkForced(x, z, true);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) end.getChunk(x + dx, z + dz);
                }
                for (var floor : BlockPos.betweenClosed(SEED.offset(-1, 0, -1), SEED.offset(1, 0, 1))) {
                    for (var cell : List.of(floor.below(), floor.immutable(), floor.above(3))) {
                        helper.assertTrue(end.getBlockState(cell).isAir(), "End test area is occupied");
                        helper.assertTrue(end.setBlock(cell, Blocks.END_STONE.defaultBlockState(), 3), "Cannot build fixture");
                        placed.add(cell);
                    }
                }
                var server = end.getServer();
                var profile = new GameProfile(UUID.randomUUID(), "end-lift-test");
                var cookie = CommonListenerCookie.createInitial(profile, false);
                player = new ServerPlayer(server, helper.getLevel(), profile, cookie.clientInformation());
                var connection = new Connection(PacketFlow.SERVERBOUND);
                new EmbeddedChannel(connection);
                server.getPlayerList().placeNewPlayer(connection, player, cookie);
                player.connection.markClientLoaded();
                player.setNoGravity(true);
                player.setGameMode(GameType.SURVIVAL);
                var feet = Vec3.atBottomCenterOf(SEED.above()).add(-5, 0, 0);
                var pitch = (float) Math.toDegrees(Math.atan2(player.getEyeHeight(), 5.0));
                helper.assertTrue(TeleportSync.teleportInstantly(player, end, feet, -90, pitch), "End teleport failed");
                player.connection.markClientLoaded();
                var system = AbilitySystemServer.getSystem(player);
                var skill = Skills.KINETIC_THROW.get();
                system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
                system.setPlayerLevel(player.getUUID(), 5);
                system.setPlayerAvailableCP(player.getUUID(), 100);
                system.addPlayerSkill(player, skill.getKeyString());
                if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
                helper.assertTrue(KineticThrow.Server.pressHeld(player), "Manual charge was rejected");
                helper.assertTrue(KineticThrow.Server.releaseCharge(player), "Manual release was rejected");
                helper.runAfterDelay(1, () -> poll(1));
            } catch (RuntimeException | Error failure) {
                cleanup();
                throw failure;
            }
        }

        private void poll(int age) {
            boolean waiting = false;
            try {
                // The embedded connection isn't ticked by the server's network listener.
                player.doTick();
                var diagnostic = VectorStructureService.diagnostic(player).orElse(null);
                helper.assertTrue(diagnostic != null, "End lift ended before arrival at tick " + age);
                structure = diagnostic.reference();
                helper.assertTrue(age < 240, "Timed out lifting End stone: " + diagnostic);
                if (!diagnostic.lifted()) {
                    helper.runAfterDelay(1, () -> poll(age + 1));
                    waiting = true;
                    return;
                }
                helper.assertTrue(diagnostic.blockCount() == 9, "Must lift only the top floor layer: " + diagnostic);
                var motion = StructureDynamics.motion(end, structure).orElseThrow();
                double rise = motion.pose().localToWorldPoint(motion.localCenterOfMass()).y - (SEED.getY() + 0.5);
                helper.assertTrue(Math.abs(rise - 1.75) < 0.15, "Wrong measured lift: " + rise);
                var handle = StructureSpaces.resolve(end.getServer(), structure).orElseThrow();
                for (var floor : BlockPos.betweenClosed(SEED.offset(-1, 0, -1), SEED.offset(1, 0, 1))) {
                    helper.assertTrue(end.getBlockState(floor).isAir()
                            && end.getBlockState(floor.below()).is(Blocks.END_STONE)
                            && end.getBlockState(floor.above(3)).is(Blocks.END_STONE), "Floor or roof changed incorrectly");
                    var local = floor.subtract(SEED.offset(-1, 0, -1));
                    helper.assertTrue(handle.world().read(local).state().is(Blocks.END_STONE), "Missing captured End stone");
                }
            } finally {
                if (!waiting) cleanup();
            }
            helper.succeed();
        }

        private void cleanup() {
            if (player != null) {
                VectorStructureService.clear(player);
                end.getServer().getPlayerList().remove(player);
            }
            if (structure != null) SubLevelServer.runtime(end).ifPresent(runtime ->
                    SubLevelStructureRefs.id(structure).ifPresent(runtime::remove));
            for (var position : placed) {
                if (end.getBlockState(position).is(Blocks.END_STONE)) end.setBlock(position, Blocks.AIR.defaultBlockState(), 3);
            }
            if (forced) end.setChunkForced(SEED.getX() >> 4, SEED.getZ() >> 4, false);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) { new Fixture(helper).start(); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Low-ceiling End lift"); }
    }
}
