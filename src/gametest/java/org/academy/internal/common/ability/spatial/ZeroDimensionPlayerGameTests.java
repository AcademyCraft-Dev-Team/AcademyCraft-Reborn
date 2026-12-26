package org.academy.internal.common.ability.spatial;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeCatalog;
import org.academy.internal.common.ability.meltdowner.program.ServerMeltdownerProgramRuntime;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferServer;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.UUID;

/** Real PlayerList subjects exercise consent independently from bilateral PVP and movement defenses. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ZeroDimensionPlayerGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("zero_dimension_players_function");
    @SubscribeEvent public static void type(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }
    @SubscribeEvent public static void tests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("zero_dimension_players"), new Instance(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 500, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void exercise(GameTestHelper helper) {
        var level = helper.getLevel();
        var caster = player(level, "SpatialCaster");
        var victim = player(level, "SpatialSubject");
        var from = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(5, 3, 5)));
        var to = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(9, 3, 9)));
        caster.connection.teleport(from.x - 3, from.y, from.z, 0, 0);
        victim.connection.teleport(from.x, from.y, from.z, 0, 0);
        caster.setData(AttachmentTypes.PVP_ENABLED.get(), false);
        victim.setData(AttachmentTypes.PVP_ENABLED.get(), false);
        var system = AbilitySystemServer.getSystem(caster);
        system.setPlayerAbilityCategory(caster.getUUID(), AbilityCategories.MELTDOWNER.get());
        system.setPlayerLevel(caster.getUUID(), 5);
        var skill = Skills.ZERO_DIMENSION_POINT.get();
        system.addPlayerSkill(caster, skill.getKeyString());
        if (!skill.isEnabled(caster)) system.toggleSkill(caster.getUUID(), skill.getKeyString());
        system.setPlayerStatus(caster.getUUID(), AbilityData.Status.NORMAL);
        var data = system.getPlayerData(caster.getUUID());
        data.setAcademyMaxCp(2000);
        data.getCpData().setMaxCP(2000);
        data.getCpData().setAvailableCP(2000);
        helper.assertTrue(!ZeroDimensionTransferServer.canTarget(caster, victim), "PVP-disabled target admitted without consent");
        consent(victim, caster);
        helper.assertTrue(ZeroDimensionTransferServer.cooperative(caster, victim) && ZeroDimensionTransferServer.canTarget(caster, victim),
                "Target-owned consent was not applied");
        EntityMotionGuard.imprison(victim, "zero_transfer_test", 100);
        var selection = new EntitySpatialTransfers.Target(victim.getUUID(), new EntitySpatialTransfers.Address(level.dimension(), from));
        var endpoint = new EntitySpatialTransfers.Address(level.dimension(), to);
        var blocked = EntitySpatialTransfers.transfer(caster, selection, endpoint,
                new EntitySpatialTransfers.Admission(entity -> ZeroDimensionTransferServer.canTarget(caster, entity), true, true, false, true, true));
        helper.assertTrue(blocked.status() == EntitySpatialTransfers.Status.DENIED && victim.position().distanceToSqr(from) < .001,
                "Cooperation bypassed imprisonment");
        EntityMotionGuard.release(victim, "zero_transfer_test");
        var handle = ZeroDimensionTransferServer.prepareAuthorized(caster, new SpatialTransferOperations.Request(
                SpatialTransferOperations.Kind.ENTITY, selection.expectedSource(), endpoint, victim.getUUID(), List.of(), Rotation.NONE,
                false, false, false), () -> true, 1);
        if (handle == null) {
            throw helper.assertionException(Component.literal("Cooperative player operation was rejected"));
        }
        var runtime = new ServerMeltdownerProgramRuntime(caster);
        var remote = level.getServer().getLevel(Level.NETHER);
        if (remote == null) throw helper.assertionException(Component.literal("Missing Nether dimension"));
        var farSource = new Vec3(from.x + 96, 90, from.z);
        var farDestination = new Vec3(farSource.x + 128, remote.getMaxY() - 8, farSource.z);
        var farBlock = BlockPos.containing(farDestination).east(4);
        var landedBlock = BlockPos.containing(farSource).east(4);
        var program = new SpatialTransferOperations.Handle[1];
        var programTarget = new UUID[1];
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(handle.status() == SpatialTransferOperations.Status.READY,
                        "Cooperative player operation not ready " + handle.detail()))
                .thenExecute(() -> {
                    var preview = handle.preview();
                    helper.assertTrue(preview != null && preview.quote().cp() == 100 && preview.quote().preparationTicks() == 8,
                            "Cooperative player received hostile cost");
                    helper.assertTrue(handle.commit() && victim.position().distanceToSqr(to) < .001,
                            "PVP-disabled cooperative player migration failed " + handle.detail());
                    consent(victim, caster);
                    helper.assertTrue(!ZeroDimensionTransferServer.cooperative(caster, victim)
                            && !ZeroDimensionTransferServer.canTarget(caster, victim), "Revocation did not restore PVP admission");
                    var denied = EntitySpatialTransfers.transfer(caster, new EntitySpatialTransfers.Target(victim.getUUID(), endpoint),
                            selection.expectedSource(), new EntitySpatialTransfers.Admission(entity -> true, true, true, false, true));
                    helper.assertTrue(denied.status() == EntitySpatialTransfers.Status.DENIED, "Cooperative motion scope leaked to hostile operation");
                    for (var cell : BlockPos.betweenClosed(farBlock.offset(-7, -2, -3), farBlock.offset(3, 3, 3))) {
                        remote.getChunkAt(cell);
                        remote.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                    }
                    level.getChunkAt(landedBlock);
                    level.setBlockAndUpdate(landedBlock, Blocks.AIR.defaultBlockState());
                    level.getChunkAt(BlockPos.containing(farSource));
                    var target = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
                    if (target == null) {
                        throw helper.assertionException(Component.literal("Remote entity fixture could not be created"));
                    }
                    target.setNoAi(true);
                    target.setNoGravity(true);
                    target.snapTo(farSource.x, farSource.y, farSource.z, 0, 0);
                    helper.assertTrue(level.addFreshEntity(target), "Remote entity fixture could not be spawned");
                    programTarget[0] = target.getUUID();
                    program[0] = runtime.prepareTransfer(false, position(level, farSource), position(remote, farDestination),
                            programTarget[0], null, new MeltdownerProgramNodeCatalog.TransferConfiguration(false, 1, 1, 1, 0), () -> true);
                    helper.assertTrue(program[0] != null, "Program rejected a remote entity source");
                }).thenWaitUntil(() -> helper.assertTrue(program[0].status() == SpatialTransferOperations.Status.READY,
                        "Program entity transfer not ready " + program[0].detail()))
                .thenExecute(() -> {
                    helper.assertTrue(program[0].commit(), "Program entity transfer failed " + program[0].detail());
                    var arrived = remote.getEntity(programTarget[0]);
                    if (arrived == null || !(arrived.position().distanceToSqr(farDestination) < .001)) {
                        throw helper.assertionException(Component.literal("Program entity missed its remote destination"));
                    }
                    arrived.discard();
                    remote.setBlockAndUpdate(farBlock, Blocks.IRON_BLOCK.defaultBlockState());
                    program[0] = runtime.prepareTransfer(true, position(remote, Vec3.atCenterOf(farBlock)),
                            position(level, Vec3.atCenterOf(landedBlock)), null, null,
                            new MeltdownerProgramNodeCatalog.TransferConfiguration(true, 1, 1, 1, 0), () -> true);
                    helper.assertTrue(program[0] != null, "Program block fetch rejected a distant landing");
                }).thenWaitUntil(() -> helper.assertTrue(program[0].status() == SpatialTransferOperations.Status.READY,
                        "Program block transfer not ready " + program[0].detail()))
                .thenExecute(() -> {
                    helper.assertTrue(program[0].commit() && level.getBlockState(landedBlock).is(Blocks.IRON_BLOCK)
                            && remote.isEmptyBlock(farBlock), "Program block transfer missed its destination " + program[0].detail());
                    level.setBlockAndUpdate(landedBlock, Blocks.AIR.defaultBlockState());
                    level.getServer().getPlayerList().remove(victim);
                    level.getServer().getPlayerList().remove(caster);
                }).thenSucceed();
    }

    private static ProgramWorldPosition position(ServerLevel level, Vec3 value) {
        return new ProgramWorldPosition(level.dimension().identifier(), value.x, value.y, value.z);
    }

    private static void consent(ServerPlayer subject, ServerPlayer caster) {
        var command = new ZeroDimensionTransferPackets.Command(ZeroDimensionTransferPackets.Action.CONSENT,
                null, caster.getGameProfile().name(), -1, null, null);
        var packet = new ZeroDimensionTransferPackets.Request(command);
        packet.setPacketListener(subject.connection);
        ZeroDimensionTransferServer.handle(packet);
    }

    private static ServerPlayer player(ServerLevel level, String name) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public boolean isMemoryConnection() { return true; }
        };
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.markClientLoaded();
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        return player;
    }

    private static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) { super(data); }
        @Override public void run(@NonNull GameTestHelper helper) { exercise(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("zero dimension players"); }
    }
}
