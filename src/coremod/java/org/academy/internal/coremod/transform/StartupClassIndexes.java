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
        var flows = new ExternalVitalFlowIndex();
        var inputMutations = InputMutationIndex.initialTargets();
        var deathCallbacks = new HashSet<String>();
        var customHealth = new CustomHealthEntityIndex();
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
            try {
                customHealth.inspect(bytes);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.debug("Could not inspect custom health entity in {}", path, error);
            }

            var constants = new String(bytes, StandardCharsets.ISO_8859_1);
            try {
                flows.inspect(bytes, constants);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.debug("Could not inspect external vitality flow in {}", path, error);
            }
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
        flows.finish();
        customHealth.finish();
        return new Indexes(vitality, flows, Set.copyOf(inputMutations), Set.copyOf(deathCallbacks), customHealth);
    }

    record Indexes(VectorHealthFieldIndex vitality, ExternalVitalFlowIndex flows, Set<String> inputMutations,
                   Set<String> deathCallbacks, CustomHealthEntityIndex customHealth) {}
}
