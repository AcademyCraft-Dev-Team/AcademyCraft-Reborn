package org.academy.internal.common.ability.mentalout.control;

import org.academy.api.common.entitycontrol.ControlCapability;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SubjectBindingIndexTest {
    @Test
    void hooksOnlySeeTheRequestedSubjectAndSnapshotsSurviveReentrantChanges() {
        var index = new SubjectBindingIndex<String>();
        var subject = UUID.randomUUID();
        var other = UUID.randomUUID();
        index.put(subject, ControlCapability.PATH_CONTROL, "walk");
        index.put(subject, ControlCapability.VIEW_CONTROL, "look");
        index.put(other, ControlCapability.PATH_CONTROL, "other");
        var previous = index.forSubject(subject);
        var untouched = index.forSubject(other);
        var full = index.snapshot();

        assertSame(previous, index.forSubject(subject));
        assertSame(full, index.snapshot());
        assertTrue(index.forSubject(UUID.randomUUID()).isEmpty());
        assertEquals(2, previous.size());
        assertTrue(previous.containsAll(List.of("walk", "look")));

        index.remove(subject, ControlCapability.PATH_CONTROL);
        assertEquals(List.of("look"), index.forSubject(subject));
        assertSame(untouched, index.forSubject(other));
        assertEquals(2, previous.size());
        assertEquals(3, full.size());
        assertEquals(2, index.snapshot().size());
        assertEquals(List.of("look"), index.removeSubject(subject));
        assertNull(index.get(subject, ControlCapability.VIEW_CONTROL));
        assertEquals(List.of("other"), index.snapshot());
        index.clear();
        assertTrue(index.isEmpty());
        assertTrue(index.snapshot().isEmpty());
    }
}
