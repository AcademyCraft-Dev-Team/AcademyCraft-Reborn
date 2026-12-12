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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.structure.StructureQueries;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.world.entity.ability.DarkmatterBeetle;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;

import static org.academy.api.common.ability.program.ProgramPortDefinition.*;
import static org.academy.api.common.ability.program.ProgramValueTypes.*;

public final class ProgramFactorSpatialNodes {
    private static final Codec<Boolean> UNIT = MapCodec.unit(false).codec();
    private static final Codec<String> KIND = Codec.STRING.validate(kind -> switch (kind) {
        case "entity", "block", "structure" -> DataResult.success(kind);
        default -> DataResult.error(() -> "Unknown spatial target kind");
    }).fieldOf("kind").codec();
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
                        var subject = inputs.first("entity").isPresent() ? entity(context, inputs, "entity") : caster(context);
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
            query("query/factor_nearby", KIND, "entity", List.of(requiredInput("position", VECTOR), optionalInput("radius", FLOAT)),
                    output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON,
                    (context, kind, inputs) -> {
                        var center = position(context, inputs);
                        var radius = queryRadius(inputs, queryLimit(caster(context)));
                        return collection(switch (kind) {
                            case "entity" -> nearbyEntities(context, center, radius, false);
                            case "structure" -> resolver(context).structuresAround(center, radius).stream()
                                    .limit(ProgramFactor.Collection.MAX_MEMBERS).map(ref -> (ProgramFactor) new ProgramFactor.Structure(ref)).toList();
                            default -> nearbyBlocks(context, center, radius, false);
                        });
                    }),
            query("query/factor_box_targets", BoxConfiguration.CODEC, new BoxConfiguration("entity", false),
                    List.of(requiredInput("from", VECTOR), requiredInput("to", VECTOR)),
                    output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON,
                    (context, config, inputs) -> collection(ProgramFactorBoxQuery.run(context, caster(context), config.kind(), config.includeAir(),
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
                        var radius = queryRadius(inputs, queryLimit(caster(context)));
                        var targets = new ArrayList<ProgramFactor>(nearbyEntities(context, center, radius, true));
                        targets.addAll(nearbyBlocks(context, center, radius, true));
                        return collection(targets.stream().limit(ProgramFactor.Collection.MAX_MEMBERS).toList());
                    }),
            query("filter/darkmatter_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), DARKMATTER, (context, config, inputs) -> collection(factors(inputs).stream()
                            .filter(factor -> switch (factor) {
                                case ProgramFactor.Entity ref -> caster(context).level().getEntity(ref.id()) instanceof DarkmatterBeetle;
                                case ProgramFactor.Vector pos -> block(context, pos.value())
                                        .map(target -> target.state().getBlock() instanceof DarkmatterConfigurableBlock).orElse(false);
                                default -> false;
                            }).toList())),
            query("filter/hostile_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ProgramNodeScope.COMMON, (context, config, inputs) -> collection(factors(inputs).stream()
                            .filter(factor -> factor instanceof ProgramFactor.Entity ref
                                    && caster(context).level().getEntity(ref.id()) instanceof Enemy).toList())),
            query("filter/factor_spatial_immunity", Codec.BOOL.fieldOf("immune").codec(), false,
                    List.of(requiredInput("collection", FACTOR_COLLECTION)), output("value", FACTOR_COLLECTION),
                    new ProgramNodeScope(Set.of(AcademyCraft.academy("teleport"), AcademyCraft.academy("meltdowner")), Set.of()),
                    (context, immune, inputs) -> {
                        var player = caster(context);
                        return collection(factors(inputs).stream().filter(factor -> {
                            if (!(factor instanceof ProgramFactor.Entity ref)) return false;
                            var target = player.level().getEntity(ref.id());
                            return target != null && target.isAlive() && resolver(context).positionOf(target).isPresent()
                                    && org.academy.api.server.ability.spatial.SpatialTransferProtection
                                    .isTeleportBlocked(player, target) == immune;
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
                        var entity = entity(context, inputs, "entity");
                        var area = ProgramReach.query(player).resolve();
                        var distance = queryRadius(inputs, area.maximumRadius());
                        var exists = entity != null && !entity.isRemoved() && area.contains(entity.position(), distance);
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
                    (context, kind, inputs) -> value(entityMetric(context, entity(context, inputs, "entity"), text(inputs, kind)))),
            query("collection/factor_sort_entity_data", DATA, "max_hp",
                    List.of(requiredInput("collection", FACTOR_COLLECTION), optionalInput("text", TEXT),
                            optionalInput("descending", BOOLEAN)), output("value", FACTOR_COLLECTION),
                    new ProgramNodeScope(Set.of(AcademyCraft.academy("mentalout")), Set.of()), (context, kind, inputs) -> {
                        var metrics = new ArrayList<MeasuredEntity>();
                        var metric = text(inputs, kind);
                        for (var factor : factors(inputs)) {
                            if (factor instanceof ProgramFactor.Entity ref
                                    && entityMetric(context, caster(context).level().getEntity(ref.id()), metric) instanceof ProgramFactor.Numeric number) {
                                metrics.add(new MeasuredEntity(ref, number.value()));
                            }
                        }
                        var comparator = Comparator.comparingDouble(MeasuredEntity::data);
                        if (inputs.first("descending").map(value -> (boolean) value.value()).orElse(false)) {
                            comparator = comparator.reversed();
                        }
                        return collection(metrics.stream().sorted(comparator).map(match -> (ProgramFactor) match.reference()).toList());
                    }),
            query("logic/key_down", UNIT, false, List.of(requiredInput("text", TEXT)), output("value", BOOLEAN),
                    ProgramNodeScope.COMMON, (context, config, inputs) -> {
                        var input = Optional.ofNullable(caster(context).getLastClientInput()).orElse(Input.EMPTY);
                        var key = text(inputs, "").strip().toLowerCase(java.util.Locale.ROOT);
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
                        var radius = requestedRadius(inputs, queryLimit(caster(context)));
                        var vector = ProgramVector.of(center);
                        var player = caster(context);
                        return collection(factors(inputs).stream().filter(factor -> switch (factor) {
                            case ProgramFactor.Vector point -> point.value().subtract(vector).lengthSquared() <= radius * radius;
                            case ProgramFactor.Entity ref -> {
                                var entity = player.level().getEntity(ref.id());
                                yield entity != null && resolver(context).positionOf(entity).map(center::distanceTo).orElse(Double.POSITIVE_INFINITY) <= radius;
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
            query("query/threat_projectiles", UNIT, false, List.of(), output("value", FACTOR_COLLECTION),
                    ProgramNodeScope.COMMON, (context, config, inputs) -> {
                        var player = caster(context);
                        return collection(org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime
                                .incomingProjectiles(player, queryLimit(player)).stream()
                                .map(projectile -> (ProgramFactor) new ProgramFactor.Entity(projectile.getUUID())).toList());
                    }),
            query("query/reflected_projectiles", UNIT, false, List.of(), output("value", FACTOR_COLLECTION),
                    ACCELERATOR, (context, config, inputs) -> collection(
                            org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects
                                    .recentBy(caster(context)).stream().limit(ProgramFactor.Collection.MAX_MEMBERS)
                                    .map(id -> (ProgramFactor) new ProgramFactor.Entity(id)).toList())),
            query("filter/reflected_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ACCELERATOR, (context, config, inputs) -> {
                        var recent = Set.copyOf(org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirects
                                .recentBy(caster(context)));
                        return collection(factors(inputs).stream().filter(factor -> factor instanceof ProgramFactor.Entity ref
                                && recent.contains(ref.id())).toList());
                    }),
            query("filter/magnetic_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) ->
                            collection(factors(inputs).stream().filter(factor -> magnetic(context, factor)).toList())),
            query("filter/chargeable_factor", UNIT, false, List.of(requiredInput("collection", FACTOR_COLLECTION)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) ->
                            collection(factors(inputs).stream().filter(factor -> factor instanceof ProgramFactor.Vector point
                                    && block(context, point.value()).map(target -> chargeable(context, target)).orElse(false)).toList())),
            query("query/factor_chargeable_nearby", UNIT, false, List.of(requiredInput("position", VECTOR), optionalInput("radius", FLOAT)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) ->
                            collection(nearbyBlocks(context, position(context, inputs), queryRadius(inputs, queryLimit(caster(context))),
                                    target -> chargeable(context, target)))),
            query("query/factor_magnetic_nearby", UNIT, false, List.of(requiredInput("position", VECTOR), optionalInput("radius", FLOAT)),
                    output("value", FACTOR_COLLECTION), ELECTROMASTER, (context, config, inputs) -> {
                        var center = position(context, inputs);
                        var range = queryRadius(inputs, queryLimit(caster(context)));
                        var values = new ArrayList<>(nearbyEntities(context, center, range, false).stream()
                                .filter(factor -> magnetic(context, factor)).toList());
                        values.addAll(nearbyBlocks(context, center, range, target -> magneticBlock(target.state())));
                        resolver(context).structuresAround(center, range).stream().map(ProgramFactor.Structure::new)
                                .filter(factor -> magnetic(context, factor)).forEach(values::add);
                        return collection(values.stream().limit(ProgramFactor.Collection.MAX_MEMBERS).toList());
                    }),
            query("filter/factor_block_hardness", Codec.STRING.fieldOf("operator").codec(), "greater",
                    List.of(requiredInput("collection", FACTOR_COLLECTION), requiredInput("value", FLOAT)), output("value", FACTOR_COLLECTION),
                    ProgramNodeScope.COMMON, (context, mode, inputs) -> {
                        var threshold = ((Number) inputs.requireCompatible("value", FLOAT).value()).doubleValue();
                        return collection(factors(inputs).stream().filter(factor -> factor instanceof ProgramFactor.Vector vector
                                && block(context, vector.value()).map(target -> {
                            var hardness = hardness(caster(context), target);
                            return switch (mode) {
                                case "greater" -> hardness > threshold;
                                case "less" -> hardness < threshold;
                                case "equal" -> hardness == threshold;
                                default -> throw new IllegalArgumentException("Unknown comparison");
                            };
                        }).orElse(false)).toList());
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
        var limit = queryLimit(player);
        var radius = queryRadius(inputs, limit);
        return switch (kind) {
            case "block" -> resolver.raycastBlock(origin, direction, radius)
                    .map(block -> (ProgramFactor) new ProgramFactor.Vector(ProgramVector.of(block.center())))
                    .orElse(ProgramFactor.Empty.INSTANCE);
            case "structure" -> {
                var start = new Vec3(origin.x(), origin.y(), origin.z());
                var area = ProgramReach.query(player).resolve();
                if (!origin.dimension().equals(player.level().dimension().identifier()) || !area.contains(start)) {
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
        var hit = resolver(context).raycastBlock(sight.eye(), sight.direction(), queryRadius(inputs, queryLimit(player)));
        var anchor = hit.map(block -> ProgramVector.of(block.center()))
                .orElseThrow(() -> new ProgramActionFailure(ProgramVmDiagnostic.NO_SIGHT_TARGET, null));
        var start = inputs.first("region_min_offset").isPresent() ? anchor.add(vector(inputs, "region_min_offset")) : anchor;
        var end = anchor.add(vector(inputs, "region_max_offset"));
        var targets = ProgramFactorBoxQuery.run(context, player, configuration.kind(), configuration.includeAir(), start, end);
        return ProgramNodeStep.data(Map.of("region_anchor", new ProgramValue<>(VECTOR, anchor),
                "region_start", new ProgramValue<>(VECTOR, start), "region_end", new ProgramValue<>(VECTOR, end),
                "region_targets", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(targets))));
    }

    static double queryLimit(ServerPlayer player) {
        return ProgramReach.query(player).resolve().maximumRadius();
    }

    private static List<ProgramFactor> nearbyEntities(ProgramVmContext context, ProgramWorldPosition center, double radius, boolean darkmatter) {
        return resolver(context).entitiesAround(center, radius).stream().filter(Entity.class::isInstance).map(Entity.class::cast)
                .filter(entity -> !darkmatter || entity instanceof DarkmatterBeetle).limit(ProgramFactor.Collection.MAX_MEMBERS)
                .map(entity -> (ProgramFactor) new ProgramFactor.Entity(entity.getUUID())).toList();
    }

    private static List<ProgramFactor> nearbyBlocks(ProgramVmContext context, ProgramWorldPosition position, double radius, boolean darkmatter) {
        return nearbyBlocks(context, position, radius, target -> darkmatter
                ? target.state().getBlock() instanceof DarkmatterConfigurableBlock : !target.state().isAir());
    }

    private static List<ProgramFactor> nearbyBlocks(ProgramVmContext context, ProgramWorldPosition position, double radius,
                                                    java.util.function.Predicate<BlockTarget> accepts) {
        var player = caster(context);
        var level = player.level();
        var center = new Vec3(position.x(), position.y(), position.z());
        var area = ProgramReach.query(player).resolve();
        if (!position.dimension().equals(level.dimension().identifier()) || !area.contains(center)) {
            throw new IllegalArgumentException("Query center is out of range");
        }
        var minimum = BlockPos.containing(center.x - radius, center.y - radius, center.z - radius);
        var maximum = BlockPos.containing(center.x + radius, center.y + radius, center.z + radius);
        int minY = Math.max(minimum.getY(), level.getMinY());
        int maxY = Math.min(maximum.getY(), level.getMaxY() - 1);
        if (minY > maxY) return List.of();

        // Keep only the nearest results while visiting loaded chunks, even for a full-range scan.
        var order = Comparator.comparingDouble(NearbyBlock::distanceSquared)
                .thenComparingInt(hit -> hit.pos().getZ())
                .thenComparingInt(hit -> hit.pos().getY())
                .thenComparingInt(hit -> hit.pos().getX());
        int resultLimit = ProgramFactor.Collection.MAX_MEMBERS;
        var matches = new PriorityQueue<>(resultLimit, order.reversed());
        double radiusSquared = (radius + 1.0e-6) * (radius + 1.0e-6);
        var pos = new BlockPos.MutableBlockPos();
        for (int chunkX = minimum.getX() >> 4; chunkX <= maximum.getX() >> 4; chunkX++) {
            for (int chunkZ = minimum.getZ() >> 4; chunkZ <= maximum.getZ() >> 4; chunkZ++) {
                var chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) continue;
                int minX = Math.max(minimum.getX(), chunkX << 4);
                int maxX = Math.min(maximum.getX(), (chunkX << 4) + 15);
                int minZ = Math.max(minimum.getZ(), chunkZ << 4);
                int maxZ = Math.min(maximum.getZ(), (chunkZ << 4) + 15);
                for (int baseY = minY & ~15; baseY <= maxY; baseY += 16) {
                    var section = chunk.getSections()[(baseY - level.getMinY()) >> 4];
                    if (section.hasOnlyAir()) continue;
                    for (int y = Math.max(baseY, minY); y <= Math.min(baseY + 15, maxY); y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            for (int x = minX; x <= maxX; x++) {
                                double distance = center.distanceToSqr(x + .5, y + .5, z + .5);
                                if (distance > radiusSquared || !area.contains(new Vec3(x + .5, y + .5, z + .5))
                                        || (matches.size() == resultLimit
                                        && distance > matches.element().distanceSquared())) continue;
                                var state = section.getBlockState(x & 15, y & 15, z & 15);
                                if (!accepts.test(new BlockTarget(pos.set(x, y, z), state))) continue;
                                var hit = new NearbyBlock(pos.immutable(), distance);
                                if (matches.size() == resultLimit) {
                                    if (order.compare(hit, matches.element()) >= 0) continue;
                                    matches.remove();
                                }
                                matches.add(hit);
                            }
                        }
                    }
                }
            }
        }
        return matches.stream().sorted(order).map(hit -> (ProgramFactor) new ProgramFactor.Vector(
                new ProgramVector(hit.pos().getX() + .5, hit.pos().getY() + .5, hit.pos().getZ() + .5))).toList();
    }

    private static boolean magnetic(ProgramVmContext context, ProgramFactor value) {
        return switch (value) {
            case ProgramFactor.Entity reference -> {
                var entity = caster(context).level().getEntity(reference.id());
                yield entity != null && org.academy.api.common.ability.electromaster.MagneticTargets.isMagnetic(entity);
            }
            case ProgramFactor.Vector point -> block(context, point.value()).map(target -> magneticBlock(target.state())).orElse(false);
            case ProgramFactor.Structure reference -> resolver(context).structureContents(reference.value())
                    .map(summary -> summary.matches(ProgramFactorSpatialNodes::magneticBlock, false)).orElse(false);
            default -> false;
        };
    }

    private static boolean magneticBlock(net.minecraft.world.level.block.state.BlockState state) {
        return org.academy.api.common.ability.electromaster.MagneticTargets.isMagnetic(state);
    }

    private static boolean chargeable(ProgramVmContext context, BlockTarget target) {
        var state = target.state();
        if (state.isAir()) return false;
        // Piston bases accept power but are neither signal sources nor conductors.
        if (state.isSignalSource() || state.getBlock() instanceof PistonBaseBlock) return true;
        var level = caster(context).level();
        return state.isRedstoneConductor(level, target.pos())
                || org.academy.internal.common.util.EnergyChargeHelper.hasBlockEnergyStorage(level, target.pos());
    }

    private static ProgramFactor entityMetric(ProgramVmContext context, Entity entity, String kind) {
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
        var level = caster(context).level();
        return switch (kind) {
            case "registry_name" -> new ProgramFactor.Text(BuiltInRegistries.BLOCK.getKey(target.state().getBlock()).toString());
            case "hardness" -> new ProgramFactor.Numeric(hardness(caster(context), target));
            case "explosion_resistance" -> new ProgramFactor.Numeric(target.state().getBlock() instanceof DarkmatterConfigurableBlock
                    ? DarkmatterConfigurableBlock.profile(level, target.pos()).explosionResistance()
                    : target.state().getBlock().getExplosionResistance());
            case "redstone" -> new ProgramFactor.Numeric(level.getBestNeighborSignal(target.pos()));
            case "energy" -> org.academy.internal.common.util.EnergyChargeHelper.blockEnergyFraction(level, target.pos())
                    .stream().mapToObj(ratio -> (ProgramFactor) new ProgramFactor.Numeric(ratio)).findFirst().orElse(ProgramFactor.Empty.INSTANCE);
            default -> {
                var id = kind.startsWith("#") ? Identifier.tryParse(kind.substring(1)) : null;
                yield id == null ? ProgramFactor.Empty.INSTANCE : new ProgramFactor.Logical(target.state().is(TagKey.create(Registries.BLOCK, id)));
            }
        };
    }

    private static float hardness(ServerPlayer player, BlockTarget target) {
        return target.state().getDestroySpeed(player.level(), target.pos());
    }

    private static ProgramFactor parseTarget(ProgramVmContext context, String kind, String text) {
        try {
            return switch (kind) {
                case "entity" -> new ProgramFactor.Entity(java.util.UUID.fromString(text));
                case "structure" -> {
                    var parts = text.split("\\|", -1);
                    if (parts.length != 5) yield ProgramFactor.Empty.INSTANCE;
                    var ref = new org.academy.api.common.structure.StructureRef(java.util.UUID.fromString(parts[0]),
                            Identifier.parse(parts[1]), Identifier.parse(parts[2]), Long.parseLong(parts[3]));
                    var activation = new ProgramStructureReference(ref, java.util.UUID.fromString(parts[4]));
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
        intervals.sort(java.util.Comparator.comparingInt(Interval::start));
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

    private static Optional<BlockTarget> block(ProgramVmContext context, ProgramVector vector) {
        var player = caster(context);
        var local = new Vec3(vector.x(), vector.y(), vector.z());
        if (!ProgramReach.query(player).contains(local)) return Optional.empty();
        var pos = BlockPos.containing(local);
        if (player.level().isOutsideBuildHeight(pos) || !player.level().hasChunkAt(pos)) return Optional.empty();
        return Optional.of(new BlockTarget(pos, player.level().getBlockState(pos)));
    }

    private static ProgramWorldPosition position(ProgramVmContext context, ProgramInputView inputs) {
        var vector = vector(inputs, "position");
        return new ProgramWorldPosition(caster(context).level().dimension().identifier(), vector.x(), vector.y(), vector.z());
    }

    static double queryRadius(ProgramInputView inputs, double limit) {
        return Math.min(requestedRadius(inputs, limit), limit);
    }

    private static double requestedRadius(ProgramInputView inputs, double fallback) {
        var radius = inputs.first("radius").map(value -> ((Number) value.value()).doubleValue()).orElse(fallback);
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

    private static Entity entity(ProgramVmContext context, ProgramInputView inputs, String port) {
        var value = inputs.requireCompatible(port, FACTOR).value();
        return value instanceof ProgramFactor.Entity ref ? caster(context).level().getEntity(ref.id()) : null;
    }

    private static ProgramNodeStep value(ProgramFactor value) {
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FACTOR, value)));
    }

    private static ProgramNodeStep collection(List<ProgramFactor> values) {
        return ProgramNodeStep.data(Map.of("value", new ProgramValue<>(FACTOR_COLLECTION, new ProgramFactor.Collection(values))));
    }

    private record BlockTarget(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {}
    public record BoxConfiguration(String kind, boolean includeAir) {
        private static final Codec<BoxConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.validate(kind -> switch (kind) {
                    case "entity", "block", "air", "structure" -> DataResult.success(kind);
                    default -> DataResult.error(() -> "Unknown box target kind");
                }).fieldOf("kind").forGetter(BoxConfiguration::kind),
                Codec.BOOL.optionalFieldOf("include_air", false).forGetter(BoxConfiguration::includeAir)
        ).apply(instance, BoxConfiguration::new));

        public BoxConfiguration {
            if (kind.equals("air")) {
                kind = "block";
                includeAir = true;
            }
        }
    }
    private record NearbyBlock(BlockPos pos, double distanceSquared) {}
    private record MeasuredEntity(ProgramFactor.Entity reference, double data) {}
}
