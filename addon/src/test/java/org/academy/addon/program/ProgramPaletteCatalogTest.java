package org.academy.addon.program;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.addon.AddonProgramTestSetup;
import org.academy.api.client.ability.program.ProgramEditors;
import org.academy.api.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.api.common.ability.program.ProgramCatalogs.Entry;
import org.academy.api.common.ability.program.ProgramCatalogs.Group;
import org.academy.api.common.ability.program.ProgramCatalogs.PresentationStatus;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeIds;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.academy.AcademyPresentation.PROGRAM_EDITORS;
import static org.academy.AcademyServices.PROGRAM_CATALOGS;
import static org.academy.AcademyServices.PROGRAM_RUNTIME;
import static org.academy.addon.program.AddonProgramFixture.assertEntry;
import static org.academy.addon.program.AddonProgramFixture.assertSchema;
import static org.junit.jupiter.api.Assertions.*;

class ProgramPaletteCatalogTest {
    @BeforeAll
    static void registerAddonDefinitions() {
        AddonProgramTestSetup.setup();
    }
    private static final Function<String, String> KEYS = Function.identity();
    private static final ResourceLocation FACTOR_VARIABLE = ResourceLocation.parse("academy:program/core/query/factor_shared_variable");
    private static final ResourceLocation VECTOR_OPERATION = ResourceLocation.parse("academy:program/core/spatial/factor_vector_operation");

    @Test
    void constructionAcceptsSavedDisguiseConnectionsOnTheJadeInput() {
        var catalog = PROGRAM_CATALOGS.require(ResourceLocation.parse("academy:darkmatter")).editorCatalog();
        var id = ResourceLocation.parse("academy:program/core/action/darkmatter_construct");
        var entry = catalog.entry(id);
        assertNotNull(entry);
        assertTrue(entry.defaultSchema().input("jade_disguise").isPresent());
        assertTrue(entry.defaultSchema().input("disguise_name").isEmpty());
        var node = new ProgramGraph.Node(1, id, entry.type().schemaVersion(), entry.defaultConfiguration());
        var source = new ProgramGraph.Endpoint(2, "value");
        var old = new ProgramGraph.Edge(source, new ProgramGraph.Endpoint(1, "disguise_name"));
        var unrelated = new ProgramGraph.Edge(source, new ProgramGraph.Endpoint(3, "disguise_name"));
        var graph = new ProgramGraph(List.of(node), List.of(old, unrelated));
        assertEquals(new ProgramGraph.Edge(source, new ProgramGraph.Endpoint(1, "jade_disguise")), graph.edges().getFirst());
        assertEquals(unrelated, graph.edges().getLast());
        assertEquals(graph, new ProgramGraph(graph.nodes(), graph.edges()));
    }

    @Test
    void advancedListsOnlyAvailableEntriesFromTheRealCatalog() {
        for (var definition : PROGRAM_CATALOGS.all()) {
            var entries = definition.editorCatalog().entries();
            var capabilities = allCapabilities(entries);
            var advanced = cards(entries, capabilities, ProgramEditors.Layer.ADVANCED, "");
            assertEquals(entries.stream().filter(entry -> entry.visible()
                            && entry.presentationStatus() == PresentationStatus.AVAILABLE).toList(), members(advanced));
            assertTrue(advanced.stream().noneMatch(ProgramEditors.Card::family));
            for (var card : advanced) assertSame(card.members().getFirst(),
                    entries.stream().filter(entry -> entry == card.members().getFirst()).findFirst().orElseThrow());
        }
    }

