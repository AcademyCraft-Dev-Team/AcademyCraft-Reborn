package org.academy.internal.common.ability.program;

import org.academy.api.common.structure.upgrade.StructureOrientation;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.accelerator.VectorBlockThrow;
import org.academy.api.server.ability.aeromanip.CompressedAirPlatforms;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramRuntime;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramStrength;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog.RelativeMode;
import org.academy.internal.common.ability.teleport.program.TeleportProgramRuntime;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static org.academy.api.common.ability.program.ProgramPortDefinition.optionalInput;
import static org.academy.api.common.ability.program.ProgramPortDefinition.requiredInput;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;
import static org.academy.internal.common.ability.program.ProgramFactorNodes.BridgeKind;

public final class ProgramFactorAbilityNodes {
    private static final Codec<Boolean> UNIT = MapCodec.unit(false).codec();
    private static final Codec<Boolean> FORCE_MAGNETIZE = Codec.BOOL.optionalFieldOf("force_magnetize", false).codec();
    private static final Codec<String> VECTOR_PUSH_KIND = Codec.STRING.validate(kind -> switch (kind) {
        case "entity", "structure" -> DataResult.success(kind);
        default -> DataResult.error(() -> "Unknown vector push target kind");
    }).optionalFieldOf("kind", "entity").codec();
    private static final Codec<String> RECHARGE_MODE = Codec.STRING.validate(value -> switch (value) {
        case "redstone", "energy", "entity" -> DataResult.success(value);
        default -> DataResult.error(() -> "Unknown recharge mode");
    }).fieldOf("mode").codec();
    private static final List<ProgramFactorNodes.Entry<?>> ENTRIES = List.of(
            action("relative_teleport", "teleport", "quick_location_teleport", RelativeMode.CODEC, RelativeMode.TARGET,
                    ignored -> List.of(requiredInput("target", FACTOR), requiredInput("offset", VECTOR),
                            optionalInput("dimension_offset", FLOAT)),
                    (context, configuration, inputs) -> {
                        var target = factor(inputs, "target");
                        var kind = switch (target) {
                            case ProgramFactor.Projection phase -> phase.entity().isPresent()
                                    ? TeleportProgramNodeCatalog.TargetType.ENTITY : TeleportProgramNodeCatalog.TargetType.BLOCK;
                            case ProgramFactor.Entity ignored -> TeleportProgramNodeCatalog.TargetType.ENTITY;
                            case ProgramFactor.Vector ignored -> TeleportProgramNodeCatalog.TargetType.BLOCK;
                            case ProgramFactor.Structure ignored -> TeleportProgramNodeCatalog.TargetType.STRUCTURE;
                            default -> throw new IllegalArgumentException("Relative teleport needs an entity, block or structure");
                        };
                        var raw = switch (kind) {
                            case ENTITY -> BridgeKind.ENTITY.unpack(context, target);
                            case BLOCK -> BridgeKind.BLOCK.unpack(context, target);
                            case STRUCTURE -> BridgeKind.STRUCTURE.unpack(context, target);
                        };
                        var offset = (ProgramVector) inputs.require("offset", VECTOR).value();
                        return stage(context, teleport(context).teleportRelative(raw, offset,
                                integer(inputs, "dimension_offset", 0, Integer.MIN_VALUE, Integer.MAX_VALUE), kind, configuration));
                    }),
            action("factor_airflow_push", "aeromanip", "pneumatic_grasp", UNIT, false,
                    ignored -> List.of(requiredInput("entity", FACTOR), requiredInput("direction", VECTOR),
                            requiredInput("velocity", FLOAT), optionalInput("power", FLOAT)),
                    (context, config, inputs) -> {
                        var entity = BridgeKind.ENTITY.unpack(context, factor(inputs, "entity"));
                        var velocity = ((Number) inputs.requireCompatible("velocity", FLOAT).value()).doubleValue();
                        var direction = pushDirection(inputs, velocity);
                        var runtime = frame(context)
                                .environment(org.academy.internal.common.ability.aeromanip.program.AeromanipProgramRuntime.class)
                                .orElseThrow();
                        return stage(context, runtime.pushVelocity(entity, direction, velocity,
                                number(inputs, "power", ProgramPowerScale.DEFAULT)));
                    }),
            action("compressed_air_platform", "aeromanip", "laminar_buffer", UNIT, false,
                    ignored -> List.of(requiredInput("position", VECTOR)),
                    (context, ignored, inputs) -> stage(context, () -> {
                        var position = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, factor(inputs, "position"));
                        if (!CompressedAirPlatforms.placePrecision(caster(context), position)) {
                            throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_REJECTED, "position");
                        }
                        return ProgramActionTransaction.Undo.NONE;
                    })),
            action("factor_vector_push", "accelerator", "vector_accel", VECTOR_PUSH_KIND, "entity",
                    kind -> List.of(requiredInput(kind, FACTOR), requiredInput("direction", VECTOR),
                            requiredInput("velocity", FLOAT)), (context, kind, inputs) -> {
                        var speed = ((Number) inputs.requireCompatible("velocity", FLOAT).value()).doubleValue();
                        var runtime = frame(context).environment(org.academy.internal.common.ability.accelerator.program.AcceleratorProgramRuntime.class)
                                .orElseThrow();
                        var direction = pushDirection(inputs, speed);
                        var target = factor(inputs, kind);
                        return stage(context, kind.equals("structure")
                                ? runtime.pushStructure((ProgramStructureReference) BridgeKind.STRUCTURE.unpack(context, target), direction, speed)
                                : runtime.pushVelocity(BridgeKind.ENTITY.unpack(context, target), direction, speed));

                    }),
            centerMotion("accelerator", "kinetic_throw"),
            centerMotion("aeromanip", "high_speed_jet"),
            centerMotion("electromaster", "magnet_manipulation"),
            action("throw_held_block", "accelerator", "kinetic_energy_applied",
                    ThrowConfiguration.CODEC, new ThrowConfiguration("position", false, false),
                    config -> config.directional()
                            ? List.of(requiredInput("direction", VECTOR), requiredInput("distance", FLOAT))
                            : List.of(requiredInput("position", VECTOR)),
                    ProgramFactorAbilityNodes::throwHeldBlock),
            action("vector_kinetic_strike", "accelerator", "kinetic_energy_applied", UNIT, false,
                    ignored -> List.of(requiredInput("entity", FACTOR), requiredInput("direction", VECTOR)),
                    (context, ignored, inputs) -> {
                        var runtime = frame(context).environment(AcceleratorProgramRuntime.class).orElseThrow();
                        return stage(context, runtime.kineticImpact(
                                BridgeKind.ENTITY.unpack(context, factor(inputs, "entity")),
                                pushDirection(inputs, 1), AcceleratorProgramStrength.STANDARD));
                    }),
            action("spatial_impact", "teleport", "self_teleport", SpatialInterferenceConfiguration.CODEC,
                    new SpatialInterferenceConfiguration(ProgramPowerScale.DEFAULT, false, 60),
                    ignored -> List.of(requiredInput("entity", FACTOR)),
                    (context, config, inputs) -> stage(context,
                            teleport(context).spatialImpact(BridgeKind.LIVING.unpack(context, factor(inputs, "entity")), config.power(),
                                    config.damage(), config.durationTicks()))),
            action("factor_magnetic_push", "electromaster", "magnet_manipulation", FORCE_MAGNETIZE, false,
                    ignored -> signedPushPorts(), (context, forced, inputs) -> {
                        var target = BridgeKind.ENTITY.unpack(context, factor(inputs, "entity"));
                        var speed = ((Number) inputs.requireCompatible("velocity", FLOAT).value()).doubleValue();
                        var runtime = frame(context).environment(org.academy.internal.common.ability.electromaster.program.ElectromasterProgramRuntime.class)
                                .orElseThrow();
                        return stage(context, runtime.pushVelocity(target, pushDirection(inputs, speed), speed, forced));
                    }),
            action("destroy_projectile", "meltdowner", "light_shield", UNIT, false,
                    ignored -> List.of(requiredInput("entity", FACTOR)),
                    (context, config, inputs) -> {
                        var entity = BridgeKind.ENTITY.unpack(context, factor(inputs, "entity"));
                        var runtime = frame(context)
                                .environment(org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramRuntime.class)
                                .orElseThrow();
                        return stage(context, runtime.destroyProjectile(entity));
                    }),
            action("factor_current_recharge", "electromaster", "current_recharge", RECHARGE_MODE, "redstone",
                    mode -> switch (mode) {
                        case "entity" -> List.of(requiredInput("entity", FACTOR));
                        case "redstone" -> List.of(requiredInput("blocks", FACTOR_COLLECTION), optionalInput("ticks", FLOAT));
                        default -> List.of(requiredInput("blocks", FACTOR_COLLECTION), optionalInput("power", FLOAT));
                    },
                    (context, mode, inputs) -> {
                        var runtime = frame(context)
                                .environment(org.academy.internal.common.ability.electromaster.program.ElectromasterProgramRuntime.class)
                                .orElseThrow();
                        if (mode.equals("entity")) {
                            return stage(context, runtime.currentRecharge(BridgeKind.LIVING.unpack(context, factor(inputs, "entity")),
                                    org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeCatalog
                                            .EnergyTargetType.ENTITY));
                        }
                        var factors = (ProgramFactor.Collection) inputs.require("blocks", FACTOR_COLLECTION).value();
                        var redstone = mode.equals("redstone");
                        var parameter = redstone ? integer(inputs, "ticks", 10, 1, 1200)
                                : integer(inputs, "power", 1000, 1, Integer.MAX_VALUE);
                        var actor = caster(context);
                        var local = actor.level().dimension().identifier();
                        var area = ProgramReach.action(actor).resolve();
                        if (factors.values().stream().anyMatch(f -> f instanceof ProgramFactor.Projection
                                || f instanceof ProgramFactor.Vector v && ProgramProjection.remote(actor, v.value().position(local), area))) {
                            var handles = frame(context).projections();
                            return stage(context, runtime.rechargeProjectedBlocks(
                                    factors.values().stream().map(f -> f instanceof ProgramFactor.Vector v
                                            ? ProgramProjection.requirePoint(actor, v.value().position(local))
                                            : handles.require(f)).toList(), redstone, parameter));
                        }
                        var blocks = factors.values().stream()
                                .map(value -> (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, value)).toList();
                        return stage(context, runtime.rechargeBlocks(blocks, redstone, parameter));
                    })
    );

    private ProgramFactorAbilityNodes() {
    }

    public static void registerTypes(Map<Identifier, ProgramNodeType<?>> types) {
        for (var entry : ENTRIES) types.put(entry.id(), entry);
    }

    static void registerExecutors(Map<Identifier, ProgramNodeExecutor<?>> executors) {
        for (var entry : ENTRIES) executors.put(entry.id(), entry.executor());
    }

    public static JsonObject defaultConfiguration(Identifier id) {
        for (var entry : ENTRIES) {
            if (entry.id().equals(id)) {
                var config = entry.encodeDefault();
                if (id.equals(org.academy.internal.common.ability.program.registry.CommonProgramNodeIds.FACTOR_VECTOR_PUSH)) {
                    config.addProperty("kind", "entity");
                } else if (id.getPath().equals("program/core/action/factor_magnetic_push")) {
                    config.addProperty("force_magnetize", false);
                } else if (id.getPath().equals("program/core/action/spatial_impact")) {
                    config.addProperty("power", ProgramPowerScale.DEFAULT);
                    config.addProperty("impact_damage", false);
                    config.addProperty("duration_ticks", 60);
                } else if (id.getPath().equals("program/core/action/throw_held_block")) {
                    config.addProperty("mode", "position");
                    config.addProperty("impact_damage", false);
                    config.addProperty("destroy_blocks", false);
                }
                return config;
            }
        }
        return new JsonObject();
    }

    public record SpatialInterferenceConfiguration(float power, boolean damage, int durationTicks) {
        private static final Codec<SpatialInterferenceConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.floatRange(0, 2).optionalFieldOf("power", ProgramPowerScale.DEFAULT).forGetter(SpatialInterferenceConfiguration::power),
                Codec.BOOL.optionalFieldOf("impact_damage", false).forGetter(SpatialInterferenceConfiguration::damage),
                Codec.intRange(1, 200).optionalFieldOf("duration_ticks", 60).forGetter(SpatialInterferenceConfiguration::durationTicks)
        ).apply(instance, SpatialInterferenceConfiguration::new));
    }

    public record ThrowConfiguration(String mode, boolean damage, boolean destroyBlocks) {
        private static final Codec<ThrowConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.validate(value -> value.equals("position") || value.equals("direction_distance")
                                ? DataResult.success(value) : DataResult.error(() -> "Unknown vector throw mode"))
                        .optionalFieldOf("mode", "position").forGetter(ThrowConfiguration::mode),
                Codec.BOOL.optionalFieldOf("impact_damage", false).forGetter(ThrowConfiguration::damage),
                Codec.BOOL.optionalFieldOf("destroy_blocks", false).forGetter(ThrowConfiguration::destroyBlocks)
        ).apply(instance, ThrowConfiguration::new));

        boolean directional() {
            return mode.equals("direction_distance");
        }
    }

    private static ProgramNodeStep throwHeldBlock(ProgramVmContext context, ThrowConfiguration config,
                                                   ProgramInputView inputs) {
        var key = "vector_block_throw:" + context.nodeId();
        var targetPort = config.directional() ? "direction" : "position";
        var active = (VectorBlockThrow) context.executorState(key).orElse(null);
        if (active != null) {
            var state = active.tick();
            if (state == VectorBlockThrow.State.FLYING) return ProgramNodeStep.retry(1);
            context.removeExecutorState(key);
            if (state == VectorBlockThrow.State.PLACED) return ProgramNodeStep.next("flow");
            throw new ProgramActionFailure(ProgramVmDiagnostic.DESTINATION_BLOCKED, targetPort, "vector_throw_interrupted");
        }
        var player = caster(context);
        var origin = VectorBlockThrow.origin(player);
        var range = VectorBlockThrow.precisionRange(player);
        Vec3 aim;
        var effectiveRange = Double.isFinite(range) ? range : VectorBlockThrow.MAX_PROJECTED_RANGE;
        if (config.directional()) {
            var distance = ((Number) inputs.requireCompatible("distance", FLOAT).value()).doubleValue();
            if (!Double.isFinite(distance) || !(distance > 0 && distance <= effectiveRange)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, "distance");
            }
            var vector = (ProgramVector) inputs.requireCompatible("direction", VECTOR).value();
            if (vector.lengthSquared() < 1.0E-12) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.RAY_DIRECTION_ZERO, "direction");
            }
            var unit = vector.direction();
            aim = origin.add(unit.x() * distance, unit.y() * distance, unit.z() * distance);
        } else {
            aim = point(context, inputs, "position");
            if (origin.distanceToSqr(aim) > effectiveRange * effectiveRange) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_OUT_OF_RANGE, targetPort);
            }
        }
        frame(context).stage(context, () -> {
            if (!(player.getMainHandItem().getItem() instanceof BlockItem)) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED, targetPort, "held_block_required");
            }
            if (!VectorBlockThrow.canTarget(player, BlockPos.containing(aim), config.directional())) {
                throw new ProgramActionFailure(ProgramVmDiagnostic.DESTINATION_BLOCKED, targetPort);
            }
            var skill = Skills.KINETIC_ENERGY_APPLIED.get();
            var cost = 3 + (config.damage() ? 2 : 0) + (config.destroyBlocks() ? 2 : 0);
            VectorBlockThrow flight;
            try {
                flight = VectorBlockThrow.launchPrecision(player, aim, config.directional(), config.damage(), config.destroyBlocks());
            } catch (IllegalArgumentException | IllegalStateException failure) {
                AcademyCraft.LOGGER.debug("Vector block delivery could not launch", failure);
                throw new ProgramActionFailure(ProgramVmDiagnostic.ACTION_REJECTED, targetPort, failure.getMessage());
            }
            if (!AbilitySystemServer.getSystem(player).tryTimedOccupation(player, cost, skill)) {
                flight.close();
                throw new ProgramActionFailure(ProgramVmDiagnostic.INSUFFICIENT_CP, null);
            }
            context.setExecutorState(key, flight);
            return flight::close;
        });
        return ProgramNodeStep.retry(1);
    }

    private static <C> ProgramFactorNodes.Entry<C> action(String path, String category, String skill,
            Codec<C> codec, C defaults, Function<C, List<ProgramPortDefinition>> required,
            ProgramNodeExecutor<C> executor) {
        return new ProgramFactorNodes.Entry<>("action/" + path, codec, defaults, config -> {
            var ports = new ArrayList<ProgramPortDefinition>();
            ports.add(new ProgramPortDefinition("flow", FLOW, true, Integer.MAX_VALUE));
            ports.addAll(required.apply(config));
            return new ProgramNodeSchema(ports, List.of(new ProgramPortDefinition("flow", FLOW, false, 1)));
        }, ProgramNodeRole.ACTION, ProgramNodePurity.ACTION, executor,
                new ProgramNodeScope(Set.of(AcademyCraft.academy(category)), Set.of(AcademyCraft.academy(skill))));
    }

    private static TeleportProgramRuntime teleport(ProgramVmContext context) {
        return frame(context).environment(TeleportProgramRuntime.class).orElseThrow();
    }

    private static ProgramExecutionFrame frame(ProgramVmContext context) {
        return context.attachment(ProgramExecutionFrame.class).orElseThrow();
    }

    private static ServerPlayer caster(ProgramVmContext context) {
        if (context.targetResolver().orElseThrow().caster() instanceof ServerPlayer player) return player;
        throw new IllegalStateException("A server player is required");
    }

    private static List<ProgramPortDefinition> signedPushPorts() {
        return List.of(requiredInput("entity", FACTOR), requiredInput("direction", VECTOR), requiredInput("velocity", FLOAT));
    }

    private static ProgramDirection pushDirection(ProgramInputView inputs, double speed) {
        if (!Double.isFinite(speed)) throw new IllegalArgumentException("Push speed must be finite");
        return speed == 0 ? new ProgramDirection(1, 0, 0)
                : ((ProgramVector) inputs.require("direction", VECTOR).value()).direction();
    }

    private static Vec3 point(ProgramVmContext context, ProgramInputView inputs, String port) {
        var position = (ProgramVector) inputs.requireCompatible(port, VECTOR).value();
        if (position.dimension() != null && !position.dimension().equals(caster(context).level().dimension().identifier())) {
            throw ProgramProjection.unavailable();
        }
        return new Vec3(position.x(), position.y(), position.z());
    }

    private static LivingEntity living(ProgramVmContext context, ProgramInputView inputs, String port) {
        var target = factor(inputs, port);
        return target instanceof ProgramFactor.Projection phase
                ? ProgramProjection.resolve(context, phase).requireLiving(caster(context))
                : (LivingEntity) BridgeKind.LIVING.unpack(context, target);
    }

    private static ProgramNodeStep stage(ProgramVmContext context, ProgramActionTransaction.ProgramAction action) {
        frame(context).stage(context, action);
        return ProgramNodeStep.next("flow");
    }

    private static ProgramFactor factor(ProgramInputView inputs, String port) {
        return (ProgramFactor) bindFactor(inputs.requireCompatible(port, FACTOR), FACTOR).value();
    }

    private static int integer(ProgramInputView inputs, String port, int fallback, int minimum, int maximum) {
        return inputs.first(port).map(value ->
                new ProgramFactor.Numeric(((Number) value.value()).doubleValue()).floorToInt(minimum, maximum)).orElse(fallback);
    }

    private static float number(ProgramInputView inputs, String port, float fallback) {
        return inputs.first(port).map(value -> ((Number) value.value()).floatValue()).orElse(fallback);
    }

    private static Optional<String> text(ProgramInputView inputs, String port) {
        return inputs.first(port).map(value -> (String) value.value()).filter(value -> !value.isBlank());
    }

    private static ProgramFactorNodes.Entry<Boolean> centerMotion(String category, String skill) {
        return new ProgramFactorNodes.Entry<>("action/" + category + "_center_motion", UNIT, false,
                ignored -> new ProgramNodeSchema(List.of(
                        new ProgramPortDefinition("flow", FLOW, true, Integer.MAX_VALUE),
                        requiredInput("structure", FACTOR), optionalInput("velocity", VECTOR),
                        optionalInput("axis", VECTOR), optionalInput("angular_velocity", VECTOR),
                        optionalInput("ticks", FLOAT)), List.of(
                        ProgramPortDefinition.output("flow", FLOW),
                        ProgramPortDefinition.output("result", TEXT),
                        ProgramPortDefinition.output("structures", FACTOR_COLLECTION))),
                ProgramNodeRole.ACTION, ProgramNodePurity.ACTION,
                (context, ignored, inputs) -> {
                    var runtime = frame(context).environment(ProgramStructureGroupRuntime.class).orElseThrow();
                    var step = ProgramStructureGroupExecutors.run(context, runtime,
                            () -> List.of((ProgramStructureReference) BridgeKind.STRUCTURE.unpack(context,
                                    factor(inputs, "structure"))), targets -> {
                                var ticks = integer(inputs, "ticks", 20, 2, ProgramStructureMoveRequest.MAX_TICKS);
                                var angular = inputs.first("angular_velocity").map(value -> (ProgramVector) value.value());
                                var velocity = inputs.first("velocity").map(value -> (ProgramVector) value.value());
                                if (angular.isPresent() == velocity.isPresent()) {
                                    throw new ProgramActionFailure(ProgramVmDiagnostic.MOTION_VELOCITY_CHOICE, null);
                                }
                                if (velocity.isPresent()) return runtime.moveStructures(targets,
                                        new ProgramStructureMoveRequest(velocity.get().scale(ticks / 20.0), ticks));
                                var axisInput = inputs.first("axis").map(value -> (ProgramVector) value.value()).orElse(null);
                                if (axisInput == null) {
                                    throw new ProgramActionFailure(ProgramVmDiagnostic.MOTION_AXIS_REQUIRED, "axis", null);
                                }
                                final ProgramDirection axis;
                                try {
                                    axis = axisInput.direction();
                                } catch (IllegalStateException zeroDirection) {
                                    throw new ProgramActionFailure(ProgramVmDiagnostic.MOTION_AXIS_REQUIRED, "axis", null);
                                }
                                var spin = angular.orElseThrow();
                                var rate = spin.x() * axis.x() + spin.y() * axis.y() + spin.z() * axis.z();
                                if (spin.lengthSquared() == 0) return ProgramStructureOrientationRuntime.Operation.completed("zero_spin");
                                if (Math.abs(rate * rate - spin.lengthSquared()) > 1.0e-7 * spin.lengthSquared()) {
                                    throw new ProgramActionFailure(ProgramVmDiagnostic.MOTION_AXIS_MISMATCH, "angular_velocity", null);
                                }
                                return runtime.spinStructures(targets, new ProgramStructureOrientationRuntime.SpinRequest(
                                        axis, StructureOrientation.AxisFrame.WORLD, rate, ticks,
                                        StructureOrientation.StopMode.RELEASE_INERTIA));
                            });
                    if (step.outputs().isEmpty()) return step;
                    var structures = ((List<?>) step.outputs().get("structures").value()).stream()
                            .map(ProgramStructureReference.class::cast).map(ProgramFactor.Structure::new)
                            .map(ProgramFactor.class::cast).toList();
                    return ProgramNodeStep.next("flow", Map.of(
                            "result", ProgramFactorCatalog.structureResult(step.outputs().get("result")),
                            "structures", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(structures))));
                }, new ProgramNodeScope(Set.of(AcademyCraft.academy(category)), Set.of(AcademyCraft.academy(skill))));
    }
}
