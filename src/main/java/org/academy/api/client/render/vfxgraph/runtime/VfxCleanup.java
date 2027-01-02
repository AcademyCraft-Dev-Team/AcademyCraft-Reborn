package org.academy.api.client.render.vfxgraph.runtime;

import org.jspecify.annotations.Nullable;

public final class VfxCleanup {
    private @Nullable Throwable first;

    public void attempt(Runnable release) {
        try {
            release.run();
        } catch (RuntimeException | Error failure) {
            if (first == null) first = failure;
            else if (first != failure) first.addSuppressed(failure);
        }
    }

    public void finish() {
        if (first instanceof RuntimeException failure) throw failure;
        if (first instanceof Error failure) throw failure;
    }
}
