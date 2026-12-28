package org.academy.internal.common.ability.aeromanip.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.ability.program.ProgramPortDefinition;
import org.academy.api.common.ability.program.ProgramValueType;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.migrate.ProgramGraphMigrator;
import org.academy.internal.common.ability.program.registry.ProgramNodeLookup;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * Explicit Aeromanip graph migrations. The legacy {@code action/launch_block_structure} node is
 * rewritten into the unified {@code action/structure/extract → control → launch} subgraph while
 * keeping every original port (flow, block, direction) and configuration field
 * (power, structure radius, duration, restore_when_settled) readable.
 */
public final class AeromanipProgramGraphMigrations {
    public static final String LEGACY_UNPARSEABLE_CONFIGURATION =
            "legacy_launch_block_structure_configuration_unparsed";

    private AeromanipProgramGraphMigrations() {
    }

    public static ProgramGraphMigrator create() {
        return ProgramGraphMigrator.builder()
                .rewrite(new ProgramGraphMigrator.NodeRewrite() {
                    @Override public Identifier legacyId() {
                        return AeromanipProgramNodeIds.LAUNCH_BLOCK_STRUCTURE;
                    }

                    @Override public ProgramGraphMigrator.@Nullable Rewrite rewrite(
                            ProgramGraph.Node node, ProgramNodeLookup lookup) {
                        return rewriteLegacyLaunch(node, lookup, new ProgramGraph(List.of(node), List.of()));
                    }

                    @Override public ProgramGraphMigrator.@Nullable Rewrite rewrite(
                            ProgramGraph.Node node, ProgramNodeLookup lookup, ProgramGraph graph) {
                        return rewriteLegacyLaunch(node, lookup, graph);
                    }
                })
                .audit(ProgramGraphMigrator.audit(
                        AeromanipProgramNodeIds.LAUNCH_BLOCK_STRUCTURE,
                        _ -> LEGACY_UNPARSEABLE_CONFIGURATION))
                .build();
    }

    private static ProgramGraphMigrator.@Nullable Rewrite rewriteLegacyLaunch(
            ProgramGraph.Node node,
            ProgramNodeLookup lookup,
            ProgramGraph graph
    ) {
        if (!node.configuration().isJsonObject()) return null;
        var legacy = node.configuration().getAsJsonObject();
        var parsed = AeromanipProgramNodeCatalog.BlockStructureLaunchConfiguration.CODEC
                .parse(JsonOps.INSTANCE, legacy)
                .result()
                .orElse(null);
        if (parsed == null) return null;
        var extractId = AeromanipProgramNodeIds.STRUCTURE_EXTRACT;
        var controlId = AeromanipProgramNodeIds.STRUCTURE_CONTROL;
        var launchId = AeromanipProgramNodeCatalog.unifiedIdForLegacy(node.type());
        if (lookup.find(extractId) instanceof ProgramFactorCatalog.Adapter<?>) {
            if (ProgramValueTypes.BLOCK_POSITION.equals(sourceType(graph, lookup, node.id(), "block"))) {
                extractId = AeromanipProgramNodeIds.STRUCTURE_EXTRACT_LEGACY;
            } else {
                controlId = ProgramFactorCatalog.variant(controlId);
            }
            if (!ProgramValueTypes.DIRECTION.equals(sourceType(graph, lookup, node.id(), "direction"))) {
                launchId = ProgramFactorCatalog.variant(launchId);
            }
        }
        if (controlId == null || launchId == null) return null;
        var extractType = lookup.find(extractId);
        var controlType = lookup.find(controlId);
        var launchType = lookup.find(launchId);
        if (extractType == null || controlType == null || launchType == null) return null;
        var extract = new ProgramGraph.Node(
                0,
                extractId,
                extractType.schemaVersion(),
                AeromanipProgramNodeCatalog.legacyExtractConfiguration(legacy)
        );
        var control = new ProgramGraph.Node(
                1,
                controlId,
                controlType.schemaVersion(),
                new JsonObject()
        );
        var launch = new ProgramGraph.Node(
                2,
                launchId,
                launchType.schemaVersion(),
                AeromanipProgramNodeCatalog.legacyLaunchConfiguration(legacy)
        );
        return new ProgramGraphMigrator.Rewrite(
                List.of(extract, control, launch),
                List.of(
                        edge(0, "flow", 1, "flow"),
                        edge(1, "flow", 2, "flow"),
                        edge(0, "structure", 1, "structure"),
                        edge(1, "control", 2, "control")
                ),
                Map.of(
                        "flow", new ProgramGraph.Endpoint(0, "flow"),
                        "block", new ProgramGraph.Endpoint(0, "host"),
                        "direction", new ProgramGraph.Endpoint(2, "direction")
                ),
                Map.of("flow", new ProgramGraph.Endpoint(2, "flow")),
                "legacy_launch_block_structure"
        );
    }

