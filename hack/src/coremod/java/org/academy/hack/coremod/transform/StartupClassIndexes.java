package org.academy.hack.coremod.transform;

import net.neoforged.fml.loading.FMLLoader;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

final class StartupClassIndexes {
    private static final Logger LOGGER = LoggerFactory.getLogger(StartupClassIndexes.class);
    private @Nullable Indexes indexes;

    @FunctionalInterface
    interface Resource {
        byte[] readAllBytes() throws IOException;
    }

    @FunctionalInterface
    interface Visitor {
        void visit(String path, Resource resource);
    }

    synchronized Indexes get() {
        if (indexes == null) {
            indexes = scan(visitor -> {
                var mods = FMLLoader.getLoadingModList();
                if (mods == null) return;
                for (var file : mods.getModFiles()) {
                    var root = file.getFile().getSecureJar().getRootPath();
                    try (var entries = Files.walk(root)) {
                        entries.filter(entry -> entry.toString().endsWith(".class")).forEach(entry ->
                                visitor.visit(root.relativize(entry).toString().replace('\\', '/'), () -> Files.readAllBytes(entry)));
                    } catch (IOException | RuntimeException | LinkageError failure) {
                        LOGGER.warn("Could not scan {} for Academy startup indexes", file, failure);
                    }
                }
            });
        }
        return indexes;
    }

    static Indexes scan(Consumer<Visitor> visitContent) {
        var vitality = new VectorHealthFieldIndex();
        var flows = new ExternalVitalFlowIndex();
        var deathCallbacks = new HashSet<String>();
        var attachments = new ExternalAttachmentFieldIndex();
        var customHealth = new CustomHealthEntityIndex();
        var inputMutations = InputMutationIndex.initialTargets();
        long started = System.nanoTime();
        visitContent.accept((path, resource) -> {
            if (!path.endsWith(".class")) return;
            byte[] bytes;
            try {
                bytes = resource.readAllBytes();
            } catch (IOException | RuntimeException | LinkageError error) {
                LOGGER.warn("Could not read class {} for startup indexes", path, error);
                return;
            }
            var node = new ClassNode();
            try {
                new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.warn("Could not parse class {} for startup indexes", path, error);
                return;
            }
            try {
                vitality.inspect(node);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.warn("Could not inspect auxiliary vitality dataflow in {}", path, error);
            }
            try {
                customHealth.inspect(node);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.debug("Could not inspect custom health entity in {}", path, error);
            }

            var constants = new String(bytes, StandardCharsets.ISO_8859_1);
            try {
                flows.inspect(bytes, constants);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.debug("Could not inspect external vitality flow in {}", path, error);
            }
            try {
                DeathCallbackDispatcherTransformer.indexTarget(bytes, constants, deathCallbacks);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.debug("Could not index callback dispatch in {}", path, error);
            }
            try {
                attachments.inspect(bytes, constants);
            } catch (RuntimeException | LinkageError error) {
                LOGGER.debug("Could not index external attachment fields in {}", path, error);
            }
            if (TemporalInputTransformer.candidate(path)) {
                try {
                    InputMutationIndex.inspect(bytes, constants, inputMutations);
                } catch (RuntimeException | LinkageError error) {
                    LOGGER.debug("Could not index input operations in {}", path, error);
                }
            }
        });
        LOGGER.info("Built Academy startup indexes in {} ms ({} death callbacks, {} input targets)",
                (System.nanoTime() - started) / 1_000_000L, deathCallbacks.size(), inputMutations.size());
        flows.finish();
        customHealth.finish();
        return new Indexes(vitality, flows, Set.copyOf(deathCallbacks), attachments, Set.copyOf(inputMutations), customHealth);
    }

    record Indexes(VectorHealthFieldIndex vitality, ExternalVitalFlowIndex flows, Set<String> deathCallbacks,
                   ExternalAttachmentFieldIndex attachments, Set<String> inputMutations,
                   CustomHealthEntityIndex customHealth) {}
}