    @Test
    void palettePreservesNodeGroupingAndOrder() throws IOException {
        var fixture = Path.of("src/test/resources/precision_nodes/palette_order.json");
        var groups = JsonParser.parseString(Files.readString(fixture)).getAsJsonObject();
        var seen = new HashSet<String>();
        var orderedNodes = new LinkedHashMap<String, Group>();
        for (var group : Group.values()) {
            for (var node : groups.getAsJsonArray(group.name())) {
                assertNull(orderedNodes.put(node.getAsString(), group), node::getAsString);
            }
        }
        for (var definition : PROGRAM_CATALOGS.all()) {
            var entries = definition.editorCatalog().entries();
            var expected = new ArrayList<ResourceLocation>();
            for (var item : orderedNodes.entrySet()) {
                var id = item.getKey().equals("entry/on_cast") ? manualEntry(definition.category())
                        : ResourceLocation.parse("academy:program/" + item.getKey());
                var entry = definition.editorCatalog().entry(id);
                if (entry == null || !entry.visible() || entry.presentationStatus() != PresentationStatus.AVAILABLE) continue;
                assertEquals(item.getValue(), entry.group(), id.toString());
                if (entry.group() != Group.ACTION || !entry.categoryRestricted()) expected.add(id);
                seen.add(item.getKey());
            }
            var capabilities = allCapabilities(entries);
            var advanced = members(cards(entries, capabilities, ProgramEditors.Layer.ADVANCED, ""));
            for (var entry : advanced) {
                if (entry.id().getNamespace().equals("academy") && entry.type().role() != ProgramNodeRole.ACTION) {
                    var path = entry.id().getPath();
                    assertTrue(orderedNodes.containsKey(path.substring("program/".length()))
                                    || entry.id().equals(manualEntry(definition.category()))
                                    || path.equals("program/core/value/empty_factor"),
                            () -> "Unplanned non-action node: " + entry.id());
                }
            }
            assertEquals(expected, advanced.stream().map(Entry::id).filter(expected::contains).toList(),
                    definition.category().toString());
            var search = PROGRAM_EDITORS.cards(entries, capabilities, false,
                    ProgramEditors.Layer.COMMON, "palette matches", KEYS, entry -> "palette matches");
            assertEquals(advanced, members(search));
        }
        assertEquals(orderedNodes.keySet(), seen);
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
        var catalog = PROGRAM_CATALOGS.require(ResourceLocation.parse("academy:electromaster")).editorCatalog();
        var retired = ResourceLocation.parse("academy:program/electromaster/action/current_recharge");
        var current = ResourceLocation.parse("academy:program/core/action/factor_current_recharge");
        assertEquals(PresentationStatus.RETIRED, assertEntry(catalog, retired).presentationStatus());
        for (var layer : ProgramEditors.Layer.values()) {
            var entries = catalog.entries();
            var nodes = members(cards(entries, allCapabilities(entries), layer, ""));
            assertEquals(1, nodes.stream().filter(entry -> entry.id().equals(current)).count());
            assertTrue(nodes.stream().noneMatch(entry -> entry.id().equals(retired)));
        }
        var entry = assertEntry(catalog, current);
        assertEquals(List.of("redstone", "energy", "entity"),
                PROGRAM_EDITORS.options(entry, "mode", entry.defaultConfiguration().getAsJsonObject().get("mode"))
                        .stream().map(option -> option.value().getAsString()).toList());
    }

    private static void assertAbilityActions(String category, String... expected) {
        var entries = PROGRAM_CATALOGS.require(ResourceLocation.parse("academy:" + category)).editorCatalog().entries();
        var actions = members(cards(entries, allCapabilities(entries), ProgramEditors.Layer.ADVANCED, "")).stream()
                .filter(entry -> entry.group() == Group.ACTION).toList();
        var scoped = actions.stream().dropWhile(entry -> !entry.categoryRestricted()).toList();
        assertTrue(scoped.size() < actions.size(), category + " common actions");
        assertTrue(scoped.stream().allMatch(Entry::categoryRestricted), category + " common action after ability actions");
        assertEquals(List.of(expected), scoped.stream().limit(expected.length)
                .map(entry -> entry.id().getPath().substring("program/".length())).toList(), category);
    }

    private static ResourceLocation manualEntry(ResourceLocation category) {
        return category.getPath().equals("mentalout") ? PrecisionProgramNodeIds.ON_CAST
                : PROGRAM_RUNTIME.entryId(category);
    }

