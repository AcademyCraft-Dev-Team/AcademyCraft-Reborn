package org.academy.internal.client.ability.program;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import org.academy.api.common.ability.program.ProgramNodeSchema;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.api.common.ability.program.ProgramPortDefinition;
import org.academy.api.common.ability.program.ProgramValueType;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeIds;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.ProgramPackageNodes;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Set;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;

/** Describes the purpose and accepted factor of each port of a configured editor node. */
public final class ProgramPortText {
    private static final String PREFIX = "screen.academy.program.";
    private static final Set<String> SELECTIONS = Set.of(
            "query/factor_look_target", "query/factor_raycast", "query/text_to_factor",
            "query/factor_nearby", "query/factor_box_targets", "collection/factor_at",
            "collection/factor_foreach", "collection/factor_random", "collection/factor_nearest_point",
            "collection/factor_nearest_ray", "collection/factor_sort_point", "collection/factor_sort_ray");
    private static final Map<ProgramValueType, String> FACTOR_KINDS = Map.ofEntries(
            Map.entry(VECTOR, "vector"), Map.entry(FLOAT, "number"), Map.entry(BOOLEAN, "boolean"),
            Map.entry(TEXT, "text"), Map.entry(FACTOR_COLLECTION, "collection"), Map.entry(FACTOR, "any"));
    private static final Map<ProgramValueType, String> ADAPTED_KINDS = Map.ofEntries(
            Map.entry(ENTITY_REFERENCE, "entity"), Map.entry(LIVING_ENTITY_REFERENCE, "living"),
            Map.entry(STRUCTURE_REFERENCE, "structure"), Map.entry(CONTROL_DESTINATION, "entity_or_vector"),
            Map.entry(ENTITY_SET, "entities"), Map.entry(LIVING_ENTITY_SET, "entities"),
            Map.entry(STRUCTURE_SET, "structures"), Map.entry(BLOCK_POSITION_SET, "vectors"),
            Map.entry(WORLD_POSITION_SET, "vectors"), Map.entry(DIRECTION_SET, "vectors"));
    private final ProgramEditorNodeCatalog.Entry entry;
    private final String coreNode;
    private final String selection;
    private final ProgramNodeSchema originalSchema;

    public ProgramPortText(ProgramEditorNodeCatalog.Entry entry, JsonElement configuration) {
        this.entry = entry;
        var source = ProgramFactorCatalog.source(entry.id());
        var prefix = "program/core/";
        coreNode = source.getNamespace().equals("academy") && source.getPath().startsWith(prefix)
                ? source.getPath().substring(prefix.length()) : "";
        var kind = configuration.isJsonObject() ? configuration.getAsJsonObject().get("kind") : null;
        selection = kind != null && kind.isJsonPrimitive() ? kind.getAsString() : "";
        var adapter = ProgramFactorCatalog.adapter(entry.type());
        originalSchema = adapter == null ? ProgramNodeSchema.EMPTY : originalSchema(adapter.original(), configuration);
    }

    private static <C> ProgramNodeSchema originalSchema(ProgramNodeType<C> type, JsonElement configuration) {
        return type.configurationCodec().parse(JsonOps.INSTANCE, configuration).result()
                .map(type::resolvedSchema).orElse(ProgramNodeSchema.EMPTY);
    }

    public Component label(String port, ProgramValueType type, boolean input) {
        var purpose = purpose(port, type);
        if (type.equals(FLOW)) return purpose;
        var kind = FACTOR_KINDS.get(type);
        if (type.equals(FACTOR_COLLECTION)) {
            kind = (input ? originalSchema.input(port) : originalSchema.output(port))
                    .filter(definition -> definition.type().equals(ENTITY_SET)
                            || definition.type().equals(LIVING_ENTITY_SET) || definition.type().equals(STRUCTURE_SET))
                    .map(definition -> ADAPTED_KINDS.get(definition.type()))
                    .orElseGet(() -> dynamicKind(port, type, input));
        } else if (type.equals(FACTOR)) {
            var original = (input ? originalSchema.input(port) : originalSchema.output(port))
                    .map(ProgramPortDefinition::type);
            kind = original.map(ADAPTED_KINDS::get).orElseGet(() -> dynamicKind(port, type, input));
        }
        var typeLabel = kind == null ? legacyOrExtensionType(type) : Component.translatable(PREFIX + "factor_kind." + kind);
        return Component.translatable(PREFIX + "port.typed", purpose, typeLabel);
    }

