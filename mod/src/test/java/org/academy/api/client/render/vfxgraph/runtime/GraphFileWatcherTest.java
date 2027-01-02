package org.academy.api.client.render.vfxgraph.runtime;

import net.minecraft.resources.ResourceLocation;
import org.academy.VfxSeriesTestRegistration;
import org.academy.api.client.render.graph.model.Graph;
import org.academy.api.client.render.graph.model.GraphNode;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.serialize.JsonGraphCodec;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class GraphFileWatcherTest {
    @TempDir
    Path tempDir;

    private static void awaitChange(GraphFileWatcher watcher, List<String> changes, String expected)
            throws InterruptedException {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!changes.contains(expected) && System.nanoTime() < deadline) {
            watcher.pollOnce();
            if (!changes.contains(expected)) Thread.sleep(10);
        }
        assertTrue(changes.contains(expected), () -> "Missing " + expected + " in " + changes);
    }

    @BeforeEach
    void setUp() {
        VfxSeriesTestRegistration.install();
        var manager = VfxGraphManager.INSTANCE;
        manager.init();
        manager.clearEffects();
        manager.invalidateAll();
    }

    @AfterEach
    void tearDown() {
        VfxGraphManager.INSTANCE.close();
    }

    @Test
    void reloadFromFileLoadsAndRefreshesLiveEffect() throws Exception {
        var codec = new JsonGraphCodec(new SimpleNodeRegistry());
        var graph = new Graph("watched",
                List.of(
                        new GraphNode("spawn", "vfx.spawn_rate",
                                Map.of("rate", "10", "lifetime", "100", "shape", "point"), List.of(), 0f, 0f),
                        new GraphNode("out", "vfx.output_quad", Map.of(), List.of(), 0f, 0f)
                ),
                List.of(), List.of(), List.of("out"));
        var file = tempDir.resolve("demo.json");
        Files.writeString(file, codec.encode(graph).toString());

        var manager = VfxGraphManager.INSTANCE;
        manager.reloadFromFile(ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/demo"), file);
        var effect = manager.spawn(ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/demo"), new Vector3f());
        assertNotNull(effect);
        for (var i = 0; i < 3; i++) {
            manager.tick(0.1f);
        }
        assertEquals(3, effect.effect().buffer().count());

        // 磁盘变更 → reloadFromFile → 存活效果换图（rate=0）
        var reloaded = new Graph("watched",
                List.of(
                        new GraphNode("spawn", "vfx.spawn_rate",
                                Map.of("rate", "0", "lifetime", "100", "shape", "point"), List.of(), 0f, 0f),
                        new GraphNode("out", "vfx.output_quad", Map.of(), List.of(), 0f, 0f)
                ),
                List.of(), List.of(), List.of("out"));
        Files.writeString(file, codec.encode(reloaded).toString());
        manager.reloadFromFile(ResourceLocation.fromNamespaceAndPath("academy", "vfxgraph/demo"), file);
        manager.tick(0.1f);
        assertEquals(0, effect.effect().buffer().count());
    }

    @Test
    void unreadableFileDoesNotDiscardOtherChangesOnTheSameKey() throws Exception {
        var changes = new ArrayList<String>();
        try (var watcher = new GraphFileWatcher(tempDir, Runnable::run, (id, text) ->
                changes.add(id + "=" + text.orElse("deleted")))) {
            watcher.registerTree();
            Files.write(tempDir.resolve("broken.json"), new byte[]{(byte) 0xff});
            Files.writeString(tempDir.resolve("valid.json"), "good");
            awaitChange(watcher, changes, "academy:vfxgraph/valid=good");
            assertTrue(changes.stream().noneMatch(change -> change.contains("broken")));
            Files.writeString(tempDir.resolve("broken.json"), "recovered");
            awaitChange(watcher, changes, "academy:vfxgraph/broken=recovered");
        }
    }

    @Test
    void movingDirectoryWithdrawsOldDescendantsAndTracksNewPaths() throws Exception {
        var root = Files.createDirectory(tempDir.resolve("graphs"));
        var old = Files.createDirectories(root.resolve("old/nested"));
        Files.writeString(old.resolve("demo.json"), "initial");
        Files.writeString(old.resolve("demo.editor.json"), "ignore");
        Files.writeString(root.resolve("oldest.json"), "unrelated");
        var changes = new ArrayList<String>();
        try (var watcher = new GraphFileWatcher(root, Runnable::run, (id, text) ->
                changes.add(id + "=" + text.orElse("deleted")))) {
            watcher.registerTree();
            assertTrue(changes.isEmpty());
            var moved = Files.move(root.resolve("old"), root.resolve("new"));
            awaitChange(watcher, changes, "academy:vfxgraph/new/nested/demo=initial");
            awaitChange(watcher, changes, "academy:vfxgraph/old/nested/demo=deleted");
            Files.writeString(moved.resolve("nested/demo.json"), "edited");
            awaitChange(watcher, changes, "academy:vfxgraph/new/nested/demo=edited");
            Files.move(moved, tempDir.resolve("outside"));
            awaitChange(watcher, changes, "academy:vfxgraph/new/nested/demo=deleted");
            assertTrue(changes.stream().noneMatch(change -> change.contains("editor") || change.contains("oldest")));
        }
    }

    @Test
    void backgroundLoopConsumesTheTakenKeyAndPreservesSubdirectories() throws Exception {
        var changes = new LinkedBlockingQueue<String>();
        try (var watcher = new GraphFileWatcher(tempDir, Runnable::run, (id, text) ->
                changes.add(id + "=" + text.orElse("deleted")))) {
            watcher.registerTree();
            watcher.startLoop();
            var directory = Files.createDirectory(tempDir.resolve("sub"));
            Files.writeString(directory.resolve("demo.editor.json"), "ignore");
            var file = directory.resolve("demo.json");
            for (String value : List.of("first", "second", "deleted")) {
                if (value.equals("deleted")) Files.delete(file);
                else Files.writeString(file, value);
                var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                String change;
                do {
                    change = changes.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                    assertNotNull(change, value);
                    assertEquals("academy:vfxgraph/sub/demo", change.split("=")[0]);
                } while (!change.endsWith("=" + value));
            }
        }
    }
}
