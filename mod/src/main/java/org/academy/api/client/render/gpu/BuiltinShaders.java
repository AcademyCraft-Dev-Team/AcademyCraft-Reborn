package org.academy.api.client.render.gpu;

public final class BuiltinShaders {
    private static final String HEADER = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require
            """;

    public static String include(String name) {
        return switch (name) {
            case "projection.glsl" -> """
                    layout(std140) uniform Projection { mat4 ProjMat; };
                    vec4 projection_from_position(vec4 clip) {
                        return vec4((clip.xy + clip.ww) * 0.5, clip.zw);
                    }
                    """;
            case "dynamictransforms.glsl" -> """
                    layout(std140) uniform DynamicTransforms {
                        mat4 ModelViewMat;
                        vec4 ColorModulator;
                        vec3 ModelOffset;
                        mat4 TextureMat;
                        float LineWidth;
                    };
                    """;
            case "globals.glsl" -> """
                    layout(std140) uniform Globals {
                        vec2 ScreenSize;
                        float GameTime;
                        float GlobalLineWidth;
                    };
                    """;
            case "sample_lightmap.glsl" -> """
                    vec4 sample_lightmap(sampler2D atlas, ivec2 coordinates) {
                        return texture(atlas, clamp(vec2(coordinates) / 256.0, vec2(0.03125), vec2(0.96875)));
                    }
                    """;
            case "fog.glsl" -> """
                    layout(std140) uniform Fog {
                        vec4 FogColor;
                        float FogEnvironmentalStart;
                        float FogEnvironmentalEnd;
                        float FogRenderDistanceStart;
                        float FogRenderDistanceEnd;
                    };
                    float fog_spherical_distance(vec3 point) {
                        return length(point);
                    }
                    float fog_cylindrical_distance(vec3 point) {
                        return max(abs(point.y), length(point.xz));
                    }
                    vec4 apply_fog(vec4 source, float radius, float planar, float nearA, float farA,
                                   float nearB, float farB, vec4 fog) {
                        float fogA = smoothstep(nearA, max(nearA + 0.0001, farA), radius);
                        float fogB = smoothstep(nearB, max(nearB + 0.0001, farB), planar);
                        return vec4(mix(source.rgb, fog.rgb, max(fogA, fogB) * fog.a), source.a);
                    }
                    """;
            default -> throw new IllegalArgumentException("Unknown shader include " + name);
        };
    }

    static String shader(String name, ShaderType type) {
        boolean textured = name.contains("tex");
        boolean colored = name.contains("color");
        if (type == ShaderType.VERTEX) {
            var source = new StringBuilder(HEADER)
                    .append(include("dynamictransforms.glsl")).append(include("projection.glsl"))
                    .append("layout(location=0) in vec3 Position;\n");
            if (textured) source.append("layout(location=1) in vec2 UV0;\nlayout(location=0) out vec2 texCoord0;\n");
            if (colored) source.append("layout(location=").append(textured ? 2 : 1)
                    .append(") in vec4 Color;\nlayout(location=").append(textured ? 1 : 0).append(") out vec4 vertexColor;\n");
            source.append("void main() {\n gl_Position = ProjMat * ModelViewMat * vec4(Position + ModelOffset, 1.0);\n");
            if (textured) source.append(" texCoord0 = UV0;\n");
            if (colored) source.append(" vertexColor = Color * ColorModulator;\n");
            return source.append("}\n").toString();
        }
        var source = new StringBuilder(HEADER).append("layout(location=0) out vec4 fragColor;\n");
        if (textured) source.append("uniform sampler2D Sampler0;\nlayout(location=0) in vec2 texCoord0;\n");
        if (colored) source.append("layout(location=").append(textured ? 1 : 0).append(") in vec4 vertexColor;\n");
        source.append("void main() {\n vec4 color = ").append(textured ? "texture(Sampler0, texCoord0)" : "vec4(1.0)").append(";\n");
        if (colored) source.append(" color *= vertexColor;\n");
        return source.append(" if (color.a <= 0.0) discard;\n fragColor = color;\n}\n").toString();
    }

    private BuiltinShaders() {}
}
