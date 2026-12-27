package org.academy.api.common.ability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DevConditionTest {
    @Test
    void dependencyConditionAcceptsALearnedDependency() {
        assertTrue(DevCondition.DependencyCondition.isSatisfied(
                "academy:test_construction_shaping",
                "academy:test_construction_shaping"::equals
        ));
    }

    @Test
    void dependencyConditionRejectsAnUnlearnedDependency() {
        assertFalse(DevCondition.DependencyCondition.isSatisfied(
                "academy:test_construction_shaping",
                unused -> false
        ));
    }

    @Test
    void legacyConditionWithoutAnIdRemainsNonBlocking() {
        assertTrue(DevCondition.DependencyCondition.isSatisfied("", unused -> false));
    }
}
