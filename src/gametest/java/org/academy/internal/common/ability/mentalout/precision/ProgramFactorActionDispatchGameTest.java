package org.academy.internal.common.ability.mentalout.precision;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.internal.client.ability.program.ProgramConfigurationOptions;
import org.academy.internal.common.ability.accelerator.program.*;
import org.academy.internal.common.ability.aeromanip.program.*;
import org.academy.internal.common.ability.darkmatter.program.ServerDarkmatterProgramRuntime;
import org.academy.internal.common.ability.electromaster.program.*;
import org.academy.internal.common.ability.meltdowner.program.ServerMeltdownerProgramRuntime;
import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.jspecify.annotations.NonNull;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;

/** Runs the authorable action matrix up to transaction staging or the native structure / mental dispatch boundary. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramFactorActionDispatchGameTest {
    private static final Identifier ID = AcademyCraft.academy("precision_factor_action_dispatch");
    private static final Identifier SOURCE = AcademyCraft.academy("program/core/query/factor_shared_variable");
    private static final Identifier TYPE = AcademyCraft.academy("precision_factor_action_dispatch_function");
    private static final Set<String> INLINE_ACTIONS = Set.of("program/core/action/factor_variable_set",
            "program/core/action/factor_variable_clear", "program/core/action/mute", "program/core/action/silence_errors");

    private ProgramFactorActionDispatchGameTest() {}

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        if (!Boolean.getBoolean("academy.precisionAdvancedTasks")) return;
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(ID, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                200, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) { super(data); }

        @Override public void run(GameTestHelper helper) {
            var level = helper.getLevel();
            var rows = new ArrayList<Map<String, Object>>();
            var failures = new ArrayList<String>();
            try (var peer = CapturedProgramPlayer.create(level, UUID.randomUUID(), "factor-probe",
                    helper.absoluteVec(new Vec3(3.5, 2, 3.5)))) {
                var player = peer.player();
                var structure = new ProgramStructureReference(new StructureRef(UUID.randomUUID(),
                        level.dimension().identifier(), AcademyCraft.academy("dispatch_fixture"), 1), UUID.randomUUID());
                for (var definition : AbilityProgramDefinitions.all()) {
                    var category = org.academy.api.common.registries.Registries.ABILITY_CATEGORIES
                            .get(definition.category()).orElseThrow().value();
                    AbilitySystemServer.getSystem(player).setPlayerAbilityCategory(player.getUUID(), category);
                    for (var action : definition.editorCatalog().entries()) {
                        if (action.type().role() != ProgramNodeRole.ACTION || action.presentationStatus()
                                != ProgramEditorNodeCatalog.PresentationStatus.AVAILABLE) continue;
                        var defaults = action.defaultConfiguration().getAsJsonObject();
                        var modes = new LinkedHashSet<JsonObject>();
                        modes.add(defaults);
                        for (var field : defaults.entrySet()) {
                            var previous = List.copyOf(modes);
                            for (var option : ProgramConfigurationOptions.options(action, field.getKey(), field.getValue())) {
                                for (var current : previous) {
                                    var mode = current.deepCopy();
                                    mode.add(field.getKey(), option.value());
                                    modes.add(mode);
                                }
                            }
                        }
                        for (var mode : modes) {
                            var motions = action.id().getPath().endsWith("_center_motion")
                                    ? List.of("velocity", "angular_velocity") : List.of("");
                            for (var motion : motions) {
                                var row = new LinkedHashMap<String, Object>();
                                row.put("category", definition.category().toString());
                                row.put("action", action.id().toString());
                                row.put("configuration", mode);
                                if (!motion.isEmpty()) row.put("motion_input", motion);
                                try {
                                    row.put("dispatch", dispatch(player, definition, action, mode, structure, motion));
                                } catch (RuntimeException | AssertionError failure) {
                                    row.put("failure", failure.toString());
                                    failures.add(definition.category() + "/" + action.id() + " " + mode + " " + failure);
                                }
                                rows.add(row);
                            }
                        }
                    }
                    peer.drain();
                }
                var report = Map.of("passed", failures.isEmpty(), "count", rows.size(), "cases", rows,
                        "scope", "Production VM and action executors through transaction staging, structure and spatial receipts, or native mental handler.");
                Files.writeString(level.getServer().getWorldPath(LevelResource.ROOT).resolve("precision-factor-action-dispatch.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(report));
            } catch (Exception failure) {
                helper.fail(Component.literal(failure.toString()));
                return;
            }
            if (rows.isEmpty() || !failures.isEmpty()) {
                helper.fail(Component.literal(failures.size() + " dispatch failures out of " + rows.size()
                        + " modes: " + failures.stream().limit(3).toList()));
            } else {
                helper.succeed();
            }
        }

        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Factor action dispatch"); }
    }

    private static String dispatch(ServerPlayer player, AbilityProgramDefinition definition,
                                   ProgramEditorNodeCatalog.Entry action, JsonObject mode,
                                   ProgramStructureReference structure, String motion) {
        var catalog = definition.editorCatalog();
        var entry = catalog.entries().stream().filter(node -> node.id().getPath().endsWith("/entry/on_cast"))
                .findFirst().orElseThrow();
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        nodes.add(new ProgramGraph.Node(0, entry.id(), entry.type().schemaVersion(), entry.defaultConfiguration()));
        nodes.add(new ProgramGraph.Node(1, action.id(), action.type().schemaVersion(), mode));
        edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(0, "flow"), new ProgramGraph.Endpoint(1, "flow")));
        var path = action.id().getPath();
        boolean spatial = path.equals("program/meltdowner/action/block_transfer")
                || path.equals("program/meltdowner/action/entity_transfer");
        boolean lease = path.equals("program/core/action/phase_load_chunk");
        boolean flight = path.equals("program/core/action/throw_held_block");
        for (var port : Objects.requireNonNull(catalog.schema(action.id(), mode)).inputs()) {
            boolean motionInput = port.name().equals(motion)
                    || motion.equals("angular_velocity") && port.name().equals("axis");
            boolean entityTransferTarget = action.id().getPath().equals("program/meltdowner/action/entity_transfer")
                    && port.name().equals("entity");
            boolean destination = spatial && port.name().equals("target_position")
                    || path.equals("program/teleport/action/entity_teleport") && port.name().equals("destination");
            if ((!port.required() && !motionInput && !entityTransferTarget && !destination)
                    || port.type().equals(ProgramValueTypes.FLOW)) continue;
            int id = nodes.size();
            String name = "dispatch_" + id;
            var config = new JsonObject();
            config.addProperty("name", name);
            ProgramSharedVariables.write(player, definition.category(), name, new ProgramValue<>(ProgramValueTypes.FACTOR,
                    factor(player, port, mode, structure)));
            nodes.add(new ProgramGraph.Node(id, SOURCE, 1, config));
            edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(id, "value"), new ProgramGraph.Endpoint(1, port.name())));
        }
        var result = definition.compile(new ProgramGraph(nodes, edges), action.type().scope().requiredCapabilities());
        if (!result.valid()) throw new AssertionError(result.diagnostics());
        var transaction = spatial || lease ? ProgramActionTransaction.sequential() : new ProgramActionTransaction();
        var invocation = new ProgramInvocationContext(UUID.randomUUID(), 0, null, null, 0, null, null, null);
        var callbacks = new ArrayList<String>();
        var time = player.level().getGameTime();
        ProgramVmResult vm;
        if (definition.category().getPath().equals("mentalout")) {
            var execution = PrecisionProgramExecutionBridge.prepareNative(Objects.requireNonNull(result.program()),
                    PrecisionProgramRuntimeView.server(player), new ServerProgramTargetResolver(player, 48, 32), transaction,
                    (context, kind, config, inputs) -> {
                        callbacks.add(kind.name());
                        return ProgramNodeStep.next("flow");
                    }, invocation, player.level()::getGameTime);
            vm = execution.run(time);
        } else {
            var environment = environment(player, definition.category().getPath(), structure, callbacks);
            var session = new ProgramVm.Session(Objects.requireNonNull(result.program()));
            var frame = new ProgramExecutionFrame(transaction, environment, invocation, null);
            vm = session.run(time, 256, definition.executors(), frame);
            for (int i = 0; !flight && vm.status() == ProgramVmResult.Status.SUSPENDED && i < 8; i++) {
                vm = session.run(session.wakeAt(), 256, definition.executors(), frame);
            }
        }
        int staged = transaction.size();
        transaction.abort();
        if (lease && vm.status() == ProgramVmResult.Status.FAILED && vm.nodeId() == 1
                && vm.diagnostic() == ProgramVmDiagnostic.PHASE_CHUNK_LOCKED && staged == 0)
            return "unauthorized lease refused";
        // Launch state is installed by settlement. Retrying before settlement would stage a second launch.
        if (flight && vm.status() == ProgramVmResult.Status.SUSPENDED && vm.nodeId() == 1 && staged == 1)
            return "launch staged";
        if (vm.status() != ProgramVmResult.Status.COMPLETED || invocation.runTrace().steps().stream()
                .noneMatch(step -> step.nodeId() == 1 && step.flowOutput().equals("flow"))) {
            throw new AssertionError(vm + " " + invocation.runTrace().steps());
        }
        if (!callbacks.isEmpty()) return String.join(", ", callbacks);
        if (staged > 0) return "transaction staged";
        if (INLINE_ACTIONS.contains(action.id().getPath())) return "inline VM action";
        throw new AssertionError("Action completed without dispatch or transaction");
    }

    private static ProgramFactor factor(ServerPlayer player, ProgramPortDefinition port,
                                        JsonObject mode, ProgramStructureReference structure) {
        String name = port.name();
        var position = new ProgramFactor.Vector(new ProgramVector(player.getX() + 2, player.getY(),
                player.getZ() + (name.equals("target_position") ? 3 : 2)));
        var entity = new ProgramFactor.Entity(player.getUUID());
        if (port.type().equals(ProgramValueTypes.VECTOR)) {
            if (name.equals("angular_velocity") || name.equals("axis")) return new ProgramFactor.Vector(new ProgramVector(0, 1, 0));
            if (name.contains("direction") || name.equals("offset") || name.equals("motion") || name.equals("velocity")) {
                return new ProgramFactor.Vector(name.equals("plane_direction")
                        ? new ProgramVector(0, 1, 0) : new ProgramVector(0, 0, 1));
            }
            return position;
        }
        if (port.type().equals(ProgramValueTypes.FLOAT)) return new ProgramFactor.Numeric(1);
        if (port.type().equals(ProgramValueTypes.TEXT)) return new ProgramFactor.Text("dispatch");
        if (port.type().equals(ProgramValueTypes.BOOLEAN)) return new ProgramFactor.Logical(true);
        if (port.type().equals(ProgramValueTypes.FACTOR_COLLECTION)) {
            if (name.contains("structure")) return new ProgramFactor.Collection(List.of(new ProgramFactor.Structure(structure)));
            if (name.equals("direction")) return new ProgramFactor.Collection(List.of(new ProgramFactor.Vector(new ProgramVector(0, 0, 1))));
            return new ProgramFactor.Collection(List.of(name.contains("block") || name.contains("position") ? position : entity));
        }
        if (!port.type().equals(ProgramValueTypes.FACTOR)) throw new AssertionError("Unhandled port " + port);
        if (name.contains("structure")) return new ProgramFactor.Structure(structure);
        if (name.contains("position") || name.equals("destination")) return position;
        if (mode.has("target_type") && name.equals("target")) {
            return switch (mode.get("target_type").getAsString()) {
                case "block" -> position;
                case "structure" -> new ProgramFactor.Structure(structure);
                default -> entity;
            };
        }
        return entity;
    }

    private static Object environment(ServerPlayer player, String category, ProgramStructureReference structure,
                                      List<String> callbacks) {
        var delegate = switch (category) {
            case "accelerator" -> new ServerAcceleratorProgramRuntime(player);
            case "aeromanip" -> new ServerAeromanipProgramRuntime(player);
            case "electromaster" -> new ServerElectromasterProgramRuntime(player);
            case "darkmatter" -> new ServerDarkmatterProgramRuntime(player);
            case "meltdowner" -> new ServerMeltdownerProgramRuntime(player);
            case "teleport" -> new ServerTeleportProgramRuntime(player);
            default -> throw new AssertionError("Unknown category " + category);
        };
        return Proxy.newProxyInstance(delegate.getClass().getClassLoader(), delegate.getClass().getInterfaces(),
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isStructureValid" -> {
                            return structure.equals(args[0]);
                        }
                        case "prepareTransfer" -> {
                            if (args[1].equals(args[2])) throw new AssertionError("Transfer source and destination collapsed");
                            if (Boolean.FALSE.equals(args[0]) && !player.getUUID().equals(args[3])) {
                                throw new AssertionError("Entity transfer lost the selected target UUID");
                            }
                            callbacks.add(method.getName());
                            return new SpatialReceipt();
                        }
                        case "moveStructures", "spinStructures" -> {
                            callbacks.add(method.getName());
                            return ProgramStructureOrientationRuntime.Operation.completed("fixture");
                        }
                        case "extractStructure" -> {
                            callbacks.add(method.getName());
                            var receipt = ProgramStructureOperationResult.completed("fixture", structure.reference());
                            if (delegate instanceof AcceleratorProgramRuntime) return AcceleratorProgramRuntime.StructureOperation.structure(structure, receipt);
                            if (delegate instanceof AeromanipProgramRuntime) return AeromanipProgramRuntime.StructureOperation.structure(structure, receipt);
                            return ElectromasterProgramRuntime.StructureOperation.structure(structure, receipt);
                        }
                    }
                    try {
                        return method.invoke(delegate, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
    }

    private static final class SpatialReceipt implements SpatialTransferOperations.Handle {
        private final UUID id = UUID.randomUUID();
        private SpatialTransferOperations.Status status = SpatialTransferOperations.Status.READY;
        @Override public UUID id() { return id; }
        @Override public SpatialTransferOperations.Status status() { return status; }
        @Override public String detail() { return "fixture"; }
        @Override public SpatialTransferOperations.Preview preview() { return null; }
        @Override public int remainingTicks() { return 0; }
        @Override public boolean select(UUID target) { throw new AssertionError("Unexpected target selection"); }
        @Override public boolean commit() {
            if (status != SpatialTransferOperations.Status.READY) throw new AssertionError("Duplicate transfer commit");
            status = SpatialTransferOperations.Status.TRANSFERRED;
            return true;
        }
        @Override public void cancel() { status = SpatialTransferOperations.Status.CANCELLED; }
    }
}
