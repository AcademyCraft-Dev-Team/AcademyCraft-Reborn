package org.academy.internal.client.validation;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.damage.LivingDamageIntentEvent;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramCapabilities;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramExecutionBridge;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeCatalog;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeIds;
import org.academy.internal.common.ability.meltdowner.program.ServerMeltdownerProgramRuntime;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferServer;
import org.academy.internal.common.ability.program.ProgramInvocationContext;
import org.academy.internal.common.ability.program.ProgramVmResult;
import org.academy.internal.common.ability.program.ServerProgramScheduler;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.world.damagesource.DamageTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeCatalog.AddressSource.*;

/** A single editor graph transfers a cow, moves two blocks, then cuts the transferred cow. */
record ZeroDimensionProgramProbe(ServerProgramScheduler.SessionKey session, LivingEntity cow, Vec3 endpoint,
                                 BlockPos blockSource, BlockPos blockDestination, List<Float> cutDamage) {
    private static final Identifier CATEGORY = MeltdownerProgramNodeCatalog.MELTDOWNER;

    static void checkEditor() {
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        for (var id : List.of(MeltdownerProgramNodeIds.DIMENSION_CUT, MeltdownerProgramNodeIds.SPATIAL_ADDRESS,
                MeltdownerProgramNodeIds.ENTITY_TRANSFER, MeltdownerProgramNodeIds.BLOCK_TRANSFER)) {
            var entry = definition.editorCatalog().entry(id);
            check(entry != null && entry.visible() && entry.type() == definition.nodeLookup().find(id)
                    && definition.executors().find(id) != null, "Editor registration missing " + id);
            for (var key : List.of(entry.translationKey(), entry.descriptionTranslationKey())) {
                check(!Component.translatable(key).getString().equals(key), "Missing editor translation " + key);
            }
        }
    }

    static ZeroDimensionProgramProbe start(ServerPlayer player, Vec3 home) {
        var level = player.level();
        player.connection.teleport(home.x, home.y, home.z, 0, 0);
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAvailableCP(player.getUUID(), 5000);
        var origin = home.add(0, 0, 6);
        var endpoint = ZeroDimensionTransferServer.profile(player).settings().remote().address().position();
        check(endpoint.distanceToSqr(home.add(7, 0, 0)) < .01, "Saved GUI address missing " + endpoint);
        var runtime = new ServerMeltdownerProgramRuntime(player);
        var remote = runtime.spatialAddress(REMOTE, 1).orElseThrow();
        check(runtime.spatialAddress(BOOKMARK, 8).orElseThrow().equals(remote)
                && runtime.spatialAddress(BOOKMARK, 1).orElseThrow().x() == home.x, "One-based GUI bookmarks");
        check(runtime.spatialAddress(BOOKMARK, 0).isEmpty() && runtime.spatialAddress(BOOKMARK, 9).isEmpty()
                && runtime.spatialAddress(FIRST_CORNER, 1).isEmpty() && runtime.spatialAddress(SECOND_CORNER, 1).isEmpty(),
                "Invalid bookmark or cleared GUI corner resolved a position");
        var cow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        check(cow != null, "Test cow unavailable");
        cow.setPos(origin);
        cow.setNoGravity(true);
        cow.setNoAi(true);
        cow.setPersistenceRequired();
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        cow.setHealth(100);
        level.addFreshEntity(cow);
        var blocks = BlockPos.containing(home).offset(2, 0, 5);
        var landing = BlockPos.containing(home).offset(0, 0, 3);
        level.setBlockAndUpdate(blocks, Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(blocks.east(), Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(landing, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(landing.east(), Blocks.AIR.defaultBlockState());
        var dimension = level.dimension().identifier();
        var catalog = AbilityProgramDefinitions.require(CATEGORY).editorCatalog();
        var landingConfig = catalog.entry(MeltdownerProgramNodeIds.SPATIAL_ADDRESS).defaultConfiguration().getAsJsonObject();
        landingConfig.addProperty("address_source", "landing");
        var graph = new ProgramGraph(List.of(
                node(1, BaseAbilityProgramDefinition.entryId(CATEGORY)),
                node(2, MeltdownerProgramNodeIds.ENTITY_TRANSFER),
                node(3, MeltdownerProgramNodeIds.BLOCK_TRANSFER),
                node(4, MeltdownerProgramNodeIds.DIMENSION_CUT),
                node(5, MeltdownerProgramNodeIds.SPATIAL_ADDRESS),
                node(6, MeltdownerProgramNodeIds.SPATIAL_ADDRESS, landingConfig),
                position(7, dimension, origin),
                position(8, dimension, Vec3.atLowerCornerOf(blocks)),
                position(9, dimension, Vec3.atLowerCornerOf(blocks.east())),
                node(10, CommonProgramNodeIds.DIRECTION_CONSTANT, vector(endpoint.add(0, .65, 0).subtract(player.getEyePosition()))),
                node(11, CommonProgramNodeIds.DIRECTION_CONSTANT, vector(new Vec3(0, 0, 1)))),
                List.of(edge(1, "flow", 2, "flow"), edge(2, "flow", 3, "flow"), edge(3, "flow", 4, "flow"),
                        edge(7, "position", 2, "source_position"), edge(5, "position", 2, "target_position"),
                        edge(8, "position", 3, "source_position"), edge(9, "position", 3, "second_corner"),
                        edge(6, "position", 3, "target_position"), edge(10, "direction", 4, "direction"),
                        edge(11, "direction", 4, "plane_normal")));
        var definition = AbilityProgramDefinitions.require(CATEGORY);
        check(!definition.compile(graph, Set.of()).valid(), "Unlearned skill granted spatial nodes");
        var compiled = definition.compile(graph, Set.of(MeltdownerProgramCapabilities.SPATIAL_TRANSFER));
        check(compiled.valid(), "Spatial editor graph rejected " + compiled.diagnostics());
        var invocation = new ProgramInvocationContext(UUID.randomUUID(), 0, null, null, 0, null, null, null);
        var execution = MeltdownerProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation);
        check(execution.vmResult().status() == ProgramVmResult.Status.SUSPENDED, "Expected locating wait " + execution.vmResult());
        ZeroDimensionTransferServer.release(player);
        return new ZeroDimensionProgramProbe(new ServerProgramScheduler.SessionKey(player.getUUID(), CATEGORY,
                invocation.programId(), invocation.slot()), cow, endpoint, blocks, landing, new ArrayList<>());
    }

    static void checkSelectedCorners(ServerPlayer player, BlockPos first, BlockPos second) {
        var runtime = new ServerMeltdownerProgramRuntime(player);
        var a = runtime.spatialAddress(FIRST_CORNER, 1).orElseThrow();
        var b = runtime.spatialAddress(SECOND_CORNER, 1).orElseThrow();
        check(BlockPos.containing(a.x(), a.y(), a.z()).equals(first) && BlockPos.containing(b.x(), b.y(), b.z()).equals(second)
                && a.dimension().equals(player.level().dimension().identifier()) && b.dimension().equals(a.dimension()),
                "Spatial queries did not read the two GUI-selected blocks");
    }

    void observeCut(LivingDamageIntentEvent event) {
        if (event.getEntity().getUUID().equals(cow.getUUID()) && event.source().is(DamageTypes.ZERO_DIMENSION_POINT)
                && event.source().getEntity() instanceof ServerPlayer caster && caster.getUUID().equals(session.ownerId())) {
            cutDamage.add(event.damage());
        }
    }

    boolean settled(ServerPlayer player) {
        if (ServerProgramScheduler.contains(player.level().getServer(), session)) return false;
        var level = player.level();
        check(cow.position().distanceToSqr(endpoint) < .01, "Entity did not reach saved remote address " + cow.position());
        check(level.getBlockState(blockSource).isAir() && level.getBlockState(blockSource.east()).isAir()
                && level.getBlockState(blockDestination).is(Blocks.GOLD_BLOCK) && level.getBlockState(blockDestination.east()).is(Blocks.IRON_BLOCK),
                "Two-corner block selection did not move to the landing address");
        check(cutDamage.size() == 1 && cutDamage.getFirst() > 0 && cow.getHealth() < 100,
                "Expected exactly one caster-owned zero-dimension hit on transferred cow: intents=" + cutDamage
                        + ", health=" + cow.getHealth());
        org.academy.AcademyCraft.LOGGER.info("ZERO_DIMENSION_PROGRAM_HIT caster={} target={} hits={} damage={} health={} outcome={}",
                session.ownerId(), cow.getUUID(), cutDamage.size(), cutDamage.getFirst(), cow.getHealth(), cow.isAlive() ? "survived" : "killed");
        if (!cow.isRemoved()) cow.discard();
        level.setBlockAndUpdate(blockDestination, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(blockDestination.east(), Blocks.AIR.defaultBlockState());
        return true;
    }

    private static ProgramGraph.Node node(int id, Identifier type) {
        var entry = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(type);
        return node(id, type, entry.defaultConfiguration().getAsJsonObject());
    }
    private static ProgramGraph.Node node(int id, Identifier type, JsonObject configuration) {
        var entry = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(type);
        return new ProgramGraph.Node(id, type, entry.type().schemaVersion(), configuration);
    }
    private static ProgramGraph.Node position(int id, Identifier dimension, Vec3 point) {
        var config = vector(point);
        config.addProperty("dimension", dimension.toString());
        return node(id, CommonProgramNodeIds.WORLD_POSITION_CONSTANT, config);
    }
    private static JsonObject vector(Vec3 v) {
        var config = new JsonObject();
        config.addProperty("x", v.x);
        config.addProperty("y", v.y);
        config.addProperty("z", v.z);
        return config;
    }
    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
