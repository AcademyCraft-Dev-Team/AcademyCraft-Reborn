package org.academy.addon;

import org.academy.internal.common.ability.*;

import org.academy.addon.common.mentalout.precision.PrecisionOperationManager;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AddonDedicatedServerInitializerIsolationTest {
    private static final List<Class<?>> SERVER_INITIALIZERS = List.of(
            PrecisionOperationManager.class
    );
    private static final List<String> CLIENT_CLASS_PREFIXES = List.of(
            "net/minecraft/client/",
            "org/academy/api/client/",
            "org/academy/internal/client/",
            "org/academy/addon/client/",
            "org/misaka/MisakaNetworkClient"
    );

    @Test
    void serverInitializersHaveNoClientClassReferences() throws IOException {
        for (var initializer : SERVER_INITIALIZERS) {
            var resourceName = "/" + initializer.getName().replace('.', '/') + ".class";
            try (var stream = initializer.getResourceAsStream(resourceName)) {
                assertNotNull(stream);
                var classFile = new String(stream.readAllBytes(), StandardCharsets.ISO_8859_1);
                for (var clientClassPrefix : CLIENT_CLASS_PREFIXES) {
                    assertFalse(
                            classFile.contains(clientClassPrefix),
                            () -> initializer.getName() + " references client class " + clientClassPrefix
                    );
                }
            }
        }
    }
}
