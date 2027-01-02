package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterLiquid;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.entitycontrol.ControlHandle;
import org.academy.api.common.entitycontrol.GroupControlHandle;
import org.academy.api.common.entitycontrol.MentalControlRosterApi;
import org.academy.api.common.entitycontrol.MentalRosterRole;
import org.academy.api.common.entitycontrol.WorkSettings;
import org.academy.api.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.accelerator.VectorBlockThrow;
import org.academy.api.server.ability.aeromanip.CompressedAirPlatforms;
import org.academy.api.server.ability.darkmatter.DarkmatterEntanglement;
import org.academy.api.server.ability.mentalout.MentaloutEffects;
import org.academy.api.common.structure.upgrade.StructureOrientation;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramRuntime;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramRuntime;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeCatalog;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramRuntime;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramRuntime;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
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
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.academy.api.common.ability.program.ProgramPortDefinition.optionalInput;
import static org.academy.api.common.ability.program.ProgramPortDefinition.requiredInput;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;
import static org.academy.internal.common.ability.program.ProgramFactorNodes.BridgeKind;

/** Factor ports for category actions that retain their existing world-mutation services. */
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
                                .environment(AeromanipProgramRuntime.class)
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
                        var runtime = frame(context).environment(AcceleratorProgramRuntime.class)
                                .orElseThrow();
                        var direction = pushDirection(inputs, speed);
                        var target = factor(inputs, kind);
                        return stage(context, kind.equals("structure")
                                ? runtime.pushStructure((ProgramStructureReference) BridgeKind.STRUCTURE.unpack(context, target), direction, speed)
                                : runtime.pushVelocity(BridgeKind.ENTITY.unpack(context, target), direction, speed));
                    }),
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
            action("darkmatter_contact_thrust", "darkmatter", "darkmatter_shaping", UNIT, false,
                    ignored -> List.of(requiredInput("entity", FACTOR), requiredInput("position", VECTOR)),
                    (context, ignored, inputs) -> stage(context, () -> {
                        var actor = caster(context);
                        var address = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, factor(inputs, "position"));
                        var handle = ProgramReach.action(actor, AcademyCraft.academy("darkmatter")).projection(address.center());
                        var pos = handle == null ? new BlockPos(address.x(), address.y(), address.z()) : handle.requireBlock(actor);
                        var undo = DarkmatterBlocks.thrustFromOwnedBlock(actor, pos, living(context, inputs, "entity"), true, handle);
                        if (undo.isEmpty()) throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "entity");
                        return undo.get()::run;
                    })),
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
                        var runtime = frame(context).environment(ElectromasterProgramRuntime.class)
                                .orElseThrow();
                        return stage(context, runtime.pushVelocity(target, pushDirection(inputs, speed), speed, forced));
                    }),
            centerMotion("accelerator", "kinetic_throw"),
            centerMotion("aeromanip", "high_speed_jet"),
            centerMotion("electromaster", "magnet_manipulation"),
            action("destroy_projectile", "meltdowner", "light_shield", UNIT, false,
                    ignored -> List.of(requiredInput("entity", FACTOR)),
                    (context, config, inputs) -> {
                        var entity = BridgeKind.ENTITY.unpack(context, factor(inputs, "entity"));
                        var runtime = frame(context)
                                .environment(MeltdownerProgramRuntime.class)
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
                                .environment(ElectromasterProgramRuntime.class)
                                .orElseThrow();
                        if (mode.equals("entity")) {
                            return stage(context, runtime.currentRecharge(BridgeKind.LIVING.unpack(context, factor(inputs, "entity")),
                                    ElectromasterProgramNodeCatalog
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
                                || f instanceof ProgramFactor.Vector(var vector) && ProgramProjection.remote(actor, vector.position(local), area))) {
                            var handles = frame(context).projections();
                            return stage(context, runtime.rechargeProjectedBlocks(
                                    factors.values().stream().map(f -> f instanceof ProgramFactor.Vector(var vector)
                                            ? ProgramProjection.requirePoint(actor, vector.position(local))
                                            : handles.require(f)).toList(), redstone, parameter));
                        }
                        var blocks = factors.values().stream()
                                .map(value -> (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, value)).toList();
                        return stage(context, runtime.rechargeBlocks(blocks, redstone, parameter));
                    }),
            action("darkmatter_construct", "darkmatter", "darkmatter_shaping", Construction.CODEC, Construction.DEFAULT,
                    config -> config.mode().equals("liquid") ? List.of(requiredInput("position", VECTOR))
                            : List.of(requiredInput("position", VECTOR), optionalInput("hardness", FLOAT),
                            optionalInput("explosion_resistance", FLOAT), optionalInput("gravity", BOOLEAN),
                            optionalInput("template", TEXT), optionalInput("range", FLOAT),
                            optionalInput("package_name", TEXT), optionalInput("triggers", FLOAT),
                            optionalInput("delay", FLOAT), optionalInput("effect", TEXT),
                            optionalInput("passage", FACTOR_COLLECTION), optionalInput("passage_deny_list", BOOLEAN),
                            optionalInput("visibility", FACTOR_COLLECTION), optionalInput("visibility_deny_list", BOOLEAN),
                            optionalInput("funding", TEXT), optionalInput("glint", BOOLEAN),
                            optionalInput("jade_disguise", BOOLEAN), optionalInput("real_shaping", BOOLEAN),
                            optionalInput("placement_face", TEXT)),
                    (context, config, inputs) -> {
                        var position = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, factor(inputs, "position"));
                        var runtime = frame(context).environment(DarkmatterProgramRuntime.class)
                                .orElseThrow();
                        if (config.mode().equals("liquid")) {
                            return stage(context, runtime.constructLiquid(position, config.liquid()));
                        }
                        var template = text(inputs, "template").map(Identifier::parse);
                        var behavior = new DarkmatterBlockBehavior(
                                template,
                                integer(inputs, "range", 1, 1, DarkmatterBlockBehavior.MAX_RANGE),
                                text(inputs, "package_name"),
                                integer(inputs, "triggers", 0, 0, (1 << DarkmatterBlockBehavior.Trigger.values().length) - 1),
                                integer(inputs, "delay", 20, 1, DarkmatterBlockBehavior.MAX_DELAY),
                                text(inputs, "effect").map(DarkmatterBlockBehavior.Effect::parse)
                                        .orElse(DarkmatterBlockBehavior.Effect.NONE),
                                accessRule(inputs, "passage", false), accessRule(inputs, "visibility", true),
                                text(inputs, "funding").map(DarkmatterBlockBehavior.Funding::parse)
                                        .orElse(DarkmatterBlockBehavior.Funding.CASTER),
                                inputs.first("glint").map(value -> Boolean.TRUE.equals(value.value())).orElse(template.isPresent()),
                                inputs.first("jade_disguise").map(value -> Boolean.TRUE.equals(value.value())).orElse(true),
                                inputs.first("real_shaping").map(value -> Boolean.TRUE.equals(value.value())).orElse(false));
                        var profile = new DarkmatterBlockProfile(number(inputs, "hardness", config.hardness()),
                                number(inputs, "explosion_resistance", config.explosionResistance()),
                                inputs.first("gravity").map(value -> Boolean.TRUE.equals(value.value())).orElse(false), behavior);
                        if (!DarkmatterBlocks.validProfile(profile)) {
                            throw new ProgramActionFailure(ProgramVmDiagnostic.DARKMATTER_TEMPLATE_INVALID,
                                    behavior.template().map(Identifier::toString).orElse(""));
                        }
                        var face = text(inputs, "placement_face");
                        if (face.isEmpty()) return stage(context, runtime.constructBlock(position, profile));
                        var direction = Direction.byName(face.get());
                        if (direction == null || !behavior.realShaping()) throw new ProgramActionFailure(
                                ProgramVmDiagnostic.CONFIGURATION_INPUT_RANGE, "placement_face");
                        return stage(context, runtime.constructBlock(position, profile, direction));
                    }),
            action("darkmatter_tune", "darkmatter", "darkmatter_shaping", UNIT, false,
                    ignored -> List.of(optionalInput("target", FACTOR), requiredInput("frequency", FLOAT),
                            optionalInput("dimension", TEXT)),
                    (context, ignored, inputs) -> {
                        var player = caster(context);
                        var target = inputs.first("target").isEmpty() ? player : entanglementTarget(context, inputs);
                        var frequency = integer(inputs, "frequency", 0, 0, 65_535);
                        return stage(context, () -> {
                            if (!DarkmatterEntanglement.tune(player, target, frequency)) {
                                throw new ProgramActionFailure(ProgramVmDiagnostic.ENTANGLEMENT_ENDPOINT_UNAVAILABLE, null);
                            }
                            return ProgramActionTransaction.Undo.NONE;
                        });
                    }),
            action("darkmatter_collect", "darkmatter", "darkmatter_shaping", UNIT, false,
                    ignored -> List.of(requiredInput("target", FACTOR), optionalInput("dimension", TEXT)),
                    (context, ignored, inputs) -> {
                        var player = caster(context);
                        var target = entanglementTarget(context, inputs);
                        return stage(context, () -> {
                            if (!DarkmatterEntanglement.collect(player, target)) {
                                throw new ProgramActionFailure(ProgramVmDiagnostic.ENTANGLEMENT_NOTHING_TO_COLLECT, null);
                            }
                            return ProgramActionTransaction.Undo.NONE;
                        });
                    }),
            action("darkmatter_settle", "darkmatter", "darkmatter_shaping", UNIT, false,
                    ignored -> List.of(optionalInput("cp", FLOAT), optionalInput("mp", FLOAT)),
                    (context, ignored, inputs) -> {
                        var player = caster(context);
                        var cp = number(inputs, "cp", 0);
                        var mp = number(inputs, "mp", 0);
                        return stage(context, () -> {
                            var local = frame(context).invocation().flatMap(ProgramInvocationContext::blockEvent)
                                    .map(DarkmatterBlocks.Event::endpoint).orElse(null);
                            if (!DarkmatterEntanglement.settleNetwork(player, local, cp, mp)) {
                                throw new ProgramActionFailure(ProgramVmDiagnostic.ENTANGLEMENT_BALANCE_INSUFFICIENT, null);
                            }
                            return ProgramActionTransaction.Undo.NONE;
                        });
                    }),
            new ProgramFactorNodes.Entry<>("query/darkmatter_entanglement", UNIT, false,
                    ignored -> new ProgramNodeSchema(List.of(), List.of(
                            ProgramPortDefinition.output("cp", FLOAT), ProgramPortDefinition.output("mp", FLOAT),
                            ProgramPortDefinition.output("life", FLOAT))),
                    ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY,
                    (context, ignored, inputs) -> {
                        var balance = DarkmatterEntanglement.read(caster(context));
                        return ProgramNodeStep.data(Map.of("cp", new ProgramValue<>(FLOAT, balance.cp()),
                                "mp", new ProgramValue<>(FLOAT, balance.mp()),
                                "life", new ProgramValue<>(FLOAT, balance.life())));
                    }, new ProgramNodeScope(Set.of(AcademyCraft.academy("darkmatter")),
                    Set.of(AcademyCraft.academy("darkmatter_shaping")))),
            action("offset_attention", "mentalout", "target_misidentification", UNIT, false,
                    ignored -> List.of(requiredInput("entity", FACTOR), requiredInput("target", FACTOR)),
                    (context, ignored, inputs) -> mental(context, () -> MentaloutEffects.offsetAttention(
                            caster(context), living(context, inputs, "entity"), living(context, inputs, "target")))),
            action("mental_attack", "mentalout", "mind_destruction", MentalAttackConfiguration.CODEC,
                    new MentalAttackConfiguration(ProgramPowerScale.DEFAULT, false),
                    ignored -> List.of(requiredInput("entity", FACTOR)),
                    (context, config, inputs) -> mental(context, () -> MentaloutEffects.attack(
                            caster(context), living(context, inputs, "entity"),
                            ProgramPowerScale.damageMultiplier(config.power()), ProgramPowerScale.costMultiplier(config.power()),
                            config.stripProtection()))),
            mentalBatch("disarm", "mental_intervention", (player, subjects) -> {
                boolean changed = false;
                for (var subject : subjects) changed |= MentaloutEffects.disarm(player, subject);
                return changed;
            }),
            mentalBatch("mental_enroll", "mental_intervention", MentaloutEffects::enroll),
            mentalBatch("mental_stupor", "mental_stupor", (player, subjects) -> MentaloutEffects.applyRosterEffect(player, subjects, false)),
            mentalBatch("mental_impression", "impression_manipulation", (player, subjects) -> MentaloutEffects.applyRosterEffect(player, subjects, true)),
            action("mental_filter", "mentalout", "sensory_distortion", UNIT, false,
                    ignored -> List.of(requiredInput("entities", FACTOR_COLLECTION), optionalInput("target", FACTOR),
                            optionalInput("ticks", FLOAT)),
                    (context, ignored, inputs) -> mental(context, () -> MentaloutEffects.filterSenses(caster(context),
                            subjects(context, inputs),
                            inputs.first("target").isPresent() ? living(context, inputs, "target") : caster(context),
                            integer(inputs, "ticks", 100, 1, 1_200)))),
            mentalWork("mental_mining", WorkSettings.Mode.MINING),
            mentalWork("mental_farming", WorkSettings.Mode.FARMING),
            mentalSupplyOrder("mental_equip", false),
            mentalSupplyOrder("mental_build", true),
            new ProgramFactorNodes.Entry<>("query/mental_role_rosters", UNIT, false,
                    ignored -> new ProgramNodeSchema(List.of(), List.of(
                            ProgramPortDefinition.output("work_members", FACTOR_COLLECTION),
                            ProgramPortDefinition.output("combat_members", FACTOR_COLLECTION),
                            ProgramPortDefinition.output("guard_members", FACTOR_COLLECTION))),
                    ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, (context, ignored, inputs) ->
                    ProgramNodeStep.data(Map.of("work_members", roster(context, MentalRosterRole.WORK),
                            "combat_members", roster(context, MentalRosterRole.COMBAT),
                            "guard_members", roster(context, MentalRosterRole.GUARD))),
                    new ProgramNodeScope(Set.of(AcademyCraft.academy("mentalout")), Set.of())),
            action("mental_area_attack", "mentalout", "target_misidentification", UNIT, false,
                    ignored -> List.of(requiredInput("entities", FACTOR_COLLECTION), requiredInput("region_start", VECTOR),
                            requiredInput("region_end", VECTOR), optionalInput("rally_point", VECTOR),
                            optionalInput("spread_targets", BOOLEAN), optionalInput("ticks", FLOAT)),
                    (context, ignored, inputs) -> {
                        var player = caster(context);
                        var start = (ProgramVector) inputs.require("region_start", VECTOR).value();
                        var address = start.position(player.level().dimension().identifier());
                        var projection = ProgramReach.action(player).projection(address);
                        var world = projection == null ? player.level() : projection.level();
                        var bounds = new AABB(new Vec3(start.x(), start.y(), start.z()),
                                combatPoint(inputs, "region_end", address.dimension())).inflate(0.51);
                        var rally = inputs.first("rally_point").isPresent() ? combatPoint(inputs, "rally_point", address.dimension())
                                : new Vec3(bounds.getCenter().x, Math.floor(bounds.getCenter().y), bounds.getCenter().z);
                        var spread = inputs.first("spread_targets").map(value -> (boolean) value.value()).orElse(false);
                        var ticks = integer(inputs, "ticks", 400, 1, 1200);
                        var members = subjects(context, inputs);
                        return stage(context, () -> {
                            if (projection != null && !projection.validOrigin(player) || !ProgramProjection.loadedArea(world, bounds)
                                    || members.stream().anyMatch(member -> member.level() != world))
                                throw ProgramProjection.unavailable();
                            var handles = new ArrayList<ControlHandle>();
                            if (!MentaloutEffects.precision(player, () -> handles.addAll(MentaloutEffects.orderAreaAttack(
                                    player, world, members, bounds, rally, spread, ticks))))
                                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "entities");
                            return () -> handles.forEach(ControlHandle::close);
                        });
                    }),
            new ProgramFactorNodes.Entry<>("query/mental_work_order", UNIT, false,
                    ignored -> new ProgramNodeSchema(List.of(requiredInput("work_order", TEXT)), List.of(
                            ProgramPortDefinition.output("work_status", TEXT),
                            ProgramPortDefinition.output("work_statuses", FACTOR_COLLECTION))),
                    ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, (context, ignored, inputs) -> {
                        List<String> statuses;
                        try {
                            var order = UUID.fromString((String) inputs.requireCompatible("work_order", TEXT).value());
                            statuses = MentaloutEffects.workOrderStatuses(caster(context), order);
                            if (statuses.isEmpty() && frame(context).isWorkPending(order)) statuses = List.of("pending");
                        } catch (IllegalArgumentException exception) {
                            statuses = List.of();
                        }
                        var status = statuses.isEmpty() ? "unknown" : statuses.size() == 1 ? statuses.getFirst() : "mixed";
                        return ProgramNodeStep.data(Map.of("work_status", new ProgramValue<>(TEXT, status),
                                "work_statuses", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(
                                        statuses.stream().<ProgramFactor>map(ProgramFactor.Text::new).toList()))));
                    }, new ProgramNodeScope(Set.of(AcademyCraft.academy("mentalout")), Set.of())),
            action("mental_release", "mentalout", "mental_intervention", UNIT, false,
                    ignored -> List.of(requiredInput("entities", FACTOR_COLLECTION)),
                    (context, ignored, inputs) -> mental(context, () -> {
                        var members = (ProgramFactor.Collection) inputs.require("entities", FACTOR_COLLECTION).value();
                        var ids = members.values().stream().map(member -> switch (member) {
                                    case ProgramFactor.Entity entity -> entity.id();
                                    case ProgramFactor.Projection phase -> ProgramProjection.resolve(context, phase)
                                            .requireLiving(caster(context)).getUUID();
                                    default -> throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED, "entities");
                                })
                                .collect(Collectors.toUnmodifiableSet());
                        MentaloutEffects.release(caster(context), ids);
                        return true;
                    }))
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
                if (id.equals(CommonProgramNodeIds.FACTOR_VECTOR_PUSH)) {
                    config.addProperty("kind", "entity");
                } else if (id.getPath().equals("program/core/action/factor_magnetic_push")) {
                    config.addProperty("force_magnetize", false);
                } else if (id.getPath().equals("program/core/action/mental_attack")) {
                    config.addProperty("power", ProgramPowerScale.DEFAULT);
                    config.addProperty("strip_mental_protection", false);
                } else if (id.getPath().equals("program/core/action/spatial_impact")) {
                    config.addProperty("power", ProgramPowerScale.DEFAULT);
                    config.addProperty("impact_damage", false);
                    config.addProperty("duration_ticks", 60);
                } else if (id.getPath().equals("program/core/action/mental_equip")
                        || id.getPath().equals("program/core/action/mental_build")) {
                    config.addProperty("work_item", "");
                } else if (id.getPath().equals("program/core/action/throw_held_block")) {
                    config.addProperty("mode", "position");
                    config.addProperty("impact_damage", false);
                    config.addProperty("destroy_blocks", false);
                } else if (id.getPath().equals("program/core/action/darkmatter_construct")) {
                    config.addProperty("mode", Construction.DEFAULT.mode());
                    config.addProperty("liquid", Construction.DEFAULT.liquid().getSerializedName());
                    config.addProperty("hardness", Construction.DEFAULT.hardness());
                    config.addProperty("explosion_resistance", Construction.DEFAULT.explosionResistance());
                }
                return config;
            }
        }
        return new JsonObject();
    }

    public record MentalAttackConfiguration(float power, boolean stripProtection) {
        private static final Codec<MentalAttackConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.floatRange(0, ProgramPowerScale.MAX).optionalFieldOf("power", ProgramPowerScale.DEFAULT)
                        .forGetter(MentalAttackConfiguration::power),
                Codec.BOOL.optionalFieldOf("strip_mental_protection", false)
                        .forGetter(MentalAttackConfiguration::stripProtection)
        ).apply(instance, MentalAttackConfiguration::new));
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
            aim = point(context, inputs);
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

    public record Construction(String mode, DarkmatterLiquid liquid, float hardness, float explosionResistance) {
        private static final Construction DEFAULT = new Construction("solid", DarkmatterLiquid.WATER, DarkmatterBlockProfile.DEFAULT.hardness(),
                DarkmatterBlockProfile.DEFAULT.explosionResistance());
        private static final Codec<Construction> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.validate(value -> value.equals("solid") || value.equals("liquid")
                                ? DataResult.success(value) : DataResult.error(() -> "Invalid construction mode"))
                        .optionalFieldOf("mode", DEFAULT.mode()).forGetter(Construction::mode),
                DarkmatterLiquid.CODEC.optionalFieldOf("liquid", DEFAULT.liquid()).forGetter(Construction::liquid),
                Codec.floatRange(DarkmatterBlockProfile.MIN_HARDNESS, DarkmatterBlockProfile.MAX_HARDNESS)
                        .optionalFieldOf("hardness", DEFAULT.hardness()).forGetter(Construction::hardness),
                Codec.floatRange(DarkmatterBlockProfile.MIN_EXPLOSION_RESISTANCE, DarkmatterBlockProfile.MAX_EXPLOSION_RESISTANCE)
                        .optionalFieldOf("explosion_resistance", DEFAULT.explosionResistance()).forGetter(Construction::explosionResistance)
        ).apply(instance, Construction::new));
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

    private static ProgramFactorNodes.Entry<Boolean> mentalBatch(String name, String skill,
            BiPredicate<ServerPlayer, List<LivingEntity>> action) {
        return action(name, "mentalout", skill, UNIT, false,
                ignored -> List.of(requiredInput("entities", FACTOR_COLLECTION)),
                (context, ignored, inputs) -> mental(context, () -> action.test(caster(context), subjects(context, inputs))));
    }

    private static ProgramNodeStep mental(ProgramVmContext context, BooleanSupplier operation) {
        return stage(context, () -> {
            if (MentaloutEffects.precision(caster(context), operation)) return ProgramActionTransaction.Undo.NONE;
            throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "entity", null);
        });
    }

    private static ProgramFactorNodes.Entry<Boolean> mentalWork(String name, WorkSettings.Mode mode) {
        var ports = new ArrayList<>(List.of(new ProgramPortDefinition("flow", FLOW, true, Integer.MAX_VALUE),
                requiredInput("entities", FACTOR_COLLECTION), requiredInput("work_positions", FACTOR_COLLECTION),
                requiredInput("work_destination", VECTOR)));
        if (mode == WorkSettings.Mode.FARMING) {
            ports.add(optionalInput("work_supply", VECTOR));
            ports.add(optionalInput("work_crop", TEXT));
        }
        return new ProgramFactorNodes.Entry<>("action/" + name, UNIT, false,
                ignored -> new ProgramNodeSchema(ports, List.of(ProgramPortDefinition.output("flow", FLOW),
                        ProgramPortDefinition.output("work_order", TEXT))), ProgramNodeRole.ACTION, ProgramNodePurity.ACTION,
                (context, ignored, inputs) -> {
                    var members = (ProgramFactor.Collection) inputs.require("work_positions", FACTOR_COLLECTION).value();
                    var anchor = factor(inputs, "work_destination");
                    var world = workWorld(context, anchor);
                    var positions = members.values().stream().filter(value -> value instanceof ProgramFactor.Vector
                                    || value instanceof ProgramFactor.Projection projection && projection.entity().isEmpty())
                            .map(value -> workPosition(context, world, value)).distinct().toList();
                    var destination = workPosition(context, world, anchor);
                    var supply = inputs.first("work_supply").map(value -> workPosition(context, world,
                            (ProgramFactor) bindFactor(value, FACTOR).value()));
                    var crop = text(inputs, "work_crop").map(String::strip);
                    if (crop.filter(value -> value.length() > 128
                            || Identifier.tryParse(value.startsWith("#") ? value.substring(1) : value) == null).isPresent()) {
                        throw new ProgramActionFailure(ProgramVmDiagnostic.INVALID_BLOCK_TAG, "work_crop");
                    }
                    var workers = subjects(context, inputs);
                    var order = UUID.randomUUID();
                    frame(context).markWorkPending(order);
                    frame(context).stage(context, () -> {
                        var result = MentaloutEffects.orderPrecisionWork(caster(context), world, workers, new MentaloutEffects.WorkOrder(positions, destination, mode,
                                supply, crop, order));
                        if (result.applied() == 0) {
                            throw new ProgramActionFailure(ProgramVmDiagnostic.MENTAL_WORK_REJECTED, null);
                        }
                        return () -> result.handles().forEach(GroupControlHandle::close);
                    });
                    return ProgramNodeStep.next("flow", Map.of("work_order", new ProgramValue<>(TEXT, order.toString())));
                }, new ProgramNodeScope(Set.of(AcademyCraft.academy("mentalout")),
                        Set.of(AcademyCraft.academy("wide_area_interference"))));
    }

    public record WorkItemConfiguration(String selector) {
        private static final Codec<WorkItemConfiguration> CODEC = Codec.STRING
                .validate(value -> value.length() <= 128 ? DataResult.success(value)
                        : DataResult.error(() -> "Work item selector is too long"))
                .optionalFieldOf("work_item", "").xmap(WorkItemConfiguration::new, WorkItemConfiguration::selector).codec();
    }

    private static ProgramFactorNodes.Entry<WorkItemConfiguration> mentalSupplyOrder(String name, boolean construction) {
        var ports = new ArrayList<>(List.of(new ProgramPortDefinition("flow", FLOW, true, Integer.MAX_VALUE),
                requiredInput("entities", FACTOR_COLLECTION), requiredInput("material_source", VECTOR),
                optionalInput("work_item", TEXT)));
        if (construction) ports.add(requiredInput("work_positions", FACTOR_COLLECTION));
        return new ProgramFactorNodes.Entry<>("action/" + name, WorkItemConfiguration.CODEC, new WorkItemConfiguration(""),
                ignored -> new ProgramNodeSchema(ports, List.of(ProgramPortDefinition.output("flow", FLOW),
                        ProgramPortDefinition.output("work_order", TEXT))), ProgramNodeRole.ACTION, ProgramNodePurity.ACTION,
                (context, config, inputs) -> {
                    var selector = text(inputs, "work_item").orElse(config.selector()).strip();
                    if (!selector.isEmpty() && (selector.length() > 128
                            || Identifier.tryParse(selector.startsWith("#") ? selector.substring(1) : selector) == null)) {
                        throw new ProgramActionFailure(ProgramVmDiagnostic.INVALID_BLOCK_TAG, "work_item");
                    }
                    var item = selector.isEmpty() ? Optional.<String>empty() : Optional.of(selector);
                    var anchor = factor(inputs, "material_source");
                    var world = workWorld(context, anchor);
                    var source = workPosition(context, world, anchor);
                    var positions = construction
                            ? ((ProgramFactor.Collection) inputs.require("work_positions", FACTOR_COLLECTION).value()).values()
                                    .stream().map(value -> workPosition(context, world, value)).distinct().toList()
                            : List.of(source);
                    var workers = subjects(context, inputs);
                    var order = UUID.randomUUID();
                    frame(context).markWorkPending(order);
                    frame(context).stage(context, () -> {
                        var result = MentaloutEffects.orderPrecisionWork(caster(context), world, workers, new MentaloutEffects.WorkOrder(positions, source,
                                construction ? WorkSettings.Mode.BUILDING : WorkSettings.Mode.EQUIPPING,
                                Optional.of(source), item, order));
                        if (result.applied() == 0) throw new ProgramActionFailure(ProgramVmDiagnostic.MENTAL_WORK_REJECTED, null);
                        return () -> result.handles().forEach(GroupControlHandle::close);
                    });
                    return ProgramNodeStep.next("flow", Map.of("work_order", new ProgramValue<>(TEXT, order.toString())));
                }, new ProgramNodeScope(Set.of(AcademyCraft.academy("mentalout")),
                        Set.of(AcademyCraft.academy("wide_area_interference"))));
    }

    private static ServerLevel workWorld(ProgramVmContext context, ProgramFactor value) {
        var position = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, value);
        var projection = ProgramReach.action(caster(context)).projection(position.center());
        return projection == null ? caster(context).level() : projection.level();
    }

    private static BlockPos workPosition(ProgramVmContext context, ServerLevel world, ProgramFactor value) {
        var position = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, value);
        if (!position.dimension().equals(world.dimension().identifier()))
            throw new ProgramActionFailure(ProgramVmDiagnostic.VOLUME_CROSS_DIMENSION, "work_positions", null);
        return new BlockPos(position.x(), position.y(), position.z());
    }

    private static Vec3 point(ProgramVmContext context, ProgramInputView inputs) {
        var position = (ProgramVector) inputs.requireCompatible("position", VECTOR).value();
        if (position.dimension() != null && !position.dimension().equals(caster(context).level().dimension().identifier())) {
            throw ProgramProjection.unavailable();
        }
        return new Vec3(position.x(), position.y(), position.z());
    }

    private static Vec3 combatPoint(ProgramInputView inputs, String port, Identifier dimension) {
        var p = (ProgramVector) inputs.require(port, VECTOR).value();
        if (p.dimension() != null && !p.dimension().equals(dimension))
            throw new ProgramActionFailure(ProgramVmDiagnostic.VOLUME_CROSS_DIMENSION, port, null);
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static ProgramValue<?> roster(ProgramVmContext context, MentalRosterRole role) {
        var player = caster(context);
        return new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(
                MentalControlRosterApi.subjects(player, role).stream().limit(ProgramFactor.Collection.MAX_MEMBERS)
                        .map(subject -> BridgeKind.LIVING.pack(context, subject))
                        .filter(factor -> factor != ProgramFactor.Empty.INSTANCE).toList()));
    }

    private static LivingEntity living(ProgramVmContext context, ProgramInputView inputs, String port) {
        var target = factor(inputs, port);
        return target instanceof ProgramFactor.Projection phase
                ? ProgramProjection.resolve(context, phase).requireLiving(caster(context))
                : (LivingEntity) BridgeKind.LIVING.unpack(context, target);
    }

    private static List<LivingEntity> subjects(ProgramVmContext context, ProgramInputView inputs) {
        var collection = (ProgramFactor.Collection) inputs.require("entities", FACTOR_COLLECTION).value();
        var player = caster(context);
        var level = player.level();
        var canProject = ProgramSpacePolicy.canProject(player);
        return collection.values().stream().map(member -> switch (member) {
                    case ProgramFactor.Entity entity -> {
                        var found = level.getEntity(entity.id());
                        if (found == null && canProject) {
                            for (var other : level.getServer().getAllLevels()) {
                                if (other == level) continue;
                                found = other.getEntity(entity.id());
                                if (found != null) break;
                            }
                        }
                        yield found;
                    }
                    case ProgramFactor.Projection phase -> ProgramProjection.resolve(context, phase).requireLiving(player);
                    default -> null;
                })
                .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).toList();
    }

    private static Object entanglementTarget(ProgramVmContext context, ProgramInputView inputs) {
        return switch (factor(inputs, "target")) {
            case ProgramFactor.Projection phase -> {
                var handle = ProgramProjection.resolve(context, phase);
                if (phase.entity().isPresent()) yield handle.requireLiving(caster(context)).getUUID();
                handle.requireBlock(caster(context));
                yield ProgramBlockPosition.containing(phase.address());
            }
            case ProgramFactor.Vector vector -> {
                var position = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, vector);
                yield text(inputs, "dimension").map(Identifier::parse)
                        .map(dimension -> new ProgramBlockPosition(dimension, position.x(), position.y(), position.z()))
                        .orElse(position);
            }
            case ProgramFactor.Entity(var entityId) -> entityId;
            case null, default -> throw new IllegalArgumentException("Entanglement requires an entity or a block position");
        };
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

    private static DarkmatterBlockBehavior.AccessRule accessRule(ProgramInputView inputs, String port, boolean fallback) {
        var denyList = inputs.first(port + "_deny_list").map(value -> (boolean) value.value()).orElse(fallback);
        var ids = inputs.first(port).map(value -> ((ProgramFactor.Collection) value.value()).values().stream()
                .filter(ProgramFactor.Entity.class::isInstance).map(ProgramFactor.Entity.class::cast)
                .map(ProgramFactor.Entity::id).toList()).orElse(List.of());
        return new DarkmatterBlockBehavior.AccessRule(denyList, ids);
    }

}
