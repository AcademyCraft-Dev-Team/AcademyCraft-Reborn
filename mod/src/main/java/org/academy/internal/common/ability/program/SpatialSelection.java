package org.academy.internal.common.ability.program;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.compile.CompiledProgram;
import org.academy.api.common.ability.program.compile.CompiledProgram.CompiledNode;
import org.academy.internal.common.ability.program.ProgramFactorSpatialNodes.BlockTarget;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog.EntityKind;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

final class SpatialSelection implements Predicate<Entity> {
    private Class<? extends Entity> entityClass = Entity.class;
    private Predicate<Entity> entities = entity -> true;
    private Predicate<BlockTarget> blocks = block -> true;
    private Predicate<ProgramStructureReference> structures = structure -> true;
    private boolean filteredBlocks;
    private final List<Predicate<BlockState>> palette = new ArrayList<>();
    final int branch;

    SpatialSelection(int branch) {
        this.branch = branch;
    }

    static SpatialSelection forQuery(ProgramVmContext context) {
        return context.selection != null ? context.selection : new SpatialSelection(context.nodeId());
    }

    void type(String name) {
        if (name.isEmpty()) return;
        if (name.contains(":")) {
            var id = ResourceLocation.parse(name);
            if (name.equals("minecraft:player")) narrow(Player.class);
            if (name.equals("minecraft:item")) narrow(ItemEntity.class);
            if (name.equals("minecraft:experience_orb")) narrow(ExperienceOrb.class);
            entity(e -> id.equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType())));
        } else {
            var kind = EntityKind.byName(name);
            narrow(switch (kind) {
                case PLAYER -> Player.class;
                case LIVING -> LivingEntity.class;
                case MOB, FRIENDLY -> Mob.class;
                case ANIMAL -> Animal.class;
                case PROJECTILE -> Projectile.class;
                case ITEM -> ItemEntity.class;
                default -> Entity.class;
            });
            entity(e -> CommonProgramExecutors.matchesEntityKind(e, kind));
        }
    }

    void narrow(Class<? extends Entity> type) {
        if (entityClass.isAssignableFrom(type)) entityClass = type;
    }

    Class<? extends Entity> entityClass() {
        return entityClass;
    }

    static List<? extends Entity> local(ServerPlayer actor, AABB box, Predicate<Entity> selection, Predicate<Entity> accepts) {
        if (selection instanceof SpatialSelection query && query.entityClass != Entity.class) {
            if (query.entityClass == Player.class) {
                return actor.serverLevel().players().stream().filter(e -> e != actor && box.intersects(e.getBoundingBox())
                        && selection.test(e) && accepts.test(e)).toList();
            }
            return actor.serverLevel().getEntitiesOfClass(query.entityClass, box,
                    e -> e != actor && selection.test(e) && accepts.test(e));
        }
        return actor.serverLevel().getEntities(actor, box, selection.and(accepts));
    }

    void entity(Predicate<Entity> condition) {
        entities = entities.and(condition);
    }

    void block(Predicate<BlockTarget> condition) {
        filteredBlocks = true;
        blocks = blocks.and(condition);
    }

    void state(Predicate<BlockState> condition) {
        palette.add(condition);
        block(target -> condition.test(target.state()));
    }

    boolean mayMatch(LevelChunkSection section) {
        for (var condition : palette) {
            if (!section.maybeHas(condition)) return false;
        }
        return true;
    }

    void structure(Predicate<ProgramStructureReference> condition) {
        structures = structures.and(condition);
    }

    @Override
    public boolean test(Entity entity) {
        return entities.test(entity);
    }

    boolean accepts(BlockTarget block) {
        return blocks.test(block);
    }

    boolean filtersBlocks() {
        return filteredBlocks;
    }

    boolean accepts(ProgramStructureReference structure) {
        return structures.test(structure);
    }

    record Chain(CompiledNode query, String output, List<CompiledNode> filters) {}

    static Optional<Chain> chain(CompiledProgram program, CompiledNode end) {
        var node = end;
        var filters = new ArrayList<CompiledNode>();
        String domain = "";
        String output = "";
        while (node.typeId().getNamespace().equals("academy")) {
            var path = ProgramFactorCatalog.source(node.typeId()).getPath();
            if (path.equals("program/core/query/phase_origin") && output.equals("targets")
                    && (domain.isEmpty() || domain.equals("entity"))) {
                return Optional.of(new Chain(node, output, filters.reversed()));
            }
            if (path.equals("program/core/query/factor_nearby") || path.equals("program/core/query/factor_box_targets")
                    || path.equals("program/core/query/crosshair_region") && output.equals("region_targets")) {
                if (filters.isEmpty() || !(node.configuration() instanceof ProgramFactorSpatialNodes.BoxConfiguration config)
                        || !domain.isEmpty() && !domain.equals(config.kind())) break;
                return Optional.of(new Chain(node, output, filters.reversed()));
            }
            var kind = switch (path) {
                case "program/core/filter/factor_entity_type", "program/core/filter/factor_health",
                     "program/core/filter/factor_max_health", "program/core/filter/hostile_factor",
                     "program/core/filter/entity/alive", "program/core/filter/entity/exact",
                     "program/core/filter/entity/allied_to", "program/core/filter/entity/hostile_to",
                     "program/core/filter/entity/last_damaged_by", "program/core/filter/factor_spatial_immunity" -> "entity";
                case "program/core/filter/factor_block_hardness", "program/core/filter/factor_block_tag",
                     "program/core/filter/block/exact", "program/core/filter/chargeable_factor" -> "block";
                case "program/core/filter/structure/source", "program/core/filter/structure/valid",
                     "program/core/filter/structure/blocks" -> "structure";
                case "program/core/filter/factor_distance" -> domain;
                default -> null;
            };
            if (kind == null || !domain.isEmpty() && !domain.equals(kind)) break;
            domain = kind;
            var port = node.schema().inputs().stream().filter(input -> input.type().equals(ProgramValueTypes.FACTOR_COLLECTION))
                    .findFirst().orElse(null);
            if (port == null) break;
            var sources = program.inputs(node.id(), port.name());
            if (sources.size() != 1 || filters.size() >= program.nodes().size()) break;
            filters.add(node);
            output = sources.getFirst().port();
            node = program.nodes().get(sources.getFirst().nodeId());
        }
        return Optional.empty();
    }
}
