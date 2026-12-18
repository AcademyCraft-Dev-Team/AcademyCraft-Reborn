package org.academy.api.common.structure;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

public interface BlockStructure {
    Entity asEntity();

    default StructureRef reference() {
        var entity = asEntity();
        return new StructureRef(entity.getUUID(), entity.level().dimension().identifier(),
                StructureRef.LEGACY_ENTITY_BACKEND, 0L);
    }

    default StructurePose pose() {
        var snapshot = snapshot();
        return StructurePose.fromYawAroundPivot(position(), yawDegrees(),
                new Vec3(snapshot.pivotX(), 0.0, snapshot.pivotZ()));
    }

    default Vec3 velocityPerSecond() {
        return LegacyMotionUnits.velocityPerSecond(velocity());
    }

    BlockStructureSnapshot snapshot();

    double mass();

    Vec3 position();

    void setPosition(Vec3 position);

    Vec3 velocity();

    boolean gravityEnabled();

    void setGravityEnabled(boolean enabled);

    void setVelocity(Vec3 velocity);

    void addImpulse(Vec3 impulse);

    float yawDegrees();

    void setYawDegrees(float yawDegrees);

    void alignToGrid();

    void beginGravitySettlement();

    default BlockStructureRestoreResult restoreToGrid() {
        return restoreToGrid(BlockStructurePlacementPolicy.AIR_ONLY);
    }

    BlockStructureRestoreResult restoreToGrid(BlockStructurePlacementPolicy placementPolicy);

    default BlockStructureSettlementResult settleToGrid() {
        return settleToGrid(BlockStructurePlacementPolicy.AIR_ONLY);
    }

    BlockStructureSettlementResult settleToGrid(
            BlockStructurePlacementPolicy placementPolicy);
}
