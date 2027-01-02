package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeIds;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorRedirectKind;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramCapabilities;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeIds;
import org.academy.internal.common.ability.aeromanip.program.ServerAeromanipProgramRuntime;
import org.academy.internal.common.ability.program.compile.ProgramCompiler;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.ability.teleport.targeting.TeleportSafety;
import org.academy.internal.server.ability.AbilitySystemServer;

import java.util.*;
import java.util.function.Supplier;

@EventBusSubscriber
public final class SpatialSelectionGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("spatial_selection");

    private SpatialSelectionGameTests() {
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf());
        event.registerTest(TYPE, new Instance(GameTestData.<Holder<TestEnvironmentDefinition<?>>>of(
                environment, Identifier.withDefaultNamespace("empty"),
                80, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static ServerPlayer player(GameTestHelper helper, String name, Vec3 position) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        GameTestData.connect(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.snapTo(position);
        AbilitySystemServer.getSystem(player).setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
        return player;
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var center = Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
        var actor = player(helper, "selector", center);
        var authorized = new HashSet<>(Set.of(actor.getUUID()));
        ProgramSpacePolicy.register(TYPE, p -> authorized.contains(p.getUUID()), p -> false, p -> 1);
        var noise = new ArrayList<Entity>();
        for (int i = 0; i < 1536; i++) {
            Entity entity = i < 1152 ? new ItemEntity(level, center.x, center.y, center.z, new ItemStack(Items.STONE))
                    : new ExperienceOrb(level, center.x, center.y, center.z, 1);
            helper.assertTrue(level.addFreshEntity(entity), "Could not spawn candidate");
            noise.add(entity);
        }
        var target = player(helper, "selected", center.add(1, 0, 0));
        try {
            helper.assertTrue(ProgramSpacePolicy.canProject(actor), "Projection unavailable");
            var graph = graph(center);
            var program = compile(graph);
            var frame = new ProgramExecutionFrame(new ProgramActionTransaction(),
                    new ServerProgramTargetResolver(actor, 64.0, 1024));
            var definition = AbilityProgramDefinitions.require(AbilityCategories.ACCELERATOR.get().getKey());
            projectileQueries(helper, actor, target, frame);
            chargedLaminarCut(helper, actor);
            var samples = new long[200];
            for (int i = -50; i < samples.length; i++) {
                var start = System.nanoTime();
                var session = new ProgramVm.Session(program);
                var result = session.run(0, 1000, definition.executors(), frame);
                if (i >= 0) samples[i] = System.nanoTime() - start;
                helper.assertTrue(result.status() == ProgramVmResult.Status.COMPLETED, result.toString());
                var count = session.variables().get("result").value();
                helper.assertTrue(count.equals(1.0), "Wrong player count: " + count);
            }
            Arrays.sort(samples);
            var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), frame);
            var area = ProgramReach.query(actor).resolve();
            var origin = new ProgramWorldPosition(level.dimension().identifier(), center.x, center.y, center.z);
            var items = new SpatialSelection(1);
            items.type("item");
            var start = System.nanoTime();
            var results = ProjectedQuery.near(context, actor, origin, 8, area, items);
            long elapsed = System.nanoTime() - start;
            helper.assertTrue(results.size() == 1024, "Item page: " + results.size());
            var orbs = new SpatialSelection(2);
            orbs.type("minecraft:experience_orb");
            var xp = ProjectedQuery.near(context, actor, origin, 8, area, orbs);
            helper.assertTrue(xp.size() == 384, "XP page: " + xp.size());
            AcademyCraft.LOGGER.info("SpatialSelection 1536 noise, player VM n=200 median={}us p95={}us; 1024 items={}us, XP={}",
                    samples[100] / 1000.0, samples[189] / 1000.0, elapsed / 1000.0, xp.size());
            authorized.add(target.getUUID());
            var other = new ProgramExecutionFrame(new ProgramActionTransaction(), new ServerProgramTargetResolver(target, 64, 1024));
            check(helper, branch(graph), other, 1025.0);
            var distant = new ArrayList<Entity>();
            ProgramProjectionIndex.distant(target, level, center.add(160, 0, 0), 128, 256, orbs.entityClass(), distant::add);
            helper.assertTrue(distant.size() == 384 && distant.stream().allMatch(orbs), "Wrong distant bucket: " + distant.size());
            blocks(helper, graph, frame, center);
            topLayer(helper, actor);
            helper.succeed();
        } finally {
            authorized.clear();
            noise.forEach(Entity::discard);
            level.getServer().getPlayerList().remove(target);
            level.getServer().getPlayerList().remove(actor);
        }
    }

    private static void chargedLaminarCut(GameTestHelper helper, ServerPlayer actor) {
        var definition = AbilityProgramDefinitions.require(AbilityCategories.AEROMANIP.get().getKey());
        var id = AeromanipProgramNodeIds.LAMINAR_CUT;
        var entry = Objects.requireNonNull(definition.editorCatalog().entry(id), id::toString);
        var configuration = entry.defaultConfiguration().getAsJsonObject();
        configuration.addProperty(ProgramGroupAction.MODE, true);
        configuration.addProperty("charge_tier", "full");
        configuration.addProperty("charge_acceleration", "standard");
        var graph = new ProgramGraph(List.of(
                vector(1, actor.position()),
                vector(2, actor.position().add(1, 0, 0)),
                vector(3, new Vec3(0, 0, 1)),
                new ProgramGraph.Node(4, AcademyCraft.academy("program/core/collection/factor_single"), 1, new JsonObject()),
                new ProgramGraph.Node(5, AcademyCraft.academy("program/core/collection/factor_add"), 1, new JsonObject()),
                new ProgramGraph.Node(6, id, 1, configuration)
        ), List.of(edge(1, "vector", 4, "value"), edge(4, "result", 5, "collection"),
                edge(2, "vector", 5, "value"), edge(5, "result", 6, "origin"), edge(3, "vector", 6, "direction")));
        var compiled = definition.compile(graph, Set.of(AeromanipProgramCapabilities.LAMINAR_CUT));
        helper.assertTrue(compiled.valid(), compiled.diagnostics().toString());
        var transaction = new ProgramActionTransaction();
        var frame = new ProgramExecutionFrame(transaction, new ServerAeromanipProgramRuntime(actor));
        var session = new ProgramVm.Session(Objects.requireNonNull(compiled.program()));
        for (int i = 0; i < 2; i++) {
            var result = session.run(i * 24L, 1000, definition.executors(), frame);
            helper.assertTrue(result.status() == ProgramVmResult.Status.SUSPENDED, result.toString());
            helper.assertTrue(transaction.size() == i + 1, "Expected a charged cut at each origin");
        }
        var complete = session.run(48, 1000, definition.executors(), frame);
        helper.assertTrue(complete.status() == ProgramVmResult.Status.COMPLETED, complete.toString());
        transaction.abort();
    }

    private static ProgramGraph.Node vector(int id, Vec3 value) {
        var config = new JsonObject();
        config.addProperty("x", value.x);
        config.addProperty("y", value.y);
        config.addProperty("z", value.z);
        return new ProgramGraph.Node(id, CommonProgramNodeIds.VECTOR_CONSTRUCT, 1, config);
    }

    @SuppressWarnings("unchecked")
    private static ProgramFactor projectileNode(ProgramVmContext context, String path, ProgramInputView inputs) {
        var id = AcademyCraft.academy("program/core/" + path);
        var definition = AbilityProgramDefinitions.require(AbilityCategories.ACCELERATOR.get().getKey());
        var query = (ProgramNodeExecutor<Boolean>) Objects.requireNonNull(definition.executors().find(id), id::toString);
        context.enterNode(1, id);
        return (ProgramFactor) query.execute(context, false, inputs).outputs().get("value").value();
    }

    private static void projectileQueries(GameTestHelper helper, ServerPlayer actor, ServerPlayer other,
                                          ProgramExecutionFrame frame) {
        var level = helper.getLevel();
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), frame);
        var inputs = new ProgramInputView(Map.of());
        Supplier<ProgramFactor> latest = () ->
                projectileNode(context, "query/latest_owned_projectile", inputs);
        var snowball = new Snowball(EntityTypes.SNOWBALL, level);
        var arrow = new Arrow(EntityTypes.ARROW, level);
        var foreign = new Snowball(EntityTypes.SNOWBALL, level);
        try {
            helper.assertTrue(latest.get() == ProgramFactor.Empty.INSTANCE, "Unexpected projectile before launch");
            for (var shot : List.of(arrow, snowball, foreign)) {
                shot.setOwner(shot == foreign ? other : actor);
                shot.snapTo(actor.position().add(0, 1, 2));
                shot.setDeltaMovement(0, 0, 1);
                helper.assertTrue(level.addFreshEntity(shot), "Failed to launch projectile");
            }
            var selected = latest.get();
            helper.assertTrue(selected.equals(new ProgramFactor.Entity(snowball.getUUID())),
                    "Expected the last launched owned snowball, got " + selected);
            snowball.setDeltaMovement(Vec3.ZERO);
            helper.assertTrue(latest.get().equals(new ProgramFactor.Entity(arrow.getUUID())),
                    "A stationary shot hid the older in-flight arrow");
            arrow.snapTo(actor.position().add(25, 0, 0));
            helper.assertTrue(latest.get() == ProgramFactor.Empty.INSTANCE, "Selected foreign or out-of-range shot");

            var empty = new ProgramFactor.Collection(List.of());
            helper.assertTrue(projectileNode(context, "query/threat_projectiles", inputs).equals(empty),
                    "An outgoing projectile was counted as incoming");
            foreign.setDeltaMovement(0, 0, -1);
            var reference = new ProgramFactor.Entity(foreign.getUUID());
            var expected = new ProgramFactor.Collection(List.of(reference));
            var runtime = new ServerAcceleratorProgramRuntime(actor);
            helper.assertTrue(runtime.incomingProjectiles().equals(List.of(foreign)), "Missing incoming snowball");
            helper.assertTrue(projectileNode(context, "query/threat_projectiles", inputs).equals(expected),
                    "Threat query missed the incoming snowball");
            VectorProjectileRedirects.mark(foreign, actor, VectorRedirectKind.REFLECTION);
            foreign.setOwner(actor);
            helper.assertTrue(runtime.incomingProjectiles().isEmpty(), "Reflected projectile still counted as incoming");
            helper.assertTrue(projectileNode(context, "query/reflected_projectiles", inputs).equals(expected),
                    "Missing reflected snowball");
            helper.assertTrue(latest.get() == ProgramFactor.Empty.INSTANCE, "Reflected shot counted as an original launch");
            var projection = ProgramProjection.entityFactor(context, actor, level, foreign.position(), foreign);
            helper.assertTrue(projection instanceof ProgramFactor.Projection, "Missing projectile projection");
            var candidates = new ProgramFactor.Collection(List.of(projection, new ProgramFactor.Entity(arrow.getUUID())));
            var filter = new ProgramInputView(Map.of("collection", List.of(
                    new ProgramValue<>(ProgramValueTypes.FACTOR_COLLECTION, candidates))));
            helper.assertTrue(projectileNode(context, "filter/reflected_factor", filter)
                    .equals(new ProgramFactor.Collection(List.of(projection))), "Filter lost a projected reflection");
            foreign.discard();
            helper.assertTrue(projectileNode(context, "query/reflected_projectiles", inputs).equals(empty),
                    "Reflected query returned a removed projectile");
            helper.assertTrue(projectileNode(context, "filter/reflected_factor", filter).equals(empty),
                    "Reflected filter retained a stale projection");
        } finally {
            arrow.discard();
            snowball.discard();
            foreign.discard();
        }
    }

    private static void check(GameTestHelper helper, ProgramGraph graph, ProgramExecutionFrame frame, double expected) {
        var session = new ProgramVm.Session(compile(graph));
        var definition = AbilityProgramDefinitions.require(AbilityCategories.ACCELERATOR.get().getKey());
        var result = session.run(0, 1000, definition.executors(), frame);
        helper.assertTrue(result.status() == ProgramVmResult.Status.COMPLETED, result.toString());
        var count = session.variables().get("result").value();
        helper.assertTrue(count.equals(expected), "Expected " + expected + ", got " + count);
    }

    private static ProgramGraph branch(ProgramGraph graph) {
        var nodes = new ArrayList<>(graph.nodes());
        var edges = new ArrayList<>(graph.edges());
        nodes.add(type(10, "item"));
        nodes.add(new ProgramGraph.Node(11, AcademyCraft.academy("program/core/collection/factor_count"), 1, new JsonObject()));
        var add = new JsonObject();
        add.addProperty("operator", "add");
        nodes.add(new ProgramGraph.Node(12, AcademyCraft.academy("program/core/logic/factor_arithmetic"), 1, add));
        edges.remove(edge(7, "count", 8, "value"));
        edges.addAll(List.of(edge(3, "value", 10, "collection"), edge(10, "value", 11, "collection"),
                edge(7, "count", 12, "left"), edge(11, "count", 12, "right"), edge(12, "result", 8, "value")));
        return new ProgramGraph(nodes, edges);
    }

    private static void topLayer(GameTestHelper helper, ServerPlayer actor) {
        var level = helper.getLevel();
        var original = actor.position();
        var top = new Vec3(original.x, level.getMaxY() + 0.5, original.z);
        var cell = new ProgramVector(top.x, top.y, top.z);
        var above = new ProgramVector(top.x, top.y + 1, top.z);
        try {
            actor.snapTo(top.add(0, -3, 0));
            helper.assertTrue(top.equals(TeleportSafety.findSafe(actor, level, top)), "Top landing shifted down");
            var runtime = new ServerTeleportProgramRuntime(actor);
            helper.assertTrue(runtime.isSpaceSafe(actor, cell.position(level.dimension().identifier())), "Top cell rejected");
            helper.assertTrue(!runtime.isSpaceSafe(actor, above.position(level.dimension().identifier())), "Above top accepted");
            helper.assertTrue(ProgramFactorBoxQuery.run(actor, "block", true, cell, above).size() == 1,
                    "Expected only the top cell in a box crossing the build limit");
        } finally {
            actor.snapTo(original);
        }
    }

    private static void blocks(GameTestHelper helper, ProgramGraph graph, ProgramExecutionFrame frame, Vec3 center) {
        var level = helper.getLevel();
        var origin = BlockPos.containing(center);
        var stone = Blocks.STONE.defaultBlockState();
        var rare = Blocks.DIAMOND_BLOCK.defaultBlockState();
        var saved = new HashMap<BlockPos, BlockState>();
        try {
            for (var pos : BlockPos.betweenClosed(origin.offset(-5, 1, -5), origin.offset(5, 11, 5))) {
                saved.put(pos.immutable(), level.getBlockState(pos));
                level.setBlock(pos, pos.equals(origin.offset(5, 11, 5)) ? rare : stone, 2);
            }
            var query = new JsonObject();
            query.addProperty("kind", "block");
            var selector = new JsonObject();
            selector.addProperty("selectors", "minecraft:diamond_block");
            var nodes = new ArrayList<>(graph.nodes());
            nodes.removeIf(n -> n.id() >= 3 && n.id() <= 6);
            nodes.add(new ProgramGraph.Node(3, AcademyCraft.academy("program/core/query/factor_nearby"), 1, query));
            nodes.add(new ProgramGraph.Node(4, Objects.requireNonNull(ProgramFactorCatalog.variant(CommonProgramNodeIds.FILTER_BLOCK_EXACT)),
                    1, selector));
            check(helper, new ProgramGraph(nodes, List.of(edge(1, "flow", 8, "flow"), edge(2, "vector", 3, "position"),
                    edge(3, "value", 4, "blocks"), edge(4, "blocks", 7, "collection"),
                    edge(7, "count", 8, "value"), edge(8, "flow", 9, "flow"))), frame, 1.0);
        } finally {
            saved.forEach((pos, state) -> level.setBlock(pos, state, 2));
        }
    }

    private static ProgramGraph graph(Vec3 center) {
        var query = new JsonObject();
        query.addProperty("kind", "entity");
        var variable = new JsonObject();
        variable.addProperty("name", "result");
        variable.addProperty("type", ProgramValueTypes.FLOAT.id().toString());
        return new ProgramGraph(List.of(
                new ProgramGraph.Node(1, PrecisionProgramNodeIds.ON_CAST, 1, new JsonObject()),
                vector(2, center),
                new ProgramGraph.Node(3, AcademyCraft.academy("program/core/query/factor_nearby"), 1, query),
                type(4, "living"),
                new ProgramGraph.Node(5, Objects.requireNonNull(ProgramFactorCatalog.variant(CommonProgramNodeIds.FILTER_ENTITY_ALIVE)), 1, new JsonObject()),
                type(6, "player"),
                new ProgramGraph.Node(7, AcademyCraft.academy("program/core/collection/factor_count"), 1, new JsonObject()),
                new ProgramGraph.Node(8, CommonProgramNodeIds.VARIABLE_SET, 1, variable),
                new ProgramGraph.Node(9, CommonProgramNodeIds.STOP, 1, new JsonObject())
        ), List.of(edge(1, "flow", 8, "flow"), edge(2, "vector", 3, "position"),
                edge(3, "value", 4, "collection"), edge(4, "value", 5, "entities"),
                edge(5, "entities", 6, "collection"), edge(6, "value", 7, "collection"),
                edge(7, "count", 8, "value"), edge(8, "flow", 9, "flow")));
    }

    private static CompiledProgram compile(ProgramGraph graph) {
        var definition = AbilityProgramDefinitions.require(AbilityCategories.ACCELERATOR.get().getKey());
        var result = ProgramCompiler.compile(graph, new ProgramCompileContext(PrecisionProgramNodeCatalog.CONTROL,
                Set.of(), ProgramLimits.DEFAULT), id -> {
            var node = definition.nodeLookup().find(id);
            return node == null ? PrecisionProgramNodeCatalog.INSTANCE.find(id) : node;
        });
        if (!result.valid()) throw new IllegalArgumentException(result.diagnostics().toString());
        return Objects.requireNonNull(result.program());
    }

    private static ProgramGraph.Node type(int node, String type) {
        var config = new JsonObject();
        config.addProperty("type", type);
        return new ProgramGraph.Node(node, CommonProgramNodeIds.FACTOR_ENTITY_TYPE, 1, config);
    }

    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            verify(helper);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Spatial selection");
        }
    }
}
