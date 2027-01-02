package org.academy.api.common.ability.program;

import net.minecraft.world.entity.Entity;
import org.academy.api.common.structure.StructureBlockSummary;
import org.academy.api.common.structure.StructureDynamics;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Predicate;

public interface ForwardingProgramTargetResolver extends ProgramTargetResolver {
    ProgramTargetResolver targetResolver();

    @Override
    default Object caster() {
        return targetResolver().caster();
    }

    @Override
    default Optional<Object> lookTarget() {
        return targetResolver().lookTarget();
    }

    @Override
    default Optional<ProgramBlockPosition> lookBlockTarget() {
        return targetResolver().lookBlockTarget();
    }

    @Override
    default Optional<ProgramStructureReference> lookStructureTarget() {
        return targetResolver().lookStructureTarget();
    }

    @Override
    default List<ProgramStructureReference> structuresAround(ProgramWorldPosition center, double radius) {
        return targetResolver().structuresAround(center, radius);
    }

    @Override
    default List<ProgramStructureReference> structuresAround(ProgramWorldPosition center, double radius,
                                                             Predicate<ProgramStructureReference> accepts) {
        return targetResolver().structuresAround(center, radius, accepts);
    }

    @Override
    default OptionalDouble structureDistanceTo(ProgramStructureReference reference, ProgramWorldPosition point) {
        return targetResolver().structureDistanceTo(reference, point);
    }

    @Override
    default boolean isStructureValid(ProgramStructureReference reference) {
        return targetResolver().isStructureValid(reference);
    }

    @Override
    default Optional<StructureBlockSummary> structureContents(ProgramStructureReference reference) {
        return targetResolver().structureContents(reference);
    }

    @Override
    default Optional<ProgramStructureSource> structureSource(ProgramStructureReference reference) {
        return targetResolver().structureSource(reference);
    }

    @Override
    default Optional<StructureDynamics.State> structureMotion(ProgramStructureReference reference) {
        return targetResolver().structureMotion(reference);
    }

    @Override
    default Optional<ProgramWorldPosition> positionOf(@Nullable Object entity) {
        return targetResolver().positionOf(entity);
    }

    @Override
    default Optional<ProgramWorldPosition> positionOf(@Nullable Object entity, ProgramEntityPositionAnchor anchor) {
        return targetResolver().positionOf(entity, anchor);
    }

    @Override
    default Optional<ProgramDirection> lookDirectionOf(@Nullable Object entity) {
        return targetResolver().lookDirectionOf(entity);
    }

    @Override
    default Optional<ProgramVector> motionOf(Object entity) {
        return targetResolver().motionOf(entity);
    }

    @Override
    default Optional<ProgramDirection> movementDirectionOf(Object entity) {
        return targetResolver().movementDirectionOf(entity);
    }

    @Override
    default OptionalDouble heightOf(Object entity) {
        return targetResolver().heightOf(entity);
    }

    @Override
    default List<?> entitiesAround(ProgramWorldPosition center, double radius) {
        return targetResolver().entitiesAround(center, radius);
    }

    @Override
    default List<?> entitiesAround(ProgramWorldPosition center, double radius,
                                   Predicate<Entity> accepts) {
        return targetResolver().entitiesAround(center, radius, accepts);
    }

    @Override
    default Optional<ProgramBlockPosition> raycastBlock(ProgramWorldPosition origin, ProgramDirection direction, double range) {
        return targetResolver().raycastBlock(origin, direction, range);
    }

    @Override
    default Optional<Object> raycastEntity(ProgramWorldPosition origin, ProgramDirection direction, double range) {
        return targetResolver().raycastEntity(origin, direction, range);
    }

    @Override
    default Optional<ProgramDirection> blockNormalFromView(Object entity, double range) {
        return targetResolver().blockNormalFromView(entity, range);
    }

    @Override
    default Optional<ProgramDirection> raycastBlockNormal(ProgramWorldPosition origin, ProgramDirection direction, double range) {
        return targetResolver().raycastBlockNormal(origin, direction, range);
    }
}
