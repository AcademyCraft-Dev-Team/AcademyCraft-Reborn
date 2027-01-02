package org.academy.api.client.render.vfxgraph.runtime;

import com.sun.nio.file.ExtendedWatchEventModifier;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.*;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

public final class GraphFileWatcher implements AutoCloseable {
    private static final Logger LOGGER = AcademyCraft.getLogger();

    private final Path root;
    private final WatchService watchService;
    private final Executor apply;
    private final BiConsumer<ResourceLocation, Optional<String>> changes;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        var t = new Thread(r, "AcademyVfxGraphWatcher");
        t.setDaemon(true);
        return t;
    });
    private final Map<Path, ResourceLocation> knownFiles = new LinkedHashMap<>();
    private final Map<WatchKey, Path> watchKeys = new ConcurrentHashMap<>();
    private boolean recursive;
    private volatile boolean closed;

    public GraphFileWatcher(Path root) throws IOException {
        this(root, action -> Minecraft.getInstance().execute(action), (id, text) -> {
            var manager = VfxGraphManager.INSTANCE;
            text.ifPresentOrElse(content -> manager.reloadFromContent(id, content), () -> manager.removeAsset(id));
        });
    }

    GraphFileWatcher(Path root, Executor apply, BiConsumer<ResourceLocation, Optional<String>> changes) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        this.apply = apply;
        this.changes = changes;
        this.watchService = root.getFileSystem().newWatchService();
    }

    public void registerTree() throws IOException {
        registerTree(root, false);
    }

    private void registerTree(Path dir, boolean load) throws IOException {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return;
        if (dir.equals(root) || !recursive) {
            var kinds = new WatchEvent.Kind<?>[]{
                    StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.ENTRY_DELETE
            };
            if (dir.equals(root)) {
                try {
                    watchKeys.put(dir.register(watchService, kinds, ExtendedWatchEventModifier.FILE_TREE), dir);
                    recursive = true;
                } catch (UnsupportedOperationException ignored) {
                    recursive = false;
                }
            }
            if (!recursive) watchKeys.put(dir.register(watchService, kinds), dir);
        }
        try (var stream = Files.list(dir)) {
            for (var child : stream.toList()) {
                if (load) refresh(child);
                else if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) registerTree(child, false);
                else trackFile(child, false);
            }
        }
    }

    public void pollOnce() {
        var key = watchService.poll();
        if (key != null) consume(key);
    }

    private void consume(WatchKey key) {
        try {
            var dir = watchKeys.get(key);
            if (dir == null) return;
            var files = new LinkedHashSet<Path>();
            for (var event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                    files.clear();
                    files.add(dir);
                    break;
                }
                files.add(dir.resolve((Path) event.context()));
            }
            for (var file : files) refresh(file);
        } finally {
            if (!key.reset()) {
                var invalid = watchKeys.remove(key);
                if (invalid != null && Files.notExists(invalid)) withdrawMissing(invalid);
            }
        }
    }

    private void refresh(Path path) {
        try {
            if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                withdrawMissing(path);
                registerTree(path, true);
            } else if (Files.notExists(path)) {
                withdrawMissing(path);
            } else {
                trackFile(path, true);
            }
        } catch (IOException | RuntimeException failure) {
            if (!closed) LOGGER.error("Unable to process VFX file change {}", path, failure);
        }
    }

    private void withdrawMissing(Path path) {
        watchKeys.forEach((key, directory) -> {
            if (directory.startsWith(path) && Files.notExists(directory) && watchKeys.remove(key, directory)) {
                key.cancel();
            }
        });
        var files = knownFiles.entrySet().iterator();
        while (files.hasNext()) {
            var entry = files.next();
            if (!entry.getKey().startsWith(path) || !Files.notExists(entry.getKey())) continue;
            var id = entry.getValue();
            files.remove();
            publish(id, Optional.empty());
        }
    }

    private void trackFile(Path file, boolean load) throws IOException {
        var name = root.relativize(file).toString().replace('\\', '/');
        if (!name.endsWith(".json") || name.endsWith(".editor.json")) return;
        var id = ResourceLocation.tryParse("academy:vfxgraph/" + name.substring(0, name.length() - 5));
        if (id == null) return;
        knownFiles.put(file, id);
        if (load) publish(id, Optional.of(Files.readString(file)));
    }

    private void publish(ResourceLocation id, Optional<String> content) {
        apply.execute(() -> {
            if (closed) return;
            try {
                changes.accept(id, content);
            } catch (RuntimeException failure) {
                LOGGER.error("Unable to update VFX graph {}", id, failure);
            }
        });
    }

    public void startLoop() {
        executor.execute(() -> {
            try {
                while (!closed) consume(watchService.take());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (ClosedWatchServiceException exception) {
                if (!closed) LOGGER.warn("VFX file watcher stopped unexpectedly", exception);
            }
        });
    }

    @Override
    public void close() {
        closed = true;
        executor.shutdownNow();
        try {
            watchService.close();
        } catch (IOException exception) {
            LOGGER.warn("Unable to close vfx graph watcher", exception);
        }
    }
}
