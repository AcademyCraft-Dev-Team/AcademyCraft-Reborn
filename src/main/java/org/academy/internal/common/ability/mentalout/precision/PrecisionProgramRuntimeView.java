package org.academy.internal.common.ability.mentalout.precision;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.academy.api.server.team.TeamRelations;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.ability.program.ProgramProjectionIndex;
import org.academy.internal.common.ability.program.ProgramReach;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Restricted world view exposed to native Precision Operation query nodes.
 */
interface PrecisionProgramRuntimeView {
    Object caster();

    List<?> nearbyLiving(double range);

    List<?> nearbyEntities(double range);

    List<?> nearbyItems(double range);

    List<?> nearbyProjectiles(double range);

    boolean alive(Object value);

    double distanceSqr(Object value);

    boolean withinDistance(Object value, double range);

    boolean ally(Object value);

    boolean typeMatches(int type, Object value);

    double healthPercent(Object value);

    double sortableHealthPercent(Object value);

    boolean hasTarget(Object value);

    boolean hasStatusEffect(Object value);

    boolean visibleFrom(Object observer, Object value);

    String stableKey(Object value);

    int randomIndex(int bound);

    static PrecisionProgramRuntimeView server(ServerPlayer player) {
        return new ServerView(player);
    }

    final class ServerView implements PrecisionProgramRuntimeView {
        private final ServerPlayer player;

        private ServerView(ServerPlayer player) {
            this.player = player;
        }

        @Override
        public Object caster() {
            return player;
        }

        @Override
        public List<?> nearbyLiving(double range) {
            return queryEntities(LivingEntity.class, requireRange(range));
        }

        @Override
        public List<?> nearbyEntities(double range) {
            return queryEntities(Entity.class, requireRange(range));
        }

        private <T extends Entity> List<Entity> queryEntities(Class<T> type, double range) {
            var area = queryArea();
            if (!ProgramSpacePolicy.canProject(player)) {
                return entitySet(area.entities(player, type, range,
                        entity -> entity.isAlive() && !entity.isRemoved() && !PvpSetting.shouldPrevent(player, entity)));
            }
            var level = player.level();
            var origin = player.position();
            var localRadius = Math.min(range, Math.max(128.0, area.maximumRadius()));
            var localSq = localRadius * localRadius;
            var results = new ArrayList<Entity>(level.getEntitiesOfClass(type,
                    new AABB(origin, origin).inflate(localRadius),
                    entity -> entity != player && entity.isAlive() && !entity.isRemoved()
                            && !entity.isSpectator()
                            && !PvpSetting.shouldPrevent(player, entity)
                            && origin.distanceToSqr(entity.position()) <= localSq
                            && (area.contains(entity.position())
                                    || ProgramProjection.loaded(level, entity.blockPosition()) != null
                                            && level.mayInteract(player, entity.blockPosition()))));
            if (range > localRadius) {
                ProgramProjectionIndex.distant(
                        player, level, origin, localRadius, range, entity -> {
                            if (type.isInstance(entity) && entity != player && entity.isAlive() && !entity.isRemoved()
                                    && !entity.isSpectator()
                                    && !PvpSetting.shouldPrevent(player, entity)
                                    && ProgramProjection.loaded(level, entity.blockPosition()) != null
                                    && level.mayInteract(player, entity.blockPosition())) {
                                results.add(entity);
                            }
                            return results.size() < ProgramFactor.Collection.MAX_MEMBERS * 4;
                        });
            }
            return entitySet(results);
        }

        @Override
        public List<?> nearbyItems(double range) {
            return nearbyEntities(range).stream().filter(ItemEntity.class::isInstance).toList();
        }

        @Override
        public List<?> nearbyProjectiles(double range) {
            return nearbyEntities(range).stream().filter(Projectile.class::isInstance).toList();
        }

        @Override
        public boolean alive(Object value) {
            return value instanceof Entity entity && entity.isAlive() && !entity.isRemoved();
        }

        @Override
        public double distanceSqr(Object value) {
            return value instanceof Entity entity ? entity.distanceToSqr(player)
                    : Double.POSITIVE_INFINITY;
        }

        @Override
        public boolean withinDistance(Object value, double range) {
            var limit = requireRange(range);
            if (!(value instanceof Entity entity) || entity.level() != player.level()) return false;
            if (ProgramSpacePolicy.canProject(player)) {
                var pos = entity.blockPosition();
                return entity.position().distanceToSqr(player.position()) <= limit * limit
                        && ProgramProjection.loaded(player.level(), pos) != null
                        && player.level().mayInteract(player, pos);
            }
            return queryArea().contains(entity.position(), limit);
        }

        @Override
        public boolean ally(Object value) {
            return value == player || value instanceof Entity entity && (TeamRelations.areAllied(player, entity)
                    || entity instanceof LivingEntity living
                    && FriendlyFireSetting.shouldPrevent(player, living));
        }

        @Override
        public boolean typeMatches(int type, Object value) {
            if (!(value instanceof Entity entity)) return false;
            return switch (type) {
                case 0 -> entity instanceof Monster;
                case 1 -> entity instanceof Animal;
                case 2 -> entity instanceof ServerPlayer;
                case 3 -> entity instanceof LivingEntity living
                        && MentalControlRuntime.isBossCost(living);
                case 4 -> entity instanceof Projectile;
                case 5 -> !(entity instanceof LivingEntity);
                case 6 -> entity instanceof LivingEntity;
                case 7 -> entity instanceof ItemEntity;
                default -> false;
            };
        }

        @Override
        public double healthPercent(Object value) {
            return value instanceof LivingEntity living && living.getMaxHealth() > 0.0f
                    ? living.getHealth() / living.getMaxHealth() * 100.0
                    : Double.NaN;
        }

        @Override
        public double sortableHealthPercent(Object value) {
            if (!(value instanceof LivingEntity living)) return Double.NaN;
            return living.getMaxHealth() <= 0.0f
                    ? 0.0
                    : living.getHealth() / living.getMaxHealth() * 100.0;
        }

        @Override
        public boolean hasTarget(Object value) {
            return value instanceof LivingEntity living && effectiveTarget(living) != null;
        }

        @Override
        public boolean hasStatusEffect(Object value) {
            return value instanceof LivingEntity living && !living.getActiveEffects().isEmpty();
        }

        @Override
        public boolean visibleFrom(Object observer, Object value) {
            return observer instanceof LivingEntity living && value instanceof Entity entity
                    && living.level() == entity.level() && living.hasLineOfSight(entity);
        }

        @Override
        public String stableKey(Object value) {
            return value instanceof Entity entity ? entity.getUUID().toString() : String.valueOf(value);
        }

        @Override
        public int randomIndex(int bound) {
            return player.getRandom().nextInt(bound);
        }

        private ProgramReach.Area queryArea() {
            return ProgramReach.query(player,
                    PrecisionProgramNodeCatalog.MENTALOUT).resolve();
        }

        private static double requireRange(double range) {
            if (!Double.isFinite(range) || range < 0.0) {
                throw new IllegalArgumentException("Precision query range is outside the allowed limit");
            }
            return range;
        }

        private static List<Entity> entitySet(List<? extends Entity> entities) {
            return List.copyOf(new LinkedHashSet<>(entities));
        }

        private static @Nullable LivingEntity effectiveTarget(LivingEntity entity) {
            if (entity instanceof Mob mob) {
                var forced = MentalControlRuntime.getForcedTarget(mob);
                return forced != null ? forced : mob.getTarget();
            }
            return null;
        }
    }
}
