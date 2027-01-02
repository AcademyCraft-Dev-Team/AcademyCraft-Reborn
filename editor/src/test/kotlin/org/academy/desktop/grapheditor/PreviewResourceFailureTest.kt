package org.academy.desktop.grapheditor

import com.mojang.blaze3d.pipeline.PipelineBuilder
import com.mojang.blaze3d.pipeline.PipelineCache
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.commands.CommandEncoder
import com.mojang.renderpearl.api.device.*
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline
import com.mojang.renderpearl.api.pipeline.SpvModule
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.renderer.RenderPassLayouts
import org.academy.api.client.render.graph.compile.DefaultGraphCompiler
import org.academy.api.client.render.shader.codegen.GlslGenerator
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry
import org.academy.api.client.render.shader.codegen.GlslNodeRegistry
import org.academy.api.client.render.shader.nodes.ShaderNodes
import org.academy.api.client.render.shader.pipeline.DynamicShaderSource
import org.academy.api.client.render.shader.pipeline.ShaderGraphResult
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer
import org.academy.desktop.grapheditor.canvas.GraphEditorModel
import org.academy.desktop.grapheditor.canvas.GraphEditorModelRef
import org.academy.desktop.grapheditor.preview.ShaderPreview
import org.academy.desktop.grapheditor.viewport.EditorGlow
import org.academy.desktop.grapheditor.viewport.OrbitCamera
import org.academy.desktop.grapheditor.viewport.PreviewTarget
import org.academy.desktop.grapheditor.viewport.ViewportPanel
import org.academy.desktop.platform.DesktopEnvironment
import org.academy.internal.client.gui.imgui.ImGuiBackend
import org.academy.internal.client.gui.imgui.ImGuiImplSdl
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Isolated
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Supplier

@Isolated
class PreviewResourceFailureTest {
    private class Fault(step: String) : RuntimeException(step)

    private data class Handle(val name: String, var closes: Int = 0)

    private class Gpu {
        var fail = ""
        var failClose = ""
        val steps = mutableListOf<String>()
        val handles = mutableListOf<Handle>()
        val uploads = mutableListOf<List<Byte>>()
        var onClose: () -> Unit = {}

        private fun step(name: String) {
            steps += name
            if (name == fail) throw Fault(name)
        }

