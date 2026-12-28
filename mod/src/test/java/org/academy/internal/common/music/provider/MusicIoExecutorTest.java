package org.academy.internal.common.music.provider;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicIoExecutorTest {
    @Test
    void searchAndCacheDownloadsProgressWhileBothAudioLoadersWaitForCaches() throws Exception {
        var audioLoaders = Executors.newFixedThreadPool(2);
        var downloadsStarted = new CountDownLatch(2);
        var releaseDownloads = new CountDownLatch(1);
        try {
            var loads = Stream.of("first", "second").map(track ->
                    CompletableFuture.supplyAsync(() -> CompletableFuture.supplyAsync(() -> {
                        downloadsStarted.countDown();
                        try {
                            releaseDownloads.await();
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new RuntimeException(exception);
                        }
                        return track;
                    }, MusicIoExecutor.executor()).join(), audioLoaders)
            ).toList();

            assertTrue(downloadsStarted.await(3, TimeUnit.SECONDS), "Nested cache downloads must start");
            var search = CompletableFuture.supplyAsync(() -> "search results", MusicIoExecutor.executor());
            assertEquals("search results", search.get(3, TimeUnit.SECONDS));

            releaseDownloads.countDown();
            assertEquals("first", loads.get(0).get(3, TimeUnit.SECONDS));
            assertEquals("second", loads.get(1).get(3, TimeUnit.SECONDS));
        } finally {
            releaseDownloads.countDown();
            audioLoaders.shutdownNow();
        }
    }
}
