package org.academy.internal.common.ability.electromaster.program;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.program.registry.ProgramNodeLookup;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Strongly typed Electromaster target and action schemas.
 */
public final class ElectromasterProgramNodeCatalog implements ProgramNodeLookup {
    public static final Identifier ELECTROMASTER =
            AcademyCraft.academy(AbilityCategoryNames.ELECTROMASTER);
    public static final ElectromasterProgramNodeCatalog INSTANCE =
            new ElectromasterProgramNodeCatalog();

    private final Map<Identifier, ProgramNodeType<?>> types;

    private ElectromasterProgramNodeCatalog() {
        var result = new HashMap<Identifier, ProgramNodeType<?>>();
        put(result, ElectromasterProgramNodeIds.CASTER, unitType(
                querySchema(), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                categoryScope()));
        put(result, ElectromasterProgramNodeIds.LOOK_TARGET, unitType(
                querySchema(), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                categoryScope()));
        put(result, ElectromasterProgramNodeIds.CHARGEABLE_BLOCKS, unitType(
                chargeableBlocksSchema(), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                categoryScope()));
        put(result, ElectromasterProgramNodeIds.MAGNETIC_ENTITIES, unitType(
                spatialEntityQuerySchema(), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                categoryScope()));
        put(result, ElectromasterProgramNodeIds.ENERGY_DETECTION, dynamicType(
                EnergyDetectionConfiguration.CODEC,
                configuration -> energyDetectionSchema(configuration.targetType()),
                ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, categoryScope()));
        put(result, ElectromasterProgramNodeIds.ENERGY_LEVEL, dynamicType(
                EnergyLevelConfiguration.CODEC,
                configuration -> energyLevelSchema(configuration.targetType()),
                ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, categoryScope()));
        put(result, ElectromasterProgramNodeIds.REDSTONE_DETECTION, dynamicType(
                RedstoneDetectionConfiguration.CODEC,
                _ -> redstoneDetectionSchema(),
                ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, categoryScope()));
        put(result, ElectromasterProgramNodeIds.ARC_DISCHARGE, powerType(
                arcSchema(), ElectromasterProgramCapabilities.ARC_DISCHARGE));
        put(result, ElectromasterProgramNodeIds.CHAIN_DISCHARGE, chainType());
        put(result, ElectromasterProgramNodeIds.MAGNETIC_MOVE, dynamicType(
                MagneticConfiguration.CODEC,
                ElectromasterProgramNodeCatalog::magneticMoveSchema,
                ProgramNodeRole.ACTION, ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.MAGNETIC_MOVE)));
        put(result, ElectromasterProgramNodeIds.CURRENT_RECHARGE, dynamicType(
                CurrentRechargeConfiguration.CODEC,
                configuration -> currentRechargeSchema(configuration.targetType()),
                ProgramNodeRole.ACTION, ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.CURRENT_RECHARGE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_EXTRACT, structureExtractType());
        put(result, ElectromasterProgramNodeIds.STRUCTURE_CONTROL, unitType(
                structureControlSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_MOVE, structureMoveType());
        put(result, ElectromasterProgramNodeIds.STRUCTURE_MOVE_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureMovementNodes.type(capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_ROTATE_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.groupRotateType(
                        capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_RESET_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.groupResetType(
                        capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_SPIN_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.groupSpinType(
                        capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_RESET_ORIENTATION,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.resetType(
                        capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_SPIN,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.spinType(
                        capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_ROTATE, unitType(
                structureRotateSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_LAUNCH, powerType(
                structureLaunchSchema(), ElectromasterProgramCapabilities.STRUCTURE));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_RELEASE, unitType(
                structureReleaseSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        put(result, ElectromasterProgramNodeIds.STRUCTURE_STATICIZE, unitType(
                structureStaticizeSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)));
        types = Map.copyOf(result);
    }

    @Override
    public ProgramNodeType<?> find(@NonNull Identifier id) {
        return types.get(id);
    }

    public Map<Identifier, ProgramNodeType<?>> types() {
        return types;
    }

    private static ProgramNodeSchema querySchema() {
        return new ProgramNodeSchema(
                List.of(),
                List.of(ProgramPortDefinition.output(
                        "entity", ProgramValueTypes.ENTITY_REFERENCE))
        );
    }

    private static ProgramNodeSchema arcSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "entity", ProgramValueTypes.ENTITY_REFERENCE)
                ),
                List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
        );
    }

    private static ProgramNodeSchema chargeableBlocksSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("center", ProgramValueTypes.WORLD_POSITION),
                        ProgramPortDefinition.requiredInput("radius", ProgramValueTypes.FLOAT)
                ),
                List.of(ProgramPortDefinition.output("blocks", ProgramValueTypes.BLOCK_POSITION_SET))
        );
    }

    private static ProgramNodeSchema spatialEntityQuerySchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("center", ProgramValueTypes.WORLD_POSITION),
                        ProgramPortDefinition.requiredInput("radius", ProgramValueTypes.FLOAT)
                ),
                List.of(ProgramPortDefinition.output("entities", ProgramValueTypes.ENTITY_SET))
        );
    }

    private static ProgramNodeSchema energyDetectionSchema(EnergyTargetType targetType) {
        return new ProgramNodeSchema(
                List.of(ProgramPortDefinition.requiredInput(
                        targetType.port(), targetType.valueType())),
                List.of(ProgramPortDefinition.output("result", ProgramValueTypes.BOOLEAN))
        );
    }

    private static ProgramNodeSchema energyLevelSchema(EnergyTargetType targetType) {
        return new ProgramNodeSchema(
                List.of(ProgramPortDefinition.requiredInput(
                        targetType.port(), targetType.valueType())),
                List.of(
                        ProgramPortDefinition.output("percent", ProgramValueTypes.FLOAT),
                        ProgramPortDefinition.output("available", ProgramValueTypes.BOOLEAN)
                )
        );
    }

    private static ProgramNodeSchema chainDischargeSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("entities", ProgramValueTypes.ENTITY_SET)
                ),
                List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
        );
    }

    private static ProgramNodeSchema redstoneDetectionSchema() {
        return new ProgramNodeSchema(
                List.of(ProgramPortDefinition.requiredInput("block", ProgramValueTypes.BLOCK_POSITION)),
                List.of(ProgramPortDefinition.output("result", ProgramValueTypes.BOOLEAN))
        );
    }

    private static ProgramNodeSchema currentRechargeSchema(EnergyTargetType targetType) {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(targetType.port(), targetType.valueType())
                ),
                List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
        );
    }

    private static ProgramNodeSchema magneticMoveSchema(MagneticConfiguration configuration) {
        if (configuration.mode() == MagneticMode.TRANSFER) {
            return new ProgramNodeSchema(List.of(
                    ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                    ProgramPortDefinition.requiredInput("position", ProgramValueTypes.BLOCK_POSITION),
                    ProgramPortDefinition.requiredInput("slot", ProgramValueTypes.INTEGER),
                    ProgramPortDefinition.optionalInput("collect", ProgramValueTypes.BOOLEAN)),
                    List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)));
        }
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                configuration.targetType().port(),
                                configuration.targetType().valueType()),
                        ProgramPortDefinition.requiredInput(
                                "destination", ProgramValueTypes.WORLD_POSITION)
                ),
                List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
        );
    }

    private static ProgramNodeSchema structureExtractSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("host", ProgramValueTypes.BLOCK_POSITION)
                ),
                List.of(
                        ProgramPortDefinition.output(
                                "structure", ProgramValueTypes.STRUCTURE_REFERENCE),
                        ProgramPortDefinition.output(
                                "result", ProgramValueTypes.STRUCTURE_OPERATION_RESULT),
                        ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)
                )
        );
    }

    private static ProgramNodeSchema structureControlSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "structure", ProgramValueTypes.STRUCTURE_REFERENCE)
                ),
                List.of(
                        ProgramPortDefinition.output(
                                "control", ProgramValueTypes.STRUCTURE_CONTROL),
                        ProgramPortDefinition.output(
                                "result", ProgramValueTypes.STRUCTURE_OPERATION_RESULT),
                        ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)
                )
        );
    }

    private static ProgramNodeSchema structureMoveSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "control", ProgramValueTypes.STRUCTURE_CONTROL),
                        ProgramPortDefinition.optionalInput(
                                "target", ProgramValueTypes.WORLD_POSITION),
                        ProgramPortDefinition.optionalInput(
                                "anchor", ProgramValueTypes.STRUCTURE_ANCHOR),
                        ProgramPortDefinition.optionalInput("seconds", ProgramValueTypes.FLOAT)
                ),
                List.of(
                        ProgramPortDefinition.output("control", ProgramValueTypes.STRUCTURE_CONTROL),
                        ProgramPortDefinition.output(
                                "result", ProgramValueTypes.STRUCTURE_OPERATION_RESULT),
                        ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)
                )
        );
    }

    private static ProgramNodeSchema structureRotateSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "control", ProgramValueTypes.STRUCTURE_CONTROL),
                        ProgramPortDefinition.optionalInput(
                                "pose", ProgramValueTypes.STRUCTURE_POSE)
                ),
                List.of(
                        ProgramPortDefinition.output("control", ProgramValueTypes.STRUCTURE_CONTROL),
                        ProgramPortDefinition.output(
                                "result", ProgramValueTypes.STRUCTURE_OPERATION_RESULT),
                        ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)
                )
        );
    }

    private static ProgramNodeSchema structureLaunchSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "control", ProgramValueTypes.STRUCTURE_CONTROL),
                        ProgramPortDefinition.requiredInput(
                                "direction", ProgramValueTypes.DIRECTION)
                ),
                List.of(
                        ProgramPortDefinition.output(
                                "result", ProgramValueTypes.STRUCTURE_OPERATION_RESULT),
                        ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)
                )
        );
    }

    private static ProgramNodeSchema structureReleaseSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "control", ProgramValueTypes.STRUCTURE_CONTROL)
                ),
                List.of(
                        ProgramPortDefinition.output(
                                "result", ProgramValueTypes.STRUCTURE_OPERATION_RESULT),
                        ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)
                )
        );
    }

    private static ProgramNodeSchema structureStaticizeSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "structure", ProgramValueTypes.STRUCTURE_REFERENCE),
                        ProgramPortDefinition.optionalInput(
                                "target", ProgramValueTypes.BLOCK_POSITION)
                ),
                List.of(
                        ProgramPortDefinition.output(
                                "result", ProgramValueTypes.STRUCTURE_OPERATION_RESULT),
                        ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)
                )
        );
    }

    private static ProgramNodeType<ExtractStructureConfiguration> structureExtractType() {
        return new FixedNodeType<>(
                ExtractStructureConfiguration.CODEC,
                structureExtractSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)
        );
    }

    private static ProgramNodeType<MoveStructureConfiguration> structureMoveType() {
        return new FixedNodeType<>(
                MoveStructureConfiguration.CODEC,
                structureMoveSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.STRUCTURE)
        );
    }

    private static <C> ProgramNodeType<C> dynamicType(
            Codec<C> codec,
            Function<C, ProgramNodeSchema> schema,
            ProgramNodeRole role,
            ProgramNodePurity purity,
            ProgramNodeScope scope
    ) {
        return new DynamicNodeType<>(codec, schema, role, purity, scope);
    }

    private static ProgramNodeType<PowerConfiguration> powerType(
            ProgramNodeSchema schema,
            Identifier capability
    ) {
        return new FixedNodeType<>(
                PowerConfiguration.CODEC,
                schema,
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(capability)
        );
    }

    private static ProgramNodeType<ChainConfiguration> chainType() {
        return new FixedNodeType<>(
                ChainConfiguration.CODEC,
                chainDischargeSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(ElectromasterProgramCapabilities.CHAIN_DISCHARGE)
        );
    }

    private static ProgramNodeType<EmptyConfiguration> unitType(
            ProgramNodeSchema schema,
            ProgramNodeRole role,
            ProgramNodePurity purity,
            ProgramNodeScope scope
    ) {
        return new FixedNodeType<>(
                MapCodec.unit(EmptyConfiguration.INSTANCE).codec(),
                schema,
                role,
                purity,
                scope
        );
    }

    private static ProgramNodeScope categoryScope() {
        return ProgramNodeScope.category(ELECTROMASTER);
    }

    private static ProgramNodeScope capabilityScope(Identifier capability) {
        return new ProgramNodeScope(Set.of(ELECTROMASTER), Set.of(capability));
    }

    private static void put(
            Map<Identifier, ProgramNodeType<?>> result,
            Identifier id,
            ProgramNodeType<?> type
    ) {
        if (result.putIfAbsent(id, type) != null) {
            throw new IllegalStateException("Duplicate Electromaster program node " + id);
        }
    }

    public record PowerConfiguration(float power) {
        public static final Codec<PowerConfiguration> CODEC = Codec.floatRange(0.0f, 2.0f)
                .fieldOf("power")
                .xmap(PowerConfiguration::new, PowerConfiguration::power)
                .codec();
    }

    /**
     * Magnetic extraction configuration: a positive budget further caps the backend's own cell
     * limit, and force magnetization explicitly requests the paid, time-limited overlay.
     */
    public record ExtractStructureConfiguration(int budget, boolean forceMagnetize) {
        public static final Codec<ExtractStructureConfiguration> CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        Codec.intRange(0, 256).optionalFieldOf("budget", 0)
                                .forGetter(ExtractStructureConfiguration::budget),
                        Codec.BOOL.optionalFieldOf("force_magnetize", false)
                                .forGetter(ExtractStructureConfiguration::forceMagnetize)
                ).apply(instance, ExtractStructureConfiguration::new));
    }

    public record MoveStructureConfiguration(float durationSeconds) {
        public static final Codec<MoveStructureConfiguration> CODEC =
                Codec.floatRange(0.1f, 10.0f)
                        .optionalFieldOf("duration_seconds", 1.0f)
                        .xmap(MoveStructureConfiguration::new,
                                MoveStructureConfiguration::durationSeconds)
                        .codec();
    }

    public record EnergyDetectionConfiguration(
            EnergyTargetType targetType,
            ComparisonMode mode,
            float percent
    ) {
        public static final Codec<EnergyDetectionConfiguration> CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        EnergyTargetType.CODEC.optionalFieldOf(
                                        "target_type", EnergyTargetType.ENTITY)
                                .forGetter(EnergyDetectionConfiguration::targetType),
                        ComparisonMode.CODEC.optionalFieldOf("mode", ComparisonMode.BELOW)
                                .forGetter(EnergyDetectionConfiguration::mode),
                        Codec.floatRange(0.0f, 100.0f).optionalFieldOf("percent", 50.0f)
                                .forGetter(EnergyDetectionConfiguration::percent)
                ).apply(instance, EnergyDetectionConfiguration::new));
    }

    public record EnergyLevelConfiguration(EnergyTargetType targetType) {
        public static final Codec<EnergyLevelConfiguration> CODEC = EnergyTargetType.CODEC
                .optionalFieldOf("target_type", EnergyTargetType.ENTITY)
                .xmap(EnergyLevelConfiguration::new, EnergyLevelConfiguration::targetType)
                .codec();
    }

    public record ChainConfiguration(float power, int maximumJumps) {
        public static final Codec<ChainConfiguration> CODEC = RecordCodecBuilder.create(instance ->
                instance.group(
                        Codec.floatRange(0.0f, 2.0f).fieldOf("power")
                                .forGetter(ChainConfiguration::power),
                        Codec.intRange(1, 8).optionalFieldOf("maximum_jumps", 4)
                                .forGetter(ChainConfiguration::maximumJumps)
                ).apply(instance, ChainConfiguration::new));
    }

    public record RedstoneDetectionConfiguration(ComparisonMode mode, int level) {
        public static final Codec<RedstoneDetectionConfiguration> CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        ComparisonMode.CODEC.optionalFieldOf("mode", ComparisonMode.BELOW)
                                .forGetter(RedstoneDetectionConfiguration::mode),
                        Codec.intRange(0, 15).optionalFieldOf("level", 8)
                                .forGetter(RedstoneDetectionConfiguration::level)
                ).apply(instance, RedstoneDetectionConfiguration::new));
    }

    public record CurrentRechargeConfiguration(EnergyTargetType targetType) {
        public static final Codec<CurrentRechargeConfiguration> CODEC = EnergyTargetType.CODEC
                .optionalFieldOf("target_type", EnergyTargetType.ENTITY)
                .xmap(CurrentRechargeConfiguration::new,
                        CurrentRechargeConfiguration::targetType)
                .codec();
    }

    public record MagneticConfiguration(
            float power,
            EnergyTargetType targetType,
            MagneticMode mode,
            boolean forceMagnetize
    ) {
        public static final Codec<MagneticConfiguration> CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        Codec.floatRange(0.0f, 2.0f).fieldOf("power")
                                .forGetter(MagneticConfiguration::power),
                        EnergyTargetType.CODEC.optionalFieldOf(
                                        "target_type", EnergyTargetType.ENTITY)
                                .forGetter(MagneticConfiguration::targetType),
                        MagneticMode.CODEC.optionalFieldOf("mode", MagneticMode.PULL)
                                .forGetter(MagneticConfiguration::mode),
                        Codec.BOOL.optionalFieldOf("force_magnetize", false)
                                .forGetter(MagneticConfiguration::forceMagnetize)
                ).apply(instance, MagneticConfiguration::new));
    }

    public enum EnergyTargetType {
        ENTITY("entity", "entity", ProgramValueTypes.ENTITY_REFERENCE),
        BLOCK("block", "block", ProgramValueTypes.BLOCK_POSITION);

        private static final Codec<EnergyTargetType> CODEC = Codec.STRING.xmap(
                EnergyTargetType::byName, EnergyTargetType::wireName);
        private final String wireName;
        private final String port;
        private final ProgramValueType valueType;

        EnergyTargetType(String wireName, String port,
                         ProgramValueType valueType) {
            this.wireName = wireName;
            this.port = port;
            this.valueType = valueType;
        }

        public String wireName() {
            return wireName;
        }

        public String port() {
            return port;
        }

        public ProgramValueType valueType() {
            return valueType;
        }

        private static EnergyTargetType byName(String value) {
            for (var type : values()) if (type.wireName.equals(value)) return type;
            throw new IllegalArgumentException("Unknown energy target type " + value);
        }
    }

    public enum ComparisonMode {
        BELOW("below"), ABOVE("above");
        private static final Codec<ComparisonMode> CODEC = Codec.STRING.xmap(
                ComparisonMode::byName, ComparisonMode::wireName);
        private final String wireName;

        ComparisonMode(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }

        private static ComparisonMode byName(String value) {
            for (var mode : values()) if (mode.wireName.equals(value)) return mode;
            throw new IllegalArgumentException("Unknown comparison mode " + value);
        }
    }

    public enum MagneticMode {
        PULL("pull"), LAUNCH("launch"), TRANSFER("transfer");
        private static final Codec<MagneticMode> CODEC = Codec.STRING.xmap(
                MagneticMode::byName, MagneticMode::wireName);
        private final String wireName;

        MagneticMode(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }

        private static MagneticMode byName(String value) {
            for (var mode : values()) if (mode.wireName.equals(value)) return mode;
            throw new IllegalArgumentException("Unknown magnetic mode " + value);
        }
    }

    private enum EmptyConfiguration {
        INSTANCE
    }

    private record FixedNodeType<C>(
            Codec<C> configurationCodec,
            ProgramNodeSchema schema,
            ProgramNodeRole role,
            ProgramNodePurity purity,
            ProgramNodeScope scope
    ) implements ProgramNodeType<C> {
        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public @NonNull ProgramNodeSchema schema(@NonNull C configuration) {
            return schema;
        }
    }

    private record DynamicNodeType<C>(
            Codec<C> configurationCodec,
            Function<C, ProgramNodeSchema> schemaFactory,
            ProgramNodeRole role,
            ProgramNodePurity purity,
            ProgramNodeScope scope
    ) implements ProgramNodeType<C> {
        @Override
        public int schemaVersion() {
            return 1;
        }

        @Override
        public @NonNull ProgramNodeSchema schema(@NonNull C configuration) {
            return schemaFactory.apply(configuration);
        }

        @Override
        public @NonNull List<org.academy.api.common.ability.program.ProgramConfigurationPort> configurationPorts(@NonNull C configuration) {
            if (configuration instanceof MagneticConfiguration magnetic && magnetic.mode() == MagneticMode.TRANSFER) {
                return List.of();
            }
            return ProgramNodeType.super.configurationPorts(configuration);
        }
    }
}
