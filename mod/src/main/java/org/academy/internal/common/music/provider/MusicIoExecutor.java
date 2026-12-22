package org.academy.internal.common.music.provider;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MusicIoExecutor {
    private static final ExecutorService EXECUTOR = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("academy-music-io-", 0).factory()
    );

    private MusicIoExecutor() {
    }

    public static ExecutorService executor() {
        return EXECUTOR;
    }
}
