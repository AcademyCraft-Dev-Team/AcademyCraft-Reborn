package org.academy.internal.common.ability.program;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.ProgramCompileResult;
import org.academy.api.common.ability.program.registry.ProgramNodeLookup;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class AddonProgramCatalogs implements ProgramCatalogs {
    private record DefinitionView(AbilityProgramDefinition delegate) implements Definition {
        @Override
        public ResourceLocation category() {
            return delegate.category();
        }

        @Override
        public Map<ResourceLocation, ProgramNodeType<?>> categoryNodeTypes() {
            return delegate.categoryNodeTypes();
        }

        @Override
        public ProgramRuntime.Handlers categoryExecutors() {
            return id -> handler(delegate.categoryExecutors().find(id));
        }

        @Override
        public ProgramNodeLookup nodeLookup() {
            return delegate.nodeLookup();
        }

        @Override
        public ProgramRuntime.Handlers executors() {
            return id -> handler(delegate.executors().find(id));
        }

        @Override
        public Catalog editorCatalog() {
            return delegate.editorCatalog();
        }

        @Override
        public ProgramLimits limits() {
            return delegate.limits();
        }

        @Override
        public ProgramSpatialLimits spatialLimits() {
            return delegate.spatialLimits();
        }

        @Override
        public ProgramCompileResult compile(AbilityProgram program, Set<ResourceLocation> capabilities) {
            return delegate.compile(program, capabilities);
        }

        @Override
        public ProgramCompileResult compile(ProgramGraph graph, Set<ResourceLocation> capabilities) {
            return delegate.compile(graph, capabilities);
        }
    }

    public static AbilityProgramDefinition unwrap(Definition definition) {
        return ((DefinitionView) definition).delegate();
    }

    private static <C> ProgramRuntime.@Nullable NodeHandler<C> handler(@Nullable ProgramNodeExecutor<C> executor) {
        return executor == null ? null : (context, config, inputs) -> executor.execute((ProgramVmContext) context, config, inputs);
    }

    private static Map<ResourceLocation, ProgramEditorNodeCatalog.Entry> nativeEntries(Map<ResourceLocation, Entry> entries) {
        var result = new LinkedHashMap<ResourceLocation, ProgramEditorNodeCatalog.Entry>();
        entries.forEach((id, entry) -> result.put(id, (ProgramEditorNodeCatalog.Entry) entry));
        return result;
    }

    @Override
    public Catalog catalog(ResourceLocation category, Map<ResourceLocation, Entry> entries) {
        return new ProgramEditorNodeCatalog(category, nativeEntries(entries));
    }

    @Override
    public Builder builder(ResourceLocation category) {
        return ProgramEditorNodeCatalog.builder(category);
    }

    @Override
    public Entry entry(ResourceLocation id, ProgramNodeType<?> type, JsonElement defaultConfiguration, ProgramNodeSchema defaultSchema, Group group, String displayName, String translationKey, String portTranslationPrefix, boolean visible, @Nullable Object metadata) {
        return new ProgramEditorNodeCatalog.Entry(id, type, defaultConfiguration, defaultSchema, group, displayName, translationKey, portTranslationPrefix, visible, metadata);
    }

    @Override
    public Document document(AbilityProgram program, Catalog catalog, Set<ResourceLocation> capabilities) {
        return new ProgramEditorDocument(program, (ProgramEditorNodeCatalog) catalog, capabilities);
    }

    @Override
    public Document document(AbilityProgram program, Definition definition, Set<ResourceLocation> capabilities) {
        return new ProgramEditorDocument(program, unwrap(definition), capabilities);
    }

    @Override
    public Definition define(ResourceLocation category, Map<ResourceLocation, ProgramNodeType<?>> categoryNodeTypes, ProgramRuntime.Handlers categoryExecutors, Catalog editorCatalog, ProgramLimits limits) {
        return new DefinitionView(new AbilityProgramDefinition(category, categoryNodeTypes, AddonProgramRuntime.lookup(categoryExecutors), (ProgramEditorNodeCatalog) editorCatalog, limits));
    }

    @Override
    public Definition define(ResourceLocation category, Map<ResourceLocation, ProgramNodeType<?>> categoryNodeTypes, ProgramRuntime.Handlers categoryExecutors, Catalog editorCatalog, ProgramLimits limits, ProgramSpatialLimits spatialLimits) {
        return new DefinitionView(new AbilityProgramDefinition(category, categoryNodeTypes, AddonProgramRuntime.lookup(categoryExecutors), (ProgramEditorNodeCatalog) editorCatalog, limits, spatialLimits));
    }

    @Override
    public void registerDefinition(Definition definition) {
        AbilityProgramDefinitions.registerDefinition(unwrap(definition));
    }

    @Override
    public Definition require(ResourceLocation category) {
        return new DefinitionView(AbilityProgramDefinitions.require(category));
    }

    @Override
    public Definition precision() {
        return new DefinitionView(AbilityProgramDefinitions.precision());
    }

    @Override
    public Collection<Definition> all() {
        return AbilityProgramDefinitions.all().stream().<Definition>map(DefinitionView::new).toList();
    }

    @Override
    public @Nullable ResourceLocation variant(ResourceLocation id) {
        return ProgramFactorCatalog.variant(id);
    }

    @Override
    public @Nullable ProgramNodeType<?> commonNode(ResourceLocation id) {
        return CommonProgramNodeCatalog.INSTANCE.find(id);
    }

    @Override
    public Map<ResourceLocation, ProgramNodeType<?>> commonTypes() {
        return CommonProgramNodeCatalog.INSTANCE.types();
    }

    @Override
    public String groupMode() {
        return ProgramGroupAction.MODE;
    }

    @Override
    public ProgramNodeType<?> originalType(Entry entry) {
        var type = entry.type() instanceof ProgramGroupAction<?> group ? group.original() : entry.type();
        return type instanceof ProgramFactorCatalog.Adapter<?> adapter && adapter.source().equals(entry.id())
                ? adapter.original() : type;
    }
}
