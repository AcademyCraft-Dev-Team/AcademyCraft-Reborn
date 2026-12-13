package org.academy.validation;

import com.google.gson.JsonObject;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.*;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.HostileTargets;
import org.academy.api.server.ability.accelerator.VectorSpaceEffects;
import org.academy.api.server.ability.program.AbilityProgramService;
import org.academy.api.server.ability.spatial.BlockSpatialTransfers;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.internal.client.ability.program.ProgramPaletteCatalog;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramExecutionBridge;
import org.academy.internal.common.ability.program.AbilityProgramManager;
import org.academy.internal.common.ability.program.ProgramSharedVariables;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;

import static org.academy.validation.VectorStudyScene.REWARDS;
import static org.academy.validation.VectorStudyScene.require;

/** Optional continuation after the player actually submits and earns the joint study. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class VectorStudyPrecision {
    static final boolean ENABLED = Boolean.getBoolean("academy.vectorStudyPrecision");
    static final CompletableFuture<Void> done = new CompletableFuture<>();
    private static final Identifier CATEGORY = AcademyCraft.academy("accelerator");
    private static final String NS = "academy_inverse_reasoning:";
    private static final String S1 = "displacement_copy", T4 = "motion_reversal", JOINT = "worldline_refraction";
    private static ServerPlayer player;
    private static ArmorStand target;
    private static int started;
    private static String session;

    private static Identifier node(String skill, boolean query) {
        return Identifier.parse(NS + "program/accelerator/" + (query ? "query/" : "action/") + skill);
    }

    static boolean checkPalette() {
        var learned = AbilitySystemClient.LEARNED_SKILLS.stream().filter(Objects::nonNull)
                .map(Skill::getKey).collect(Collectors.toSet());
        if (!REWARDS.stream().allMatch(name -> learned.contains(Identifier.parse(NS + name)))) return false;
        var entries = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entries();
        var cards = ProgramPaletteCatalog.cards(entries, learned, true, ProgramPaletteCatalog.Layer.COMMON,
                "", key -> Component.translatable(key).getString());
        for (boolean query : new boolean[]{false, true}) {
            var title = "screen.academy_inverse_reasoning.program.family." + (query ? "observations" : "actions");
            var matches = cards.stream().filter(card -> card.titleTranslationKey().equals(title)).toList();
            require(matches.size() == 1 && !Component.translatable(title).getString().equals(title), "Missing family " + title);
            var card = matches.getFirst();
            var ids = card.members().stream().map(ProgramEditorNodeCatalog.Entry::id).toList();
            require(card.family() && card.group() == (query ? ProgramEditorNodeCatalog.Group.TARGET
                            : ProgramEditorNodeCatalog.Group.ACTION) && ids.size() == 8
                    && REWARDS.stream().allMatch(skill -> ids.contains(node(skill, query))), "Wrong family " + card);
        }
        AcademyCraft.LOGGER.info("VECTOR_STUDY_PALETTE common actions=8 observations=8");
        return true;
    }

    static void start(ServerPlayer subject) {
        require(ENABLED && VectorStudyJoint.resumed.isDone(), "Missing joint study");
        var data = AbilitySystemServer.getSystem(subject).getPlayerData(subject.getUUID());
        var learned = AbilityProgramManager.learnedCapabilities(data);
        require(REWARDS.stream().allMatch(name -> learned.contains(Identifier.parse(NS + name))),
                "Missing learned vector capabilities " + learned);
        player = subject;
        started = subject.level().getServer().getTickCount();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ServerTickEvent.Post event) {
        if (player == null || done.isDone() || event.getServer() != player.level().getServer()) return;
        try {
            // Respect the S3 and T3 cooldowns from the live joint sample.
            switch (event.getServer().getTickCount() - started) {
                case 120 -> manualCopy();
                case 210 -> observeBlock();
                case 280 -> {
                    act(S1, Map.of(), 0);
                    var observed = query(S1, true);
                    require(Boolean.FALSE.equals(observed.get("ready")), "Pre-existing displacement " + observed);
                    VectorStudyScene.equipPearl();
                    VectorStudyScene.throwPearl();
                }
                case 290 -> moveBlock();
                case 291 -> {
                    var origin = vector(player.getEyePosition().add(0, 0, -4));
                    var exit = vector(player.getEyePosition().add(5, 0, 0));
                    var east = vector(new Vec3(1, 0, 0));
                    cycle("trajectory_refraction", Map.of("origin", origin, "direction", east), 16);
                    cycle("spatial_relay", Map.of("origin", origin, "direction", east, "endpoint", exit), 36);
                    cycle("temporal_hold", Map.of(), 0);
                    cycle("rate_shift", Map.of(), 32);
                    cycle("local_stasis", Map.of("endpoint", exit), 60);
                }
                case 294 -> act(T4, Map.of(), 48);
                case 297 -> rewind(T4);
                case 303 -> {
                    query(T4, false);
                    target = new ArmorStand(player.level(), player.getX() + 2, player.getY(), player.getZ());
                    require(player.level().addFreshEntity(target) && HostileTargets.mark(player, target),
                            "Cannot mark joint target");
                    act(JOINT, Map.of("target", new ProgramFactor.Entity(target.getUUID())), 88);
                }
                case 306 -> rewind(JOINT);
                case 316 -> {
                    query(JOINT, false);
                    target.discard();
                    AcademyCraft.LOGGER.info("VECTOR_STUDY_PROGRAMS actions=8 queries=8 sessions=closed");
                    done.complete(null);
                }
            }
        } catch (Throwable failure) {
            if (target != null) target.discard();
            done.completeExceptionally(failure);
        }
    }

    private static void cycle(String skill, Map<String, ProgramFactor> inputs, int cost) {
        act(skill, inputs, cost);
        var observed = query(skill, true);
        if (skill.equals("rate_shift"))
            require(TemporalApi.get(player).effectiveScale(player, TemporalChannel.ENTITY) == 1.5, "Rate not active");
        act(skill, Map.of("session", new ProgramFactor.Text((String) observed.get("session"))), 0);
        query(skill, false);
    }

    private static void rewind(String skill) {
        var observed = query(skill, true);
        require(((ProgramFactor.Collection) observed.get("samples")).values().size() >= 2,
                "Missing indexed frames for " + skill + ": " + observed);
        act(skill, Map.of("session", new ProgramFactor.Text((String) observed.get("session"))), 0);
    }

    private static ProgramFactor.Vector vector(Vec3 point) {
        return new ProgramFactor.Vector(new ProgramVector(point.x, point.y, point.z));
    }

    private static void manualCopy() {
        var level = player.level();
        var before = player.position();
        var system = AbilitySystemServer.getSystem(player);
        float cp = system.getPlayerAvailableCP(player.getUUID());
        var source = player.blockPosition().east(2);
        var right = player.blockPosition().north(2).west();
        var left = right.west();
        var sites = List.of(source, source.south(2), left, right, left.south(2), right.south(2));
        require(sites.stream().allMatch(level::isEmptyBlock), "Manual test site occupied");
        try {
            level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
            player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(source));
            VectorStudyScene.cast(player, "S1", 0);
            translate(source, source.south(2));
            var pair = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
            level.setBlock(left, pair.setValue(ChestBlock.TYPE, ChestType.LEFT), 2);
            level.setBlock(right, pair.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
            ((ChestBlockEntity) level.getBlockEntity(left)).setItem(0, new ItemStack(Items.IRON_INGOT, 3));
            ((ChestBlockEntity) level.getBlockEntity(right)).setItem(0, new ItemStack(Items.GOLD_INGOT, 5));
            player.setShiftKeyDown(true);
            player.setXRot(-90);
            VectorStudyScene.cast(player, "S1", 0);
            require(before.equals(player.position()) && system.getPlayerAvailableCP(player.getUUID()) == cp,
                    "Missing block target moved the player or spent CP");
            player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(right));
            VectorStudyScene.cast(player, "S1", 0);
            require(level.isEmptyBlock(left) && level.isEmptyBlock(right) && before.equals(player.position())
                    && Math.abs(cp - system.getPlayerAvailableCP(player.getUUID()) - 20) < .01,
                    "Manual copy did not move both halves for 20 CP");
            var iron = ((ChestBlockEntity) level.getBlockEntity(left.south(2))).getItem(0);
            var gold = ((ChestBlockEntity) level.getBlockEntity(right.south(2))).getItem(0);
            require(iron.is(Items.IRON_INGOT) && iron.getCount() == 3 && gold.is(Items.GOLD_INGOT)
                    && gold.getCount() == 5, "Manual copy changed the inventory or anchor");
            AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_MANUAL missed=0 paired=2 iron=3 gold=5 cost=20");
        } finally {
            player.setShiftKeyDown(false);
            for (var cell : sites) {
                if (level.getBlockEntity(cell) instanceof ChestBlockEntity chest) chest.clearContent();
                level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static void observeBlock() {
        var level = player.level();
        var source = player.blockPosition().east(2);
        var destination = source.east();
        require(level.isEmptyBlock(source) && level.isEmptyBlock(destination), "Block observation site occupied");
        try {
            level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
            var input = Map.<String, ProgramFactor>of("block", vector(Vec3.atCenterOf(source)));
            act(S1, input, 0);
            require(Boolean.FALSE.equals(query(S1, true).get("ready")), "Block observed before transfer");
            level.setBlockAndUpdate(source, Blocks.GLASS.defaultBlockState());
            translate(source, destination);
            require(Boolean.FALSE.equals(query(S1, true).get("ready")), "Observed a same-tick replacement");
            act(S1, Map.of("session", new ProgramFactor.Text(session), "cancel", new ProgramFactor.Logical(true)), 0);
            level.setBlockAndUpdate(destination, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
            act(S1, input, 0);
            translate(source, destination);
            var sample = query(S1, true);
            var east = new ProgramVector(1, 0, 0);
            require(Boolean.TRUE.equals(sample.get("ready")) && east.equals(sample.get("displacement"))
                    && east.equals(sample.get("block_offset")), "Invalid block observation " + sample);
            act(S1, Map.of("session", new ProgramFactor.Text(session), "cancel", new ProgramFactor.Logical(true)), 0);
            query(S1, false);
            AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_OBSERVE block=1 cancel=free");
        } finally {
            level.setBlockAndUpdate(source, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(destination, Blocks.AIR.defaultBlockState());
        }
    }

    private static void moveBlock() throws Exception {
        var delta = VectorStudyScene.pearlDelta();
        var offset = new ProgramVector(Math.round(delta.x), Math.round(delta.y), Math.round(delta.z));
        var observed = query(S1, true);
        require(Boolean.TRUE.equals(observed.get("ready")) && session.equals(observed.get("session"))
                && vector(delta).value().equals(observed.get("displacement")) && offset.equals(observed.get("block_offset")),
                "Wrong S1 sample " + observed + " for " + delta);
        var level = player.level();
        var before = player.position();
        var source = player.blockPosition().offset(2, 0, 2);
        var destination = source.offset((int) offset.x(), (int) offset.y(), (int) offset.z());
        require(!source.equals(destination) && level.isEmptyBlock(source) && level.isEmptyBlock(destination),
                "Bad test sites: " + source + " -> " + destination);
        var inputs = Map.<String, ProgramFactor>of("session", new ProgramFactor.Text(session),
                "block", vector(Vec3.atCenterOf(source)));
        var samples = new ArrayList<VectorSpaceEffects.Displacement>();
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        try (var watch = VectorSpaceEffects.watchBlock(player, source, samples::add)) {
            level.setBlockAndUpdate(destination, Blocks.GLASS.defaultBlockState());
            act(S1, inputs, 0, "ACTION_TARGET_UNREACHABLE");
            require(level.getBlockState(source).is(Blocks.STONE) && level.getBlockState(destination).is(Blocks.GLASS)
                    && observed.equals(query(S1, true)), "Blocked copy changed blocks or consumed the sample");
            level.setBlockAndUpdate(destination, Blocks.AIR.defaultBlockState());
            act(S1, inputs, 20);
            require(before.equals(player.position()) && level.isEmptyBlock(source)
                    && level.getBlockState(destination).is(Blocks.STONE), "Block copy failed or moved the caster");
            query(S1, false);
            act(S1, inputs, 0, "ACTION_BINDING_STALE");
            require(samples.isEmpty(), "The copied transfer fed another observer");
            translate(destination, source);
            translate(source, destination);
            var expected = new VectorSpaceEffects.Displacement(Vec3.atCenterOf(source), Vec3.atCenterOf(destination),
                    "block", null);
            require(samples.equals(List.of(expected)), "Expected only the ordinary transfer, received " + samples);
            AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_BLOCK delta={} from={} to={} blocked=0 retry=20 stale=0 native=1",
                    delta, source, destination);
        } finally {
            level.setBlockAndUpdate(source, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(destination, Blocks.AIR.defaultBlockState());
        }
    }

    private static void translate(BlockPos from, BlockPos to) {
        BiPredicate<ServerLevel, BlockPos> allowed = (world, cell) ->
                world == player.level() && (cell.equals(from) || cell.equals(to));
        var plan = BlockSpatialTransfers.prepareTranslation(player, from, to.subtract(from), allowed);
        require(plan.status() == BlockSpatialTransfers.Status.READY && plan.preview() != null,
                "Ordinary transfer failed to prepare " + plan);
        var result = BlockSpatialTransfers.commit(player, plan.preview().id(), allowed);
        require(result.transferred(), "Ordinary transfer failed " + result);
    }

    private static void act(String skill, Map<String, ProgramFactor> inputs, int cost) {
        act(skill, inputs, cost, null);
    }

    private static void act(String skill, Map<String, ProgramFactor> inputs, int cost, String failure) {
        var system = AbilitySystemServer.getSystem(player);
        float before = system.getPlayerAvailableCP(player.getUUID());
        var graph = new Probe(node(skill, false));
        graph.wire(0, "flow", 1, "flow");
        inputs.forEach((port, value) -> {
            ProgramSharedVariables.write(player, CATEGORY, "probe_" + port, new ProgramValue<>(ProgramValueTypes.FACTOR, value));
            graph.wire(graph.variable(port, false), "value", 1, port);
        });
        int sink = graph.variable("result_session", true);
        graph.wire(1, "next", sink, "flow");
        graph.wire(1, "result_session", sink, "value");
        var result = graph.run();
        inputs.keySet().forEach(port -> ProgramSharedVariables.remove(player, CATEGORY, "probe_" + port));
        float paid = before - system.getPlayerAvailableCP(player.getUUID());
        require(failure == null ? result.status() == AbilityProgramService.Status.COMPLETED
                        : result.status() == AbilityProgramService.Status.FAILED && failure.equals(result.reason()),
                skill + " action " + inputs + ": " + result);
        require(Math.abs(paid - cost) < .01, skill + " expected " + cost + " CP, got " + paid);
        var output = ProgramSharedVariables.read(player, CATEGORY, "probe_result_session");
        if (failure != null) {
            require(output.isEmpty(), "Rejected action ran the next node: " + skill);
            return;
        }
        session = (String) ProgramValueTypes.bindFactor(output.orElseThrow(), ProgramValueTypes.TEXT).value();
        ProgramSharedVariables.remove(player, CATEGORY, "probe_result_session");
        if (inputs.containsKey("session") && !skill.equals(T4) && !skill.equals(JOINT))
            require(session.isEmpty(), "Closed action returned a live session " + session);
    }

    private static Map<String, Object> query(String skill, boolean active) {
        var id = node(skill, true);
        var graph = new Probe(id);
        var ports = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(id).defaultSchema().outputs();
        int previous = 0;
        for (var port : ports) {
            int sink = graph.variable(port.name(), true);
            graph.wire(previous, "flow", sink, "flow");
            graph.wire(1, port.name(), sink, "value");
            previous = sink;
        }
        var result = graph.run();
        require(result.status() == AbilityProgramService.Status.COMPLETED, skill + " observation: " + result);
        var values = new HashMap<String, Object>();
        for (var port : ports) {
            var name = "probe_" + port.name();
            var stored = ProgramSharedVariables.read(player, CATEGORY, name).orElseThrow();
            values.put(port.name(), ProgramValueTypes.bindFactor(stored, port.type()).value());
            ProgramSharedVariables.remove(player, CATEGORY, name);
        }
        var ticket = (String) values.get("session");
        require(values.get("active").equals(active) && (active
                ? ticket.equals(session) && ticket.startsWith(player.getUUID() + "/" + skill + "/")
                : ticket.isEmpty() && Boolean.FALSE.equals(values.get("ready"))),
                "Unexpected " + skill + " session " + values);
        return values;
    }

    // The graph exchanges inputs and observations via real shared factor nodes, not direct cast APIs.
    private static final class Probe {
        private final ArrayList<ProgramGraph.Node> nodes = new ArrayList<>();
        private final ArrayList<ProgramGraph.Edge> edges = new ArrayList<>();

        Probe(Identifier id) {
            nodes.add(new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(CATEGORY), 1, new JsonObject()));
            nodes.add(new ProgramGraph.Node(1, id, 1, new JsonObject()));
        }

        int variable(String port, boolean write) {
            var config = new JsonObject();
            config.addProperty("name", "probe_" + port);
            var type = write ? "action/factor_shared_variable_set" : "query/factor_shared_variable";
            int index = nodes.size();
            nodes.add(new ProgramGraph.Node(index, AcademyCraft.academy("program/core/" + type), 1, config));
            return index;
        }

        void wire(int from, String output, int to, String input) {
            edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input)));
        }

        AbilityProgramService.Result run() {
            var graph = new ProgramGraph(nodes, edges);
            var compiled = AcceleratorProgramExecutionBridge.compileFor(player, graph);
            require(compiled.valid(), "Cannot compile " + graph + ": " + compiled.diagnostics());
            var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                    "vector-study", CATEGORY, graph, ProgramEditorLayout.EMPTY);
            return AbilityProgramService.execute(player, 0, program);
        }
    }
}