        private fun <T> handle(type: Class<T>, name: String, texture: GpuTexture? = null): T {
            val handle = Handle(name)
            handles += handle
            return type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                when (method.name) {
                    "close" -> {
                        handle.closes++
                        onClose()
                        if (failClose == name) throw Fault("close $name")
                        null
                    }

                    "isClosed" -> handle.closes > 0
                    "texture" -> checkNotNull(texture)
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args[0]
                    "toString" -> name
                    else -> error(method.name)
                }
            })
        }

        fun borrowedView(): GpuTextureView =
            handle(GpuTextureView::class.java, "host view", handle(GpuTexture::class.java, "host"))

        fun assertLive(vararg names: String) {
            assertEquals(names.sorted(), handles.filter { it.closes == 0 }.map { it.name }.sorted(), handles.toString())
            assertTrue(handles.all { it.closes <= 1 }, handles.toString())
        }

        private val encoder = Proxy.newProxyInstance(
            CommandEncoder::class.java.classLoader, arrayOf(CommandEncoder::class.java)
        ) { _, method, args ->
            when (method.name) {
                "writeToTexture" -> {
                    step("upload")
                    val bytes = (args[1] as ByteBuffer).duplicate()
                    if (bytes.remaining() == 4) uploads += List(4) { bytes.get() }
                }

                "clearColorTexture" -> throw Fault("draw")
                else -> error(method.name)
            }
            null
        }

        private val info = DeviceInfo(
            "test", "test", "test", false, "test", 1f,
            DeviceLimits(1, 16, 4096, 1L shl 30, 1, 1, 1),
            DeviceFeatures(false, false, false, false, false, false, false, false, false),
            emptySet(), HintsAndWorkarounds(false, false, false, false), DeviceType.VIRTUAL
        )

        val device = Proxy.newProxyInstance(
            GpuDevice::class.java.classLoader,
            arrayOf(GpuDevice::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getDeviceInfo" -> info
                "createSpvModule" -> {
                    val reflection = Proxy.newProxyInstance(
                        SpvModule.Reflection::class.java.classLoader, arrayOf(SpvModule.Reflection::class.java)
                    ) { _, _, _ -> emptyList<Any>() }
                    Proxy.newProxyInstance(SpvModule::class.java.classLoader, arrayOf(SpvModule::class.java)) { _, fn, _ ->
                        when (fn.name) {
                            "reflect", "getReflectionInfoIfAvailable" -> reflection
                            "name" -> args[0]
                            "spv" -> args[1]
                            "type" -> args[2]
                            "entryPoint" -> args[3]
                            "close" -> null
                            else -> error(fn.name)
                        }
                    }
                }
                "compilePipeline" -> {
                    step("compile")
                    CompiledRenderPipeline.Pending {
                        step("finish")
                        if (fail == "empty") null else handle(CompiledRenderPipeline::class.java, "program")
                    }
                }

                "createCommandEncoder" -> {
                    step("encoder")
                    encoder
                }

                "createTextureView" -> {
                    val texture = args[0] as GpuTexture
                    val name = "$texture view"
                    step(name)
                    handle(GpuTextureView::class.java, name, texture)
                }

                "createBuffer", "createTexture", "createSampler" -> {
                    val name =
                        if (method.name == "createSampler") "sampler" else (args[0] as Supplier<*>).get() as String
                    step(name)
                    handle(method.returnType, name)
                }

                else -> error(method.name)
            }
        } as GpuDevice
    }

    private fun withGpu(test: Gpu.() -> Unit) {
        val device = RenderSystem::class.java.getDeclaredField("DEVICE").apply { isAccessible = true }
        val thread = RenderSystem::class.java.getDeclaredField("renderThread").apply { isAccessible = true }
        val previousThread = thread.get(null)
        assertNull(device.get(null))
        val gpu = Gpu()
        try {
            thread.set(null, Thread.currentThread())
            device.set(null, gpu.device)
            gpu.test()
        } finally {
            device.set(null, null)
            thread.set(null, previousThread)
        }
    }

    private fun Any.field(name: String): Any? = javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)

    private class Shader(load: () -> GpuTextureView = { error("missing") }) {
        val registry = SimpleNodeRegistry()
        val glsl = GlslNodeRegistry().also { ShaderNodes.registerAll(registry, it) }
        val model = GraphEditorModel(registry)
        val ref = GraphEditorModelRef(model)
        val sample = model.addNode("texture.sample", 0f, 0f)
        val preview = ShaderPreview(ref, registry, glsl) { load() }

        init {
            val output = model.addNode("output.color", 0f, 0f)
            check(model.connect(sample.id, "rgba", output.id, "color"))
            if (output.id !in model.outputNodeIds) model.outputNodeIds.add(output.id)
        }
    }

    private fun ShaderPreview.assertUnbound() {
        for (name in listOf("compiled", "compiledPipeline", "material", "uniformBuffer")) assertNull(field(name), name)
        assertTrue((field("textureBindings") as Map<*, *>).isEmpty())
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "compile", "finish", "empty", "Graph Uniforms", "sampler", "Graph Texture Fallback",
            "encoder", "upload", "Graph Texture Fallback view"
        ]
    )
    fun shaderFailureRollsBackAndNextEditRebuilds(step: String) = withGpu {
        val shader = Shader()
        val preview = shader.preview
        fail = step
        preview.sync()
        assertEquals(if (step == "empty") "Shader compilation failed" else step, preview.error)
        preview.assertUnbound()
        assertNull(preview.field("fallbackTexture"))
        val samplerCreated =
            step in listOf("Graph Texture Fallback", "encoder", "upload", "Graph Texture Fallback view")
        if (samplerCreated) assertLive("sampler") else assertLive()
        val attempts = steps.size
        fail = ""
        preview.sync()
        assertEquals(attempts, steps.size)
        shader.model.markDirty()
        preview.sync()
        assertNull(preview.error)
        assertNotNull(preview.field("compiled"))
        assertLive("program", "Graph Uniforms", "sampler", "Graph Texture Fallback", "Graph Texture Fallback view")
        assertEquals(1, handles.count { it.name == "sampler" })
        assertTrue(uploads.all { it == listOf<Byte>(-1, 0, -1, -1) } && uploads.isNotEmpty())
        preview.close()
        preview.close()
        preview.assertUnbound()
        assertLive()
    }

    @Test
    fun recompileAndHostCacheReplacementRespectBorrowedViewsAndDirectPrograms() = withGpu {
        val host = borrowedView()
        var loaded = false
        val shader = Shader { if (loaded) host else error("missing") }
        val preview = shader.preview
        shader.sample.properties["texture"] = "academy:test"
        preview.sync()
        assertNull(preview.error)
        val direct = preview.field("compiledPipeline") as CompiledRenderPipeline
        val descriptor = (preview.field("compiled") as ShaderGraphResult).pipeline()
        val graph = shader.model.toGraph()
        val program = GlslGenerator(shader.glsl).generate(graph, DefaultGraphCompiler(shader.registry).compile(graph))
        val source = DynamicShaderSource()
        source.register(program.vertexSource())
        source.register(program.fragmentSource())
        val key = PipelineCache.Key(descriptor, RenderPassLayouts.COLOR_ONLY.subpass(0))
        PipelineBuilder(device).use { builder ->
            PipelineCache(builder, source).use { cache ->
                val cached = checkNotNull(cache.get(key))
                assertSame(cached, cache.get(key))
                assertNotSame(direct, cached)
                cache.clear()
                assertTrue(cached.isClosed)
                assertFalse(direct.isClosed)
                val replacement = checkNotNull(cache.get(key))
                loaded = true
                shader.model.markDirty()
                preview.sync()
                assertNull(preview.error)
                assertTrue(direct.isClosed)
                val binding = (preview.field("textureBindings") as Map<*, *>).values.single() as Pair<*, *>
                assertSame(host, binding.first)
                shader.ref.model = GraphEditorModel(shader.registry)
                preview.sync()
                assertNull(preview.error)
                preview.assertUnbound()
                preview.close()
                preview.close()
                assertFalse(replacement.isClosed)
            }
        }
        assertLive("host", "host view")
        assertThrows(IllegalStateException::class.java) { preview.sync() }
    }

    @Test
    fun failedSecondBindingDropsTheFirstBorrowWithoutClosingIt() = withGpu {
        val host = borrowedView()
        var loads = 0
        val shader = Shader {
            loads++
            host
        }
        shader.sample.properties["texture"] = "academy:test"
        val preview = shader.preview
        preview.sync()
        assertNull(preview.error)
        val first = preview.field("compiledPipeline") as CompiledRenderPipeline
        shader.model.addNode("texture.sample", 1f, 1f)
        fail = "upload"
        preview.sync()
        assertEquals(2, loads)
        assertEquals("upload", preview.error)
        assertTrue(first.isClosed)
        preview.assertUnbound()
        assertLive("sampler", "host", "host view")
        preview.close()
        preview.close()
        assertLive("host", "host view")
    }

    @ParameterizedTest
    @ValueSource(strings = ["program", "Graph Uniforms", "sampler", "Graph Texture Fallback", "Graph Texture Fallback view"])
    fun shaderCloseReleasesEveryOtherHandleOnce(step: String) = withGpu {
        val preview = Shader().preview
        preview.sync()
        assertNull(preview.error)
        failClose = step
        assertEquals("close $step", assertThrows(Fault::class.java) { preview.close() }.message)
        preview.close()
        preview.assertUnbound()
        assertLive()
    }

    @ParameterizedTest
    @ValueSource(strings = ["Graph Texture Fallback", "Graph Uniforms", "program"])
    fun shaderRollbackReportsTheOriginalUploadFailure(step: String) = withGpu {
        val preview = Shader().preview
        fail = "upload"
        failClose = step
        preview.sync()
        assertEquals("upload", preview.error)
        preview.assertUnbound()
        preview.close()
        assertLive()
    }

    @Test
    fun fatalLoadErrorPropagatesWithCleanupSuppressed() = withGpu {
        val failure = AssertionError("texture load")
        val shader = Shader { throw failure }
        shader.sample.properties["texture"] = "academy:test"
        failClose = "program"
        assertSame(failure, assertThrows(AssertionError::class.java) { shader.preview.sync() })
        assertEquals("close program", failure.suppressed.single().message)
        shader.preview.assertUnbound()
        shader.preview.close()
        assertLive()
    }

    private fun RenderTarget.assertEmpty() {
        assertEquals(0 to 0, width to height)
        assertNull(depthTexture)
        assertNull(depthTextureView)
        assertNull(colorTexture)
        assertNull(colorTextureView)
    }

    @Suppress("UNCHECKED_CAST")
    private fun viewport(
        backend: ImGuiBackend = ImGuiBackend(0L, ImGuiImplSdl { false })
    ): Pair<ViewportPanel, Map<Long, Pair<*, *>>> {
        val environment = DesktopEnvironment(Path.of("."), 1280, 720).also { it.imguiBackend = backend }
        val model = GraphEditorModelRef(GraphEditorModel(SimpleNodeRegistry()))
        return ViewportPanel(environment, OrbitCamera(), model) to (backend.field("textures") as Map<Long, Pair<*, *>>)
    }

    @Test
    fun rejectedRegistrationRetriesWithTheSameSamplerAndRevokesOnlyPublishedIds() = withGpu {
        val backend = ImGuiBackend(0L, ImGuiImplSdl { false })
        val removals = mutableListOf<Long>()
        var attempts = 0
        val table = object : ConcurrentHashMap<Long, Pair<GpuTextureView, GpuSampler>>() {
            override fun put(key: Long, value: Pair<GpuTextureView, GpuSampler>): Pair<GpuTextureView, GpuSampler>? {
                if (++attempts == 1) throw Fault("register")
                return super.put(key, value)
            }

            override fun remove(key: Long): Pair<GpuTextureView, GpuSampler>? {
                removals += key
                return super.remove(key)
            }
        }
        backend.javaClass.getDeclaredField("textures").apply { isAccessible = true }.set(backend, table)
        val (panel, bindings) = viewport(backend)
        assertEquals("register", assertThrows(Fault::class.java) { panel.updateTexture(640f, 360f) }.message)
        assertTrue(bindings.isEmpty())
        val first = panel.updateTexture(640f, 360f)
        assertEquals(first, panel.updateTexture(640f, 360f))
        val second = panel.updateTexture(800f, 450f)
        assertEquals(setOf(second), bindings.keys)
        assertEquals(listOf(first), removals)
        panel.close()
        panel.close()
        assertTrue(bindings.isEmpty())
        assertEquals(listOf(first, second), removals)
        assertEquals(3, attempts)
        assertEquals(1, handles.count { it.name == "sampler" })
        assertLive()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "Graph Viewport / Depth", "Graph Viewport / Depth view",
            "Graph Viewport / Color", "Graph Viewport / Color view"
        ]
    )
    fun viewportCreationAndResizeRetryBeforeNextBackgroundFrame(step: String) = withGpu {
        val (panel, bindings) = viewport()
        fail = step
        assertThrows(Fault::class.java) { panel.renderTarget() }
        assertLive()
        fail = ""
        val target = panel.renderTarget()
        val first = panel.updateTexture(1280f, 720f)
        assertSame(target.colorTextureView, bindings.getValue(first).first)
        assertEquals(first, panel.updateTexture(1280f, 720f))
        onClose = { assertTrue(bindings.isEmpty()) }
        fail = step
        assertThrows(Fault::class.java) { panel.updateTexture(900f, 500f) }
        target.assertEmpty()
        assertTrue(bindings.isEmpty())
        assertLive("sampler")
        fail = ""
        val retry = panel.renderTarget()
        assertEquals(900 to 500, retry.width to retry.height)
        assertNotNull(retry.depthTextureView)
        assertNotNull(retry.colorTextureView)
        val second = panel.updateTexture(900f, 500f)
        assertNotEquals(first, second)
        assertSame(retry.colorTextureView, bindings.getValue(second).first)
        assertEquals(second, panel.updateTexture(900f, 500f))
        panel.close()
        panel.close()
        assertTrue(bindings.isEmpty())
        assertLive()
        assertThrows(IllegalStateException::class.java) { panel.renderTarget() }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "sampler", "Graph Viewport / Depth", "Graph Viewport / Depth view",
            "Graph Viewport / Color", "Graph Viewport / Color view"
        ]
    )
    fun viewportUnregistersBeforeCloseEvenWhenOneReleaseThrows(step: String) = withGpu {
        val (panel, bindings) = viewport()
        val target = panel.renderTarget()
        fail = "sampler"
        assertThrows(Fault::class.java) { panel.updateTexture(1280f, 720f) }
        assertTrue(bindings.isEmpty())
        fail = ""
        val id = panel.updateTexture(1280f, 720f)
        assertEquals(setOf(id), bindings.keys)
        onClose = { assertTrue(bindings.isEmpty()) }
        failClose = step
        assertThrows(Fault::class.java) { panel.close() }
        panel.close()
        assertTrue(bindings.isEmpty())
        assertLive()
        target.assertEmpty()
    }

    @Test
    fun partialTargetRollbackPreservesCauseAndDetachesEvenTheFailingResource() = withGpu {
        val target = PreviewTarget("preview", true)
        fail = "preview / Color view"
        failClose = "preview / Depth"
        val failure = assertThrows(Fault::class.java) { target.resize(512, 256) }
        assertEquals(fail, failure.message)
        assertEquals("close $failClose", failure.suppressed.single().message)
        assertLive()
        target.assertEmpty()
        fail = ""
        target.resize(512, 256)
        failClose = ""
        target.destroyBuffers()
        target.destroyBuffers()
        assertLive()
    }

    @Test
    fun resizingSurvivesFailureToCloseOldTargetWithoutDoubleClose() = withGpu {
        val target = PreviewTarget("preview", true)
        target.resize(320, 180)
        failClose = "preview / Depth view"
        assertThrows(Fault::class.java) { target.resize(640, 360) }
        assertLive()
        target.assertEmpty()
        failClose = ""
        target.resize(640, 360)
        assertEquals(640 to 360, target.width to target.height)
        target.destroyBuffers()
        assertLive()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "EditorGlow UBO", "EditorGlow Input / Color", "EditorGlow Input / Color view",
            "EditorGlow BlurB / Color", "EditorGlow BlurB / Color view"
        ]
    )
    fun glowRetriesBothTargetsAndReleasesThemAfterResize(step: String) = withGpu {
        val glow = EditorGlow { error("Unexpected draw") }
        val viewport = borrowedView()
        val particles = ParticleBuffer().apply { spawn() }
        fun prepare(width: Int, expected: String) {
            val failure = assertThrows(Fault::class.java) {
                glow.render(
                    viewport,
                    null,
                    particles,
                    null,
                    OrbitCamera().toGraphCamera(2f),
                    emptyList(),
                    width,
                    width / 2
                )
            }
            assertEquals(expected, failure.message)
        }
        fail = step
        prepare(512, step)
        fail = ""
        prepare(512, "draw")
        fail = "EditorGlow BlurB / Color view"
        prepare(768, fail)
        (glow.field("blurB") as RenderTarget).assertEmpty()
        fail = ""
        prepare(768, "draw")
        val input = glow.field("input") as RenderTarget
        val blur = glow.field("blurB") as RenderTarget
        assertEquals(768 to 384, input.width to input.height)
        assertEquals(384 to 192, blur.width to blur.height)
        assertNotNull(input.colorTextureView)
        assertNotNull(blur.colorTextureView)
        assertFalse(input.hasDepth() || blur.hasDepth())
        glow.ensureBlack(device)
        failClose = "EditorGlow Black view"
        assertThrows(Fault::class.java) { glow.destroy() }
        glow.destroy()
        assertLive("host", "host view")
    }

    @ParameterizedTest
    @ValueSource(strings = ["EditorGlow Black", "encoder", "upload", "EditorGlow Black view"])
    fun glowBlackTextureCanRetryAndIsOwnedOnlyAfterViewCreation(step: String) = withGpu {
        val glow = EditorGlow { error("Unexpected draw") }
        fail = step
        failClose = "EditorGlow Black"
        val failure = assertThrows(Fault::class.java) { glow.ensureBlack(device) }
        assertEquals(step, failure.message)
        if (step != failClose) assertEquals("close $failClose", failure.suppressed.single().message)
        assertNull(glow.field("blackTexture"))
        assertNull(glow.field("blackView"))
        fail = ""
        failClose = ""
        val view = glow.ensureBlack(device)
        assertSame(view, glow.ensureBlack(device))
        assertEquals(listOf<Byte>(0, 0, 0, 0), uploads.last())
        glow.destroy()
        glow.destroy()
        assertLive()
    }
}
