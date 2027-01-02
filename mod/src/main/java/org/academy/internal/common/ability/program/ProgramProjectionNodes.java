package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.registries.Registries;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.teleport.program.TeleportProgramRuntime;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.academy.api.common.ability.program.ProgramPortDefinition.*;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;

@EventBusSubscriber
public final class ProgramProjectionNodes {
    private ProgramProjectionNodes() {
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.Keys.PROGRAM_NODE_TYPES, helper -> {
            for (var entry : entries()) helper.register(entry.id(), entry);
        });
    }

    static List<Node> entries() {
        if (!ProgramSpacePolicy.installed()) return List.of();
        if (ProgramSpacePolicy.crossingSkill().isEmpty()) return Catalog.NODES;
        return Stream.concat(Catalog.NODES.stream(), Catalog.LOADING.stream()).toList();
    }

    private static Node query(String path, List<ProgramPortDefinition> inputs,
                              List<ProgramPortDefinition> outputs, ProgramNodeExecution<Boolean> executor) {
        return new Node("query/" + path, new ProgramNodeSchema(inputs, outputs), executor);
    }

    private static @Nullable ProgramWorldPosition address(ProgramInputView inputs) {
        var dimension = Identifier.tryParse((String) inputs.requireCompatible("dimension", TEXT).value());
        var point = (ProgramVector) inputs.requireCompatible("position", VECTOR).value();
        return dimension == null ? null : new ProgramWorldPosition(dimension, point.x(), point.y(), point.z());
    }

    private static ProgramNodeStep load(ProgramExecutionContext context, Boolean ignored, ProgramInputView inputs) {
        var address = address(inputs);
        if (address == null)
            throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_INPUT_INVALID, "dimension", null);
        if (!((ExtensionExecutionView) context).prepareChunk(address)) return ProgramNodeStep.retry(1);

        return ProgramNodeStep.next("flow", coordinate(context, ignored, inputs).outputs());
    }

    private static ProgramNodeStep chunkStatus(ProgramExecutionContext context, Boolean ignored, ProgramInputView inputs) {
        var status = ProgramChunkLeases.status(caster(context), address(inputs));
        return ProgramNodeStep.data(Map.of("available", new ProgramValue<>(BOOLEAN, status.ready()),
                "reason", new ProgramValue<>(TEXT, status.reason()),
                "ticks", new ProgramValue<>(FLOAT, (double) status.ticks())));
    }

    private static ProgramNodeStep coordinate(ProgramExecutionContext context, Boolean ignored, ProgramInputView inputs) {
        var point = address(inputs);
        var target = point == null ? null : ProgramProjection.at(caster(context), point);
        ProgramFactor value = target == null ? ProgramFactor.Empty.INSTANCE : handles(context).issue(target);
        return ProgramNodeStep.data(Map.of(
                "value", new ProgramValue<>(FACTOR, value),
                "available", new ProgramValue<>(BOOLEAN, target != null),
                "blocks", new ProgramValue<>(FACTOR_COLLECTION,
                        new ProgramFactor.Collection(target == null ? List.of() : List.of(value)))));
    }

    private static ProgramNodeStep origin(ProgramExecutionContext context, Boolean ignored, ProgramInputView inputs) {
        var actor = caster(context);
        var handles = handles(context);
        var point = handles.find((ProgramFactor) inputs.requireCompatible("value", FACTOR).value());
        double radius = inputs.first("radius").map(input -> ((Number) input.value()).doubleValue()).orElse(8.0);
        if (!Double.isFinite(radius) || radius <= 0
                || (!ProgramSpacePolicy.canProject(actor) && radius > ProgramFactorSpatialNodes.queryLimit(actor))) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.QUERY_RADIUS_INVALID, "radius");
        }
        var direction = inputs.first("direction").map(input -> {
            var vector = ((ProgramVector) input.value()).direction();
            return new Vec3(vector.x(), vector.y(), vector.z());
        }).orElse(null);
        var targets = point == null ? List.<ProgramFactor>of()
                : ProgramProjectionIndex.near(actor, handles, point, radius, direction, ((ExtensionExecutionView) context).selection());
        return ProgramNodeStep.data(Map.of("targets", new ProgramValue<>(FACTOR_COLLECTION,
                new ProgramFactor.Collection(targets))));
    }

    private static ProgramNodeStep targets(ProgramExecutionContext context, Boolean ignored, ProgramInputView inputs) {
        var filter = new ProgramProjectionIndex.Filter(identifier(inputs, "dimension"), identifier(inputs, "entity_kind"));
        var page = ProgramProjectionIndex.list(caster(context), handles(context), filter,
                inputs.first("cursor").map(input -> (String) input.value()).orElse(""));
        return ProgramNodeStep.data(Map.of(
                "targets", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(page.values())),
                "cursor", new ProgramValue<>(TEXT, page.cursor())));
    }

    private static @Nullable Identifier identifier(ProgramInputView inputs, String port) {
        var text = inputs.first(port).map(input -> (String) input.value()).orElse("");
        if (text.isEmpty()) return null;
        var id = Identifier.tryParse(text);
        if (id == null) throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_INPUT_INVALID, port);
        return id;
    }

    private static ProgramNodeStep status(ProgramExecutionContext context, Boolean ignored, ProgramInputView inputs) {
        var actor = caster(context);
        var target = handles(context).find((ProgramFactor) inputs.requireCompatible("value", FACTOR).value());
        boolean query = target != null && target.available(actor, false);
        boolean action = query && target.available(actor, true);
        var reason = !ProgramSpacePolicy.canProject(actor) ? "UNAUTHORIZED" : !query ? "UNLOADED" : action ? "OK" : "READ_ONLY";
        if (action && inputs.first("destination").isPresent()) {
            var end = (ProgramFactor) inputs.requireCompatible("destination", FACTOR).value();
            var destination = handles(context).find(end);
            if (inputs.requireCompatible("value", FACTOR).value() instanceof ProgramFactor.Projection subject
                    && subject.entity().isPresent() && end instanceof ProgramFactor.Projection point
                    && destination != null
                    && context.targetResolver().orElseThrow() instanceof TeleportProgramRuntime teleport) {
                ProgramWorldPosition resolvedDestination = null;
                if (destination.isEntityProjection() && destination.available(actor, false)) {
                    var entity = destination.requireEntity(actor);
                    resolvedDestination = new ProgramWorldPosition(entity.level().dimension().identifier(),
                            entity.getX(), entity.getY(), entity.getZ());
                } else if (destination.blockAvailable(actor, false)) {
                    resolvedDestination = point.address();
                }
                action = resolvedDestination != null && teleport.isSpaceSafe(target, resolvedDestination);
            } else {
                action = false;
            }
            if (!action) reason = "UNAVAILABLE";
        }
        return ProgramNodeStep.data(Map.of("available", new ProgramValue<>(BOOLEAN, query),
                "executable", new ProgramValue<>(BOOLEAN, action), "reason", new ProgramValue<>(TEXT, reason)));
    }

    private static ServerPlayer caster(ProgramExecutionContext context) {
        return (ServerPlayer) context.targetResolver().orElseThrow().caster();
    }

    private static ProgramProjection.Handles handles(ProgramExecutionContext context) {
        return ((ExtensionExecutionView) context).projections();
    }

    static final class Catalog {
        static final String LOAD_CHUNK = "action/phase_load_chunk";
        static final String CHUNK_STATUS = "query/phase_chunk_status";
        private static final List<ProgramPortDefinition> ADDRESS = List.of(
                requiredInput("dimension", TEXT), requiredInput("position", VECTOR));
        static final List<Node> LOADING = List.of(
                new Node(LOAD_CHUNK, new ProgramNodeSchema(List.of(
                        new ProgramPortDefinition("flow", FLOW, true, UNBOUNDED_CONNECTIONS),
                        requiredInput("dimension", TEXT), requiredInput("position", VECTOR)), List.of(
                        new ProgramPortDefinition("flow", FLOW, false, 1),
                        output("value", FACTOR), output("blocks", FACTOR_COLLECTION), output("available", BOOLEAN))),
                        ProgramProjectionNodes::load),
                new Node(CHUNK_STATUS, new ProgramNodeSchema(ADDRESS,
                        List.of(output("available", BOOLEAN), output("reason", TEXT), output("ticks", FLOAT))),
                        ProgramProjectionNodes::chunkStatus));
        static final List<Node> NODES = List.of(
                query("phase_coordinate", ADDRESS,
                        List.of(output("value", FACTOR), output("blocks", FACTOR_COLLECTION), output("available", BOOLEAN)),
                        ProgramProjectionNodes::coordinate),
                query("phase_origin", List.of(requiredInput("value", FACTOR), optionalInput("direction", VECTOR),
                                optionalInput("radius", FLOAT)),
                        List.of(output("targets", FACTOR_COLLECTION)), ProgramProjectionNodes::origin),
                query("phase_targets", List.of(optionalInput("dimension", TEXT), optionalInput("entity_kind", TEXT),
                                optionalInput("cursor", TEXT)),
                        List.of(output("targets", FACTOR_COLLECTION), output("cursor", TEXT)), ProgramProjectionNodes::targets),
                query("phase_status", List.of(requiredInput("value", FACTOR), optionalInput("destination", FACTOR)),
                        List.of(output("available", BOOLEAN), output("executable", BOOLEAN), output("reason", TEXT)),
                        ProgramProjectionNodes::status));
    }

    record Node(String path, ProgramNodeSchema schema, ProgramNodeExecution<Boolean> execution)
            implements ProgramNodeExtension<Boolean> {
        Identifier id() {
            return AcademyCraft.academy("program/core/" + path);
        }

        @Override
        public Codec<Boolean> configurationCodec() {
            return MapCodec.unit(false).codec();
        }

        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public ProgramNodeSchema schema(Boolean ignored) {
            return schema;
        }

        @Override
        public List<ProgramConfigurationPort> configurationPorts(Boolean ignored) {
            return List.of();
        }

        boolean loadsChunk() {
            return Catalog.LOAD_CHUNK.equals(path);
        }

        @Override
        public ProgramNodeRole role() {
            return loadsChunk() ? ProgramNodeRole.ACTION : ProgramNodeRole.QUERY;
        }

        @Override
        public ProgramNodePurity purity() {
            return loadsChunk() ? ProgramNodePurity.ACTION : ProgramNodePurity.WORLD_QUERY;
        }

        @Override
        public ProgramNodeScope scope() {
            if (loadsChunk() || Catalog.CHUNK_STATUS.equals(path)) {
                return new ProgramNodeScope(Set.of(), Set.of(ProgramSpacePolicy.crossingSkill().orElseThrow()));
            }
            return ProgramNodeScope.COMMON;
        }

        @Override
        public ProgramNodeEditorMetadata editorMetadata() {
            var group = loadsChunk() ? ProgramNodeEditorMetadata.Group.ACTION : ProgramNodeEditorMetadata.Group.TARGET;
            return new ProgramNodeEditorMetadata(new JsonObject(), group,
                    "screen.academy.program.node." + path.replace('/', '.'), "screen.academy.program.port.");
        }
    }
}
