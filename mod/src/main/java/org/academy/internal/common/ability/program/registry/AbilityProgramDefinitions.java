package org.academy.internal.common.ability.program.registry;

import org.academy.api.common.ability.program.ProgramCatalogs;
import org.academy.api.common.ability.program.registry.PrecisionProgramNodeCatalog;
import net.minecraft.resources.ResourceLocation;
import org.academy.api.common.ability.program.ProgramNodeExtension;
import org.academy.api.common.ability.program.ProgramNodeRole;
import org.academy.api.common.registries.Registries;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramDefinition;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramDefinition;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramDefinition;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramDefinition;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.teleport.program.TeleportProgramDefinition;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class AbilityProgramDefinitions {
    private static volatile Map<ResourceLocation, AbilityProgramDefinition> DEFINITIONS = index(List.of(
            ElectromasterProgramDefinition.create(),
            TeleportProgramDefinition.create(),
            AcceleratorProgramDefinition.create(),
            MeltdownerProgramDefinition.create(),
            AeromanipProgramDefinition.create()
    ));

    private AbilityProgramDefinitions() {
    }

    public static synchronized void registerDefinition(AbilityProgramDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        var result = new LinkedHashMap<>(DEFINITIONS);
        result.put(definition.category(), definition);
        publish(result);
    }

    private static void publish(Map<ResourceLocation, AbilityProgramDefinition> definitions) {
        for (var entry : definitions.values()) entry.editorCatalog().includeForeignFactors(definitions.values());
        DEFINITIONS = Map.copyOf(definitions);
    }

    public static synchronized void includeRegisteredCategories() {
        var result = new LinkedHashMap<>(DEFINITIONS);
        for (var category : Registries.ABILITY_CATEGORIES) {
            var profile = category.getProgramProfile().orElse(null);
            if (profile == null) continue;
            if (result.containsKey(category.getKey())) {
                throw new IllegalStateException("Duplicate program profile for " + category.getKey());
            }
            var entry = Registries.PROGRAM_NODE_TYPES.getHolder(profile.entryNode())
                    .orElseThrow(() -> new IllegalStateException("Missing entry node " + profile.entryNode().location())).value();
            if (!(entry instanceof ProgramNodeExtension<?> extension)
                    || entry.role() != ProgramNodeRole.ENTRY) {
                throw new IllegalStateException("Program entry must be a registered ENTRY extension: " + profile.entryNode());
            }
            var metadata = extension.editorMetadata();
            var editor = ProgramEditorNodeCatalog.builder(category.getKey()).includeCommonNodes()
                    .add(profile.entryNode().location(), entry, metadata.defaultConfiguration(),
                            ProgramCatalogs.Group.FLOW, metadata.translationKey(),
                            metadata.portTranslationPrefix(), null).build();
            result.put(category.getKey(), new AbilityProgramDefinition(category.getKey(),
                    Map.of(profile.entryNode().location(), entry), unused -> null, editor,
                    profile.limits(), profile.spatialLimits()));
        }
        publish(result);
    }

    public static @Nullable AbilityProgramDefinition find(ResourceLocation category) {
        return DEFINITIONS.get(category);
    }

    public static AbilityProgramDefinition require(ResourceLocation category) {
        var definition = find(category);
        if (definition == null) {
            throw new IllegalArgumentException("Unknown ability program category " + category);
        }
        return definition;
    }

    public static AbilityProgramDefinition precision() {
        return require(PrecisionProgramNodeCatalog.CONTROL);
    }

    public static Collection<AbilityProgramDefinition> all() {
        return DEFINITIONS.values();
    }

    static Map<ResourceLocation, AbilityProgramDefinition> index(
            List<AbilityProgramDefinition> definitions
    ) {
        var result = new LinkedHashMap<ResourceLocation, AbilityProgramDefinition>();
        for (var definition : definitions) {
            if (result.putIfAbsent(definition.category(), definition) != null) {
                throw new IllegalStateException(
                        "Duplicate ability program definition " + definition.category());
            }
        }
        return Map.copyOf(result);
    }
}
