package org.academy.internal.common.ability.accelerator.program;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.common.ability.program.ProgramPowerScale;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.program.registry.ProgramNodeLookup;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strongly typed vector-manipulation program node schemas.
 */
public final class AcceleratorProgramNodeCatalog implements ProgramNodeLookup {
    public static final Identifier ACCELERATOR =
            AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
    public static final AcceleratorProgramNodeCatalog INSTANCE =
            new AcceleratorProgramNodeCatalog();

    private final Map<Identifier, ProgramNodeType<?>> types;

    private AcceleratorProgramNodeCatalog() {
        var result = new HashMap<Identifier, ProgramNodeType<?>>();
        put(result, AcceleratorProgramNodeIds.CASTER, unitType(
                querySchema("entity"), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                categoryScope()));
        put(result, AcceleratorProgramNodeIds.LOOK_TARGET, unitType(
                querySchema("entity"), ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                categoryScope()));
        put(result, AcceleratorProgramNodeIds.INCOMING_PROJECTILES, unitType(
                new ProgramNodeSchema(
                        List.of(),
                        List.of(ProgramPortDefinition.output(
                                "entities", ProgramValueTypes.ENTITY_SET))
                ),
                ProgramNodeRole.QUERY,
                ProgramNodePurity.WORLD_QUERY,
                categoryScope()
        ));
        put(result, AcceleratorProgramNodeIds.OBSERVATION_INVERSE, unitType(
                observationInverseSchema(), ProgramNodeRole.VALUE, ProgramNodePurity.PURE,
                categoryScope()));
        put(result, AcceleratorProgramNodeIds.VECTOR_REFLECTION, unitType(
                vectorReflectionSchema(), ProgramNodeRole.VALUE, ProgramNodePurity.PURE,
                categoryScope()));
        put(result, AcceleratorProgramNodeIds.REWRITE_MOTION, powerType(
                rewriteMotionSchema(), AcceleratorProgramCapabilities.REWRITE_MOTION));
        put(result, AcceleratorProgramNodeIds.KINETIC_SHOCKWAVE, shockwaveType());
        put(result, AcceleratorProgramNodeIds.SEPARATE_ENTITY, unitType(
                new ProgramNodeSchema(List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("entity", ProgramValueTypes.ENTITY_REFERENCE)),
                        List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))),
                ProgramNodeRole.ACTION, ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.SEPARATE_ENTITY)));
        put(result, AcceleratorProgramNodeIds.WING_SWEEP, whiteWingAttackType());
        put(result, AcceleratorProgramNodeIds.WING_DASH, whiteWingAttackType());
        put(result, AcceleratorProgramNodeIds.GUARD_ENTITY, unitType(whiteWingSchema(true),
                ProgramNodeRole.ACTION, ProgramNodePurity.ACTION, capabilityScope(AcceleratorProgramCapabilities.WHITE_WING)));
        put(result, AcceleratorProgramNodeIds.REDIRECT_PROJECTILE,
                unitType(
                        actionSchema("projectile"),
                        ProgramNodeRole.ACTION,
                        ProgramNodePurity.ACTION,
                        capabilityScope(AcceleratorProgramCapabilities.REDIRECT_PROJECTILE)
                ));
        put(result, AcceleratorProgramNodeIds.DISPLACE_TARGET, new FixedNodeType<>(
                DisplacementConfiguration.CODEC, targetDisplacementSchema(),
                ProgramNodeRole.ACTION, ProgramNodePurity.ACTION, categoryScope()));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_EXTRACT, extractStructureType());
        put(result, AcceleratorProgramNodeIds.STRUCTURE_CONTROL, unitType(
                structureControlSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_MOVE, moveStructureType());
        put(result, AcceleratorProgramNodeIds.STRUCTURE_MOVE_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureMovementNodes.type(capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_ROTATE_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.groupRotateType(
                        capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_RESET_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.groupResetType(
                        capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_SPIN_GROUP,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.groupSpinType(
                        capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_RESET_ORIENTATION,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.resetType(
                        capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_SPIN,
                org.academy.internal.common.ability.program.ProgramStructureOrientationNodes.spinType(
                        capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_ROTATE, unitType(
                structureRotateSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_LAUNCH, strengthType(
                structureLaunchSchema(), AcceleratorProgramCapabilities.STRUCTURE));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_RELEASE, unitType(
                structureReleaseSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        put(result, AcceleratorProgramNodeIds.STRUCTURE_STATICIZE, unitType(
                structureStaticizeSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)));
        types = Map.copyOf(result);
    }

    @Override
    public ProgramNodeType<?> find(@NonNull Identifier id) {
        return types.get(id);
    }

    public Map<Identifier, ProgramNodeType<?>> types() {
        return types;
    }

    private static ProgramNodeSchema querySchema(String output) {
        return new ProgramNodeSchema(
                List.of(),
                List.of(ProgramPortDefinition.output(output, ProgramValueTypes.ENTITY_REFERENCE))
        );
    }

    private static ProgramNodeSchema actionSchema(String entityPort) {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                entityPort, ProgramValueTypes.ENTITY_REFERENCE),
                        ProgramPortDefinition.requiredInput(
                                "direction", ProgramValueTypes.DIRECTION)
                ),
                List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
        );
    }

    private static ProgramNodeType<ProgramPowerScale.Configuration> whiteWingAttackType() {
        return new FixedNodeType<>(ProgramPowerScale.Configuration.CODEC, whiteWingSchema(false),
                ProgramNodeRole.ACTION, ProgramNodePurity.ACTION, capabilityScope(AcceleratorProgramCapabilities.WHITE_WING));
    }

    private static ProgramNodeSchema whiteWingSchema(boolean requiresTargets) {
        var inputs = new java.util.ArrayList<ProgramPortDefinition>();
        inputs.add(ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW));
        if (requiresTargets) inputs.add(ProgramPortDefinition.requiredInput("entities", ProgramValueTypes.FACTOR_COLLECTION));
        return new ProgramNodeSchema(inputs, List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW)));
    }

    private static ProgramNodeSchema observationInverseSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("observed", ProgramValueTypes.VECTOR),
                        ProgramPortDefinition.requiredInput("expected", ProgramValueTypes.VECTOR)
                ),
                List.of(
                        ProgramPortDefinition.output("correction", ProgramValueTypes.VECTOR),
                        ProgramPortDefinition.output("magnitude", ProgramValueTypes.FLOAT)
                )
        );
    }

    private static ProgramNodeSchema vectorReflectionSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("incident", ProgramValueTypes.VECTOR),
                        ProgramPortDefinition.requiredInput("normal", ProgramValueTypes.DIRECTION)
                ),
                List.of(ProgramPortDefinition.output("reflected", ProgramValueTypes.VECTOR))
        );
    }

    private static ProgramNodeSchema rewriteMotionSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput(
                                "entity", ProgramValueTypes.ENTITY_REFERENCE),
                        ProgramPortDefinition.requiredInput("motion", ProgramValueTypes.VECTOR)
                ),
                List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
        );
    }

    private static ProgramNodeSchema shockwaveSchema(ShockwaveConfiguration configuration) {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        configuration.directed()
                                ? ProgramPortDefinition.requiredInput("entity", ProgramValueTypes.ENTITY_REFERENCE)
                                : ProgramPortDefinition.requiredInput("position", ProgramValueTypes.WORLD_POSITION),
                        ProgramPortDefinition.requiredInput(
                                "direction", ProgramValueTypes.DIRECTION)
                ),
                List.of(ProgramPortDefinition.output("flow", ProgramValueTypes.FLOW))
        );
    }

    private static ProgramNodeSchema targetDisplacementSchema() {
        return new ProgramNodeSchema(
                List.of(
                        ProgramPortDefinition.requiredInput("flow", ProgramValueTypes.FLOW),
                        ProgramPortDefinition.requiredInput("target", ProgramValueTypes.FACTOR),
                        ProgramPortDefinition.requiredInput("direction", ProgramValueTypes.VECTOR)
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

    private static ProgramNodeType<ExtractStructureConfiguration> extractStructureType() {
        return new FixedNodeType<>(
                ExtractStructureConfiguration.CODEC,
                structureExtractSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)
        );
    }

    private static ProgramNodeType<MoveStructureConfiguration> moveStructureType() {
        return new FixedNodeType<>(
                MoveStructureConfiguration.CODEC,
                structureMoveSchema(),
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.STRUCTURE)
        );
    }

    private static ProgramNodeType<StrengthConfiguration> strengthType(
            ProgramNodeSchema schema,
            Identifier capability
    ) {
        return new FixedNodeType<>(
                StrengthConfiguration.CODEC,
                schema,
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(capability)
        );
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

    private static ProgramNodeType<ShockwaveConfiguration> shockwaveType() {
        return new DynamicNodeType<>(
                ShockwaveConfiguration.CODEC,
                AcceleratorProgramNodeCatalog::shockwaveSchema,
                ProgramNodeRole.ACTION,
                ProgramNodePurity.ACTION,
                capabilityScope(AcceleratorProgramCapabilities.KINETIC_SHOCKWAVE)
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
        return ProgramNodeScope.category(ACCELERATOR);
    }

    private static ProgramNodeScope capabilityScope(Identifier capability) {
        return new ProgramNodeScope(Set.of(ACCELERATOR), Set.of(capability));
    }

    private static void put(
            Map<Identifier, ProgramNodeType<?>> result,
            Identifier id,
            ProgramNodeType<?> type
    ) {
        if (result.putIfAbsent(id, type) != null) {
            throw new IllegalStateException("Duplicate accelerator program node " + id);
        }
    }

    public record StrengthConfiguration(int strength) {
        public static final Codec<StrengthConfiguration> CODEC = Codec.intRange(0, 2)
                .fieldOf("strength")
                .xmap(StrengthConfiguration::new, StrengthConfiguration::strength)
                .codec();

        public AcceleratorProgramStrength tier() {
            return AcceleratorProgramStrength.byWireId(strength);
        }
    }

    public record DisplacementConfiguration(double strength) {
        public static final Codec<DisplacementConfiguration> CODEC = Codec.DOUBLE.comapFlatMap(value -> {
            var tier = Math.floor(value);
            if (tier >= 0 && tier <= 2) return DataResult.success(tier);
            return DataResult.error(() -> "Value " + value + " outside of range [0:2]");
        }, value -> value).fieldOf("strength").xmap(
                DisplacementConfiguration::new, DisplacementConfiguration::strength).codec();

        public AcceleratorProgramStrength tier() {
            return AcceleratorProgramStrength.byWireId((int) strength);
        }
    }

    public record PowerConfiguration(float power) {
        public static final Codec<PowerConfiguration> CODEC = Codec.floatRange(0.0f, 2.0f)
                .fieldOf("power")
                .xmap(PowerConfiguration::new, PowerConfiguration::power)
                .codec();
    }

    /**
     * Capture configuration: the charge tier selects geometry and mass budget, and a positive
     * explicit budget further caps the backend's own cell limit. Zero keeps the backend default.
     */
    public record ExtractStructureConfiguration(int tier, int budget) {
        public static final Codec<ExtractStructureConfiguration> CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        Codec.intRange(0, 2).optionalFieldOf("tier", 1)
                                .forGetter(ExtractStructureConfiguration::tier),
                        Codec.intRange(0, 256).optionalFieldOf("budget", 0)
                                .forGetter(ExtractStructureConfiguration::budget)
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

    /**
     * Continuous custom shockwave controls with a decoder for legacy saved graphs.
     */
    public record ShockwaveConfiguration(
            float power,
            boolean destroyBlocks,
            int radius,
            boolean directed
    ) {
        public ShockwaveConfiguration(float power, boolean destroyBlocks, int radius) {
            this(power, destroyBlocks, radius, false);
        }

        private static final Codec<ShockwaveConfiguration> CURRENT_CODEC =
                RecordCodecBuilder.create(instance ->
                        instance.group(
                                Codec.floatRange(0.0f, 2.0f).fieldOf("power")
                                        .forGetter(ShockwaveConfiguration::power),
                                Codec.BOOL.optionalFieldOf("destroy_blocks", false)
                                        .forGetter(ShockwaveConfiguration::destroyBlocks),
                                Codec.intRange(
                                                KineticEnergyApplied.MIN_PROGRAM_RADIUS,
                                                KineticEnergyApplied.MAX_PROGRAM_RADIUS)
                                        .fieldOf("radius")
                                        .forGetter(ShockwaveConfiguration::radius),
                                Codec.BOOL.optionalFieldOf("directed", false).forGetter(ShockwaveConfiguration::directed)
                        ).apply(instance, ShockwaveConfiguration::new));

        public static final Codec<ShockwaveConfiguration> CODEC = Codec.either(
                CURRENT_CODEC,
                LegacyShockwaveConfiguration.CODEC
        ).xmap(
                value -> value.map(configuration -> configuration,
                        LegacyShockwaveConfiguration::migrate),
                Either::left
        );
    }

    private record LegacyShockwaveConfiguration(
            int strength,
            boolean destroyBlocks,
            float damage,
            int blockRadius
    ) {
        private static final Codec<LegacyShockwaveConfiguration> CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        Codec.intRange(0, 2)
                                .fieldOf("strength")
                                .forGetter(LegacyShockwaveConfiguration::strength),
                        Codec.BOOL.optionalFieldOf("destroy_blocks", false)
                                .forGetter(LegacyShockwaveConfiguration::destroyBlocks),
                        Codec.floatRange(1.0f, 100.0f)
                                .optionalFieldOf("damage", KineticEnergyApplied.BASE_PROGRAM_DAMAGE)
                                .forGetter(LegacyShockwaveConfiguration::damage),
                        Codec.intRange(1, 32)
                                .optionalFieldOf("block_radius", KineticEnergyApplied.DEFAULT_PROGRAM_RADIUS)
                                .forGetter(LegacyShockwaveConfiguration::blockRadius)
                ).apply(instance, LegacyShockwaveConfiguration::new));

        private ShockwaveConfiguration migrate() {
            var migratedPower = Math.clamp(
                    damage / KineticEnergyApplied.BASE_PROGRAM_DAMAGE,
                    0.0f,
                    2.0f
            );
            return new ShockwaveConfiguration(migratedPower, destroyBlocks, blockRadius);
        }
    }

    private enum EmptyConfiguration {
        INSTANCE
    }

    private record DynamicNodeType<C>(
            Codec<C> configurationCodec,
            java.util.function.Function<C, ProgramNodeSchema> schemas,
            ProgramNodeRole role,
            ProgramNodePurity purity,
            ProgramNodeScope scope
    ) implements ProgramNodeType<C> {
        @Override public int schemaVersion() { return 1; }
        @Override public @NonNull ProgramNodeSchema schema(@NonNull C configuration) { return schemas.apply(configuration); }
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
}
