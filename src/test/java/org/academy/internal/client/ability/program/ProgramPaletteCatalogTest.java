package org.academy.internal.client.ability.program;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.ProgramNodeEditorMetadata;
import org.academy.api.common.ability.program.ProgramNodeExecution;
import org.academy.api.common.ability.program.ProgramNodeExtension;
import org.academy.api.common.ability.program.ProgramNodePurity;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.ability.program.ProgramNodeSchema;
import org.academy.api.common.ability.program.ProgramNodeScope;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog.Entry;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog.Group;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog.PresentationStatus;
import org.academy.internal.common.ability.program.ProgramFactorCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ProgramPaletteCatalogTest {
    private static final Function<String, String> KEYS = Function.identity();
    private static final Identifier FACTOR_VARIABLE = Identifier.parse("academy:program/core/query/factor_shared_variable");
    private static final Identifier VECTOR_OPERATION = Identifier.parse("academy:program/core/spatial/factor_vector_operation");

    @Test
    void advancedListsOnlyAvailableEntriesFromTheRealCatalog() {
        for (var definition : AbilityProgramDefinitions.all()) {
            var entries = definition.editorCatalog().entries();
            var capabilities = allCapabilities(entries);
            var advanced = cards(entries, capabilities, ProgramPaletteCatalog.Layer.ADVANCED, "");
            assertEquals(entries.stream().filter(entry -> entry.visible()
                            && entry.presentationStatus() == PresentationStatus.AVAILABLE).toList(), members(advanced));
            assertTrue(advanced.stream().noneMatch(ProgramPaletteCatalog.Card::family));
            for (var card : advanced) assertSame(card.members().getFirst(),
                    entries.stream().filter(entry -> entry == card.members().getFirst()).findFirst().orElseThrow());
        }
    }

    @Test
    void worksheetNodesKeepTheirColumnAndRowOrderInThePalette() throws IOException {
        var columns = List.of("A", "C", "E", "G", "I", "K", "M");
        var plan = JsonParser.parseString(Files.readString(Path.of("validation/precision_nodes/factor_rollout.json")))
                .getAsJsonObject();
        var rows = plan.getAsJsonObject("rows");
        var prefix = plan.get("node_id_prefix").getAsString();
        var seen = new HashSet<String>();
        var worksheet = new LinkedHashMap<String, Group>();
        for (var column : columns) {
            var group = Group.values()[columns.indexOf(column)];
            for (int row = 3; row <= 44; row++) {
                var cells = rows.getAsJsonObject(Integer.toString(row));
                if (cells == null || !cells.has(column)) continue;
                for (var path : cells.getAsJsonArray(column).get(0).getAsString().split(" \\+ ")) {
                    if (!path.contains("/package_")) worksheet.putIfAbsent(path, group);
                }
            }
            if (group == Group.TARGET) {
                for (var supplemental : plan.getAsJsonArray("supplemental_target_nodes")) {
                    worksheet.put(supplemental.getAsJsonArray().get(0).getAsString(), group);
                }
            }
        }
        for (var definition : AbilityProgramDefinitions.all()) {
            var entries = definition.editorCatalog().entries();
            var expected = new ArrayList<Identifier>();
            for (var item : worksheet.entrySet()) {
                var id = item.getKey().equals("entry/on_cast") ? manualEntry(definition.category())
                        : Identifier.parse(prefix + item.getKey());
                var entry = definition.editorCatalog().entry(id);
                if (entry == null || !entry.visible() || entry.presentationStatus() != PresentationStatus.AVAILABLE) continue;
                assertEquals(item.getValue(), entry.group(), id.toString());
                if (entry.group() != Group.ACTION || !entry.categoryRestricted()) expected.add(id);
                seen.add(item.getKey());
            }
            var capabilities = allCapabilities(entries);
            var advanced = members(cards(entries, capabilities, ProgramPaletteCatalog.Layer.ADVANCED, ""));
            for (var entry : advanced) {
                if (entry.id().getNamespace().equals("academy") && entry.type().role() != ProgramNodeRole.ACTION) {
                    var path = entry.id().getPath();
                    assertTrue(worksheet.containsKey(path.substring("program/".length()))
                                    || entry.id().equals(manualEntry(definition.category()))
                                    || path.equals("program/core/value/empty_factor"),
                            () -> "Unplanned non-action node: " + entry.id());
                }
            }
            assertEquals(expected, advanced.stream().map(Entry::id).filter(expected::contains).toList(),
                    definition.category().toString());
            var search = ProgramPaletteCatalog.cards(entries, capabilities, false,
                    ProgramPaletteCatalog.Layer.COMMON, "worksheet matches", KEYS, entry -> "worksheet matches");
            assertEquals(advanced, members(search));
        }
        assertEquals(worksheet.keySet(), seen);
    }

    @Test
    void abilityActionsFollowTheirRequestedOrderAfterCommonActions() {
        assertAbilityActions("aeromanip", "aeromanip/action/airflow_push",
                "aeromanip/action/converging_airflow", "aeromanip/action/vortex_pull", "aeromanip/action/adiabatic_compression",
                "aeromanip/action/place_temporary_jet_nozzle", "core/action/compressed_air_platform", "aeromanip/action/fire_jets",
                "aeromanip/action/structure/extract", "core/action/aeromanip_center_motion", "aeromanip/action/laminar_cut");
        assertAbilityActions("accelerator", "core/action/factor_vector_push", "accelerator/action/displace_target",
                "core/action/throw_held_block",
                "accelerator/action/kinetic_shockwave", "accelerator/action/redirect_projectile", "accelerator/action/rewrite_motion",
                "accelerator/action/structure/extract", "core/action/accelerator_center_motion");
        assertAbilityActions("darkmatter", "darkmatter/action/darkmatter_cut", "darkmatter/action/darkmatter_interference",
                "darkmatter/action/disassemble", "core/action/darkmatter_construct", "core/action/darkmatter_contact_thrust",
                "core/action/darkmatter_tune",
                "core/action/darkmatter_collect", "core/query/darkmatter_entanglement", "core/action/darkmatter_settle",
                "darkmatter/action/create_beetle");
        assertAbilityActions("electromaster", "electromaster/action/arc_discharge", "electromaster/action/chain_discharge",
                "core/action/factor_current_recharge", "core/action/factor_magnetic_push", "electromaster/action/magnetic_move",
                "electromaster/action/structure/extract", "core/action/electromaster_center_motion");
        assertAbilityActions("meltdowner", "meltdowner/action/electron_beam", "meltdowner/action/electron_fan",
                "meltdowner/action/mining_beam", "meltdowner/action/atomic_jet", "core/action/destroy_projectile",
                "meltdowner/action/block_transfer", "meltdowner/action/entity_transfer", "meltdowner/action/dimension_cut");
    }

    @Test
    void currentRechargeOnlyOffersTheThreeModeNodeForNewGraphs() {
        var catalog = AbilityProgramDefinitions.require(Identifier.parse("academy:electromaster")).editorCatalog();
        var retired = Identifier.parse("academy:program/electromaster/action/current_recharge");
        var current = Identifier.parse("academy:program/core/action/factor_current_recharge");
        assertEquals(PresentationStatus.RETIRED, catalog.entry(retired).presentationStatus());
        for (var layer : ProgramPaletteCatalog.Layer.values()) {
            var entries = catalog.entries();
            var nodes = members(cards(entries, allCapabilities(entries), layer, ""));
            assertEquals(1, nodes.stream().filter(entry -> entry.id().equals(current)).count());
            assertTrue(nodes.stream().noneMatch(entry -> entry.id().equals(retired)));
        }
        var entry = catalog.entry(current);
        assertEquals(List.of("redstone", "energy", "entity"),
                ProgramConfigurationOptions.options(entry, "mode", entry.defaultConfiguration().getAsJsonObject().get("mode"))
                        .stream().map(option -> option.value().getAsString()).toList());
    }

    private static void assertAbilityActions(String category, String... expected) {
        var entries = AbilityProgramDefinitions.require(Identifier.parse("academy:" + category)).editorCatalog().entries();
        var actions = members(cards(entries, allCapabilities(entries), ProgramPaletteCatalog.Layer.ADVANCED, "")).stream()
                .filter(entry -> entry.group() == Group.ACTION).toList();
        var scoped = actions.stream().dropWhile(entry -> !entry.categoryRestricted()).toList();
        assertTrue(scoped.size() < actions.size(), category + " common actions");
        assertTrue(scoped.stream().allMatch(Entry::categoryRestricted), category + " common action after ability actions");
        assertEquals(List.of(expected), scoped.stream().limit(expected.length)
                .map(entry -> entry.id().getPath().substring("program/".length())).toList(), category);
    }

    private static Identifier manualEntry(Identifier category) {
        return category.getPath().equals("mentalout") ? PrecisionProgramNodeIds.ON_CAST
                : BaseAbilityProgramDefinition.entryId(category);
    }

    @Test
    void commonLayerOffersExtractionAndCenterMotionInsteadOfLegacyStructureControl() {
        for (var definition : AbilityProgramDefinitions.all()) {
            var entries = definition.editorCatalog().entries();
            var common = cards(entries, allCapabilities(entries), ProgramPaletteCatalog.Layer.COMMON, "");
            assertTrue(common.size() >= 5 && common.size() <= 12, definition.category() + ": " + common.size());
            assertTrue(common.stream().allMatch(ProgramPaletteCatalog.Card::family));
            assertFalse(members(common).stream().anyMatch(entry ->
                    entry.id().getPath().endsWith("/action/structure/control")));
            assertFalse(members(common).stream().anyMatch(entry ->
                    entry.id().equals(FACTOR_VARIABLE)));
            assertTrue(members(common).size() < entries.stream().filter(Entry::visible).count() / 2,
                    "Common families must not merely relocate the complete palette");
        }
        var definition = AbilityProgramDefinitions.require(Identifier.parse("academy:accelerator"));
        var entries = definition.editorCatalog().entries();
        var common = cards(entries, allCapabilities(entries), ProgramPaletteCatalog.Layer.COMMON, "");
        assertEquals(List.of(Group.TARGET, Group.COLLECTION, Group.FLOW, Group.ACTION, Group.VALUE),
                common.stream().map(ProgramPaletteCatalog.Card::group).distinct().toList());
        assertEquals(List.of("union", "intersection", "difference", "at", "single", "empty").stream()
                        .map(operation -> Identifier.parse("academy:program/core/collection/factor_" + operation)).toList(),
                family(common, "collections").members().stream().map(Entry::id).toList());
        assertEquals(List.of(Identifier.parse("academy:program/core/action/accelerator_center_motion")),
                family(common, "structure_move").members().stream().map(Entry::id).toList());
        assertEquals(List.of(AcceleratorProgramNodeIds.STRUCTURE_EXTRACT),
                family(common, "structure_extract").members().stream().map(Entry::id).toList());
        assertTrue(common.stream().noneMatch(card -> card.id().equals("family.structure_pose")));
    }

    @Test
    void allAuthorableBuiltInPortsUseWorksheetFactorTypes() {
        var allowed = Set.of(ProgramValueTypes.FLOW, ProgramValueTypes.VECTOR, ProgramValueTypes.FLOAT,
                ProgramValueTypes.BOOLEAN, ProgramValueTypes.TEXT, ProgramValueTypes.FACTOR,
                ProgramValueTypes.FACTOR_COLLECTION);
        var violations = new ArrayList<String>();
        for (var definition : AbilityProgramDefinitions.all()) {
            var catalog = definition.editorCatalog();
            for (var entry : catalog.entries()) {
                if (!entry.visible() || entry.presentationStatus() != PresentationStatus.AVAILABLE) continue;
                var configuration = entry.defaultConfiguration();
                var configurations = new ArrayList<>(List.of(configuration));
                if (configuration.isJsonObject()) {
                    for (var field : configuration.getAsJsonObject().entrySet()) {
                        for (var option : ProgramConfigurationOptions.options(entry, field.getKey(), field.getValue())) {
                            var changed = configuration.getAsJsonObject().deepCopy();
                            changed.add(field.getKey(), option.value());
                            configurations.add(changed);
                        }
                    }
                }
                for (var variant : configurations) {
                    var schema = catalog.schema(entry.id(), variant);
                    if (schema == null) continue;
                    Stream.concat(schema.inputs().stream(), schema.outputs().stream())
                            .filter(port -> !allowed.contains(port.type()))
                            .map(port -> entry.id() + " " + variant + " " + port)
                            .distinct().forEach(violations::add);
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> String.join("\n", new HashSet<>(violations)));
    }

    @Test
    void chatTextIsTheOnlyChatOutputOfferedForNewGraphs() {
        for (var definition : AbilityProgramDefinitions.all()) {
            var entries = definition.editorCatalog().entries();
            for (var layer : ProgramPaletteCatalog.Layer.values()) {
                var result = members(cards(entries, allCapabilities(entries), layer, ""));
                assertTrue(result.stream().anyMatch(entry -> entry.id().equals(CommonProgramNodeIds.CHAT_TEXT)));
                assertTrue(result.stream().noneMatch(entry -> entry.id().equals(CommonProgramNodeIds.DEBUG_OUTPUT)));
            }
        }
    }

    @Test
    void permissionsAndExistingEntryApplyToEveryLayerAndSearchPath() {
        for (var definition : AbilityProgramDefinitions.all()) {
            var entries = definition.editorCatalog().entries();
            for (var layer : ProgramPaletteCatalog.Layer.values()) {
                for (var query : List.of("", "structure", "action")) {
                    var cards = ProgramPaletteCatalog.cards(entries, Set.of(), true, layer, query, KEYS);
                    assertTrue(members(cards).stream().allMatch(entry -> entry.type().scope().requiredCapabilities().isEmpty()));
                    assertTrue(members(cards).stream().noneMatch(entry -> entry.type().role() == ProgramNodeRole.ENTRY));
                }
            }
        }
        var lockedEntries = AbilityProgramDefinitions.all().stream()
                .flatMap(definition -> definition.editorCatalog().entries().stream())
                .filter(entry -> !entry.type().scope().requiredCapabilities().isEmpty()).count();
        assertTrue(lockedEntries > 0, "Use actual skill-restricted entries in this contract test");
    }

    @Test
    void commonSearchFindsAdvancedIdsButNeverHiddenOrUnreleasedEntries() {
        var entries = AbilityProgramDefinitions.require(Identifier.parse("academy:accelerator")).editorCatalog().entries();
        var capabilities = allCapabilities(entries);
        var advanced = cards(entries, capabilities, ProgramPaletteCatalog.Layer.COMMON,
                FACTOR_VARIABLE.toString());
        assertEquals(List.of(FACTOR_VARIABLE), members(advanced).stream().map(Entry::id).toList());
        assertFalse(advanced.getFirst().family());
        assertTrue(cards(entries, capabilities, ProgramPaletteCatalog.Layer.COMMON,
                CommonProgramNodeIds.INTEGER_ADD.toString()).isEmpty());
        assertTrue(cards(entries, capabilities, ProgramPaletteCatalog.Layer.COMMON,
                AcceleratorProgramNodeIds.STRUCTURE_STATICIZE.toString()).isEmpty());
        assertTrue(cards(entries, capabilities, ProgramPaletteCatalog.Layer.ADVANCED,
                AcceleratorProgramNodeIds.STRUCTURE_STATICIZE.toString()).isEmpty());
    }

    @Test
    void localizedFamilyAndEntryDescriptionsAndProviderLabelsAreSearchable() {
        var entries = AbilityProgramDefinitions.mentalout().editorCatalog().entries();
        var translations = Map.of(
                "screen.academy.program.palette.family.values", "常用数值与空间",
                "screen.academy.program.palette.family.values.description", "基础常量",
                entries.stream().filter(entry -> entry.id().equals(FACTOR_VARIABLE))
                        .findFirst().orElseThrow().descriptionTranslationKey(), "Retrieve persistent shared data");
        Function<String, String> translate = key -> translations.getOrDefault(key, key);
        var family = ProgramPaletteCatalog.cards(entries, allCapabilities(entries), false,
                ProgramPaletteCatalog.Layer.COMMON, "数值", translate);
        assertEquals("family.values", family.getFirst().id());
        assertTrue(family.getFirst().members().size() > 1);
        var advancedFamily = ProgramPaletteCatalog.cards(entries, allCapabilities(entries), false,
                ProgramPaletteCatalog.Layer.ADVANCED, "数值", translate);
        assertEquals(Set.copyOf(family.getFirst().members()), Set.copyOf(members(advancedFamily)));
        assertTrue(advancedFamily.stream().noneMatch(ProgramPaletteCatalog.Card::family));
        assertEquals(List.of(FACTOR_VARIABLE), members(ProgramPaletteCatalog.cards(
                entries, allCapabilities(entries), false, ProgramPaletteCatalog.Layer.COMMON,
                "PERSISTENT SHARED", translate)).stream().map(Entry::id).toList());
        var provider = ProgramPaletteCatalog.cards(entries, allCapabilities(entries), false,
                ProgramPaletteCatalog.Layer.ADVANCED, "自定义预设", translate,
                entry -> entry.id().equals(CommonProgramNodeIds.FLOAT_CONSTANT) ? "自定义预设" : "");
        assertEquals(List.of(CommonProgramNodeIds.FLOAT_CONSTANT), members(provider).stream().map(Entry::id).toList());
    }

    @Test
    void presetsRetainIdentityConfigurationAndTypedSchemaAndExtensionsRemainReachable() {
        var catalog = AbilityProgramDefinitions.mentalout().editorCatalog();
        var original = catalog.entry(VECTOR_OPERATION);
        assertNotNull(original);
        var configuration = original.defaultConfiguration().getAsJsonObject();
        configuration.addProperty("operator", "scale");
        var preset = new Entry(original.id(), original.type(), configuration,
                catalog.schema(original.id(), configuration), original.group(), original.displayName(),
                original.translationKey(), original.portTranslationPrefix(), original.visible(), original.metadata());
        var extension = new Entry(Identifier.parse("thirdparty:program/query/custom"), original.type(),
                original.defaultConfiguration(), original.defaultSchema(), original.group(), "Plugin choice",
                "thirdparty.node.custom", original.portTranslationPrefix(), true, null);
        var entries = List.of(original, preset, extension);
        var advanced = cards(entries, Set.of(), ProgramPaletteCatalog.Layer.ADVANCED, "");
        assertEquals(3, advanced.size());
        assertEquals(3, advanced.stream().map(ProgramPaletteCatalog.Card::id).distinct().count());
        assertSame(original, advanced.get(0).members().getFirst());
        assertSame(preset, advanced.get(1).members().getFirst());
        assertSame(extension, advanced.get(2).members().getFirst());
        assertNotEquals(original.defaultSchema(), preset.defaultSchema());
        var common = cards(entries, Set.of(), ProgramPaletteCatalog.Layer.COMMON, VECTOR_OPERATION.toString());
        assertEquals(List.of(original, preset), members(common));
        assertSame(preset, common.get(1).members().getFirst());
        var foundExtension = cards(entries, Set.of(), ProgramPaletteCatalog.Layer.COMMON, "thirdparty:");
        assertEquals(List.of(extension), members(foundExtension));
        assertFalse(foundExtension.getFirst().family());
    }

    @Test
    void extensionFamiliesPreserveMemberOrderAndSeparateNamespacesGroupsAndKeys() {
        var shared = Optional.of("screen.fixture.family");
        var first = extension("first:a", Group.ACTION, shared, true);
        var second = extension("first:b", Group.ACTION, shared, true);
        var otherMod = extension("second:a", Group.ACTION, shared, true);
        var query = extension("first:query", Group.TARGET, shared, true);
        var otherFamily = extension("first:c", Group.ACTION, Optional.of("screen.fixture.other"), true);
        var advancedOnly = extension("first:legacy", Group.ACTION, Optional.empty(), true);
        var entries = List.of(first, otherMod, query, second, otherFamily, advancedOnly);
        var common = cards(entries, Set.of(), ProgramPaletteCatalog.Layer.COMMON, "");
        assertEquals(List.of(List.of(first, second), List.of(otherMod), List.of(query), List.of(otherFamily)),
                common.stream().map(ProgramPaletteCatalog.Card::members).toList());
        assertEquals(4, common.stream().map(ProgramPaletteCatalog.Card::id).distinct().count());
        assertTrue(common.stream().allMatch(ProgramPaletteCatalog.Card::family));
        assertEquals("screen.fixture.family", common.getFirst().titleTranslationKey());
        assertEquals("screen.fixture.family.description", common.getFirst().descriptionTranslationKey());
        assertSame(second, common.getFirst().members().getLast());
        var advanced = cards(entries, Set.of(), ProgramPaletteCatalog.Layer.ADVANCED, "");
        assertEquals(entries, members(advanced));
        assertTrue(advanced.stream().noneMatch(ProgramPaletteCatalog.Card::family));
        assertEquals(List.of(advancedOnly), members(cards(entries, Set.of(),
                ProgramPaletteCatalog.Layer.COMMON, "first:legacy")));
    }

    @Test
    void extensionFamiliesAndTheirLocalizedSearchRespectEachMembersPermissions() {
        var key = Optional.of("screen.fixture.family");
        var base = Identifier.parse("fixture:base");
        var extra = Identifier.parse("fixture:extra");
        var unlocked = extension("fixture:a", Group.ACTION, key, true, base);
        var locked = extension("fixture:b", Group.ACTION, key, true, base, extra);
        var hidden = extension("fixture:c", Group.ACTION, key, false, base);
        var entries = List.of(unlocked, locked, hidden);
        Function<String, String> translate = name -> switch (name) {
            case "screen.fixture.family" -> "时空演算";
            case "screen.fixture.family.description" -> "位移与轨迹";
            default -> name;
        };
        for (var layer : ProgramPaletteCatalog.Layer.values()) {
            for (var query : List.of("", "时空", "轨迹")) {
                assertTrue(ProgramPaletteCatalog.cards(entries, Set.of(), false, layer, query, translate).isEmpty());
                var cards = ProgramPaletteCatalog.cards(entries, Set.of(base), false, layer, query, translate);
                assertEquals(List.of(unlocked), members(cards));
                assertEquals(layer == ProgramPaletteCatalog.Layer.COMMON, cards.getFirst().family());
                assertEquals(List.of(unlocked, locked), members(ProgramPaletteCatalog.cards(
                        entries, Set.of(base, extra), false, layer, query, translate)));
            }
        }
    }

    private static Entry extension(String id, Group group, Optional<String> family, boolean visible,
                                   Identifier... capabilities) {
        var metadata = new ProgramNodeEditorMetadata(new JsonObject(), ProgramNodeEditorMetadata.Group.valueOf(group.name()),
                "fixture.node." + id, "fixture.port.", visible, Map.of());
        var type = new PaletteExtension(metadata, new ProgramNodeScope(Set.of(), Set.of(capabilities)), family);
        return new Entry(Identifier.parse(id), type, metadata.defaultConfiguration(), type.schema(false), group,
                id, metadata.translationKey(), metadata.portTranslationPrefix(), visible, metadata);
    }

    private record PaletteExtension(ProgramNodeEditorMetadata editorMetadata, ProgramNodeScope scope,
                                    Optional<String> paletteFamilyTranslationKey) implements ProgramNodeExtension<Boolean> {
        @Override public Codec<Boolean> configurationCodec() { return MapCodec.unit(false).codec(); }
        @Override public int schemaVersion() { return 1; }
        @Override public ProgramNodeSchema schema(Boolean configuration) { return ProgramNodeSchema.EMPTY; }
        @Override public ProgramNodeRole role() {
            return editorMetadata.group() == ProgramNodeEditorMetadata.Group.ACTION
                    ? ProgramNodeRole.ACTION : ProgramNodeRole.QUERY;
        }
        @Override public ProgramNodePurity purity() {
            return role() == ProgramNodeRole.ACTION ? ProgramNodePurity.ACTION : ProgramNodePurity.WORLD_QUERY;
        }
        @Override public ProgramNodeExecution<Boolean> execution() { return (_, _, _) -> ProgramNodeStep.data(Map.of()); }
    }

    @Test
    void typedCollectionsAndSupersededTargetsCannotBeAddedFromAnyLayer() {
        for (var definition : AbilityProgramDefinitions.all()) {
            var catalog = definition.editorCatalog();
            var entries = catalog.entries();
            var capabilities = allCapabilities(entries);
            var old = List.of(CommonProgramNodeIds.collection("entity", "union"),
                    CommonProgramNodeIds.collection("block_position", "union"),
                    CommonProgramNodeIds.collection("world_position", "union"),
                    CommonProgramNodeIds.collection("direction", "union"), CommonProgramNodeIds.LOOK_TARGET,
                    CommonProgramNodeIds.DIRECTION_CONSTRUCT, CommonProgramNodeIds.SCALAR_CONSTANT);
            for (var id : old) {
                assertNotNull(definition.nodeLookup().find(id));
                for (var layer : ProgramPaletteCatalog.Layer.values()) {
                    assertTrue(cards(entries, capabilities, layer, id.toString()).isEmpty(), id + " " + layer);
                }
            }
            assertEquals(1, members(cards(entries, capabilities, ProgramPaletteCatalog.Layer.ADVANCED, "union")).size());
            assertEquals(PresentationStatus.AVAILABLE,
                    catalog.entry(ProgramFactorCatalog.variant(CommonProgramNodeIds.CASTER)).presentationStatus());
        }
    }

    private static ProgramPaletteCatalog.Card family(List<ProgramPaletteCatalog.Card> cards, String id) {
        return cards.stream().filter(card -> card.id().equals("family." + id)).findFirst().orElseThrow();
    }

    private static List<ProgramPaletteCatalog.Card> cards(List<Entry> entries, Set<Identifier> capabilities,
                                                         ProgramPaletteCatalog.Layer layer, String query) {
        return ProgramPaletteCatalog.cards(entries, capabilities, false, layer, query, KEYS);
    }

    private static List<Entry> members(List<ProgramPaletteCatalog.Card> cards) {
        var result = new ArrayList<Entry>();
        cards.forEach(card -> result.addAll(card.members()));
        return List.copyOf(result);
    }

    private static Set<Identifier> allCapabilities(List<Entry> entries) {
        return entries.stream().flatMap(entry -> entry.type().scope().requiredCapabilities().stream())
                .collect(Collectors.toSet());
    }
}
