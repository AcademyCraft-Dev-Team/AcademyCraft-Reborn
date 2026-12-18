package org.academy.addon;

import org.academy.addon.common.mentalout.control.MentaloutControlContext;

import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.program.registry.ProgramExecutorLookup;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.addon.common.darkmatter.DarkmatterBlockBehavior;
import org.academy.addon.common.darkmatter.DarkmatterBlockProfile;
import org.academy.addon.common.darkmatter.DarkmatterLiquid;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.entitycontrol.GroupControlHandle;
import org.academy.api.common.entitycontrol.MentalRosterRole;
import org.academy.api.common.entitycontrol.WorkSettings;
import org.academy.addon.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.addon.server.ability.darkmatter.DarkmatterEntanglement;
import org.academy.addon.server.ability.mentalout.MentaloutEffects;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static org.academy.api.common.ability.program.ProgramPortDefinition.optionalInput;
import static org.academy.api.common.ability.program.ProgramPortDefinition.requiredInput;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;
import static org.academy.internal.common.ability.program.ProgramFactorNodes.BridgeKind;

public final class AddonFactorNodes {
    private static final Codec<Boolean> UNIT = MapCodec.unit(false).codec();
    private static final List<ProgramFactorNodes.Entry<?>> ENTRIES = List.of(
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
                            optionalInput("disguise_name", BOOLEAN), optionalInput("real_shaping", BOOLEAN),
                            optionalInput("placement_face", TEXT)),
                    (context, config, inputs) -> {
                        var position = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, factor(inputs, "position"));
                        var runtime = frame(context).environment(org.academy.addon.common.darkmatter.program.DarkmatterProgramRuntime.class)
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
                                inputs.first("disguise_name").map(value -> Boolean.TRUE.equals(value.value())).orElse(true),
                                inputs.first("real_shaping").map(value -> Boolean.TRUE.equals(value.value())).orElse(false));
                        var profile = new DarkmatterBlockProfile(number(inputs, "hardness", config.hardness()),
                                number(inputs, "explosion_resistance", config.explosionResistance()),
                                inputs.first("gravity").map(value -> Boolean.TRUE.equals(value.value())).orElse(false), behavior);
                        if (!DarkmatterBlocks.validProfile(profile)) {
                            throw new ProgramActionFailure(ProgramVmDiagnostic.CONSTRUCTION_TEMPLATE_INVALID,
                                    behavior.template().map(Identifier::toString).orElse(""));
                        }
                        var face = text(inputs, "placement_face");
                        if (face.isEmpty()) return stage(context, runtime.constructBlock(position, profile));
                        var direction = net.minecraft.core.Direction.byName(face.get());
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
                                    .map(ProgramBlockEvent::endpoint).orElse(null);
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
                            var handles = new java.util.ArrayList<org.academy.api.common.entitycontrol.ControlHandle>();
                            if (!MentaloutEffects.precision(player, () -> handles.addAll(MentaloutEffects.orderAreaAttack(
                                    player, world, members, bounds, rally, spread, ticks))))
                                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "entities");
                            return () -> handles.forEach(org.academy.api.common.entitycontrol.ControlHandle::close);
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
                                .collect(java.util.stream.Collectors.toUnmodifiableSet());
                        MentaloutEffects.release(caster(context), ids);
                        return true;
                    }))
    );

    private AddonFactorNodes() {
    }

    public static ProgramExecutorLookup include(Identifier category, Map<Identifier, ProgramNodeType<?>> types,
            ProgramEditorNodeCatalog.Builder editor, ProgramExecutorLookup fallback) {
        var executors = new java.util.HashMap<Identifier, ProgramNodeExecutor<?>>();
        for (var entry : ENTRIES) {
            if (!entry.scope().allowsCategory(category)) continue;
            types.put(entry.id(), entry);
            executors.put(entry.id(), entry.executor());
            editor.addCoreNode(entry.id(), entry, defaultConfiguration(entry.id()));
        }
        return ProgramExecutorLookup.firstOf(executors::get, fallback);
    }
    public static JsonObject defaultConfiguration(Identifier id) {
        for (var entry : ENTRIES) {
            if (entry.id().equals(id)) {
                var config = entry.encodeDefault();
                if (id.getPath().equals("program/core/action/mental_attack")) {
                    config.addProperty("power", ProgramPowerScale.DEFAULT);
                    config.addProperty("strip_mental_protection", false);
                } else if (id.getPath().equals("program/core/action/mental_equip")
                        || id.getPath().equals("program/core/action/mental_build")) {
                    config.addProperty("work_item", "");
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

    private static ProgramExecutionFrame frame(ProgramVmContext context) {
        return context.attachment(ProgramExecutionFrame.class).orElseThrow();
    }

    private static ServerPlayer caster(ProgramVmContext context) {
        if (context.targetResolver().orElseThrow().caster() instanceof ServerPlayer player) return player;
        throw new IllegalStateException("A server player is required");
    }

    private static ProgramFactorNodes.Entry<Boolean> mentalBatch(String name, String skill,
            java.util.function.BiPredicate<ServerPlayer, List<LivingEntity>> action) {
        return action(name, "mentalout", skill, UNIT, false,
                ignored -> List.of(requiredInput("entities", FACTOR_COLLECTION)),
                (context, ignored, inputs) -> mental(context, () -> action.test(caster(context), subjects(context, inputs))));
    }

    private static ProgramNodeStep mental(ProgramVmContext context, java.util.function.BooleanSupplier operation) {
        return stage(context, () -> {
            if (!MentaloutEffects.precision(caster(context), operation))
                throw new ProgramActionFailure(ProgramVmDiagnostic.TARGET_REJECTED, "entity", null);
            return ProgramActionTransaction.Undo.NONE;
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
                        var result = MentaloutEffects.orderPrecisionWork(caster(context), world, workers, positions, destination, mode,
                                supply, crop, order);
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
                        var result = MentaloutEffects.orderPrecisionWork(caster(context), world, workers, positions, source,
                                construction ? WorkSettings.Mode.BUILDING : WorkSettings.Mode.EQUIPPING,
                                Optional.of(source), item, order);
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

    private static Vec3 point(ProgramVmContext context, ProgramInputView inputs, String port) {
        var position = (ProgramVector) inputs.requireCompatible(port, VECTOR).value();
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
                MentaloutControlContext.subjects(player, role).stream().limit(ProgramFactor.Collection.MAX_MEMBERS)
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
        var canProject = org.academy.api.server.ability.program.ProgramSpacePolicy.canProject(player);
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
        var target = factor(inputs, "target");
        if (target instanceof ProgramFactor.Projection phase) {
            var handle = ProgramProjection.resolve(context, phase);
            if (phase.entity().isPresent()) return handle.requireLiving(caster(context)).getUUID();
            handle.requireBlock(caster(context));
            return ProgramBlockPosition.containing(phase.address());
        }
        if (target instanceof ProgramFactor.Vector) {
            var position = (ProgramBlockPosition) BridgeKind.BLOCK.unpack(context, target);
            return text(inputs, "dimension").map(Identifier::parse)
                    .map(dimension -> new ProgramBlockPosition(dimension, position.x(), position.y(), position.z()))
                    .orElse(position);
        }
        if (target instanceof ProgramFactor.Entity entity) return entity.id();
        throw new IllegalArgumentException("Entanglement requires an entity or a block position");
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