    public static AbilityProgram repairSplitLaunch(AbilityProgram program, ProgramNodeLookup lookup) {
        if (!(lookup.find(AeromanipProgramNodeIds.STRUCTURE_EXTRACT) instanceof ProgramFactorCatalog.Adapter<?>)) {
            return program;
        }
        var graph = program.graph();
        var ids = new HashMap<Integer, ProgramGraph.Node>();
        graph.nodes().forEach(node -> ids.put(node.id(), node));
        var replacements = new HashMap<Integer, Identifier>();
        var repairedControls = new HashSet<Integer>();
        for (var edge : graph.edges()) {
            var extract = ids.get(edge.from().nodeId());
            var control = ids.get(edge.to().nodeId());
            if (extract == null || control == null || !edge.from().port().equals("structure")
                    || !edge.to().port().equals("structure")
                    || !extract.type().equals(AeromanipProgramNodeIds.STRUCTURE_EXTRACT)
                    || !control.type().equals(AeromanipProgramNodeIds.STRUCTURE_CONTROL)) continue;
            repairedControls.add(control.id());
            if (ProgramValueTypes.BLOCK_POSITION.equals(sourceType(graph, lookup, extract.id(), "host"))) {
                replacements.put(extract.id(), AeromanipProgramNodeIds.STRUCTURE_EXTRACT_LEGACY);
            } else {
                var factorControl = ProgramFactorCatalog.variant(control.type());
                if (factorControl != null) replacements.put(control.id(), factorControl);
            }
        }
        if (replacements.isEmpty()) return program;
        for (var edge : graph.edges()) {
            var control = ids.get(edge.from().nodeId());
            var launch = ids.get(edge.to().nodeId());
            if (control == null || launch == null || !edge.from().port().equals("control")
                    || !edge.to().port().equals("control")
                    || !control.type().equals(AeromanipProgramNodeIds.STRUCTURE_CONTROL)
                    || !launch.type().equals(AeromanipProgramNodeIds.STRUCTURE_LAUNCH)
                    || !repairedControls.contains(control.id())
                    || ProgramValueTypes.DIRECTION.equals(sourceType(graph, lookup, launch.id(), "direction"))) continue;
            var factorLaunch = ProgramFactorCatalog.variant(launch.type());
            if (factorLaunch != null) replacements.put(launch.id(), factorLaunch);
        }
        var nodes = new ArrayList<ProgramGraph.Node>(graph.nodes().size());
        for (var node : graph.nodes()) {
            var id = replacements.get(node.id());
            if (id == null) {
                nodes.add(node);
                continue;
            }
            var type = lookup.find(id);
            nodes.add(type == null ? node : new ProgramGraph.Node(node.id(), id, type.schemaVersion(), node.configuration()));
        }
        return new AbilityProgram(program.schemaVersion(), program.id(), program.name(), program.category(),
                new ProgramGraph(nodes, graph.edges()), program.editorLayout());
    }

    private static @Nullable ProgramValueType sourceType(
            ProgramGraph graph, ProgramNodeLookup lookup, int node, String port) {
        for (var edge : graph.edges()) {
            if (edge.to().nodeId() != node || !edge.to().port().equals(port)) continue;
            for (var source : graph.nodes()) {
                if (source.id() != edge.from().nodeId()) continue;
                var type = lookup.find(source.type());
                return type == null ? null : outputType(type, source, edge.from().port());
            }
        }
        return null;
    }

    private static <C> @Nullable ProgramValueType outputType(
            ProgramNodeType<C> type, ProgramGraph.Node node, String port) {
        return type.configurationCodec().parse(JsonOps.INSTANCE, node.configuration()).result()
                .map(type::resolvedSchema).flatMap(schema -> schema.output(port))
                .map(ProgramPortDefinition::type).orElse(null);
    }

    private static ProgramGraph.Edge edge(
            int fromNode,
            String fromPort,
            int toNode,
            String toPort
    ) {
        return new ProgramGraph.Edge(
                new ProgramGraph.Endpoint(fromNode, fromPort),
                new ProgramGraph.Endpoint(toNode, toPort)
        );
    }
}
