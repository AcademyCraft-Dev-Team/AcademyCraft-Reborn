package org.academy.api.common.ability.darkmatter;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TargetAssignmentSnapshotTest {
    @Test
    void snapshotPreservesIdentityCountsAndRebuildsAfterOwnerOrTargetChanges() {
        var target = new Target("target");
        var equalButDistinct = new Target("target");
        var first = new Assignment("a", target);
        var second = new Assignment("a", target);
        var ally = new Assignment("b", target);
        var other = new Assignment("a", equalButDistinct);
        var another = new Target("another");
        var sources = List.of(first, second, ally, other, new Assignment("a", another), new Assignment("a", null));
        var snapshot = TargetAssignmentSnapshot.capture(sources, row -> row.owner.equals("a"), row -> row.target);
        assertEquals(2, snapshot.count(target));
        assertEquals(1, snapshot.count(equalButDistinct));
        assertEquals(1, snapshot.count(another));
        assertFalse(snapshot.contains(new Target("target")));
        first.owner = "b";
        second.target = equalButDistinct;
        var rebuilt = TargetAssignmentSnapshot.capture(sources, row -> row.owner.equals("a"), row -> row.target);
        assertEquals(2, snapshot.count(target));
        assertEquals(0, rebuilt.count(target));
        assertEquals(2, rebuilt.count(equalButDistinct));
    }

    private record Target(String name) {
    }

    private static final class Assignment {
        String owner;
        @Nullable Object target;

        Assignment(String owner, @Nullable Object target) {
            this.owner = owner;
            this.target = target;
        }
    }
}
