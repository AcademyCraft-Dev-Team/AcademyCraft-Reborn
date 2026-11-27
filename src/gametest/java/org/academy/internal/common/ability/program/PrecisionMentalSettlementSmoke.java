package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.academy.internal.common.ability.mentalout.precision.PrecisionOperationRuntime;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;

import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

public final class PrecisionMentalSettlementSmoke {
    private PrecisionMentalSettlementSmoke() {}

    public static void verify(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        var playerId = player.getUUID();
        system.setPlayerAbilityCategory(playerId, AbilityCategories.MENTALOUT.get());
        system.setPlayerLevel(playerId, 5);
        system.setPlayerStatus(playerId, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(playerId, 10_000);
        system.setPlayerAvailableCP(playerId, 9_000);

        var entry = node(1, PrecisionProgramNodeIds.ON_CAST);
        var vector = node(2, CommonProgramNodeIds.VECTOR_CONSTRUCT);
        var factorToText = node(3, id("query/factor_to_text"));
        var definition = AbilityProgramDefinitions.require(AcademyCraft.academy("mentalout"));
        var setupNodes = new ArrayList<ProgramGraph.Node>(List.of(entry));
        var setupEdges = new ArrayList<ProgramGraph.Edge>(List.of(edge(1, "flow", 4, "flow")));
        if (definition.nodeLookup().find(factorToText.type()) != null) {
            setupNodes.addAll(List.of(vector, factorToText));
            setupEdges.addAll(List.of(edge(2, "vector", 3, "value"), edge(3, "text", 4, "text")));
        } else {
            var text = new JsonObject();
            text.addProperty("value", "0.0 0.0 0.0");
            setupNodes.add(new ProgramGraph.Node(3, CommonProgramNodeIds.TEXT_CONSTANT, 1, text));
            setupEdges.add(edge(3, "value", 4, "text"));
        }
        var privateChatConfig = new JsonObject();
        privateChatConfig.addProperty("public", false);
        var chat = new ProgramGraph.Node(4, id("action/chat_text"), 1, privateChatConfig);
        setupNodes.add(chat);
        var result = run(player, setupNodes, setupEdges);
        check(result.state() == PrecisionOperationRuntime.ExecutionState.COMPLETED
                        && "0.0 0.0 0.0".equals(ProgramChatHistory.read(playerId, 0)),
                "Mentalout did not deliver the zero vector to private chat: " + result);

        var prefix = node(4, id("action/chat_prefix"));
        var nativeConfig = new JsonObject();
        nativeConfig.addProperty("parameter", 0);
        var endIntrusion = new ProgramGraph.Node(5, PrecisionProgramNodeIds.id(PrecisionGraph.NodeKind.END_INTRUSION), 1, nativeConfig);
        setupNodes.set(setupNodes.size() - 1, prefix);
        setupNodes.add(endIntrusion);
        setupEdges.add(edge(4, "flow", 5, "flow"));
        result = run(player, setupNodes, setupEdges);
        check(result.diagnostic() == PrecisionGraph.Diagnostic.OK
                        && ProgramChatActions.privateForSender(playerId, "0.0 0.0 0.0"),
                "Mentalout did not settle mixed common and native actions: " + result);
        ProgramChatActions.clear(playerId);

        var empty = node(2, id("value/empty_factor"));
        result = run(player, List.of(entry, empty, chat),
                List.of(edge(1, "flow", 4, "flow"), edge(2, "value", 4, "text")));
        var diagnostic = result.vmFailure();
        check(diagnostic != null && diagnostic.diagnostic() == ProgramVmDiagnostic.EMPTY_FACTOR_INPUT
                        && diagnostic.nodeId() == 4 && "text".equals(diagnostic.port()),
                "Mentalout flattened the empty input diagnostic: " + result);

        var textConfig = new JsonObject();
        textConfig.addProperty("value", "");
        var blankText = new ProgramGraph.Node(2, CommonProgramNodeIds.TEXT_CONSTANT, 1, textConfig);
        result = run(player, List.of(entry, blankText, chat),
                List.of(edge(1, "flow", 4, "flow"), edge(2, "value", 4, "text")));
        diagnostic = result.vmFailure();
        check(diagnostic != null && diagnostic.diagnostic() == ProgramVmDiagnostic.CHAT_TEXT_INVALID
                        && diagnostic.nodeId() == 4,
                "Mentalout flattened the chat settlement diagnostic: " + result);
    }

    private static PrecisionOperationRuntime.ExecutionResult run(ServerPlayer player, List<ProgramGraph.Node> nodes,
                                                                 List<ProgramGraph.Edge> edges) {
        var compiled = AbilityProgramDefinitions.require(AcademyCraft.academy("mentalout"))
                .compile(new ProgramGraph(nodes, edges), Set.of());
        check(compiled.valid(), "Mentalout regression graph did not compile: " + compiled.diagnostics());
        var invocation = new ProgramInvocationContext(UUID.randomUUID(), 0, null, null, 0, null, null, null);
        return PrecisionOperationRuntime.execute(player, 0, compiled.program(), false, 1.0f, invocation);
    }

    private static Identifier id(String path) {
        return AcademyCraft.academy("program/core/" + path);
    }

    private static ProgramGraph.Node node(int nodeId, Identifier type) {
        return new ProgramGraph.Node(nodeId, type, 1, new JsonObject());
    }

    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
