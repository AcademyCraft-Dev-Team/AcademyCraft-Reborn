package org.academy.api.client.render.vfxgraph.render;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.pipeline.GlslCompiler;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.academy.VfxSeriesTestRegistration;
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.GraphEffect;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperatorRegistry;
import org.academy.api.client.render.vfxgraph.operator.VfxOperators;
import org.academy.api.client.render.vfxgraph.serialize.JsonVfxGraphCodec;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeGraphContractTest {
    private static final Path ROOT = Files.isDirectory(Path.of("mod/src")) ? Path.of("") : Path.of("..");
    private static final List<Path> ASSETS = List.of(ROOT.resolve("mod/src/main/resources/assets"),
            ROOT.resolve("addon/src/main/resources/assets"));
    private static final Pattern INCLUDE = Pattern.compile("(?m)^\\h*#include\\h+<([^>]+)>\\h*$");
    private static final Pattern DECLARATION = Pattern.compile(
            "(?m)^\\h*(?:layout\\s*\\(\\s*location\\s*=\\s*(\\d+)\\s*\\)\\s*)?"
                    + "(?:(?:flat|smooth|noperspective|centroid)\\s+)*(in|out)\\s+(\\w+)\\s+(\\w+)");
    private final VfxBlockRegistry blocks = new VfxBlockRegistry();
    private final VfxOperatorRegistry operators = new VfxOperatorRegistry();
    private final JsonVfxGraphCodec codec;
    private final Map<Path, Stage> stages = new HashMap<>();

    RuntimeGraphContractTest() {
        var metadata = new SimpleNodeRegistry();
        VfxSeriesTestRegistration.registerAll(metadata, blocks);
        VfxOperators.registerAll(metadata, operators);
        codec = new JsonVfxGraphCodec(metadata);
    }

    private record Stage(Map<Integer, String> inputs, Map<Integer, String> outputs) {
    }

    @Test
    void everyRuntimeGraphBuildsWithCompatibleShadersAndTextures() throws Exception {
        var device = RenderSystem.class.getDeclaredField("DEVICE");
        device.setAccessible(true);
        var previous = device.get(null);
        var info = new DeviceInfo("test", "", "", true, "headless", 0, null,
                new DeviceFeatures(false, false, false, false, false, false, false, false, false), Set.of(),
                new HintsAndWorkarounds(false, false, false, false), null);
        if (previous == null) {
            device.set(null, Proxy.newProxyInstance(GpuDevice.class.getClassLoader(), new Class<?>[]{GpuDevice.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("getDeviceInfo")) return info;
                        throw new UnsupportedOperationException(method.getName());
                    }));
        }
        try (var compiler = new GlslCompiler()) {
            validateAssets(compiler);
        } finally {
            device.set(null, previous);
        }
    }

    private void validateAssets(GlslCompiler compiler) throws IOException {
        var names = new HashSet<Path>();
        for (var assets : ASSETS) {
            var root = assets.resolve("academy/vfxgraph");
            try (var walk = Files.walk(root)) {
                for (var file : walk.filter(Files::isRegularFile).sorted().toList()) {
                    if (!file.toString().endsWith(".json") || file.toString().endsWith(".editor.json")) continue;
                    assertTrue(names.add(root.relativize(file)), file.toString());
                    var graph = assertDoesNotThrow(() -> load(file), file.toString());
                    for (var spec : graph.specs()) {
                        if (spec.texture() != null) resource(spec.texture(), "", "");
                        if (spec.texture1() != null) resource(spec.texture1(), "", "");
                        var vertex = stage(compiler, spec.vertexShader(), ".vsh");
                        var fragment = stage(compiler, spec.fragmentShader(), ".fsh");
                        fragment.inputs.forEach((location, type) -> assertEquals(type, vertex.outputs.get(location),
                                file + " varying location " + location));
                    }
                }
            }
        }
        for (var name : List.of("white_wings", "white_wing_slash", "white_wing_guard", "white_wing_dash",
                "white_wing_transition", "contact_shock")) assertTrue(names.contains(Path.of(name + ".json")), name);
        assertTrue(names.size() >= 93, names.toString());
        int graphStages = stages.size();
        var mask = stage(compiler, Identifier.parse("academy:core/mine_detect_mask"), ".vsh");
        var blit = stage(compiler, Identifier.parse("academy:core/screen_blit"), ".vsh");
        for (var name : List.of("mask", "dilate", "outline")) {
            var fragment = stage(compiler, Identifier.parse("academy:core/mine_detect_" + name), ".fsh");
            var vertex = name.equals("mask") ? mask : blit;
            fragment.inputs.forEach((location, type) -> assertEquals(type, vertex.outputs.get(location), name));
        }
        System.out.printf("Validated %d runtime graphs, %d graph stages, %d total SPIR-V stages%n",
                names.size(), graphStages, stages.size());
    }

    private GraphEffect load(Path file) throws IOException {
        var system = codec.decode(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
        for (var context : system.contexts()) {
            for (var block : context.blocks()) assertNotNull(blocks.find(block.type()), block.type());
        }
        return GraphEffect.container(system, blocks, operators, system.parameters());
    }

    private static Path resource(Identifier id, String prefix, String suffix) {
        String relative = id.getNamespace() + "/" + prefix + id.getPath() + suffix;
        var matches = ASSETS.stream().map(root -> root.resolve(relative)).filter(Files::isRegularFile).toList();
        assertEquals(1, matches.size(), relative);
        return matches.getFirst();
    }

    private Stage stage(GlslCompiler compiler, Identifier id, String suffix) throws IOException {
        var path = resource(id, "shaders/", suffix);
        if (stages.containsKey(path)) return stages.get(path);
        String source = Files.readString(path);
        assertTrue(source.startsWith("#version 330"), path.toString());
        assertTrue(source.contains("#extension GL_ARB_separate_shader_objects : require"), path.toString());
        String expanded = expand(source, new HashSet<>());
        assertFalse(expanded.contains("#moj_import"), path.toString());
        var stage = new Stage(new HashMap<>(), new HashMap<>());
        var declarations = DECLARATION.matcher(expanded);
        while (declarations.find()) {
            assertNotNull(declarations.group(1), path + " " + declarations.group());
            int location = Integer.parseInt(declarations.group(1));
            assertTrue(location < 32, path + " " + declarations.group());
            var map = declarations.group(2).equals("in") ? stage.inputs : stage.outputs;
            assertNull(map.put(location, declarations.group(3)), path + " " + declarations.group());
        }
        var type = suffix.equals(".vsh") ? ShaderType.VERTEX : ShaderType.FRAGMENT;
        assertDoesNotThrow(() -> {
            var module = compiler.compileToSpv(path.toString(), expanded, type, ShaderDefines.EMPTY, NO_INCLUDES,
                    RenderSystem.getDevice().getDeviceInfo());
            try {
                assertTrue(module.hasRemaining());
            } finally {
                MemoryUtil.memFree(module);
            }
        }, path.toString());
        stages.put(path, stage);
        return stage;
    }

    private static String expand(String source, Set<Identifier> stack) throws IOException {
        var result = new StringBuilder();
        var matcher = INCLUDE.matcher(source);
        while (matcher.find()) {
            var id = Identifier.parse(matcher.group(1));
            assertTrue(stack.add(id), "Recursive include " + id);
            String include;
            if (id.getNamespace().equals("minecraft")) {
                try (var stream = RuntimeGraphContractTest.class.getResourceAsStream(
                        "/assets/minecraft/shaders/include/" + id.getPath())) {
                    assertNotNull(stream, id.toString());
                    include = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                }
            } else {
                include = Files.readString(resource(id, "shaders/include/", ""));
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(expand(include, stack)));
            stack.remove(id);
        }
        return matcher.appendTail(result).toString();
    }

    private static final ShaderSource NO_INCLUDES = new ShaderSource() {
        public String getShader(Identifier id, ShaderType type) {
            throw new AssertionError(id);
        }

        public CachedIncludeSource getInclude(Identifier id) {
            throw new AssertionError(id);
        }

        public void close() {
        }
    };

    @Test
    void mistBladeTracksWidthLengthAndIntensity() throws IOException {
        var graph = load(ASSETS.getFirst().resolve("academy/vfxgraph/aeromanip_mist_blade.json"));
        graph.setLiveParam("length", Value.of(16f));
        graph.setLiveParam("width", Value.of(4f));
        graph.setLiveParam("intensity", Value.of(.5f));
        graph.tick(.1f);
        graph.tick(.1f);
        var buffer = graph.buffer();
        assertEquals(2, buffer.count());
        assertEquals(8f, buffer.positionY(0));
        assertEquals(.25f, buffer.size(0));
        assertTrue(buffer.alpha(0) > 0 && buffer.alpha(0) <= .5f);
        assertTrue(buffer.size(1) < buffer.size(0));
    }

    @Test
    void boundPathsEmitBothCrossSectionsAndExpireOnTheNextEmptyFrame() throws IOException {
        var graph = load(ASSETS.getFirst().resolve("academy/vfxgraph/white_wing_slash.json"));
        graph.setLiveParam("opacity", Value.of(1f));
        graph.setArcSource("paths", (out, time) -> {
            var path = out.add();
            assertNotNull(path);
            path.addPoint(0, 0, 0, 1, 0);
            path.addPoint(1, 0, 0, 1, 0);
            path.addPoint(1, 1, 0, 1, 0);
        });
        graph.tick(.01f);
        var strips = graph.buffer().snapshot().strips();
        assertEquals(1, strips.count());
        for (var spec : graph.specs()) {
            assertEquals(RenderSpec.Geometry.CURVE_STRIP, spec.geometry());
            assertEquals(24, CurveStripMesh.vertexCount(strips, spec));
            var bytes = ByteBuffer.allocate(24 * CurveStripMesh.VERTEX_BYTES);
            CurveStripMesh.write(strips, spec, WorldTransform.identity(), new Vector3f(), bytes);
            assertFalse(bytes.hasRemaining());
            bytes.flip();
            while (bytes.hasRemaining()) assertTrue(Float.isFinite(bytes.getFloat()));
        }
        graph.setArcSource("paths", (out, time) -> {});
        graph.tick(.01f);
        assertEquals(0, graph.buffer().strips().count());
        assertEquals(1, strips.count());
    }

    @Test
    void materialGraphsProduceVisibleSurfaceInstances() throws IOException {
        for (var name : List.of("cut", "wing_strike", "six_wings", "repair", "disassemble")) {
            var graph = load(ASSETS.getLast().resolve("academy/vfxgraph/darkmatter_" + name + ".json"));
            graph.setLiveParam("time", Value.of(.1f));
            graph.setLiveParam("progress", Value.of(.3f));
            graph.tick(.01f);
            var particles = graph.buffer().snapshot();
            var spec = graph.specs().stream().filter(s -> s.geometry() == RenderSpec.Geometry.MATERIAL_SURFACE)
                    .findFirst().orElseThrow();
            int visible = 0;
            for (int i = 0; i < particles.count(); i++) {
                if (!spec.matchesLayer(particles.layer(i)) || particles.alpha(i) <= 0) continue;
                assertNotEquals(0, particles.layer(i));
                assertTrue(new Vector3f(particles.surfaceNormalX(i), particles.surfaceNormalY(i),
                        particles.surfaceNormalZ(i)).lengthSquared() > 0);
                visible++;
            }
            assertTrue(visible > 0, name);
        }
    }
}
