package org.academy.internal.client.ability.program;

import net.minecraft.network.chat.Component;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramDiagnostic;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

/** Localized diagnostics shared by the editor and execution feedback. */
public final class ProgramDiagnosticText {
    private ProgramDiagnosticText() {
    }

    public static Component describe(ProgramDiagnostic diagnostic) {
        return Component.translatable("screen.academy.program.diagnostic."
                + diagnostic.code().name().toLowerCase(Locale.ROOT));
    }

    public static Component describe(
            AbilityProgram program, ProgramEditorNodeCatalog catalog, ProgramDiagnostic diagnostic
    ) {
        return locate(program, catalog, diagnostic.nodeId(), diagnostic.port(), describe(diagnostic));
    }

    public static Component locate(
            AbilityProgram program, ProgramEditorNodeCatalog catalog,
            int nodeId, @Nullable String port, Component reason
    ) {
        var result = reason.copy();
        var entry = nodeEntry(program, catalog, nodeId);
        if (nodeId >= 0) {
            result.append(Component.translatable("screen.academy.program.diagnostic.node",
                    nodeLabel(entry), nodeId));
        }
        if (port != null && !port.isBlank()) {
            result.append(Component.translatable("screen.academy.program.diagnostic.port",
                    portLabel(entry, port)));
        }
        return result;
    }

    public static Component locateRuntimeFailure(
            AbilityProgram program, ProgramEditorNodeCatalog catalog,
            int nodeId, @Nullable String port, @Nullable String detail, ProgramVmDiagnostic diagnostic
    ) {
        var key = diagnostic.translationKey();
        var reason = Component.translatable(key);
        if (detail != null && !detail.isBlank()) {
            switch (diagnostic) {
                case CONFIGURATION_INPUT_RANGE, CHAT_HISTORY_RANGE, COLLECTION_INDEX_RANGE -> {
                    var values = detail.split(":", -1);
                    if (values.length == 3) {
                        reason = diagnostic == ProgramVmDiagnostic.COLLECTION_INDEX_RANGE && values[2].equals("0")
                                ? Component.translatable(key + "_empty")
                                : Component.translatable(key + "_values", values[0], values[1], values[2]);
                    }
                }
                case CONTROL_DESTINATION_OUT_OF_RANGE ->
                        reason = Component.translatable(key + "_limit", detail);
                case FACTOR_TYPE_MISMATCH -> reason = Component.translatable(key + "_expected", factorType(detail));
                case NO_MAGNETIC_PARTICIPATION, SUPPORT_UNRESOLVED -> {
                    // The localized reason already explains these backend tokens.
                }
                default -> reason.append(Component.translatable("screen.academy.program.diagnostic.detail", detail));
            }
        }
        return locate(program, catalog, nodeId, port, reason);
    }

    private static Component factorType(String path) {
        var name = switch (path) {
            case "program_type/vector" -> "vector";
            case "program_type/float" -> "number";
            case "program_type/boolean" -> "boolean";
            case "program_type/text" -> "text";
            case "program_type/factor_collection" -> "collection";
            default -> null;
        };
        return Component.translatable(name == null ? "screen.academy.program.diagnostic.expected_port_type"
                : "screen.academy.program.diagnostic.factor_type." + name);
    }

    private static ProgramEditorNodeCatalog.@Nullable Entry nodeEntry(
            AbilityProgram program, ProgramEditorNodeCatalog catalog, int nodeId
    ) {
        var node = program == null ? null : program.graph().nodes().stream()
                .filter(value -> value.id() == nodeId).findFirst().orElse(null);
        return node == null ? null : catalog.entry(node.type());
    }

    private static Component nodeLabel(ProgramEditorNodeCatalog.@Nullable Entry entry) {
        return entry == null
                ? Component.translatable("screen.academy.program.diagnostic.unknown_node_label")
                : Component.translatable(entry.translationKey());
    }

    private static Component portLabel(
            ProgramEditorNodeCatalog.@Nullable Entry entry, String port
    ) {
        return entry == null
                ? Component.literal(port)
                : Component.translatableWithFallback(entry.portTranslationKey(port), port);
    }
}
