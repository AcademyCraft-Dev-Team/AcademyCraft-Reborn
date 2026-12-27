package org.academy.api.common.ability.program;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.compile.*;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface ProgramCatalogs {
    public enum Group {
        TARGET,
        COLLECTION,
        FILTER,
        LOGIC,
        FLOW,
        ACTION,
        VALUE
    }

    public enum PresentationStatus {
        AVAILABLE(null, null),
        INTERNAL(null, null),
        RETIRED("screen.academy.program.presentation.retired",
                "screen.academy.program.presentation.retired.description"),
        COMPATIBILITY("screen.academy.program.presentation.compatibility",
                "screen.academy.program.presentation.compatibility.description"),
        UNRELEASED("screen.academy.program.presentation.unreleased",
                "screen.academy.program.presentation.unreleased.description");

        private final @Nullable String titleTranslationKey;
        private final @Nullable String descriptionTranslationKey;

        PresentationStatus(@Nullable String titleTranslationKey, @Nullable String descriptionTranslationKey) {
            this.titleTranslationKey = titleTranslationKey;
            this.descriptionTranslationKey = descriptionTranslationKey;
        }

        public @Nullable String titleTranslationKey() { return titleTranslationKey; }
        public @Nullable String descriptionTranslationKey() { return descriptionTranslationKey; }
    }

    interface Catalog extends ProgramNodeLookup {
        ResourceLocation category();

        List<? extends Entry> entries();

        @Nullable Entry entry(ResourceLocation id);

        @Nullable ProgramNodeSchema schema(ResourceLocation id, JsonElement configuration);
    }

    interface Entry {
        ResourceLocation id();

        ProgramNodeType<?> type();

        ProgramNodeSchema defaultSchema();

        Group group();

        String displayName();

        String translationKey();

        String portTranslationPrefix();

        boolean visible();

        @Nullable Object metadata();

        JsonElement defaultConfiguration();

        PresentationStatus presentationStatus();

        String descriptionTranslationKey();

        String portTranslationKey(String port);

        boolean categoryRestricted();

        Optional<ResourceLocation> exclusiveCategory();
    }

    interface Builder {
        Builder addCoreNode(ResourceLocation id, ProgramNodeType<?> type, JsonElement config);

        Builder includeCommonNodes();

        Builder add(ResourceLocation id, ProgramNodeType<?> type, JsonElement defaultConfiguration, Group group, String translationKey, String portTranslationPrefix, @Nullable Object metadata);

        Builder add(ResourceLocation id, ProgramNodeType<?> type, JsonElement defaultConfiguration, Group group, String translationKey, String portTranslationPrefix, boolean visible, @Nullable Object metadata);

        Catalog build();
    }

    interface Document {
        AbilityProgram program();

        ProgramValidationResult validation();

        EditResult addNode(ResourceLocation typeId, double x, double y);

        EditResult removeNode(int nodeId);

        EditResult removeNodes(Set<Integer> nodeIds);

        EditResult moveNode(int nodeId, double x, double y);

        EditResult translateNodes(Set<Integer> nodeIds, double deltaX, double deltaY);

        EditResult configureNode(int nodeId, JsonElement configuration);

        EditResult connect(ProgramGraph.Endpoint from, ProgramGraph.Endpoint to);
    }

    interface EditResult {
        @Nullable Document document();

        @Nullable ProgramDiagnostic diagnostic();

        boolean successful();

        Document orElseThrow();
    }

    interface Definition {
        ResourceLocation category();

        Map<ResourceLocation, ProgramNodeType<?>> categoryNodeTypes();

        ProgramRuntime.Handlers categoryExecutors();

        ProgramNodeLookup nodeLookup();

        ProgramRuntime.Handlers executors();

        Catalog editorCatalog();

        ProgramLimits limits();

        ProgramSpatialLimits spatialLimits();

        ProgramCompileResult compile(AbilityProgram program, Set<ResourceLocation> capabilities);

        ProgramCompileResult compile(ProgramGraph graph, Set<ResourceLocation> capabilities);
    }

    Catalog catalog(ResourceLocation category, Map<ResourceLocation, Entry> entries);

    Builder builder(ResourceLocation category);

    Entry entry(ResourceLocation id, ProgramNodeType<?> type, JsonElement defaultConfiguration, ProgramNodeSchema defaultSchema, Group group, String displayName, String translationKey, String portTranslationPrefix, boolean visible, @Nullable Object metadata);

    Document document(AbilityProgram program, Catalog catalog, Set<ResourceLocation> capabilities);

    Document document(AbilityProgram program, Definition definition, Set<ResourceLocation> capabilities);

    Definition define(ResourceLocation category, Map<ResourceLocation, ProgramNodeType<?>> categoryNodeTypes, ProgramRuntime.Handlers categoryExecutors, Catalog editorCatalog, ProgramLimits limits);

    Definition define(ResourceLocation category, Map<ResourceLocation, ProgramNodeType<?>> categoryNodeTypes, ProgramRuntime.Handlers categoryExecutors, Catalog editorCatalog, ProgramLimits limits, ProgramSpatialLimits spatialLimits);

    void registerDefinition(Definition definition);

    Definition require(ResourceLocation category);

    Definition precision();

    Collection<Definition> all();

    @Nullable ResourceLocation variant(ResourceLocation id);

    @Nullable ProgramNodeType<?> commonNode(ResourceLocation id);

    Map<ResourceLocation, ProgramNodeType<?>> commonTypes();

    String groupMode();

    ProgramNodeType<?> originalType(Entry entry);
}
