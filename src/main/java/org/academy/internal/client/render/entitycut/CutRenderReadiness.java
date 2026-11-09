package org.academy.internal.client.render.entitycut;

/** A replacement may hide the corpse only after every material in both halves has drawn. */
final class CutRenderReadiness {
    private final boolean[] submitted;
    private int remaining;
    private boolean failed;

    CutRenderReadiness(int groups) {
        if (groups < 1) throw new IllegalArgumentException("Empty replacement");
        submitted = new boolean[groups];
        remaining = groups;
    }

    void submitted(int group) {
        if (!submitted[group]) {
            submitted[group] = true;
            remaining--;
        }
    }

    void fail() { failed = true; }
    boolean failed() { return failed; }
    boolean ready() { return !failed && remaining == 0; }
}
