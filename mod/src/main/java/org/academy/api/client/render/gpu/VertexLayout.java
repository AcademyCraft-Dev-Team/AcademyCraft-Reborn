package org.academy.api.client.render.gpu;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.lwjgl.opengl.GL;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.ARBInstancedArrays.glVertexAttribDivisorARB;
import static org.lwjgl.opengl.GL33C.*;

public final class VertexLayout {
    private static final Map<VertexFormat, VertexLayout> CUSTOM = new IdentityHashMap<>();
    private final List<Attribute> attributes = new ArrayList<>();
    private final int divisor;
    private int stride;

    private record Attribute(String name, GpuFormat format, int columns) {}

    private VertexLayout(int divisor) {
        this.divisor = divisor;
    }

    public static VertexLayout builder(int divisor) {
        return new VertexLayout(divisor);
    }

    public VertexLayout addAttribute(String name, GpuFormat format) {
        return addAttribute(name, format, 1);
    }

    public VertexLayout addAttribute(String name, GpuFormat format, int columns) {
        attributes.add(new Attribute(name, format, columns));
        stride += format.bytes * columns;
        return this;
    }

    public VertexFormat build() {
        VertexFormat format = VertexFormat.builder().padding(stride).build();
        CUSTOM.put(format, this);
        return format;
    }

    static int configure(VertexFormat format, long offset, int location, int firstInstance) {
        var custom = CUSTOM.get(format);
        if (custom != null) {
            offset += (long) firstInstance * custom.stride * custom.divisor;
            for (var attribute : custom.attributes) {
                var type = attribute.format();
                for (int column = 0; column < attribute.columns(); column++) {
                    glEnableVertexAttribArray(location);
                    if (type == GpuFormat.RG16_SINT) {
                        glVertexAttribIPointer(location, type.components, type.type, custom.stride, offset);
                    } else {
                        glVertexAttribPointer(location, type.components, type.type, type.type == GL_UNSIGNED_BYTE || type.type == GL_BYTE, custom.stride, offset);
                    }
                    setDivisor(location++, custom.divisor);
                    offset += type.bytes;
                }
            }
        } else {
            for (VertexFormatElement element : format.getElements()) {
                int type = element.type().glType();
                int stride = format.getVertexSize();
                long start = offset + format.getOffset(element);
                glEnableVertexAttribArray(location);
                if (element.usage() == VertexFormatElement.Usage.UV && type != GL_FLOAT) {
                    glVertexAttribIPointer(location, element.count(), type, stride, start);
                } else {
                    glVertexAttribPointer(location, element.count(), type, type != GL_FLOAT, stride, start);
                }
                setDivisor(location++, 0);
            }
        }
        return location;
    }

    private static void setDivisor(int location, int divisor) {
        var capabilities = GL.getCapabilities();
        if (capabilities.OpenGL33) {
            glVertexAttribDivisor(location, divisor);
        } else if (capabilities.GL_ARB_instanced_arrays) {
            glVertexAttribDivisorARB(location, divisor);
        } else if (divisor != 0) {
            throw new IllegalStateException("Instanced vertex attributes require OpenGL 3.3 or GL_ARB_instanced_arrays");
        }
    }
}
