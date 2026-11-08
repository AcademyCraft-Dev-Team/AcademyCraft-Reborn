package org.academy.internal.server.effect;

/** Tracks one hit, so a later unrelated death cannot turn a rejected preparation into a cut. */
final class CutDeathConfirmation {
    private State state = State.PREPARED;

    boolean complete(boolean damageApplied, boolean acceptedDeath, float health) {
        if (state != State.PREPARED) return false;
        var confirmed = damageApplied && confirmedDeath(acceptedDeath, health);
        state = confirmed ? State.AWAITING_CONFIRMATION : State.CANCELLED;
        return confirmed;
    }

    State settle(boolean acceptedDeath, float health, boolean expired) {
        if (state == State.AWAITING_CONFIRMATION) {
            state = !expired && confirmedDeath(acceptedDeath, health) ? State.COMMITTED : State.CANCELLED;
        } else if (state == State.PREPARED && expired) {
            state = State.CANCELLED;
        }
        return state;
    }

    void cancel() {
        if (state != State.COMMITTED) state = State.CANCELLED;
    }

    State state() {
        return state;
    }

    private static boolean confirmedDeath(boolean acceptedDeath, float health) {
        return acceptedDeath && Float.isFinite(health) && health <= 0.0f;
    }

    enum State {
        PREPARED,
        AWAITING_CONFIRMATION,
        COMMITTED,
        CANCELLED
    }
}
