package org.academy.api.client.render.gpu;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.lwjgl.opengl.GL33C.*;

public final class CompiledRenderPipeline implements AutoCloseable {
    private static final Pattern INCLUDE = Pattern.compile("(?m)^\\s*#(?:include|moj_import)\\s*<([^>]+)>\\s*$");
    private static final Pattern UNIFORM = Pattern.compile("\\buniform\\s+(?:(sampler\\w+)\\s+)?(\\w+)\\s*([;{])");

    final RenderPipeline pipeline;
    final Map<String, Integer> blocks = new HashMap<>();
    final Map<String, Integer> samplers = new HashMap<>();
    private int program;

    CompiledRenderPipeline(RenderPipeline pipeline, @Nullable ShaderSource source) {
        this.pipeline = pipeline;
        String vertex = source(pipeline.vertex, ShaderType.VERTEX, source);
        String fragment = source(pipeline.fragment, ShaderType.FRAGMENT, source);
        program = glCreateProgram();
        try {
            attach(GL_VERTEX_SHADER, vertex);
            attach(GL_FRAGMENT_SHADER, fragment);
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) {
                throw new IllegalStateException("Shader link failed for " + pipeline.getLocation() + "\n" + glGetProgramInfoLog(program));
            }
            var uniforms = new HashMap<>(pipeline.uniforms);
            Matcher matcher = UNIFORM.matcher(vertex + "\n" + fragment);
            while (matcher.find()) {
                if (matcher.group(1) != null) uniforms.put(matcher.group(2), UniformType.COMBINED_IMAGE_SAMPLER);
                else if (matcher.group(3).equals("{")) uniforms.put(matcher.group(2), UniformType.UNIFORM_BUFFER);
            }
            int previous = glGetInteger(GL_CURRENT_PROGRAM);
            glUseProgram(program);
            try {
                uniforms.forEach(this::bindUniform);
            } finally {
                glUseProgram(previous);
            }
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    private void bindUniform(String name, UniformType type) {
        if (type == UniformType.UNIFORM_BUFFER) {
            int index = glGetUniformBlockIndex(program, name);
            if (index == GL_INVALID_INDEX) return;
            int binding = blocks.size();
            glUniformBlockBinding(program, index, binding);
            blocks.put(name, binding);
        } else {
            int index = glGetUniformLocation(program, name);
            if (index < 0) return;
            int binding = samplers.size();
            glUniform1i(index, binding);
            samplers.put(name, binding);
        }
    }

    private void attach(int type, String source) {
        int shader = glCreateShader(type);
        try {
            glShaderSource(shader, source);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
                var id = type == GL_VERTEX_SHADER ? pipeline.vertex : pipeline.fragment;
                throw new IllegalStateException("Shader compilation failed for " + id + "\n" + glGetShaderInfoLog(shader));
            }
            glAttachShader(program, shader);
        } finally {
            glDeleteShader(shader);
        }
    }

    private String source(ResourceLocation id, ShaderType type, @Nullable ShaderSource registry) {
        String source = registry == null ? null : registry.getShader(id, type);
        if (source == null) {
            var resource = id.withPrefix("shaders/").withSuffix(type == ShaderType.VERTEX ? ".vsh" : ".fsh");
            source = id.getNamespace().equals("minecraft") ? BuiltinShaders.shader(id.getPath(), type) : load(resource);
        }
        var definitions = new StringBuilder();
        pipeline.defines.forEach((name, value) -> definitions.append("#define ").append(name).append(' ').append(value).append('\n'));
        int header = source.indexOf('\n') + 1;
        String expanded = source.substring(0, header) + definitions + source.substring(header);
        return expand(expanded, registry, new HashSet<>());
    }

    private static String expand(String source, @Nullable ShaderSource registry, Set<ResourceLocation> seen) {
        return INCLUDE.matcher(source).replaceAll(match -> {
            var id = ResourceLocation.parse(match.group(1));
            if (!seen.add(id)) return "";
            var cached = registry == null ? null : registry.getInclude(id);
            String include;
            if (cached != null) include = cached.source();
            else if (id.getNamespace().equals("minecraft")) include = BuiltinShaders.include(id.getPath());
            else include = load(id.withPrefix("shaders/include/"));
            return Matcher.quoteReplacement(expand(include, registry, seen));
        });
    }

    private static String load(ResourceLocation resource) {
        var minecraft = Minecraft.getInstance();
        try {
            if (minecraft != null && minecraft.getResourceManager() != null) {
                try (var stream = minecraft.getResourceManager().open(resource)) {
                    return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
            String path = "/assets/" + resource.getNamespace() + "/" + resource.getPath();
            try (var stream = CompiledRenderPipeline.class.getResourceAsStream(path)) {
                if (stream == null) throw new IOException("Missing resource " + path);
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    public boolean isValid() {
        return program != 0;
    }

    int program() {
        if (!isValid()) throw new IllegalStateException("Pipeline is closed");
        return program;
    }

    @Override
    public void close() {
        if (program != 0) glDeleteProgram(program);
        program = 0;
    }
}
