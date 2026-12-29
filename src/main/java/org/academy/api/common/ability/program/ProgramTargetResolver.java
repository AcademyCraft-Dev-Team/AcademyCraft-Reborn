package org.academy.api.common.ability.program;

import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureBlockSummary;
import org.academy.api.common.structure.StructureDynamics;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Predicate;

/**
 * Read-only world queries used by common target-selection nodes.
 * Ability runtimes may expose a restricted implementation through their execution environment.
 */
public interface ProgramTargetResolver {
    default Object caster() {
        throw new IllegalStateException("This target resolver does not expose a caster");
    }

    default Optional<Object> lookTarget() {
        return Optional.empty();
    }

    default Optional<ProgramBlockPosition> lookBlockTarget() {
        return Optional.empty();
    }

    /** Selects a whole structure; no implicit conversion to host blocks or ordinary entities. */
    default Optional<ProgramStructureReference> lookStructureTarget() {
        return Optional.empty();
    }

    /** Nearest-first, bounded whole structures. Selection does not acquire a control lease. */
    default List<ProgramStructureReference> structuresAround(ProgramWorldPosition center, double radius) {
        return List.of();
    }

    default List<ProgramStructureReference> structuresAround(ProgramWorldPosition center, double radius,
                                                            Predicate<ProgramStructureReference> accepts) {
        return structuresAround(center, radius).stream().filter(accepts).toList();
    }

    /** Fresh distance to collision geometry; unloaded, stale and out-of-range targets are absent. */
    default OptionalDouble structureDistanceTo(ProgramStructureReference reference, ProgramWorldPosition point) {
        return OptionalDouble.empty();
    }

    default boolean isStructureValid(ProgramStructureReference reference) { return false; }

    /** Complete bounded contents only; missing data must never satisfy an ALL filter. */
    default Optional<StructureBlockSummary> structureContents(ProgramStructureReference reference) {
        return Optional.empty();
    }

    /** Absent means unknown/unavailable; known unmarked is represented inside the value. */
    default Optional<ProgramStructureSource> structureSource(ProgramStructureReference reference) { return Optional.empty(); }

    /** Solver units: blocks/second and radians/second. Never activates an unloaded structure. */
    default Optional<StructureDynamics.State> structureMotion(
            ProgramStructureReference reference) {
        return Optional.empty();
    }

    Optional<ProgramWorldPosition> positionOf(Object entityReference);

    default Optional<ProgramWorldPosition> positionOf(
            Object entityReference,
            ProgramEntityPositionAnchor anchor
    ) {
        var feet = positionOf(entityReference);
        if (feet.isEmpty() || !(entityReference instanceof Entity entity)) return feet;
        return switch (anchor) {
            case FEET -> feet;
            case CENTER, EYES -> {
                var position = anchor == ProgramEntityPositionAnchor.CENTER
                        ? entity.getBoundingBox().getCenter() : entity.getEyePosition();
                yield Optional.of(new ProgramWorldPosition(
                        feet.get().dimension(), position.x, position.y, position.z));
            }
        };
    }

    Optional<ProgramDirection> lookDirectionOf(Object entityReference);

    default Optional<ProgramVector> motionOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity)) return Optional.empty();
        var movement = entity.getDeltaMovement();
        if (!Double.isFinite(movement.x)
                || !Double.isFinite(movement.y)
                || !Double.isFinite(movement.z)) {
            return Optional.empty();
        }
        return Optional.of(new ProgramVector(movement.x, movement.y, movement.z));
    }

    default Optional<ProgramDirection> movementDirectionOf(Object entityReference) {
        return motionOf(entityReference)
                .filter(motion -> motion.lengthSquared() >= 1.0e-12)
                .map(ProgramVector::direction);
    }

    default OptionalDouble heightOf(Object entityReference) {
        if (!(entityReference instanceof Entity entity)) return OptionalDouble.empty();
        var height = entity.getBbHeight();
        return Float.isFinite(height) && height >= 0.0f
                ? OptionalDouble.of(height) : OptionalDouble.empty();
    }

    List<?> entitiesAround(ProgramWorldPosition center, double radius);

    default List<?> entitiesAround(ProgramWorldPosition center, double radius, Predicate<Entity> accepts) {
        return entitiesAround(center, radius).stream().filter(Entity.class::isInstance)
                .map(Entity.class::cast).filter(accepts).toList();
    }

    Optional<ProgramBlockPosition> raycastBlock(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    );

    default Optional<ProgramDirection> blockNormalFromView(
            Object entityReference,
            double maximumDistance
    ) {
        return Optional.empty();
    }

    default Optional<ProgramDirection> raycastBlockNormal(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        return Optional.empty();
    }

    default Optional<Object> raycastEntity(
            ProgramWorldPosition origin,
            ProgramDirection direction,
            double maximumDistance
    ) {
        return Optional.empty();
    }
}
