package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProgramActionTransactionTest {
    @Test
    void validatesAndAppliesDeferredActionsInOrder() {
        var events = new ArrayList<String>();
        var transaction = new ProgramActionTransaction();
        transaction.stage(1, action(events, "one", false, false));
        transaction.stage(2, action(events, "two", true, false));

        var result = transaction.commit();

        assertFalse(result.successful());
        assertEquals(ProgramActionTransaction.Phase.VALIDATE, result.phase());
        assertEquals(2, result.nodeId());
        assertEquals(List.of(
                "validate-one", "apply-one", "validate-two", "undo-one"
        ), events);
    }

    @Test
    void compensatesAppliedActionsInReverseOrderWhenApplyFails() {
        var events = new ArrayList<String>();
        var transaction = new ProgramActionTransaction();
        transaction.stage(1, action(events, "one", false, false));
        transaction.stage(2, action(events, "two", false, false));
        transaction.stage(3, action(events, "three", false, true));

        var result = transaction.commit();

        assertFalse(result.successful());
        assertEquals(3, result.nodeId());
        assertEquals(List.of(
                "validate-one", "apply-one", "validate-two", "apply-two",
                "validate-three", "apply-three",
                "undo-two", "undo-one"
        ), events);
    }

    @Test
    void sequentialActionsSettleWhenStagedAndAbortInReverseOrder() {
        var events = new ArrayList<String>();
        var transaction = ProgramActionTransaction.sequential();

        transaction.stage(1, action(events, "one", false, false));
        assertEquals(List.of("validate-one", "apply-one"), events);
        transaction.stage(2, action(events, "two", false, false));
        assertEquals(List.of(
                "validate-one", "apply-one", "validate-two", "apply-two"
        ), events);

        assertTrue(transaction.abort().successful());
        assertEquals(List.of(
                "validate-one", "apply-one", "validate-two", "apply-two",
                "undo-two", "undo-one"
        ), events);
    }

    @Test
    void sequentialFailureRollsBackEarlierActionsImmediately() {
        var events = new ArrayList<String>();
        var transaction = ProgramActionTransaction.sequential();
        transaction.stage(1, action(events, "one", false, false));

        var failure = assertThrows(ProgramActionTransaction.SettlementException.class,
                () -> transaction.stage(2, action(events, "two", true, false)));

        assertEquals(2, failure.result().nodeId());
        assertEquals(List.of(
                "validate-one", "apply-one", "validate-two", "undo-one"
        ), events);
    }

    @Test
    void committedEffectsCanBeRolledBackOrReleased() {
        var rolledBackEvents = new ArrayList<String>();
        var rolledBack = new ProgramActionTransaction();
        rolledBack.stage(1, action(rolledBackEvents, "one", false, false));
        assertTrue(rolledBack.commit().successful());
        assertTrue(rolledBack.rollback().successful());
        assertEquals(List.of("validate-one", "apply-one", "undo-one"), rolledBackEvents);

        var releasedEvents = new ArrayList<String>();
        var released = new ProgramActionTransaction();
        released.stage(1, action(releasedEvents, "one", false, false));
        assertTrue(released.commit().successful());
        assertEquals(List.of("validate-one", "apply-one"), releasedEvents);
        released.release();
        assertEquals(ProgramActionTransaction.State.RELEASED, released.state());
        assertThrows(IllegalStateException.class, released::rollback);
        assertThrows(IllegalStateException.class, released::release);
        assertEquals(List.of("validate-one", "apply-one", "release-one"), releasedEvents);
    }

    @Test
    void sequentialEffectsPublishInOrderOnlyAfterReleaseEvenIfOneObserverFails() {
        var events = new ArrayList<String>();
        var transaction = ProgramActionTransaction.sequential();
        transaction.stage(1, () -> new ProgramActionTransaction.Undo() {
            @Override public void close() { fail("Released effects cannot roll back"); }

            @Override public void released() {
                assertEquals(ProgramActionTransaction.State.RELEASED, transaction.state());
                events.add("release-one");
                throw new IllegalStateException("observer failed");
            }
        });
        transaction.stage(2, action(events, "two", false, false));
        assertTrue(transaction.commit().successful());
        assertEquals(List.of("validate-two", "apply-two"), events);
        transaction.release();
        assertEquals(List.of("validate-two", "apply-two", "release-one", "release-two"), events);
    }

    private static ProgramActionTransaction.ProgramAction action(
            List<String> events,
            String name,
            boolean failValidation,
            boolean failApply
    ) {
        return new ProgramActionTransaction.ProgramAction() {
            @Override
            public void validate() {
                events.add("validate-" + name);
                if (failValidation) throw new IllegalStateException("validation failed");
            }

            @Override
            public ProgramActionTransaction.Undo apply() {
                events.add("apply-" + name);
                if (failApply) throw new IllegalStateException("apply failed");
                return new ProgramActionTransaction.Undo() {
                    @Override public void close() { events.add("undo-" + name); }
                    @Override public void released() { events.add("release-" + name); }
                };
            }
        };
    }
}
