package org.academy.desktop.grapheditor

import com.mojang.blaze3d.pipeline.RenderTarget
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.PreviewDevice
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry
import org.academy.api.client.render.shader.codegen.GlslNodeRegistry
import org.academy.api.client.render.shader.nodes.ShaderNodes
import org.academy.desktop.grapheditor.canvas.GraphEditorModel
import org.academy.desktop.grapheditor.canvas.GraphEditorModelRef
import org.academy.desktop.grapheditor.preview.ShaderPreview
import org.academy.desktop.grapheditor.viewport.OrbitCamera
import org.academy.desktop.grapheditor.viewport.ViewportPanel
import org.academy.desktop.platform.DesktopEnvironment
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.file.Path

class PreviewResourceFailureTest {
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

    @Test
    fun shaderFailureLeavesNoBindingAndRetriesOnlyAfterEdits() {
        val device = PreviewDevice()
        device.runWithDevice {
            val shader = Shader()
            val preview = shader.preview
            preview.sync()
            assertEquals("compile", preview.error)
            preview.assertUnbound()
            preview.sync()
            assertEquals(1, device.attempts)
            shader.model.markDirty()
            preview.sync()
            assertEquals(2, device.attempts)
            shader.ref.model = GraphEditorModel(shader.registry)
            preview.sync()
            assertNull(preview.error)
            preview.assertUnbound()
            preview.close()
            preview.close()
            assertThrows(IllegalStateException::class.java) { preview.sync() }
        }
    }

    @Test
    fun fatalCompilerFailureDoesNotBecomeAnEditorWarning() {
        val device = PreviewDevice()
        device.failure = AssertionError("compile")
        device.runWithDevice {
            val preview = Shader().preview
            assertSame(device.failure, assertThrows(AssertionError::class.java) { preview.sync() })
            preview.assertUnbound()
            preview.close()
        }
    }

    @Test
    fun viewportRetriesResizeAndReleasesTheTargetOnce() {
        val environment = DesktopEnvironment(Path.of("."), 1280, 720)
        val model = GraphEditorModelRef(GraphEditorModel(SimpleNodeRegistry()))
        val panel = ViewportPanel(environment, OrbitCamera(), model)
        var attempts = 0
        var closes = 0
        val target = object : RenderTarget(true) {
            override fun resize(w: Int, h: Int, checkError: Boolean) {
                if (++attempts == 1) error("resize")
                width = w
                height = h
            }

            override fun destroyBuffers() {
                closes++
            }
        }
        panel.javaClass.getDeclaredField("target").apply { isAccessible = true }.set(panel, target)
        assertThrows(IllegalStateException::class.java) { panel.updateTexture(640f, 360f) }
        assertSame(target, panel.renderTarget())
        assertEquals(640 to 360, target.width to target.height)
        assertEquals(0L, panel.updateTexture(640f, 360f))
        assertEquals(2, attempts)
        panel.close()
        panel.close()
        assertEquals(1, closes)
        assertThrows(IllegalStateException::class.java) { panel.renderTarget() }
    }
}
