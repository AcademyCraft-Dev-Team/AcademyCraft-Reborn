package org.academy.internal.common.ability.program.registry;

import org.academy.api.common.ability.program.ProgramCatalogs;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.program.*;

import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class BaseAbilityProgramDefinition {
    private BaseAbilityProgramDefinition() {
    }

    public static AbilityProgramDefinition create(Identifier category) {
        Objects.requireNonNull(category, "category");
        var entryId = entryId(category);
        var entryType = entryType(category);
        var editor = ProgramEditorNodeCatalog.builder(category)
                .includeCommonNodes()
                .add(
                        entryId,
                        entryType,
                        new JsonObject(),
                        ProgramCatalogs.Group.FLOW,
                        "screen.academy.program.node.on_cast",
                        "screen.academy.program.port.",
                        null
                )
                .build();
        return new AbilityProgramDefinition(
                category,
                Map.of(entryId, entryType),
                _ -> null,
                editor,
                ProgramLimits.DEFAULT
        );
    }

    public static Identifier entryId(Identifier category) {
        Objects.requireNonNull(category, "category");
        return Identifier.fromNamespaceAndPath(
                category.getNamespace(),
                "program/" + category.getPath() + "/entry/on_cast"
        );
    }

    public static ProgramNodeType<?> entryType(Identifier category) {
        return new EntryNodeType(Objects.requireNonNull(category, "category"));
    }

    private enum EmptyConfiguration {
        INSTANCE
    }

    private record EntryNodeType(Identifier category)
            implements ProgramNodeType<EmptyConfiguration> {
        private EntryNodeType {
            Objects.requireNonNull(category, "category");
        }

        @Override
        public Codec<EmptyConfiguration> configurationCodec() {
            return MapCodec.unit(EmptyConfiguration.INSTANCE).codec();
        }

        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public ProgramNodeSchema schema(EmptyConfiguration configuration) {
            return new ProgramNodeSchema(
                    List.of(),
                    List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
            );
        }

        @Override
        public ProgramNodeRole role() {
            return ProgramNodeRole.ENTRY;
        }

        @Override
        public ProgramNodePurity purity() {
            return ProgramNodePurity.PURE;
        }

        @Override
        public ProgramNodeScope scope() {
            return ProgramNodeScope.category(category);
        }
    }
}
