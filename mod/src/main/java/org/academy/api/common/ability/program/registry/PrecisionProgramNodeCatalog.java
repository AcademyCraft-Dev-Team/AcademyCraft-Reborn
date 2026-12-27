package org.academy.api.common.ability.program.registry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.precision.PrecisionGraph;
import org.jspecify.annotations.Nullable;

import java.util.*;

public final class PrecisionProgramNodeCatalog implements ProgramNodeLookup {
    public static final ResourceLocation CONTROL = AcademyCraft.academy(ProgramBindings.CONTROL);
    public static final PrecisionProgramNodeCatalog INSTANCE = new PrecisionProgramNodeCatalog();

    private final Map<ResourceLocation, ProgramNodeType<?>> types;

    private PrecisionProgramNodeCatalog() {
        var mutable = new HashMap<ResourceLocation, ProgramNodeType<?>>();
        mutable.put(PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY, new ProgramImmunityFilter(CONTROL));
        mutable.put(PrecisionProgramNodeIds.ON_CAST, new EntryNodeType());
        mutable.put(PrecisionProgramNodeIds.COORDINATED_EMPOWER, new EmpowerActionNodeType(
                ProgramPortDefinition.requiredInput("target", ProgramValueTypes.ENTITY_REFERENCE)));
        mutable.put(PrecisionProgramNodeIds.WIDE_AREA_EMPOWER, new EmpowerActionNodeType(
                ProgramPortDefinition.requiredInput("subjects", ProgramValueTypes.ENTITY_SET)));
        for (var kind : PrecisionGraph.NodeKind.values()) {
            mutable.put(PrecisionProgramNodeIds.id(kind), new PrecisionNodeType(kind));
        }
        types = Map.copyOf(mutable);
    }

    @Override
    public @Nullable ProgramNodeType<?> find(ResourceLocation id) {
        return types.get(id);
    }

    public Map<ResourceLocation, ProgramNodeType<?>> types() {
        return types;
    }

    public record PrecisionConfiguration(double parameter) {
        public static final Codec<PrecisionConfiguration> CODEC = Codec.DOUBLE
                .fieldOf("parameter")
                .xmap(PrecisionConfiguration::new, PrecisionConfiguration::parameter)
                .codec();
    }

    private enum EmptyConfiguration {
        INSTANCE
    }

    private static final class EntryNodeType implements ProgramNodeType<EmptyConfiguration> {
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
            return ProgramNodeScope.category(CONTROL);
        }
    }

    private static final class EmpowerActionNodeType implements ProgramNodeType<EmptyConfiguration> {
        private final ProgramNodeSchema schema;

        private EmpowerActionNodeType(ProgramPortDefinition targetInput) {
            this.schema = new ProgramNodeSchema(
                    List.of(
                            ProgramPortDefinition.optionalInput("flow", ProgramValueTypes.FLOW),
                            targetInput
                    ),
                    List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
            );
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
            return schema;
        }

        @Override
        public ProgramNodeRole role() {
            return ProgramNodeRole.ACTION;
        }

        @Override
        public ProgramNodePurity purity() {
            return ProgramNodePurity.ACTION;
        }

        @Override
        public ProgramNodeScope scope() {
            return ProgramNodeScope.category(CONTROL);
        }
    }

    private static final class PrecisionNodeType implements ProgramNodeType<PrecisionConfiguration> {
        private final PrecisionGraph.NodeKind kind;
        private final ProgramNodeSchema schema;

        private PrecisionNodeType(PrecisionGraph.NodeKind kind) {
            this.kind = kind;
            schema = new ProgramNodeSchema(
                    inputs(kind),
                    kind.outputDefinitions().stream().map(definition -> new ProgramPortDefinition(
                            definition.key(),
                            valueType(definition.type()),
                            definition.required(),
                            definition.maxConnections()
                    )).toList()
            );
        }

        private static List<ProgramPortDefinition> inputs(PrecisionGraph.NodeKind kind) {
            var ports = new ArrayList<>(kind.inputDefinitions().stream().map(definition -> new ProgramPortDefinition(
                    definition.key(), valueType(definition.type()), definition.required(), definition.maxConnections())).toList());
            if (kind == PrecisionGraph.NodeKind.GUARD_MODE) {
                ports.add(ProgramPortDefinition.optionalInput("guard_detection", ProgramValueTypes.FLOAT));
                ports.add(ProgramPortDefinition.optionalInput("guard_pursuit", ProgramValueTypes.FLOAT));
                ports.add(ProgramPortDefinition.optionalInput("guard_spacing", ProgramValueTypes.FLOAT));
            }
            return List.copyOf(ports);
        }

        @Override
        public Codec<PrecisionConfiguration> configurationCodec() {
            return PrecisionConfiguration.CODEC;
        }

        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public ProgramNodeSchema schema(PrecisionConfiguration configuration) {
            if (!kind.isParameterValid(configuration.parameter())) {
                throw new IllegalArgumentException("Invalid legacy precision parameter");
            }
            return schema;
        }

        @Override
        public ProgramNodeRole role() {
            if (kind.isConditionalBranch()) return ProgramNodeRole.CONTROL;
            if (kind.isAction()) return ProgramNodeRole.ACTION;
            return kind.category() == PrecisionGraph.NodeCategory.SOURCE
                    ? ProgramNodeRole.QUERY
                    : ProgramNodeRole.VALUE;
        }

        @Override
        public ProgramNodePurity purity() {
            if (kind.isAction()) return ProgramNodePurity.ACTION;
            return kind.category() == PrecisionGraph.NodeCategory.COLLECTION
                    ? ProgramNodePurity.PURE
                    : ProgramNodePurity.WORLD_QUERY;
        }

        @Override
        public ProgramNodeScope scope() {
            if (kind == PrecisionGraph.NodeKind.TARGET_MISIDENTIFICATION) {
                return new ProgramNodeScope(Set.of(CONTROL),
                        Set.of(AcademyCraft.academy("target_misidentification")));
            }
            return ProgramNodeScope.category(CONTROL);
        }

        private static ProgramValueType valueType(PrecisionGraph.PortType type) {
            return switch (type) {
                case ENTITY -> ProgramValueTypes.ENTITY_REFERENCE;
                case ENTITY_SET -> ProgramValueTypes.ENTITY_SET;
                case DESTINATION -> ProgramValueTypes.CONTROL_DESTINATION;
                case FLOW -> ProgramValueTypes.FLOW;
                case DIRECTION -> ProgramValueTypes.DIRECTION;
            };
        }
    }
}
