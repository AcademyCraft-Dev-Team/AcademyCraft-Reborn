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
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.spatial.EntitySpatialTransfers;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferServer;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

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
                Identifier.withDefaultNamespace("empty"), 240, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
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
        helper.assertTrue(handle != null, "Cooperative player operation was rejected");
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(handle.status() == SpatialTransferOperations.Status.READY,
                        "Cooperative player operation not ready " + handle.detail()))
                .thenExecute(() -> {
                    helper.assertTrue(handle.preview().quote().cp() == 100 && handle.preview().quote().preparationTicks() == 8,
                            "Cooperative player received hostile cost");
                    helper.assertTrue(handle.commit() && victim.position().distanceToSqr(to) < .001,
                            "PVP-disabled cooperative player migration failed " + handle.detail());
                    consent(victim, caster);
                    helper.assertTrue(!ZeroDimensionTransferServer.cooperative(caster, victim)
                            && !ZeroDimensionTransferServer.canTarget(caster, victim), "Revocation did not restore PVP admission");
                    var denied = EntitySpatialTransfers.transfer(caster, new EntitySpatialTransfers.Target(victim.getUUID(), endpoint),
                            selection.expectedSource(), new EntitySpatialTransfers.Admission(entity -> true, true, true, false, true));
                    helper.assertTrue(denied.status() == EntitySpatialTransfers.Status.DENIED, "Cooperative motion scope leaked to hostile operation");
                    level.getServer().getPlayerList().remove(victim);
                    level.getServer().getPlayerList().remove(caster);
                }).thenSucceed();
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
        @Override public void run(GameTestHelper helper) { exercise(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("zero dimension players"); }
    }
}