    @Test
    void commonLayerOffersExtractionAndCenterMotionInsteadOfLegacyStructureControl() {
        for (var definition : PROGRAM_CATALOGS.all()) {
            var entries = definition.editorCatalog().entries();
            var common = cards(entries, allCapabilities(entries), ProgramEditors.Layer.COMMON, "");
            assertTrue(common.size() >= 5 && common.size() <= 12, definition.category() + ": " + common.size());
            assertTrue(common.stream().allMatch(ProgramEditors.Card::family));
            assertFalse(members(common).stream().anyMatch(entry ->
                    entry.id().getPath().endsWith("/action/structure/control")));
            assertFalse(members(common).stream().anyMatch(entry ->
                    entry.id().equals(FACTOR_VARIABLE)));
            assertTrue(members(common).size() < entries.stream().filter(Entry::visible).count() / 2,
                    "Common families must not merely relocate the complete palette");
        }
        var definition = PROGRAM_CATALOGS.require(ResourceLocation.parse("academy:accelerator"));
        var entries = definition.editorCatalog().entries();
        var common = cards(entries, allCapabilities(entries), ProgramEditors.Layer.COMMON, "");
        assertEquals(List.of(Group.TARGET, Group.COLLECTION, Group.FLOW, Group.ACTION, Group.VALUE),
                common.stream().map(ProgramEditors.Card::group).distinct().toList());
        assertEquals(Stream.of("union", "intersection", "difference", "at", "single", "empty")
                        .map(operation -> ResourceLocation.parse("academy:program/core/collection/factor_" + operation)).toList(),
                family(common, "collections").members().stream().map(Entry::id).toList());
        assertEquals(List.of(ResourceLocation.parse("academy:program/core/action/accelerator_center_motion")),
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
        for (var definition : PROGRAM_CATALOGS.all()) {
            var catalog = definition.editorCatalog();
            for (var entry : catalog.entries()) {
                if (!entry.visible() || entry.presentationStatus() != PresentationStatus.AVAILABLE) continue;
                var configuration = entry.defaultConfiguration();
                var configurations = new ArrayList<>(List.of(configuration));
                if (configuration.isJsonObject()) {
                    for (var field : configuration.getAsJsonObject().entrySet()) {
                        for (var option : PROGRAM_EDITORS.options(entry, field.getKey(), field.getValue())) {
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
        for (var definition : PROGRAM_CATALOGS.all()) {
            var entries = definition.editorCatalog().entries();
            for (var layer : ProgramEditors.Layer.values()) {
                var result = members(cards(entries, allCapabilities(entries), layer, ""));
                assertTrue(result.stream().anyMatch(entry -> entry.id().equals(CommonProgramNodeIds.CHAT_TEXT)));
                assertTrue(result.stream().noneMatch(entry -> entry.id().equals(CommonProgramNodeIds.DEBUG_OUTPUT)));
            }
        }
    }

    @Test
    void permissionsAndExistingEntryApplyToEveryLayerAndSearchPath() {
        for (var definition : PROGRAM_CATALOGS.all()) {
            var entries = definition.editorCatalog().entries();
            for (var layer : ProgramEditors.Layer.values()) {
                for (var query : List.of("", "structure", "action")) {
                    var cards = PROGRAM_EDITORS.cards(entries, Set.of(), true, layer, query, KEYS);
                    assertTrue(members(cards).stream().allMatch(entry -> entry.type().scope().requiredCapabilities().isEmpty()));
                    assertTrue(members(cards).stream().noneMatch(entry -> entry.type().role() == ProgramNodeRole.ENTRY));
                }
            }
        }
        var lockedEntries = PROGRAM_CATALOGS.all().stream()
                .flatMap(definition -> definition.editorCatalog().entries().stream())
                .filter(entry -> !entry.type().scope().requiredCapabilities().isEmpty()).count();
        assertTrue(lockedEntries > 0, "Use actual skill-restricted entries in this contract test");
    }

    @Test
    void commonSearchFindsAdvancedIdsButNeverHiddenOrUnreleasedEntries() {
        var entries = PROGRAM_CATALOGS.require(ResourceLocation.parse("academy:accelerator")).editorCatalog().entries();
        var capabilities = allCapabilities(entries);
        var advanced = cards(entries, capabilities, ProgramEditors.Layer.COMMON,
                FACTOR_VARIABLE.toString());
        assertEquals(List.of(FACTOR_VARIABLE), members(advanced).stream().map(Entry::id).toList());
        assertFalse(advanced.getFirst().family());
        assertTrue(cards(entries, capabilities, ProgramEditors.Layer.COMMON,
                CommonProgramNodeIds.INTEGER_ADD.toString()).isEmpty());
        assertTrue(cards(entries, capabilities, ProgramEditors.Layer.COMMON,
                AcceleratorProgramNodeIds.STRUCTURE_STATICIZE.toString()).isEmpty());
        assertTrue(cards(entries, capabilities, ProgramEditors.Layer.ADVANCED,
                AcceleratorProgramNodeIds.STRUCTURE_STATICIZE.toString()).isEmpty());
    }

    @Test
    void localizedFamilyAndEntryDescriptionsAndProviderLabelsAreSearchable() {
        var entries = PROGRAM_CATALOGS.precision().editorCatalog().entries();
        var translations = Map.of(
                "screen.academy.program.palette.family.values", "常用数值与空间",
                "screen.academy.program.palette.family.values.description", "基础常量",
                entries.stream().filter(entry -> entry.id().equals(FACTOR_VARIABLE))
                        .findFirst().orElseThrow().descriptionTranslationKey(), "Retrieve persistent shared data");
        Function<String, String> translate = key -> translations.getOrDefault(key, key);
        var family = PROGRAM_EDITORS.cards(entries, allCapabilities(entries), false,
                ProgramEditors.Layer.COMMON, "数值", translate);
        assertEquals("family.values", family.getFirst().id());
        assertTrue(family.getFirst().members().size() > 1);
        var advancedFamily = PROGRAM_EDITORS.cards(entries, allCapabilities(entries), false,
                ProgramEditors.Layer.ADVANCED, "数值", translate);
        assertEquals(Set.copyOf(family.getFirst().members()), Set.copyOf(members(advancedFamily)));
        assertTrue(advancedFamily.stream().noneMatch(ProgramEditors.Card::family));
        assertEquals(List.of(FACTOR_VARIABLE), members(PROGRAM_EDITORS.cards(
                entries, allCapabilities(entries), false, ProgramEditors.Layer.COMMON,
                "PERSISTENT SHARED", translate)).stream().map(Entry::id).toList());
        var provider = PROGRAM_EDITORS.cards(entries, allCapabilities(entries), false,
                ProgramEditors.Layer.ADVANCED, "自定义预设", translate,
                entry -> entry.id().equals(CommonProgramNodeIds.FLOAT_CONSTANT) ? "自定义预设" : "");
        assertEquals(List.of(CommonProgramNodeIds.FLOAT_CONSTANT), members(provider).stream().map(Entry::id).toList());
    }

    @Test
    void presetsRetainIdentityConfigurationAndTypedSchemaAndExtensionsRemainReachable() {
        var catalog = PROGRAM_CATALOGS.precision().editorCatalog();
        var original = catalog.entry(VECTOR_OPERATION);
        assertNotNull(original);
        var configuration = original.defaultConfiguration().getAsJsonObject();
        configuration.addProperty("operator", "scale");
        var preset = PROGRAM_CATALOGS.entry(original.id(), original.type(), configuration,
                assertSchema(catalog, original.id(), configuration), original.group(), original.displayName(),
                original.translationKey(), original.portTranslationPrefix(), original.visible(), original.metadata());
        var extension = PROGRAM_CATALOGS.entry(ResourceLocation.parse("thirdparty:program/query/custom"), original.type(),
                original.defaultConfiguration(), original.defaultSchema(), original.group(), "Plugin choice",
                "thirdparty.node.custom", original.portTranslationPrefix(), true, null);
        var entries = List.of(original, preset, extension);
        var advanced = cards(entries, Set.of(), ProgramEditors.Layer.ADVANCED, "");
        assertEquals(3, advanced.size());
        assertEquals(3, advanced.stream().map(ProgramEditors.Card::id).distinct().count());
        assertSame(original, advanced.get(0).members().getFirst());
        assertSame(preset, advanced.get(1).members().getFirst());
        assertSame(extension, advanced.get(2).members().getFirst());
        assertNotEquals(original.defaultSchema(), preset.defaultSchema());
        var common = cards(entries, Set.of(), ProgramEditors.Layer.COMMON, VECTOR_OPERATION.toString());
        assertEquals(List.of(original, preset), members(common));
        assertSame(preset, common.get(1).members().getFirst());
        var foundExtension = cards(entries, Set.of(), ProgramEditors.Layer.COMMON, "thirdparty:");
        assertEquals(List.of(extension), members(foundExtension));
        assertFalse(foundExtension.getFirst().family());
    }

    @Test
    void extensionFamiliesPreserveMemberOrderAndSeparateNamespacesGroupsAndKeys() {
        var shared = "screen.fixture.family";
        var first = extension("first:a", Group.ACTION, shared, true);
        var second = extension("first:b", Group.ACTION, shared, true);
        var otherMod = extension("second:a", Group.ACTION, shared, true);
        var query = extension("first:query", Group.TARGET, shared, true);
        var otherFamily = extension("first:c", Group.ACTION, "screen.fixture.other", true);
        var advancedOnly = extension("first:legacy", Group.ACTION, null, true);
        var entries = List.of(first, otherMod, query, second, otherFamily, advancedOnly);
        var common = cards(entries, Set.of(), ProgramEditors.Layer.COMMON, "");
        assertEquals(List.of(List.of(first, second), List.of(otherMod), List.of(query), List.of(otherFamily)),
                common.stream().map(ProgramEditors.Card::members).toList());
        assertEquals(4, common.stream().map(ProgramEditors.Card::id).distinct().count());
        assertTrue(common.stream().allMatch(ProgramEditors.Card::family));
        assertEquals("screen.fixture.family", common.getFirst().titleTranslationKey());
        assertEquals("screen.fixture.family.description", common.getFirst().descriptionTranslationKey());
        assertSame(second, common.getFirst().members().getLast());
        var advanced = cards(entries, Set.of(), ProgramEditors.Layer.ADVANCED, "");
        assertEquals(entries, members(advanced));
        assertTrue(advanced.stream().noneMatch(ProgramEditors.Card::family));
        assertEquals(List.of(advancedOnly), members(cards(entries, Set.of(),
                ProgramEditors.Layer.COMMON, "first:legacy")));
    }

    @Test
    void extensionFamiliesAndTheirLocalizedSearchRespectEachMembersPermissions() {
        var key = "screen.fixture.family";
        var base = ResourceLocation.parse("fixture:base");
        var extra = ResourceLocation.parse("fixture:extra");
        var unlocked = extension("fixture:a", Group.ACTION, key, true, base);
        var locked = extension("fixture:b", Group.ACTION, key, true, base, extra);
        var hidden = extension("fixture:c", Group.ACTION, key, false, base);
        var entries = List.of(unlocked, locked, hidden);
        Function<String, String> translate = name -> switch (name) {
            case "screen.fixture.family" -> "时空演算";
            case "screen.fixture.family.description" -> "位移与轨迹";
            default -> name;
        };
        for (var layer : ProgramEditors.Layer.values()) {
            for (var query : List.of("", "时空", "轨迹")) {
                assertTrue(PROGRAM_EDITORS.cards(entries, Set.of(), false, layer, query, translate).isEmpty());
                var cards = PROGRAM_EDITORS.cards(entries, Set.of(base), false, layer, query, translate);
                assertEquals(List.of(unlocked), members(cards));
                assertEquals(layer == ProgramEditors.Layer.COMMON, cards.getFirst().family());
                assertEquals(List.of(unlocked, locked), members(PROGRAM_EDITORS.cards(
                        entries, Set.of(base, extra), false, layer, query, translate)));
            }
        }
    }

    private static Entry extension(String id, Group group, @Nullable String family, boolean visible,
                                   ResourceLocation... capabilities) {
        var metadata = new ProgramNodeEditorMetadata(new JsonObject(), ProgramNodeEditorMetadata.Group.valueOf(group.name()),
                "fixture.node." + id, "fixture.port.", visible, Map.of());
        var type = new PaletteExtension(metadata, new ProgramNodeScope(Set.of(), Set.of(capabilities)),
                Optional.ofNullable(family));
        return PROGRAM_CATALOGS.entry(ResourceLocation.parse(id), type, metadata.defaultConfiguration(), type.schema(false), group,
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
        @Override public ProgramNodeExecution<Boolean> execution() { return (unused, unused2, unused3) -> ProgramNodeStep.data(Map.of()); }
    }

    @Test
    void typedCollectionsAndSupersededTargetsCannotBeAddedFromAnyLayer() {
        for (var definition : PROGRAM_CATALOGS.all()) {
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
                for (var layer : ProgramEditors.Layer.values()) {
                    assertTrue(cards(entries, capabilities, layer, id.toString()).isEmpty(), id + " " + layer);
                }
            }
            assertEquals(1, members(cards(entries, capabilities, ProgramEditors.Layer.ADVANCED, "union")).size());
            var caster = PROGRAM_CATALOGS.variant(CommonProgramNodeIds.CASTER);
            assertNotNull(caster);
            assertEquals(PresentationStatus.AVAILABLE, assertEntry(catalog, caster).presentationStatus());
        }
    }

    private static ProgramEditors.Card family(List<ProgramEditors.Card> cards, String id) {
        return cards.stream().filter(card -> card.id().equals("family." + id)).findFirst().orElseThrow();
    }

    private static List<ProgramEditors.Card> cards(List<? extends Entry> entries, Set<ResourceLocation> capabilities,
                                                         ProgramEditors.Layer layer, String query) {
        return PROGRAM_EDITORS.cards(entries, capabilities, false, layer, query, KEYS);
    }

    private static List<Entry> members(List<ProgramEditors.Card> cards) {
        var result = new ArrayList<Entry>();
        cards.forEach(card -> result.addAll(card.members()));
        return List.copyOf(result);
    }

    private static Set<ResourceLocation> allCapabilities(List<? extends Entry> entries) {
        return entries.stream().flatMap(entry -> entry.type().scope().requiredCapabilities().stream())
                .collect(Collectors.toSet());
    }
}
