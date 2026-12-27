package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramCatalogs;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramCompileContext;
import org.academy.api.common.ability.program.ProgramDiagnostic;
import org.academy.api.common.ability.program.ProgramDiagnosticCode;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramExecutionContext;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramLimits;
import org.academy.api.common.ability.program.ProgramNodeEditorMetadata;
import org.academy.api.common.ability.program.ProgramNodeExecution;
import org.academy.api.common.ability.program.ProgramNodeExtension;
import org.academy.api.common.ability.program.ProgramNodePurity;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.ability.program.ProgramNodeSchema;
import org.academy.api.common.ability.program.ProgramNodeScope;
import org.academy.api.common.ability.program.ProgramNodeStep;
import org.academy.api.common.ability.program.ProgramNodeType;
import org.academy.internal.common.ability.program.compile.ProgramCompiler;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.api.common.ability.program.registry.CommonProgramNodeIds;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgramNodeExtensionIndexTest {
    private static final ResourceLocation CATEGORY = AcademyCraft.academy("accelerator");
    private static final ResourceLocation FIRST = ResourceLocation.fromNamespaceAndPath(
            "extension_fixture", "program/query/first");
    private static final ResourceLocation SECOND = ResourceLocation.fromNamespaceAndPath(
            "extension_fixture", "program/query/second");

    @Test
    void buildsDeterministicValidatedSnapshotIndependentOfCandidateOrder() {
        var first = new FixtureExtension("first");
        var second = new FixtureExtension("second");
        var forward = new LinkedHashMap<ResourceLocation, ProgramNodeType<?>>();
        forward.put(FIRST, first);
        forward.put(SECOND, second);
        var reverse = new LinkedHashMap<ResourceLocation, ProgramNodeType<?>>();
        reverse.put(SECOND, second);
        reverse.put(FIRST, first);

        var left = ProgramNodeExtensionIndex.build(CATEGORY, forward);
        var right = ProgramNodeExtensionIndex.build(CATEGORY, reverse);

        assertEquals(2, left.registrations().size());
        assertEquals(left.fingerprint(), right.fingerprint());
        assertEquals(64, left.fingerprint().length());
        assertEquals(FIRST, left.registrations().getFirst().id());
        assertNotNull(left.find(SECOND));
        assertEquals("first", left.find(FIRST).editorMetadata()
                .defaultConfiguration().getAsJsonObject().get("value").getAsString());
    }

    @Test
    void excludesExtensionsFromAnotherAbilityCategory() {
        var snapshot = ProgramNodeExtensionIndex.build(
                AcademyCraft.academy("precision"),
                Map.of(FIRST, new FixtureExtension("first"))
        );

        assertTrue(snapshot.registrations().isEmpty());
        assertNull(snapshot.find(FIRST));
    }

    @Test
    void migrationOnlyQueryKeepsTheSavedGraphButStopsEvenAnAutomaticEntry() {
        var old = new FixtureExtension("sample", true);
        var metadata = old.editorMetadata();
        var catalog = ProgramEditorNodeCatalog.builder(CATEGORY).includeCommonNodes()
                .add(FIRST, old, metadata.defaultConfiguration(), ProgramCatalogs.Group.TARGET,
                        metadata.translationKey(), metadata.portTranslationPrefix(), metadata).build();
        var trigger = catalog.entry(CommonProgramNodeIds.TRIGGER_LOOP);
        var graph = new ProgramGraph(List.of(
                new ProgramGraph.Node(1, trigger.id(), trigger.type().schemaVersion(), trigger.defaultConfiguration()),
                new ProgramGraph.Node(7, FIRST, 1, metadata.defaultConfiguration())), List.of());
        var document = new ProgramEditorDocument(new AbilityProgram(1, UUID.randomUUID(), "legacy", CATEGORY,
                graph, ProgramEditorLayout.EMPTY), catalog, Set.of());
        assertEquals(graph, document.program().graph());
        assertFalse(catalog.entry(FIRST).visible());
        assertEquals(ProgramCatalogs.PresentationStatus.RETIRED, catalog.entry(FIRST).presentationStatus());
        assertEquals(ProgramDiagnosticCode.MIGRATION_REQUIRED, document.addNode(FIRST, 0, 0).diagnostic().code());
        var compiled = ProgramCompiler.compile(graph,
                new ProgramCompileContext(CATEGORY, Set.of(), ProgramLimits.DEFAULT), catalog);
        assertNull(compiled.program());
        assertEquals(List.of(ProgramDiagnostic.node(ProgramDiagnosticCode.MIGRATION_REQUIRED, 7)),
                compiled.diagnostics());
        assertEquals(compiled.diagnostics(), document.validation().diagnostics());
        assertTrue(document.removeNode(7).document().validation().valid());
        assertNotEquals(ProgramNodeExtensionIndex.build(CATEGORY, Map.of(FIRST, old)).fingerprint(),
                ProgramNodeExtensionIndex.build(CATEGORY, Map.of(FIRST, new FixtureExtension("sample"))).fingerprint());
    }

    private static final class FixtureExtension implements ProgramNodeExtension<String> {
        private final ProgramNodeEditorMetadata metadata;
        private final boolean retired;

        private FixtureExtension(String value) {
            this(value, false);
        }

        private FixtureExtension(String value, boolean retired) {
            this.retired = retired;
            var configuration = new JsonObject();
            configuration.addProperty("value", value);
            metadata = new ProgramNodeEditorMetadata(
                    configuration,
                    ProgramNodeEditorMetadata.Group.VALUE,
                    "fixture.node",
                    "fixture.port."
            );
        }

        @Override
        public boolean requiresMigration() {
            return retired;
        }

        @Override
        public Codec<String> configurationCodec() {
            return Codec.STRING.fieldOf("value").codec();
        }

        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public ProgramNodeSchema schema(String configuration) {
            return ProgramNodeSchema.EMPTY;
        }

        @Override
        public ProgramNodeRole role() {
            return ProgramNodeRole.QUERY;
        }

        @Override
        public ProgramNodePurity purity() {
            return ProgramNodePurity.PURE;
        }

        @Override
        public ProgramNodeScope scope() {
            return ProgramNodeScope.category(CATEGORY);
        }

        @Override
        public ProgramNodeExecution<String> execution() {
            return FixtureExtension::execute;
        }

        @Override
        public ProgramNodeEditorMetadata editorMetadata() {
            return metadata;
        }

        private static ProgramNodeStep execute(
                ProgramExecutionContext context,
                String configuration,
                ProgramInputView inputs
        ) {
            return ProgramNodeStep.data(Map.of());
        }
    }
}
