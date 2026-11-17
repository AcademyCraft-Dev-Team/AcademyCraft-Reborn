package org.academy.internal.common.ability.accelerator.reflection.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorProjectileCollisionPolicyTest {
    @Test
    void blocksOwnerfulHitsAgainstOwnerlessSameTypePeersWithoutAnIdentityProfile() {
        assertTrue(VectorProjectileCollisionPolicy.blocksOwnerlessPeerCollision(
                true, true, false));

        assertFalse(VectorProjectileCollisionPolicy.blocksOwnerlessPeerCollision(
                false, true, false));
        assertFalse(VectorProjectileCollisionPolicy.blocksOwnerlessPeerCollision(
                true, false, false));
        assertFalse(VectorProjectileCollisionPolicy.blocksOwnerlessPeerCollision(
                true, true, true));
        assertFalse(VectorProjectileCollisionPolicy.blocksOwnerlessPeerCollision(
                true, false, true));
    }
}
