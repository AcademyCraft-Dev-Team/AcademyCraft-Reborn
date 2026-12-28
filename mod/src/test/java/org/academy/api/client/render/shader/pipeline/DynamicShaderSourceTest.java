package org.academy.api.client.render.shader.pipeline;

import org.academy.api.client.render.gpu.ShaderType;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DynamicShaderSourceTest {
    @Test
    void sameSourceYieldsSameIdentifier() {
        try (var source = new DynamicShaderSource()) {
            var a = source.register("#version 330\nvoid main() {}");
            var b = source.register("#version 330\nvoid main() {}");

            assertEquals(a, b);
        }
    }

    @Test
    void differentSourceYieldsDifferentIdentifier() {
        try (var source = new DynamicShaderSource()) {
            var a = source.register("a");
            var b = source.register("b");

            Assertions.assertNotEquals(a, b);
        }
    }

    @Test
    void getReturnsRegisteredSource() {
        try (var source = new DynamicShaderSource()) {
            var id = source.register("the-source");

            assertSame("the-source", source.getShader(id, ShaderType.FRAGMENT));
        }
    }

    @Test
    void getReturnsNullForUnknown() {
        try (var source = new DynamicShaderSource()) {
            assertNull(source.getShader(ResourceLocation.fromNamespaceAndPath("academy", "missing"),
                    ShaderType.FRAGMENT));
        }
    }
}
