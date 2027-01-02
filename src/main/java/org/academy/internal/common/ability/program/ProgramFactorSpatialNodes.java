package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.program.PrecisionOperationAreas;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.spatial.SpatialTransferProtection;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.EntityKind;
import org.academy.api.common.ability.electromaster.MagneticTargets;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.common.structure.StructureRef;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.util.EnergyChargeHelper;
import org.academy.internal.common.world.entity.ability.DarkmatterBeetle;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static org.academy.api.common.ability.program.ProgramPortDefinition.*;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;

public final class ProgramFactorSpatialNodes {
    private static final Codec<Boolean> UNIT = MapCodec.unit(false).codec();
    private static final MapCodec<String> KIND_FIELD = Codec.STRING.validate(kind -> switch (kind) {
        case "entity", "block", "structure" -> DataResult.success(kind);
        default -> DataResult.error(() -> "Unknown spatial target kind");
    }).fieldOf("kind");
    private static final Codec<String> KIND = KIND_FIELD.codec();
    private static final Codec<String> DATA = Codec.STRING.fieldOf("data").codec();
    private static final ProgramNodeScope DARKMATTER = new ProgramNodeScope(Set.of(AcademyCraft.academy("darkmatter")), Set.of());
    private static final ProgramNodeScope ELECTROMASTER = new ProgramNodeScope(Set.of(AcademyCraft.academy("electromaster")), Set.of());
    private static final ProgramNodeScope ACCELERATOR = new ProgramNodeScope(Set.of(AcademyCraft.academy("accelerator")), Set.of());
    private static final List<ProgramFactorNodes.Entry<?>> ENTRIES = List.of(
            selection("query/factor_look_target", List.of(optionalInput("entity", FACTOR), optionalInput("radius", FLOAT)),
                    (context, kind, inputs) -> {
                        var resolver = resolver(context);
                        var redirected = inputs.first("entity").isEmpty() && kind.equals("entity")
                                ? ProgramVm.redirectedEntity(context) : null;
                        if (redirected != null && resolver.positionOf(redirected).isPresent()) {
                            return value(new ProgramFactor.Entity(redirected.getUUID()));
                        }
                        var player = caster(context);
                        var subject = inputs.first("entity").isPresent() ? entity(context, inputs) : player;
                        if (subject == null) return value(ProgramFactor.Empty.INSTANCE);
                        if (subject == player) {
                            var sight = ProgramInvocationContext.CasterSight.capture(player);
                            return value(raycast(context, kind, sight.eye(), sight.direction(), inputs));
                        }
                        var eye = resolver.positionOf(subject, ProgramEntityPositionAnchor.EYES);
                        var direction = resolver.lookDirectionOf(subject);
                        return eye.isEmpty() || direction.isEmpty() ? value(ProgramFactor.Empty.INSTANCE)
                                : value(raycast(context, kind, eye.get(), direction.get(), inputs));
                    }),
            selection("query/factor_raycast", List.of(requiredInput("position", VECTOR), requiredInput("direction", VECTOR),
                    optionalInput("radius", FLOAT)), (context, kind, inputs) -> {
                var redirected = kind.equals("entity") ? ProgramVm.redirectedEntity(context) : null;
                if (redirected != null && resolver(context).positionOf(redirected).isPresent()) {
                    return value(new ProgramFactor.Entity(redirected.getUUID()));
                }
                return value(raycast(context, kind, position(context, inputs), vector(inputs, "direction").direction(), inputs));
            }),
            query("query/factor_nearby", BoxConfiguration.NEARBY, new BoxConfiguration("entity", false), List.of(requiredInput("position", VECTOR), optionalInput("radius", FLOAT),
                            optionalInput("type", TEXT)),
                    output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON,
                    (context, config, inputs) -> {
                        var kind = config.kind();
                        var selection = SpatialSelection.forQuery(context);
                        var center = position(context, inputs);
                        var player = caster(context);
                        var canProject = ProgramSpacePolicy.canProject(player);
                        var radius = (kind.equals("entity") || kind.equals("structure")) && canProject
                                ? requestedRadius(inputs, Double.MAX_VALUE) : queryRadius(inputs, queryLimit(player));
                        return collection(switch (kind) {
                            case "entity" -> {
                                selection.type(inputs.first("type").map(value -> ((String) value.value()).strip())
                                        .orElse(config.type().wireName()));
                                yield nearbyEntities(context, center, radius, selection);
                            }
                            case "structure" -> resolver(context).structuresAround(center,
                                            canProject ? radius : Math.min(radius, ProgramReach.query(player).resolve().maximumRadius()),
                                            selection::accepts).stream().limit(ProgramFactor.Collection.MAX_MEMBERS)
                                    .map(ref -> (ProgramFactor) new ProgramFactor.Structure(ref)).toList();
                            default -> nearbyBlocks(context, center, radius, ProgramFactor.Collection.MAX_BLOCK_POSITIONS, selection::accepts);
                        });
                    }),
            query("query/factor_box_targets", BoxConfiguration.CODEC, new BoxConfiguration("entity", false),
                    List.of(requiredInput("from", VECTOR), requiredInput("to", VECTOR)),
                    output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON,
                    (context, config, inputs) -> collection(ProgramFactorBoxQuery.run(context, caster(context), config,
                            vector(inputs, "from"), vector(inputs, "to")))),
            query("query/crosshair_region", BoxConfiguration.CODEC, new BoxConfiguration("block", false),
                    List.of(optionalInput("region_min_offset", VECTOR), requiredInput("region_max_offset", VECTOR),
                            optionalInput("radius", FLOAT)),
                    List.of(output("region_anchor", VECTOR), output("region_start", VECTOR), output("region_end", VECTOR),
                            output("region_targets", FACTOR_COLLECTION)),
                    ProgramNodeScope.COMMON, ProgramFactorSpatialNodes::crosshairRegion),
            query("query/factor_darkmatter_nearby", UNIT, false, List.of(requiredInput("position", VECTOR), optionalInput("radius", FLOAT)),
                    output("value", FACTOR_COLLECTION), DARKMATTER, (context, config, inputs) -> {
                        var center = position(context, inputs);
                        var player = caster(context);
                        var canProject = ProgramSpacePolicy.canProject(player);
                        var entityRadius = canProject ? requestedRadius(inputs, Double.MAX_VALUE) : queryRadius(inputs, queryLimit(player));
                        var blockRadius = queryRadius(inputs, queryLimit(player));
                        var targets = new ArrayList<>(nearbyEntities(context, center, entityRadius, true));
                        targets.addAll(nearbyBlocks(context, center, blockRadius, ProgramFactor.Collection.MAX_MEMBERS,
                                target -> target.state().getBlock() instanceof DarkmatterConfigurableBlock));
                        return collection(targets.stream().limit(ProgramFactor.Collection.MAX_MEMBERS).toList());
                    }),
            query("filter/darkmatter_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), DARKMATTER, (context, config, inputs) ->
                            filterBlocks(context, inputs, target -> target.state().getBlock() instanceof DarkmatterConfigurableBlock,
                                    factor -> entity(context, factor) instanceof DarkmatterBeetle)),
            query("filter/hostile_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON, (context, config, inputs) -> {
                        if (context.selection != null) context.selection.entity(target -> target instanceof Enemy);
                        return collection(factors(inputs).stream().filter(factor -> entity(context, factor) instanceof Enemy).toList());
                    }),
            query("filter/factor_spatial_immunity", Codec.BOOL.fieldOf("immune").codec(), false,
                    List.of(requiredInput("collection", FACTOR_COLLECTION)), output("value", FACTOR_COLLECTION),
                    new ProgramNodeScope(Set.of(AcademyCraft.academy("teleport"), AcademyCraft.academy("meltdowner")), Set.of()),
                    (context, immune, inputs) -> {
                        var player = caster(context);
                        Predicate<Entity> matches = target -> target.isAlive() && !target.isPassenger() && !target.isVehicle()
                                && resolver(context).positionOf(target).isPresent()
                                && SpatialTransferProtection.isTeleportBlocked(player, target) == immune;
                        if (context.selection != null) context.selection.entity(matches);
                        return collection(factors(inputs).stream().filter(factor -> {
                            var target = entity(context, factor);
                            return target != null && matches.test(target);
                        }).toList());
                    }),
            query("query/factor_last_attacked", UNIT, false, List.of(), output("value", FACTOR),
                    new ProgramNodeScope(Set.of(AcademyCraft.academy("mentalout")), Set.of()),
                    (context, config, inputs) -> {
                        var target = caster(context).getLastHurtMob();
                        return value(target != null && target.isAlive() && resolver(context).positionOf(target).isPresent()
                                ? new ProgramFactor.Entity(target.getUUID()) : ProgramFactor.Empty.INSTANCE);
                    }),
            query("query/factor_entity_exists", UNIT, false, List.of(requiredInput("entity", FACTOR), optionalInput("radius", FLOAT)),
                    List.of(output("exists", BOOLEAN), output("alive", BOOLEAN)), ProgramNodeScope.COMMON, (context, config, inputs) -> {
                        var player = caster(context);
                        var entity = entity(context, inputs);
                        var area = ProgramReach.query(player).resolve();
                        var exists = false;
                        if (entity != null && !entity.isRemoved()) {
                            if (inputs.first("radius").isEmpty()) {
                                exists = (entity.level() == player.level() && area.contains(entity.position()))
                                        || resolver(context).positionOf(entity).isPresent();
                            } else if (ProgramSpacePolicy.canProject(player)) {
                                var distance = requestedRadius(inputs, Double.MAX_VALUE);
                                exists = entity.level() == player.level()
                                        && entity.position().distanceToSqr(player.position()) <= distance * distance;
                            } else {
                                var distance = queryRadius(inputs, area.maximumRadius());
                                exists = entity.level() == player.level() && area.contains(entity.position(), distance);
                            }
                        }
                        return ProgramNodeStep.data(Map.of("exists", new ProgramValue<>(BOOLEAN, exists),
                                "alive", new ProgramValue<>(BOOLEAN, exists && entity.isAlive())));
                    }),
            query("query/factor_block_exists", UNIT, false, List.of(requiredInput("position", VECTOR)),
                    output("exists", BOOLEAN), ProgramNodeScope.COMMON, (context, config, inputs) -> ProgramNodeStep.data(Map.of(
                            "exists", new ProgramValue<>(BOOLEAN, block(context, vector(inputs, "position"))
                            .map(target -> !target.state().isAir()).orElse(false))))),
            query("query/factor_block_data", DATA, "registry_name", List.of(requiredInput("position", VECTOR), optionalInput("text", TEXT)),
                    output("value", FACTOR), ProgramNodeScope.COMMON,
                    (context, kind, inputs) -> value(block(context, vector(inputs, "position"))
                            .map(target -> blockData(context, target, text(inputs, kind))).orElse(ProgramFactor.Empty.INSTANCE))),
            query("query/factor_entity_data", DATA, "registry_name", List.of(requiredInput("entity", FACTOR), optionalInput("text", TEXT)),
                    output("value", FACTOR), ProgramNodeScope.COMMON,
                    (context, kind, inputs) -> value(entityMetric(context, entity(context, inputs), text(inputs, kind)))),
            query("collection/factor_sort_entity_data", DATA, "max_hp",
                    List.of(requiredInput("collection", FACTOR_COLLECTION), optionalInput("text", TEXT),
                            optionalInput("descending", BOOLEAN)), output("value", FACTOR_COLLECTION),
                    new ProgramNodeScope(Set.of(AcademyCraft.academy("mentalout")), Set.of()), (context, kind, inputs) -> {
                        var metrics = new ArrayList<MeasuredEntity>();
                        var metric = text(inputs, kind);
                        for (var factor : factors(inputs)) {
                            if (entityMetric(context, entity(context, factor), metric) instanceof ProgramFactor.Numeric(var number)) {
                                metrics.add(new MeasuredEntity(factor, number));
                            }
                        }
                        var comparator = Comparator.comparingDouble(MeasuredEntity::data);
                        if (inputs.first("descending").map(value -> (boolean) value.value()).orElse(false)) {
                            comparator = comparator.reversed();
                        }
                        return collection(metrics.stream().sorted(comparator).map(MeasuredEntity::reference).toList());
                    }),
            query("logic/key_down", UNIT, false, List.of(requiredInput("text", TEXT)), output("value", BOOLEAN),
                    ProgramNodeScope.COMMON, (context, config, inputs) -> {
                        var input = Objects.requireNonNullElse(caster(context).getLastClientInput(), Input.EMPTY);
                        var key = text(inputs, "").strip().toLowerCase(Locale.ROOT);
                        var down = switch (key) {
                            case "forward" -> input.forward();
                            case "backward" -> input.backward();
                            case "strafe_left" -> input.left();
                            case "strafe_right" -> input.right();
                            case "jump" -> input.jump();
                            case "sneak" -> input.shift();
                            case "sprint" -> input.sprint();
                            default -> ProgramKeyState.down(caster(context), key);
                        };
                        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(BOOLEAN, down)));
                    }),
            query("filter/factor_distance", UNIT, false,
                    List.of(requiredInput("collection", FACTOR_COLLECTION), requiredInput("position", VECTOR),
                            optionalInput("radius", FLOAT)), output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON,
                    (context, config, inputs) -> {
                        var center = position(context, inputs);
                        // This filters a bounded input collection, not a search of the world.
                        var radius = requestedRadius(inputs, ProgramSpacePolicy.canProject(caster(context))
                                ? Double.MAX_VALUE : queryLimit(caster(context)));
                        var vector = ProgramVector.of(center);
                        if (context.selection != null) {
                            var targets = resolver(context);
                            context.selection.entity(entity -> targets.positionOf(entity)
                                    .filter(p -> center.dimension().equals(p.dimension()) && center.distanceTo(p) <= radius).isPresent());
                            context.selection.structure(ref -> targets.structureDistanceTo(ref, center).orElse(Double.POSITIVE_INFINITY) <= radius);
                            context.selection.block(target -> target.level().dimension().identifier().equals(center.dimension())
                                    && target.pos().distToCenterSqr(center.x(), center.y(), center.z()) <= radius * radius);
                        }
                        return collection(factors(inputs).stream().filter(factor -> switch (factor) {
                            case ProgramFactor.Vector point -> position(context, point.value()).dimension().equals(center.dimension())
                                    && point.value().subtract(vector).lengthSquared() <= radius * radius;
                            case ProgramFactor.Entity _, ProgramFactor.Projection _ -> {
                                var entity = entity(context, factor);
                                var address = entity == null ? Optional.<ProgramWorldPosition>empty() : resolver(context).positionOf(entity);
                                if (factor instanceof ProgramFactor.Projection phase && phase.entity().isEmpty()
                                        && ProgramProjection.resolve(context, phase).blockAvailable(caster(context), false)) {
                                    address = Optional.of(phase.address());
                                }
                                yield address.filter(p -> center.dimension().equals(p.dimension()))
                                        .map(center::distanceTo).orElse(Double.POSITIVE_INFINITY) <= radius;
                            }
                            case ProgramFactor.Structure ref -> resolver(context).structureDistanceTo(ref.value(), center).orElse(Double.POSITIVE_INFINITY) <= radius;
                            default -> false;
                        }).toList());
                    }),
            selection("query/text_to_factor", List.of(requiredInput("text", TEXT), optionalInput("start", FLOAT), optionalInput("length", FLOAT)),
                    (context, kind, inputs) -> {
                        var text = text(inputs, "");
                        int count = text.codePointCount(0, text.length());
                        var start = index(inputs, "start", 0, count);
                        var length = index(inputs, "length", count - start, count - start);
                        var parsed = text.substring(text.offsetByCodePoints(0, start),
                                text.offsetByCodePoints(0, start + length)).strip();
                        return value(parseTarget(context, kind, parsed));
                    }),
            query("logic/text_split", UNIT, false,
                    List.of(requiredInput("text", TEXT), new ProgramPortDefinition("index", FLOAT, true, 16)),
                    output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON,
                    (context, ignored, inputs) -> splitText(text(inputs, ""), inputs.all("index"))),
            query("logic/text_cut", UNIT, false,
                    List.of(requiredInput("text", TEXT), new ProgramPortDefinition("start", FLOAT, true, 16),
                            new ProgramPortDefinition("end", FLOAT, true, 16)),
                    List.of(output("value", FACTOR_COLLECTION), output("remaining", FACTOR_COLLECTION)), ProgramNodeScope.COMMON,
                    (context, ignored, inputs) -> cutText(text(inputs, ""), inputs.all("start"), inputs.all("end"))),
            query("query/latest_owned_projectile", UNIT, false, List.of(), output("value", FACTOR),
                    ProgramNodeScope.COMMON, (context, config, inputs) -> {
                        var resolver = resolver(context);
                        return value(OwnedProjectileLaunches.latest(caster(context),
                                        shot -> resolver.positionOf(shot).isPresent())
                                .<ProgramFactor>map(shot -> new ProgramFactor.Entity(shot.getUUID()))
                                .orElse(ProgramFactor.Empty.INSTANCE));
                    }),
            query("query/threat_projectiles", UNIT, false, List.of(), output("value", FACTOR_COLLECTION),
                    ProgramNodeScope.COMMON, (context, config, inputs) -> {
                        var player = caster(context);
                        return collection(ServerAcceleratorProgramRuntime
                                .incomingProjectiles(player, ProgramSpacePolicy.canProject(player) ? Double.MAX_VALUE : queryLimit(player)).stream()
                                .map(projectile -> (ProgramFactor) new ProgramFactor.Entity(projectile.getUUID())).toList());
                    }),
            query("query/reflected_projectiles", UNIT, false, List.of(), output("value", FACTOR_COLLECTION),
                    ACCELERATOR, (context, config, inputs) -> {
                        var player = caster(context);
                        var resolver = resolver(context);
                        return collection(VectorProjectileRedirects.recentBy(player).stream()
                                .map(player.level()::getEntity)
                                .filter(shot -> shot instanceof Projectile && resolver.positionOf(shot).isPresent())
                                .limit(ProgramFactor.Collection.MAX_MEMBERS)
                                .map(shot -> (ProgramFactor) new ProgramFactor.Entity(shot.getUUID())).toList());
                    }),
            query("filter/reflected_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ACCELERATOR, (context, config, inputs) -> {
                        var recent = Set.copyOf(VectorProjectileRedirects
                                .recentBy(caster(context)));
                        return collection(factors(inputs).stream().filter(factor -> {
                            var shot = entity(context, factor);
                            return shot instanceof Projectile && recent.contains(shot.getUUID());
                        }).toList());
                    }),
            query("filter/magnetic_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) ->
                            filterBlocks(context, inputs, magneticBlocks(),
                                    factor -> magneticEntityOrStructure(context, factor))),
            query("filter/chargeable_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) ->
                            filterBlocks(context, inputs, ProgramFactorSpatialNodes::chargeable, _ -> false)),
            query("query/factor_chargeable_nearby", UNIT, false, List.of(requiredInput("position", VECTOR), optionalInput("radius", FLOAT)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) ->
                            collection(nearbyBlocks(context, position(context, inputs), queryRadius(inputs, queryLimit(caster(context))),
                                    ProgramFactor.Collection.MAX_MEMBERS, ProgramFactorSpatialNodes::chargeable))),
            query("query/factor_magnetic_nearby", UNIT, false, List.of(requiredInput("position", VECTOR), optionalInput("radius", FLOAT)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) -> {
                        var center = position(context, inputs);
                        var actor = caster(context);
                        var canProject = ProgramSpacePolicy.canProject(actor);
                        var entityRadius = canProject ? requestedRadius(inputs, Double.MAX_VALUE) : queryRadius(inputs, queryLimit(actor));
                        var blockRadius = queryRadius(inputs, queryLimit(actor));
                        var values = new ArrayList<>(nearbyEntities(context, center, entityRadius, false).stream()
                                .filter(factor -> magneticEntityOrStructure(context, factor)).toList());
                        values.addAll(nearbyBlocks(context, center, blockRadius, ProgramFactor.Collection.MAX_MEMBERS, magneticBlocks()));
                        var area = ProgramReach.query(actor).resolve();
                        if (canProject ? center.dimension().equals(actor.level().dimension().identifier())
                                : !ProgramProjection.remote(actor, center, area)) {
                            resolver(context).structuresAround(center, canProject ? entityRadius : Math.min(blockRadius, area.maximumRadius())).stream()
                                    .map(ProgramFactor.Structure::new)
                                    .filter(factor -> magneticEntityOrStructure(context, factor)).forEach(values::add);
                        }
                        return collection(values.stream().limit(ProgramFactor.Collection.MAX_MEMBERS).toList());
                    }),
            query("filter/factor_block_hardness", Codec.STRING.fieldOf("operator").codec(), "greater",
                    List.of(requiredInput("collection", FACTOR_COLLECTION), requiredInput("value", FLOAT)), output("value", FACTOR_COLLECTION),
                    ProgramNodeScope.COMMON, (context, mode, inputs) -> {
                        var threshold = ((Number) inputs.requireCompatible("value", FLOAT).value()).doubleValue();
                        return filterBlocks(context, inputs, target -> {
                            var hardness = hardness(context, target);
                            return switch (mode) {
                                case "greater" -> hardness > threshold;
                                case "less" -> hardness < threshold;
                                case "equal" -> hardness == threshold;
                                default -> throw new IllegalArgumentException("Unknown comparison");
                            };
                        }, _ -> false);
                    })
    );

    private ProgramFactorSpatialNodes() {}

    public static void registerTypes(Map<Identifier, ProgramNodeType<?>> types) {
        ENTRIES.forEach(entry -> types.put(entry.id(), entry));
    }

    static void registerExecutors(Map<Identifier, ProgramNodeExecutor<?>> executors) {
        ENTRIES.forEach(entry -> executors.put(entry.id(), entry.executor()));
    }

    public static JsonObject defaultConfiguration(Identifier id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst()
                .map(ProgramFactorNodes.Entry::encodeDefault).orElseGet(JsonObject::new);
    }

    private static ProgramFactorNodes.Entry<String> selection(String id, List<ProgramPortDefinition> inputs,
                                                             ProgramNodeExecutor<String> executor) {
        return query(id, KIND, "entity", inputs, output("value", FACTOR), ProgramNodeScope.COMMON, executor);
    }

    private static <C> ProgramFactorNodes.Entry<C> query(String id, Codec<C> codec, C defaults, List<ProgramPortDefinition> inputs,
                                                        ProgramPortDefinition output, ProgramNodeScope scope, ProgramNodeExecutor<C> executor) {
        return query(id, codec, defaults, inputs, List.of(output), scope, executor);
    }

    private static <C> ProgramFactorNodes.Entry<C> query(String id, Codec<C> codec, C defaults, List<ProgramPortDefinition> inputs,
                                                        List<ProgramPortDefinition> outputs, ProgramNodeScope scope, ProgramNodeExecutor<C> executor) {
        return new ProgramFactorNodes.Entry<>(id, codec, defaults, config -> new ProgramNodeSchema(inputs, outputs),
                ProgramNodeRole.QUERY, ProgramNodePurity.WORLD_QUERY, executor, scope);
    }

    private static ProgramFactor raycast(ProgramVmContext context, String kind, ProgramWorldPosition origin,
                                         ProgramDirection direction, ProgramInputView inputs) {
        var resolver = resolver(context);
        var player = caster(context);
        var area = ProgramReach.query(player).resolve();
        if (!kind.equals("structure")) {
            var start = new Vec3(origin.x(), origin.y(), origin.z());
            if (ProgramProjection.remote(player, origin, area) || ProgramSpacePolicy.canProject(player)) {
                return ProjectedQuery.ray(context, player, origin, direction,
                        queryRadius(inputs, ProjectedQuery.RAY_LIMIT), kind, area, true);
            }
            if (area.spheres().size() > 1) {
                var reach = area.spheres().stream().mapToDouble(s -> start.distanceTo(s.center()) + s.radius()).max().orElseThrow();
                return ProjectedQuery.ray(context, player, origin, direction,
                        queryRadius(inputs, Math.min(ProjectedQuery.RAY_LIMIT, reach)), kind, area, false);
            }
        }
        var radius = queryRadius(inputs, area.maximumRadius());
        return switch (kind) {
            case "block" -> resolver.raycastBlock(origin, direction, radius)
                    .map(block -> (ProgramFactor) new ProgramFactor.Vector(ProgramVector.of(block.center())))
                    .orElse(ProgramFactor.Empty.INSTANCE);
            case "structure" -> {
                var start = new Vec3(origin.x(), origin.y(), origin.z());
                if (!origin.dimension().equals(player.level().dimension().identifier())) {
                    yield ProgramFactor.Empty.INSTANCE;
                }
                if (ProgramSpacePolicy.canProject(player)) {
                    var rayLength = queryRadius(inputs, ProjectedQuery.RAY_LIMIT);
                    yield ServerProgramTargetResolver.raycastStructureProjected(
                                    player.level(), player, start,
                                    new Vec3(direction.x(), direction.y(), direction.z()).normalize(), rayLength)
                            .map(ref -> (ProgramFactor) new ProgramFactor.Structure(ref))
                            .orElse(ProgramFactor.Empty.INSTANCE);
                }
                if (!area.contains(start)) {
                    yield ProgramFactor.Empty.INSTANCE;
                }
                yield StructureQueries.raycast(player.level(), start, area.rayEnd(
                        start, new Vec3(direction.x(), direction.y(), direction.z()).normalize(), radius))
                        .map(hit -> (ProgramFactor) new ProgramFactor.Structure(new ProgramStructureReference(hit.block().structure(), hit.runtimeId())))
                        .orElse(ProgramFactor.Empty.INSTANCE);
            }
            default -> resolver.raycastEntity(origin, direction, radius).filter(Entity.class::isInstance)
                    .map(target -> (ProgramFactor) new ProgramFactor.Entity(((Entity) target).getUUID())).orElse(ProgramFactor.Empty.INSTANCE);
        };
    }

    private static ProgramNodeStep crosshairRegion(ProgramVmContext context, BoxConfiguration configuration,
                                                   ProgramInputView inputs) {
        var player = caster(context);
        var sight = context.attachment(ProgramExecutionFrame.class).flatMap(ProgramExecutionFrame::invocation)
                .flatMap(ProgramInvocationContext::casterSight).orElseGet(() -> ProgramInvocationContext.CasterSight.capture(player));
        var hit = raycast(context, "block", sight.eye(), sight.direction(), inputs);
        var anchor = switch (hit) {
            case ProgramFactor.Vector v -> v.value();
            case ProgramFactor.Projection phase -> ProgramVector.addressed(phase.address());
            default -> throw new ProgramActionFailure(ProgramVmDiagnostic.NO_SIGHT_TARGET, null);
        };
        var start = inputs.first("region_min_offset").isPresent() ? anchor.add(vector(inputs, "region_min_offset")) : anchor;
        var end = anchor.add(vector(inputs, "region_max_offset"));
        var targets = ProgramFactorBoxQuery.run(context, player, configuration, start, end);
        return ProgramNodeStep.data(Map.of("region_anchor", new ProgramValue<>(VECTOR, anchor),
                "region_start", new ProgramValue<>(VECTOR, start), "region_end", new ProgramValue<>(VECTOR, end),
                "region_targets", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(targets))));
    }

    static double queryLimit(ServerPlayer player) {
        var limit = ProgramReach.query(player).resolve().maximumRadius();
        return ProgramSpacePolicy.canProject(player) ? Math.max(limit, ProjectedQuery.SEARCH_LIMIT) : limit;
    }

    private static List<ProgramFactor> nearbyEntities(ProgramVmContext context, ProgramWorldPosition center, double radius, boolean generatedOnly) {
        return nearbyEntities(context, center, radius, entity -> !generatedOnly || entity instanceof DarkmatterBeetle);
    }

    private static List<ProgramFactor> nearbyEntities(ProgramVmContext context, ProgramWorldPosition center, double radius,
                                                       Predicate<Entity> filter) {
        var actor = caster(context);
        var area = ProgramReach.query(actor).resolve();
        if (ProgramProjection.remote(actor, center, area) || ProgramSpacePolicy.canProject(actor)) {
            return ProjectedQuery.near(context, actor, center, radius, area, filter);
        }
        return resolver(context).entitiesAround(center, radius, filter).stream().filter(Entity.class::isInstance).map(Entity.class::cast)
                .limit(ProgramFactor.Collection.MAX_MEMBERS)
                .map(entity -> (ProgramFactor) new ProgramFactor.Entity(entity.getUUID())).toList();
    }

    private static List<ProgramFactor> nearbyBlocks(ProgramVmContext context, ProgramWorldPosition position, double radius,
                                                    int limit, Predicate<BlockTarget> accepts) {
        var selection = SpatialSelection.forQuery(context);
        var player = caster(context);
        var level = player.level();
        var center = new Vec3(position.x(), position.y(), position.z());
        var area = ProgramReach.query(player).resolve();
        if (ProgramProjection.remote(player, position, area) || ProgramSpacePolicy.canProject(player)) {
            var point = ProgramProjection.requirePoint(player, position);
            var world = point.level();
            var scan = new ProgramReach.Area(List.of(new PrecisionOperationAreas.Sphere(center, Math.max(1, radius))));
            return new NearbyBlockQuery(center, radius, scan, Math.min(limit, ProgramProjectionIndex.RESULT_LIMIT))
                    .find(world, (pos, state) -> accepts.test(new BlockTarget(world, pos, state)) && world.mayInteract(player, pos), selection)
                    .stream().map(f -> ProjectedQuery.block(context, player, world,
                            ((ProgramFactor.Vector) f).value(), area)).filter(f -> f != ProgramFactor.Empty.INSTANCE).toList();
        }
        return new NearbyBlockQuery(center, radius, area, limit)
                .find(level, (pos, state) -> accepts.test(new BlockTarget(level, pos, state)), selection);
    }

    private static boolean magneticEntityOrStructure(ProgramVmContext context, ProgramFactor value) {
        return switch (value) {
            case ProgramFactor.Entity _, ProgramFactor.Projection _ -> {
                var entity = entity(context, value);
                yield entity != null && MagneticTargets.isMagnetic(entity);
            }
            case ProgramFactor.Structure reference -> resolver(context).structureContents(reference.value())
                    .map(summary -> summary.matches(MagneticTargets::isMagnetic, false)).orElse(false);
            default -> false;
        };
    }

    private static Predicate<BlockTarget> magneticBlocks() {
        // A scan may visit thousands of identical states. Don't cache tag results past this scan.
        var states = new IdentityHashMap<BlockState, Boolean>();
        return target -> states.computeIfAbsent(target.state(), MagneticTargets::isMagnetic);
    }

    private static boolean chargeable(BlockTarget target) {
        var state = target.state();
        if (state.isAir()) return false;
        // Piston bases accept power but are neither signal sources nor conductors.
        if (state.isSignalSource() || state.getBlock() instanceof PistonBaseBlock) return true;
        var level = target.level();
        return state.isRedstoneConductor(level, target.pos())
                || EnergyChargeHelper.hasBlockEnergyStorage(level, target.pos());
    }

    private static ProgramFactor entityMetric(ProgramVmContext context, @Nullable Entity entity, String kind) {
        if (entity == null || resolver(context).positionOf(entity).isEmpty()) return ProgramFactor.Empty.INSTANCE;
        if (kind.equals("registry_name")) return new ProgramFactor.Text(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        if (entity instanceof LivingEntity living) {
            if (kind.equals("hp")) return new ProgramFactor.Numeric(living.getHealth());
            if (kind.equals("max_hp")) return new ProgramFactor.Numeric(living.getMaxHealth());
            if (kind.startsWith("attribute:")) {
                var id = Identifier.tryParse(kind.substring("attribute:".length()));
                if (id != null) return BuiltInRegistries.ATTRIBUTE.get(id).filter(living.getAttributes()::hasAttribute)
                        .map(attribute -> (ProgramFactor) new ProgramFactor.Numeric(living.getAttributeValue(attribute)))
                        .orElse(ProgramFactor.Empty.INSTANCE);
            }
        }
        if (entity instanceof ServerPlayer player) {
            var system = AbilitySystemServer.getSystem(player);
            var uuid = player.getUUID();
            return switch (kind) {
                case "cp" -> new ProgramFactor.Numeric(system.getPlayerAvailableCP(uuid));
                case "max_cp" -> new ProgramFactor.Numeric(system.getPlayerMaxCP(uuid));
                case "sp" -> new ProgramFactor.Numeric(system.getPlayerCurrSP(uuid));
                case "max_sp" -> new ProgramFactor.Numeric(system.getPlayerMaxSP(uuid));
                case "mp" -> new ProgramFactor.Numeric(system.getPlayerCurrMP(uuid));
                case "max_mp" -> new ProgramFactor.Numeric(system.getPlayerMaxMP(uuid));
                default -> ProgramFactor.Empty.INSTANCE;
            };
        }
        return ProgramFactor.Empty.INSTANCE;
    }

    private static ProgramFactor blockData(ProgramVmContext context, BlockTarget target, String kind) {
        var level = target.level();
        return switch (kind) {
            case "registry_name" -> new ProgramFactor.Text(BuiltInRegistries.BLOCK.getKey(target.state().getBlock()).toString());
            case "hardness" -> new ProgramFactor.Numeric(hardness(context, target));
            case "explosion_resistance" -> new ProgramFactor.Numeric(target.state().getBlock() instanceof DarkmatterConfigurableBlock
                    ? DarkmatterConfigurableBlock.profile(level, target.pos()).explosionResistance()
                    : target.state().getBlock().getExplosionResistance());
            case "redstone" -> ProgramProjection.loadedArea(level, new AABB(target.pos()).inflate(2))
                    ? new ProgramFactor.Numeric(level.getBestNeighborSignal(target.pos())) : ProgramFactor.Empty.INSTANCE;
            case "energy" -> EnergyChargeHelper.blockEnergyFraction(level, target.pos())
                    .stream().mapToObj(ratio -> (ProgramFactor) new ProgramFactor.Numeric(ratio)).findFirst().orElse(ProgramFactor.Empty.INSTANCE);
            default -> {
                var id = kind.startsWith("#") ? Identifier.tryParse(kind.substring(1)) : null;
                yield id == null ? ProgramFactor.Empty.INSTANCE : new ProgramFactor.Logical(target.state().is(TagKey.create(Registries.BLOCK, id)));
            }
        };
    }

    private static float hardness(ProgramVmContext context, BlockTarget target) {
        caster(context);
        return target.state().getDestroySpeed(target.level(), target.pos());
    }

    private static ProgramFactor parseTarget(ProgramVmContext context, String kind, String text) {
        try {
            return switch (kind) {
                case "entity" -> new ProgramFactor.Entity(UUID.fromString(text));
                case "structure" -> {
                    var parts = text.split("\\|", -1);
                    if (parts.length != 5) yield ProgramFactor.Empty.INSTANCE;
                    var ref = new StructureRef(UUID.fromString(parts[0]),
                            Identifier.parse(parts[1]), Identifier.parse(parts[2]), Long.parseLong(parts[3]));
                    var activation = new ProgramStructureReference(ref, UUID.fromString(parts[4]));
                    yield resolver(context).isStructureValid(activation) ? new ProgramFactor.Structure(activation) : ProgramFactor.Empty.INSTANCE;
                }
                default -> {
                    if (text.isEmpty()) yield ProgramFactor.Empty.INSTANCE;
                    var coordinates = ProgramTextOperations.parseCoordinates(text, false, 0)
                            .flatMap(parsed -> parsed.resolve(null, true));
                    if (coordinates.isPresent()) yield new ProgramFactor.Vector(coordinates.get());
                    var components = text.split("[,\\s]+", -1);
                    if (components.length != 3) yield ProgramFactor.Empty.INSTANCE;
                    yield new ProgramFactor.Vector(new ProgramVector(Double.parseDouble(components[0]),
                            Double.parseDouble(components[1]), Double.parseDouble(components[2])));
                }
            };
        } catch (IllegalArgumentException invalid) {
            return ProgramFactor.Empty.INSTANCE;
        }
    }

    static ProgramNodeStep splitText(String text, List<ProgramValue<?>> values) {
        int length = text.codePointCount(0, text.length());
        var offsets = values.stream().map(value -> characterOffset(text, value, length)).sorted().distinct().toList();
        var segments = new ArrayList<ProgramFactor>();
        int previous = 0;
        for (int offset : offsets) {
            segments.add(new ProgramFactor.Text(text.substring(previous, offset)));
            previous = offset;
        }
        segments.add(new ProgramFactor.Text(text.substring(previous)));
        return collection(segments);
    }

    static ProgramNodeStep cutText(String text, List<ProgramValue<?>> starts, List<ProgramValue<?>> ends) {
        if (starts.size() != ends.size()) throw new ProgramActionFailure(ProgramVmDiagnostic.TEXT_CUT_UNPAIRED,
                starts.size() < ends.size() ? "start" : "end", null);
        int length = text.codePointCount(0, text.length());
        record Interval(int start, int end) {}
        var intervals = new ArrayList<Interval>();
        for (int i = 0; i < starts.size(); i++) {
            int start = characterOffset(text, starts.get(i), length);
            int end = characterOffset(text, ends.get(i), length);
            if (end <= start) throw new ProgramActionFailure(ProgramVmDiagnostic.TEXT_CUT_ORDER, "end", null);
            intervals.add(new Interval(text.offsetByCodePoints(start, 1), end));
        }
        intervals.sort(Comparator.comparingInt(Interval::start));
        var extracted = new ArrayList<ProgramFactor>();
        var remaining = new ArrayList<ProgramFactor>();
        int previous = 0;
        for (var interval : intervals) {
            if (interval.start() <= previous) throw new ProgramActionFailure(ProgramVmDiagnostic.TEXT_CUT_OVERLAP, null);
            remaining.add(new ProgramFactor.Text(text.substring(previous, interval.start())));
            extracted.add(new ProgramFactor.Text(text.substring(interval.start(), interval.end())));
            previous = interval.end();
        }
        remaining.add(new ProgramFactor.Text(text.substring(previous)));
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(extracted)),
                "remaining", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(remaining))));
    }

    private static int characterOffset(String text, ProgramValue<?> value, int length) {
        int position = new ProgramFactor.Numeric(((Number) value.value()).doubleValue()).floorToInt(1, length);
        return text.offsetByCodePoints(0, position - 1);
    }

    private static int index(ProgramInputView inputs, String port, int fallback, int maximum) {
        return inputs.first(port).map(value -> new ProgramFactor.Numeric(((Number) value.value()).doubleValue())
                .floorToInt(0, maximum)).orElse(fallback);
    }

    static ProgramNodeStep filterBlocks(ProgramVmContext context, ProgramInputView inputs,
                                                Predicate<BlockTarget> blocks, Predicate<ProgramFactor> others) {
        // Resolve providers once for this synchronous filter, never across nodes or deferred actions.
        if (context.selection != null) context.selection.block(blocks);
        var player = caster(context);
        var area = ProgramReach.query(player).resolve();
        return collection(factors(inputs).stream().filter(factor -> {
            if (factor instanceof ProgramFactor.Vector(var point)) return block(player, area, point).filter(blocks).isPresent();
            if (factor instanceof ProgramFactor.Projection phase && phase.entity().isEmpty()) {
                return ProgramProjection.resolve(context, phase).blockAvailable(player, false)
                        && block(player, area, ProgramVector.addressed(phase.address())).filter(blocks).isPresent();
            }
            return others.test(factor);
        }).toList());
    }

    private static Optional<BlockTarget> block(ProgramVmContext context, ProgramVector vector) {
        var player = caster(context);
        return block(player, ProgramReach.query(player).resolve(), vector);
    }

    private static Optional<BlockTarget> block(ServerPlayer player, ProgramReach.Area area, ProgramVector vector) {
        var local = new Vec3(vector.x(), vector.y(), vector.z());
        var level = player.level();
        var address = vector.position(level.dimension().identifier());
        if (ProgramProjection.remote(player, address, area)) {
            var point = ProgramProjection.at(player, address);
            if (point == null) return Optional.empty();
            level = point.level();
        }
        var pos = BlockPos.containing(local);
        var chunk = ProgramProjection.loaded(level, pos);
        if (chunk == null) return Optional.empty();
        return Optional.of(new BlockTarget(level, pos, chunk.getBlockState(pos)));
    }

    private static ProgramWorldPosition position(ProgramVmContext context, ProgramInputView inputs) {
        return position(context, vector(inputs, "position"));
    }

    private static ProgramWorldPosition position(ProgramVmContext context, ProgramVector vector) {
        return vector.position(caster(context).level().dimension().identifier());
    }

    static double queryRadius(ProgramInputView inputs, double limit) {
        return Math.min(requestedRadius(inputs, limit), limit);
    }

    private static double requestedRadius(ProgramInputView inputs, double fallback) {
        double radius = inputs.first("radius").map(value -> ((Number) value.value()).doubleValue()).orElse(fallback);
        if (!Double.isFinite(radius) || radius < 0) throw new IllegalArgumentException("Invalid query radius");
        return radius;
    }

    private static ProgramVector vector(ProgramInputView inputs, String port) {
        return (ProgramVector) inputs.requireCompatible(port, VECTOR).value();
    }

    private static String text(ProgramInputView inputs, String fallback) {
        return inputs.first("text").map(value -> (String) value.value()).orElse(fallback);
    }

    private static List<ProgramFactor> factors(ProgramInputView inputs) {
        return ((ProgramFactor.Collection) inputs.require("collection", FACTOR_COLLECTION).value()).values();
    }

    private static ProgramTargetResolver resolver(ProgramVmContext context) {
        return context.targetResolver().orElseThrow();
    }

    private static ServerPlayer caster(ProgramVmContext context) {
        if (resolver(context).caster() instanceof ServerPlayer player) return player;
        throw new IllegalStateException("Spatial factor query requires a server player");
    }

    private static @Nullable Entity entity(ProgramVmContext context, ProgramInputView inputs) {
        return entity(context, (ProgramFactor) inputs.requireCompatible("entity", FACTOR).value());
    }

    static @Nullable Entity entity(ProgramVmContext context, ProgramFactor value) {
        var player = caster(context);
        if (value instanceof ProgramFactor.Projection phase && phase.entity().isPresent()) {
            var handle = ProgramProjection.handles(context).find(phase);
            return handle != null && handle.available(player, false) ? handle.requireEntity(player) : null;
        }
        if (!(value instanceof ProgramFactor.Entity(var entityId))) return null;
        var entity = player.level().getEntity(entityId);
        if (entity == null && ProgramSpacePolicy.canProject(player)) {
            for (var other : player.level().getServer().getAllLevels()) {
                if (other == player.level()) continue;
                entity = other.getEntity(entityId);
                if (entity != null) break;
            }
        }
        return entity != null && resolver(context).positionOf(entity).isPresent() ? entity : null;
    }

    private static ProgramNodeStep value(ProgramFactor value) {
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FACTOR, value)));
    }

    private static ProgramNodeStep collection(List<ProgramFactor> values) {
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(values))));
    }

    record BlockTarget(ServerLevel level, BlockPos pos, BlockState state) {}
    public record BoxConfiguration(String kind, boolean includeAir, EntityKind type) {
        public BoxConfiguration(String kind, boolean includeAir) {
            this(kind, includeAir, EntityKind.ANY);
        }

        private static final MapCodec<EntityKind> TYPE = EntityKind.CODEC.optionalFieldOf("type")
                .xmap(value -> value.orElse(EntityKind.ANY), Optional::of);
        private static final Codec<BoxConfiguration> NEARBY = RecordCodecBuilder.create(instance -> instance.group(
                KIND_FIELD.forGetter(BoxConfiguration::kind),
                TYPE.forGetter(BoxConfiguration::type)
        ).apply(instance, (kind, type) -> new BoxConfiguration(kind, false, type)));

        private static final Codec<BoxConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.validate(kind -> switch (kind) {
                    case "entity", "block", "air", "structure" -> DataResult.success(kind);
                    default -> DataResult.error(() -> "Unknown box target kind");
                }).fieldOf("kind").forGetter(BoxConfiguration::kind),
                Codec.BOOL.optionalFieldOf("include_air", false).forGetter(BoxConfiguration::includeAir),
                TYPE.forGetter(BoxConfiguration::type)
        ).apply(instance, BoxConfiguration::new));

        public BoxConfiguration {
            if (kind.equals("air")) {
                kind = "block";
                includeAir = true;
            }
        }
    }
    private record MeasuredEntity(ProgramFactor reference, double data) {}
}