    private Component purpose(String port, ProgramValueType type) {
        int underscore = port.lastIndexOf('_');
        if (underscore > 0 && underscore < port.length() - 1
                && port.substring(underscore + 1).chars().allMatch(Character::isDigit)) {
            var group = port.substring(0, underscore);
            var index = port.substring(underscore + 1);
            if ((ProgramPackageNodes.isCall(entry.id()) || ProgramPackageNodes.isBoundary(entry.id()))
                    && Set.of("input", "output", "entry", "exit").contains(group)) {
                return Component.translatable(PREFIX + "packages.port_" + group, index);
            }
            if (group.equals("value") && !coreNode.isEmpty()) {
                return Component.translatable(PREFIX + "port.collection_builder_value", index);
            }
        }
        if (port.equals("text")) {
            var role = switch (coreNode) {
                case "query/chat_read", "query/chat_trigger_message", "action/chat_text" -> "message";
                case "action/chat_prefix" -> "prefix";
                case "logic/key_down" -> "key_name";
                default -> null;
            };
            if (role != null) return Component.translatable(PREFIX + "port." + role);
        }
        if (port.equals("target") && type.equals(VECTOR) && entry.portTranslationPrefix().equals(PREFIX + "port.")) {
            return Component.translatable(PREFIX + "port.target_position");
        }
        if ((port.equals("value") || port.equals("result")) && SELECTIONS.contains(coreNode)) {
            return Component.translatable(PREFIX + (coreNode.startsWith("collection/") ? "port.selected_member" : "port.selected_targets"));
        }
        return Component.translatableWithFallback(entry.portTranslationKey(port), port);
    }

    private String dynamicKind(String port, ProgramValueType type, boolean input) {
        if (input && entry.id().equals(AeromanipProgramNodeIds.LAMINAR_CUT)
                && (port.equals("origin") || port.equals("direction"))) return "vector_or_collection";
        boolean collection = type.equals(FACTOR_COLLECTION);
        if (entry.id().equals(AcceleratorProgramNodeIds.DISPLACE_TARGET) && port.equals("target")) return "entity_or_vector";
        if (!input && (SELECTIONS.contains(coreNode) && (port.equals("value") || port.equals("result"))
                || coreNode.equals("query/crosshair_region") && port.equals("region_targets"))) {
            return switch (selection) {
                case "block", "air" -> collection ? "vectors" : "vector";
                case "entity" -> collection ? "entities" : "entity";
                case "structure" -> collection ? "structures" : "structure";
                default -> collection ? "collection" : "any";
            };
        }
        if (coreNode.isEmpty()) return collection ? "collection" : "any";
        if (coreNode.equals("value/empty_factor") && !input) return "empty";
        if (!input && (coreNode.equals("query/factor_last_attacked")
                || coreNode.equals("query/latest_owned_projectile"))) return "entity";
        if (collection) {
            if (!input && (coreNode.equals("logic/text_split") || coreNode.equals("logic/text_cut"))) return "strings";
            return switch (port) {
                case "entities", "immune_entities", "work_members", "combat_members", "guard_members" -> "entities";
                case "work_statuses" -> "strings";
                case "structures" -> "structures";
                case "blocks", "work_positions" -> "vectors";
                default -> "collection";
            };
        }
        return switch (port) {
            case "entity", "caster", "attacker", "projectile" -> "entity";
            case "structure" -> "structure";
            case "target" -> switch (coreNode) {
                case "action/relative_teleport" -> "entity_vector_structure";
                case "action/darkmatter_tune", "action/darkmatter_collect" -> "entity_or_vector";
                case "action/mental_filter", "action/offset_attention" -> "living";
                default -> "any";
            };
            default -> "any";
        };
    }

    private static Component legacyOrExtensionType(ProgramValueType type) {
        var id = type.id();
        if (id.getNamespace().equals("academy") && id.getPath().startsWith("program_type/")) {
            return Component.translatableWithFallback(PREFIX + "configuration.value_type."
                    + id.getPath().substring("program_type/".length()), id.toString());
        }
        return Component.translatableWithFallback(id.toLanguageKey("program_type"), id.toString());
    }
}
