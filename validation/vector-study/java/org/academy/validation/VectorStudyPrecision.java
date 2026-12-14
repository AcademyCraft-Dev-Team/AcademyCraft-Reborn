package org.academy.validation;

import com.google.gson.JsonObject;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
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
import org.academy.api.common.ability.AbilityActorProfile;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.*;
import org.academy.api.server.ability.AbilityCastResult;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.HostileTargets;
import org.academy.api.server.ability.program.AbilityProgramService;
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
        if (skill.equals(S1)) return Identifier.parse(NS + "program/accelerator/" + (query ? "measure/" : "write/") + skill);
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
                case 5 -> legacyIsolation();
                case 30 -> moveBlock();
                case 120 -> manualTranslation();
                case 210 -> moveSelf();
                case 275 -> moveMob();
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

    private static void legacyIsolation() {
        for (var group : List.of("action", "query")) {
            var id = Identifier.parse(NS + "program/accelerator/" + group + "/" + S1);
            var probe = new Probe(id);
            if (group.equals("action")) probe.wire(0, "flow", 1, "flow");
            else {
                int sink = probe.variable("session", true);
                probe.wire(0, "flow", sink, "flow");
                probe.wire(1, "session", sink, "value");
            }
            var compiled = AcceleratorProgramExecutionBridge.compileFor(player, new ProgramGraph(probe.nodes, probe.edges));
            require(!compiled.valid() && compiled.diagnostics().stream().anyMatch(d -> d.nodeId() == 1
                    && d.code() == ProgramDiagnosticCode.MIGRATION_REQUIRED), "Legacy graph active " + compiled.diagnostics());
        }
        AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_MIGRATION old_action=paused old_query=paused");
    }

    private static void manualTranslation() throws ReflectiveOperationException {
        var level = player.level();
        var before = player.position();
        var system = AbilitySystemServer.getSystem(player);
        float cp = system.getPlayerAvailableCP(player.getUUID());
        var source = player.blockPosition().east(2);
        var sites = List.of(source, source.above(), source.above(3));
        require(sites.stream().allMatch(level::isEmptyBlock), "Manual test site occupied");
        try {
            level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
            player.setXRot(-90);
            manualPacket("BEGIN", 1, source, 1);
            manualPacket("END", 1, source, 1);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(source));
            manualPacket("BEGIN", 2, source, 1);
            manualPacket("CANCEL", 2, source, 1);
            manualPacket("END", 2, source, 1);
            manualPacket("BEGIN", 3, source, 1);
            level.setBlockAndUpdate(source, Blocks.GLASS.defaultBlockState());
            manualPacket("END", 3, source, 1);
            require(level.getBlockState(source).is(Blocks.GLASS) && level.isEmptyBlock(source.above())
                    && before.equals(player.position()) && system.getPlayerAvailableCP(player.getUUID()) == cp,
                    "Missed, canceled or stale input moved an object or spent CP");
            manualPacket("BEGIN", 4, source, 1);
            player.setXRot(-90);
            manualPacket("END", 3, source, 1);
            manualPacket("END", 4, source, 3);
            manualPacket("END", 4, source, 3);
            require(level.isEmptyBlock(source) && level.getBlockState(source.above(3)).is(Blocks.GLASS)
                    && before.equals(player.position()) && Math.abs(cp - system.getPlayerAvailableCP(player.getUUID()) - 20) < .01,
                    "Manual translation did not use the locked target and adjusted distance");
            AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_MANUAL missed=0 canceled=0 replaced=0 locked=3 cost=20");
        } finally {
            for (var cell : sites) level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
        }
    }

    private static void manualPacket(String stage, long nonce, BlockPos source, int distance) throws ReflectiveOperationException {
        String pkg = "org.academy.inverse.neoforge.";
        var topic = Class.forName(pkg + "VectorTopic");
        var action = Class.forName(pkg + "VectorPackets$Command");
        var packet = Class.forName(pkg + "VectorPackets$Request");
        var ctor = packet.getDeclaredConstructor(action, topic, long.class, int.class, int.class, int.class, int.class, long.class);
        ctor.setAccessible(true);
        var command = action.getDeclaredField("TRANSLATE_" + stage);
        command.setAccessible(true);
        var value = ctor.newInstance(command.get(null), topic.getField("S1").get(null), nonce, 1, distance, 0, 0, source.asLong());
        var method = Class.forName(pkg + "VectorResearch").getDeclaredMethod("request", ServerPlayer.class, packet);
        method.setAccessible(true);
        method.invoke(null, player, value);
    }

    private static void moveBlock() {
        var level = player.level();
        var before = player.position();
        var right = player.blockPosition().north(2).west();
        var left = right.west();
        var sites = List.of(left, right, left.above(3), right.above(3));
        require(sites.stream().allMatch(level::isEmptyBlock), "Translation test site occupied");
        try {
            var pair = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
            level.setBlock(left, pair.setValue(ChestBlock.TYPE, ChestType.LEFT), 2);
            level.setBlock(right, pair.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
            ((ChestBlockEntity) level.getBlockEntity(left)).setItem(0, new ItemStack(Items.IRON_INGOT, 3));
            ((ChestBlockEntity) level.getBlockEntity(right)).setItem(0, new ItemStack(Items.GOLD_INGOT, 5));
            level.setBlockAndUpdate(left.above(3), Blocks.GLASS.defaultBlockState());
            var source = vector(Vec3.atCenterOf(right));
            var delta = vector(new Vec3(0, 3, 0));
            var end = vector(Vec3.atCenterOf(right.above(3)));
            var config = new JsonObject();
            var input = Map.<String, ProgramFactor>of("target", source, "delta", delta);
            var blocked = translation(false, config, input, 0);
            require(!((boolean) blocked.get("success")) && blocked.get("reason").equals("blocked")
                    && level.getBlockState(left.above(3)).is(Blocks.GLASS) && level.isEmptyBlock(right.above(3)),
                    "One-sided obstruction changed the destination: " + blocked);
            inventory(left, right);
            level.setBlockAndUpdate(left.above(3), Blocks.AIR.defaultBlockState());
            var previewConfig = new JsonObject();
            previewConfig.addProperty("mode", "absolute");
            var preview = translation(true, previewConfig, Map.of("target", source, "endpoint", end), 0);
            require(Boolean.TRUE.equals(preview.get("success")) && preview.get("cost").equals(20d)
                    && preview.get("cooldown").equals(0d) && end.value().equals(preview.get("destination"))
                    && delta.value().equals(preview.get("displacement")), "Wrong S1 preflight " + preview);
            inventory(left, right);
            var receipt = translation(false, config, input, 20);
            require(Boolean.TRUE.equals(receipt.get("success")) && end.value().equals(receipt.get("destination"))
                    && delta.value().equals(receipt.get("displacement")) && before.equals(player.position())
                    && level.isEmptyBlock(left) && level.isEmptyBlock(right), "S1 failed: " + receipt);
            inventory(left.above(3), right.above(3));
            var again = translation(false, config, Map.of("target", end, "delta", delta), 0);
            require(again.get("reason").equals("cooldown"), "Duplicate not blocked " + again);
            AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_BLOCK up=3 paired=2 iron=3 gold=5 blocked=0 preview=0 retry=20 duplicate=0");
        } finally {
            for (var cell : sites) {
                if (level.getBlockEntity(cell) instanceof ChestBlockEntity chest) chest.clearContent();
                level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static void inventory(BlockPos left, BlockPos right) {
        var level = player.level();
        var iron = ((ChestBlockEntity) level.getBlockEntity(left)).getItem(0);
        var gold = ((ChestBlockEntity) level.getBlockEntity(right)).getItem(0);
        require(iron.is(Items.IRON_INGOT) && iron.getCount() == 3 && gold.is(Items.GOLD_INGOT)
                && gold.getCount() == 5 && level.getBlockState(left).getValue(ChestBlock.TYPE) == ChestType.LEFT
                && level.getBlockState(right).getValue(ChestBlock.TYPE) == ChestType.RIGHT, "Changed double chest or inventory");
    }

    private static void moveSelf() {
        var config = new JsonObject();
        config.addProperty("target_type", "entity");
        config.addProperty("mode", "absolute");
        var end = player.position().add(0, 1, 0);
        var input = Map.<String, ProgramFactor>of("target", new ProgramFactor.Entity(player.getUUID()), "endpoint", vector(end));
        var result = translation(false, config, input, 20);
        require(Boolean.TRUE.equals(result.get("success")) && player.position().distanceToSqr(end) < 1e-8,
                "Explicit self translation failed: " + result);
        AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_SELF absolute={} cost=20", end);
    }

    private static void moveMob() throws ReflectiveOperationException {
        var level = player.level();
        var cell = player.blockPosition().offset(2, 2, 0);
        var wall = cell.south();
        var end = cell.south(2);
        var cells = List.of(cell.below(), wall, end.below());
        require(cells.stream().allMatch(level::isEmptyBlock), "Mob translation area occupied");
        var mob = Objects.requireNonNull(EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND));
        try {
            for (var pos : cells) level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            var origin = Vec3.atBottomCenterOf(cell);
            mob.setPos(origin.add(0, 1, 0));
            require(level.addFreshEntity(mob), "Could not create test actor");
            var move = Class.forName("org.academy.inverse.neoforge.VectorEntityExecutor")
                    .getMethod("translate", LivingEntity.class, LivingEntity.class, Vec3.class);
            var s1 = Identifier.parse(NS + S1);
            var down = new Vec3(0, -1, 0);
            require(move.invoke(null, mob, mob, down) == AbilityCastResult.NO_ABILITY, "Unauthorized S1 actor");
            EntityAbilityService.assign(mob, new AbilityActorProfile(AcademyCraft.academy("study_probe"),
                    CATEGORY, 5, 50, 1, 1, List.of(s1)));
            var npc = move.invoke(null, mob, mob, down);
            require(npc == AbilityCastResult.ACCEPTED && mob.position().equals(origin)
                    && EntityAbilityService.snapshot(mob).availableCp() == 30
                    && !EntityAbilityService.isRunning(mob, s1), "S1 actor transfer or payment failed: " + npc);
            require(HostileTargets.mark(player, mob), "Could not establish hostility");
            var config = new JsonObject();
            config.addProperty("target_type", "entity");
            config.addProperty("z", 2);
            config.addProperty("y", 0);
            var input = Map.<String, ProgramFactor>of("target", new ProgramFactor.Entity(mob.getUUID()));
            var blocked = translation(false, config, input, 0);
            require(blocked.get("reason").equals("blocked") && mob.position().equals(origin), "Wall bypass: " + blocked);
            level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            var result = translation(false, config, input, 20);
            require(Boolean.TRUE.equals(result.get("success")) && mob.position().equals(Vec3.atBottomCenterOf(end)),
                    "Hostile translation failed: " + result);
            AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_MOB actor=20 unauthorized=0 wall=0 hostile=20");
        } finally {
            mob.discard();
            for (var pos : cells) level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
    }

    private static Map<String, Object> translation(boolean measure, JsonObject config, Map<String, ProgramFactor> inputs, int cost) {
        var system = AbilitySystemServer.getSystem(player);
        float before = system.getPlayerAvailableCP(player.getUUID());
        var id = node(S1, measure);
        var graph = new Probe(id, config);
        if (!measure) graph.wire(0, "flow", 1, "flow");
        graph.inputs(inputs);
        var values = graph.readOutputs(id, measure);
        inputs.keySet().forEach(port -> ProgramSharedVariables.remove(player, CATEGORY, "probe_" + port));
        float paid = before - system.getPlayerAvailableCP(player.getUUID());
        require(Math.abs(paid - cost) < .01, "Translation expected " + cost + " CP, got " + paid + ": " + values);
        return values;
    }

    private static void act(String skill, Map<String, ProgramFactor> inputs, int cost) {
        var system = AbilitySystemServer.getSystem(player);
        float before = system.getPlayerAvailableCP(player.getUUID());
        var graph = new Probe(node(skill, false));
        graph.wire(0, "flow", 1, "flow");
        graph.inputs(inputs);
        int sink = graph.variable("result_session", true);
        graph.wire(1, "next", sink, "flow");
        graph.wire(1, "result_session", sink, "value");
        var result = graph.run();
        inputs.keySet().forEach(port -> ProgramSharedVariables.remove(player, CATEGORY, "probe_" + port));
        float paid = before - system.getPlayerAvailableCP(player.getUUID());
        require(result.status() == AbilityProgramService.Status.COMPLETED,
                skill + " action " + inputs + ": " + result);
        require(Math.abs(paid - cost) < .01, skill + " expected " + cost + " CP, got " + paid);
        var output = ProgramSharedVariables.read(player, CATEGORY, "probe_result_session");
        session = (String) ProgramValueTypes.bindFactor(output.orElseThrow(), ProgramValueTypes.TEXT).value();
        ProgramSharedVariables.remove(player, CATEGORY, "probe_result_session");
        if (inputs.containsKey("session") && !skill.equals(T4) && !skill.equals(JOINT))
            require(session.isEmpty(), "Closed action returned a live session " + session);
    }

    private static Map<String, Object> query(String skill, boolean active) {
        var id = node(skill, true);
        var values = new Probe(id).readOutputs(id, true);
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
            this(id, new JsonObject());
        }

        Probe(Identifier id, JsonObject config) {
            nodes.add(new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(CATEGORY), 1, new JsonObject()));
            nodes.add(new ProgramGraph.Node(1, id, 1, config));
        }

        void inputs(Map<String, ProgramFactor> inputs) {
            inputs.forEach((port, value) -> {
                ProgramSharedVariables.write(player, CATEGORY, "probe_" + port, new ProgramValue<>(ProgramValueTypes.FACTOR, value));
                wire(variable(port, false), "value", 1, port);
            });
        }

        Map<String, Object> readOutputs(Identifier id, boolean query) {
            var ports = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(id).defaultSchema().outputs()
                    .stream().filter(port -> !port.type().equals(ProgramValueTypes.FLOW)).toList();
            int previous = query ? 0 : 1;
            for (var port : ports) {
                int sink = variable(port.name(), true);
                wire(previous, previous == 1 ? "next" : "flow", sink, "flow");
                wire(1, port.name(), sink, "value");
                previous = sink;
            }
            var result = run();
            require(result.status() == AbilityProgramService.Status.COMPLETED, id + ": " + result);
            var values = new HashMap<String, Object>();
            for (var port : ports) {
                var name = "probe_" + port.name();
                var stored = ProgramSharedVariables.read(player, CATEGORY, name).orElseThrow();
                values.put(port.name(), ProgramValueTypes.bindFactor(stored, port.type()).value());
                ProgramSharedVariables.remove(player, CATEGORY, name);
            }
            return values;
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
