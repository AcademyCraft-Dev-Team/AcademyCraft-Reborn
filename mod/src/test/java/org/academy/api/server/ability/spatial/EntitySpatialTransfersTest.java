package org.academy.api.server.ability.spatial;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class EntitySpatialTransfersTest {
    @Test
    void rejectsNonFiniteCoordinatesBeforeTheyReachChunkLoading() {
        var dimension = ResourceKey.create(Registries.DIMENSION, ResourceLocation.withDefaultNamespace("overworld"));
        assertThrows(IllegalArgumentException.class,
                () -> new EntitySpatialTransfers.Address(dimension, new Vec3(Double.NaN, 64, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> new EntitySpatialTransfers.Address(dimension, new Vec3(0, Double.POSITIVE_INFINITY, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> new EntitySpatialTransfers.Address(dimension, new Vec3(0, 64, Double.NEGATIVE_INFINITY)));
    }
}
