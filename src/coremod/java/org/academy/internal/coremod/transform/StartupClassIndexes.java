package org.academy.internal.coremod.transform;

import net.neoforged.fml.jarcontents.JarResourceVisitor;
import net.neoforged.fml.loading.FMLLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** Shares one class resource scan across the processors linked by FML during startup. */
final class StartupClassIndexes {
    private static final Logger LOGGER = LoggerFactory.getLogger(StartupClassIndexes.class);
    private Indexes indexes;

    Indexes get() {
        if (indexes == null) {
            indexes = scan(visitor -> {
                for (var file : FMLLoader.getCurrent().getLoadingModList().getModFiles()) {
                    file.getFile().getContents().visitContent(visitor);
                }
            });
        }
        return indexes;
    }

    static Indexes scan(Consumer<JarResourceVisitor> visitContent) {
        var vitality = new VectorHealthFieldIndex();
        var inputMutations = InputMutationIndex.initialTargets();
        var deathCallbacks = new HashSet<String>();
        long started = System.nanoTime();
        visitContent.accept((path, resource) -> {
            if (!path.endsWith(".class")) return;
            byte[] bytes;
            try {
                bytes = resource.readAllBytes();
            } catch (IOException | IllegalArgumentException error) {
                LOGGER.warn("Could not read class {} for startup indexes", path, error);
                return;
            }
            try {
                vitality.inspect(bytes);
            } catch (IllegalArgumentException error) {
                LOGGER.warn("Could not inspect auxiliary vitality dataflow in {}", path, error);
            }

            var constants = new String(bytes, StandardCharsets.ISO_8859_1);
            if (TemporalInputTransformer.candidate(path)) {
                try {
                    InputMutationIndex.inspect(bytes, constants, inputMutations);
                } catch (IllegalArgumentException error) {
                    LOGGER.warn("Could not index input operations in {}", path, error);
                }
            }
            try {
                DeathCallbackDispatcherTransformer.indexTarget(bytes, constants, deathCallbacks);
            } catch (IllegalArgumentException error) {
                LOGGER.debug("Could not index callback dispatch in {}", path, error);
            }
        });
        LOGGER.info("Scanned classes for Academy startup indexes in {} ms ({} input mutation classes, {} death callback classes)",
                (System.nanoTime() - started) / 1_000_000L, inputMutations.size(), deathCallbacks.size());
        return new Indexes(vitality, Set.copyOf(inputMutations), Set.copyOf(deathCallbacks));
    }

    record Indexes(VectorHealthFieldIndex vitality, Set<String> inputMutations, Set<String> deathCallbacks) {}
}
