package org.academy.internal.common.music.provider;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 音乐网络与磁盘任务使用独立的虚拟线程，避免等待音频缓存的加载任务占满公共线程池。
 */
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
