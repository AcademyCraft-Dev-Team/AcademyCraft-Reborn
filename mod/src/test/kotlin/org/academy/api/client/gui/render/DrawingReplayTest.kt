package org.academy.api.client.gui.render

import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import net.minecraft.client.renderer.DynamicGpuDataStorage.DynamicGpuData
import org.academy.api.client.gui.chrome.TerminalFrameWidget
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.RoundedRectData
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.widget.*
import org.academy.api.client.render.UniformPayload
import org.joml.Matrix4f
import org.joml.Vector2f
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal fun WidgetContainer.layoutIfDirty(w: Float, h: Float) {
    if (!isLayoutDirty) return
    measure(MeasureSpec(MeasureSpec.Mode.EXACTLY, w), MeasureSpec(MeasureSpec.Mode.EXACTLY, h))
    layout(0f, 0f, w, h)
}

internal fun Canvas.quads(): List<ByteArray> {
    val batches = BatchProcessor.process(commands, NoUniforms, mode)
    return try {
        batches.flatMap { batch ->
            val bytes = batch.bytes()
            assertEquals(batch.indexCount / 6 * 64, bytes.size)
            List(bytes.size / 64) { bytes.copyOfRange(it * 64, it * 64 + 64) }
        }
    } finally {
        batches.forEach(PendingBatch::close)
    }
}

class DrawingReplayTest {
    private val buffer = object : GpuBuffer {
        override fun size() = 4096L
        override fun usage() = GpuBuffer.USAGE_UNIFORM
        override fun isClosed() = false
        override fun map(offset: Long, length: Long, read: Boolean, write: Boolean) = error("unexpected map")
        override fun close() = Unit
    }

    @Test
    fun `R1 equal hashes alone cannot share the first uniform`() {
        fun record(width: Float, blur: Float) = RoundedRectWidget().apply {
            layout(0f, 0f, 10f, 10f)
            borderWidth = width
            shadowBlur = blur
        }

        val first = record(1f, 1.96875f)
        val other = record(1.03125f, 1f)
        for (second in listOf(first, other)) {
            val canvas = Canvas()
            first.render(canvas)
            canvas.pose().translate(32f, 0f)
            second.render(canvas)
            val (a, b) = canvas.commands
            assertEquals(a.resourceKey, b.resourceKey)
            val uploads = mutableListOf<UniformPayload<*>>()
            val batches = BatchProcessor.process(canvas.commands, object : BatchProcessor.UboUploader {
                override fun <T : DynamicGpuData> upload(payload: UniformPayload<T>): GpuBufferSlice {
                    uploads.add(payload)
                    return buffer.slice(0, payload.size.toLong())
                }
            })
            try {
                assertEquals(if (second === first) 1 else 2, batches.size)
                assertEquals(12, batches.sumOf { it.indexCount })
                assertEquals((a.command.uniforms + b.command.uniforms).distinct(), uploads)
            } finally {
                batches.forEach(PendingBatch::close)
            }
        }
    }

    @Test
    fun `R9 rounded rectangle freezes caller vectors and bounds together`() {
        val rect = RoundedRectWidget().apply { layout(0f, 0f, 20f, 20f) }
        fun submit() = Canvas().also(rect::render).commands.single().command
        val old = submit()
        val data = old.uniforms.single().data as RoundedRectData
        rect.shadowOffset.x = 8f
        rect.cornerRadius.x = 20f
        assertEquals(0f, data.shadowOffset.x)
        assertEquals(4f, data.cornerRadius.x)
        assertEquals(21f, old.localBounds()!!.right)
        rect.shadowOffset = Vector2f(8f, 0f)
        val next = submit()
        assertEquals(29f, next.localBounds()!!.right)
        assertEquals(8f, (next.uniforms.single().data as RoundedRectData).shadowOffset.x)
    }

    @Test
    fun `R2 endpoints stay fractional until physical conversion`() {
        val logical = ScissorRect.fromLocal(0f, 0f, 10f, 8f, Matrix4f().translation(0.75f, 0f, 0f))
        assertEquals(ScissorRect(0.75f, 0f, 10f, 8f), logical)
        val viewport = RenderViewport(32, 32, 16f, 16f)
        assertEquals(PixelBox(1, 0, 22, 16), viewport.pixels(logical))
        val clipped = viewport.pixels(ScissorRect(-1.125f, 1.5f, 4.5f, 4f))
        assertEquals(PixelBox(0, 3, 7, 11), clipped)
        assertEquals(21, viewport.height - clipped.bottom)
        assertEquals(
            PixelBox(0, 1, 5, 7),
            RenderViewport(20, 20, 16f, 16f).pixels(ScissorRect(-1.125f, 1.5f, 4.5f, 4f))
        )
    }

    @Test
    fun `R2b intersections precede rounding`() {
        val canvas = Canvas()
        canvas.clipRect(0.75f, 0f, 10.75f, 8f)
        canvas.clipRect(10.125f, 0f, 11.125f, 8f)
        assertEquals(ScissorRect(10.125f, 0f, 0.625f, 8f), canvas.currentScissor())
        assertEquals(PixelBox(20, 0, 22, 16), RenderViewport(32, 32, 16f, 16f).pixels(canvas.currentScissor()!!))
        canvas.disableScissor()
        canvas.disableScissor()
        canvas.clipRect(0f, 0f, 10.125f, 8f)
        canvas.clipRect(10.25f, 0f, 11.25f, 8f)
        assertTrue(canvas.isClippedOut())
    }

    @Test
    fun `R2c rotated lines collapse but mirrors and tiny areas survive`() {
        val pose = Matrix4f().translation(10f, 0f, 0f)
        val rotated = Matrix4f(pose).rotateZ(0.7853982f)
        assertTrue(ScissorRect.fromLocal(0f, 0f, 0f, 8f, rotated).isEmpty)
        assertTrue(ScissorRect.fromLocal(0f, 0f, 10f, 8f, rotated.scale(0f, 1f, 1f)).isEmpty)
        assertFalse(ScissorRect.fromLocal(0f, 0f, 10f, 8f, Matrix4f().scaling(1e-8f, 1f, 1f)).isEmpty)
        assertEquals(ScissorRect(0f, 0f, 10f, 8f), ScissorRect.fromLocal(0f, 0f, 10f, 8f, pose.scale(-1f, 1f, 1f)))
    }

    @Test
    fun `R3 local clip follows translation and a changing ancestor`() {
        val root = object : FrameLayoutWidget() {
            override fun renderInternal(context: Canvas) {
                context.clipRect(2f, 0f, 8f, 8f)
                context.submit(FillRectDrawCommand(10f, 8f, 1f, 1f, 1f, 1f))
                context.disableScissor()
            }
        }

        fun record(x: Float, end: Float, mode: RenderMode = RenderMode.NORMAL) = Canvas(mode).apply {
            clipRect(0f, 0f, end, 8f)
            pose().translate(x, 0f)
            root.render(this)
        }.commands.single().scissorRect
        assertEquals(ScissorRect(2f, 0f, 6f, 8f), record(0f, 20f))
        val moved = record(10f, 15f)
        assertEquals(ScissorRect(12f, 0f, 3f, 8f), moved)
        assertEquals(moved, record(10f, 15f, RenderMode.REFERENCE))
        assertEquals(ScissorRect(12f, 0f, 6f, 8f), record(10f, 20f))
    }

    @Test
    fun `R7 singular recording cannot poison recovery`() {
        val root = FrameLayoutWidget().apply {
            background = ColorDrawable(-1)
            layoutIfDirty(10f, 10f)
            scaleX = 0f
        }
        root.render(Canvas())
        root.scaleX = 1f
        val pose = Canvas().also(root::render).commands.single().pose.pose()
        assertTrue(pose.isFinite)
        assertEquals(Matrix4f(), pose)
    }

    @Test
    fun `R4 progress alpha and range affect both emitted quads`() {
        val bar = ProgressBarWidget().apply { setProgress(50f) }
        val root = FrameLayoutWidget().apply {
            addChild("bar", bar)
            alpha = 0.5f
            layoutIfDirty(20f, 10f)
        }

        fun record() = Canvas().apply { alpha().push(0.5f); root.render(this) }
        bar.alpha = 0f
        assertTrue(record().quads().all { it[15].toInt() == 0 })
        bar.alpha = 0.5f
        assertEquals(listOf(8, 31), record().quads().map { it[15].toInt() and 255 })
        bar.isRenderDirty = false
        bar.setMax(200f)
        assertTrue(bar.isRenderDirty)
        assertEquals(6f, record().commands.last().command.localBounds()!!.right)
    }

    @Test
    fun `custom chrome and clipped blur use the same pose and opacity across mode changes`() {
        val panel = BlurPanelWidget(8f).apply {
            background = ColorDrawable(-1)
            origin = 0f
            scaleX = 2f
            translationX = 10.25f
            alpha = 0.5f
        }
        val chrome = TerminalFrameWidget(-1, -1, -1, -1).apply {
            origin = 0f
            scaleY = 0.5f
            alpha = 0.5f
        }
        val root = FrameLayoutWidget().apply {
            alpha = 0.5f
            addChild("blur", panel)
            addChild("chrome", chrome)
            layoutIfDirty(20f, 12f)
        }
        for (mode in listOf(RenderMode.NORMAL, RenderMode.REFERENCE, RenderMode.NORMAL)) {
            repeat(2) {
                val canvas = Canvas(mode)
                canvas.alpha().push(0.5f)
                canvas.drawWidget(root)
                assertEquals(
                    BlurRegion(10.25f, 0f, 9.75f, 12f, 8f, bounds = ScissorRect(10.25f, 0f, 40f, 12f)),
                    canvas.blurRegions.single()
                )
                assertEquals(2f, canvas.commands.first().pose.pose().m00())
                assertEquals(0.5f, canvas.commands.last().pose.pose().m11())
                val quads = canvas.quads()
                assertTrue(quads.size > 1)
                assertTrue(quads.all { it[15].toInt() == 31 })
            }
        }
        panel.alpha = 0f
        assertTrue(Canvas().apply { drawWidget(root) }.blurRegions.isEmpty())
        panel.alpha = 1f
        panel.blurRadius = 0f
        assertTrue(Canvas().apply { drawWidget(root) }.blurRegions.isEmpty())
    }

    @Test
    fun `cached uniform opacity is recorded again when a vertex multiplier cannot change it`() {
        val shape = BlendQuadWidget().apply {
            layout(0f, 0f, 20f, 10f)
            drawLine = false
        }
        val root = object : FrameLayoutWidget() {
            override fun renderInternal(context: Canvas) = shape.render(context)
        }
        for (alpha in listOf(1f, 0.5f, 0.25f, 1f)) {
            root.alpha = alpha
            val command = Canvas().also(root::render).commands.single().command
            assertEquals(alpha, (command.uniforms.single().data as BlendQuadWidget.SDFData).fillColor.w)
        }
    }

    @Test
    fun `R15 repeated rows fade independently and preserve the caller bypass`() {
        val wheel = object : WheelPickerWidget() {
            override fun computeItemScale(distanceRatio: Float) = 1f - distanceRatio * 0.07f
        }.apply {
            isCyclic = true
            isCurtain = true
            visibleItemCount = 7
            itemSpace = 2f
        }
        for (i in 0..1) {
            wheel.addChild("$i", object : FrameLayoutWidget() {
                override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
                    setMeasuredDimension(80f, 16f)
                }
            }.apply {
                background = ColorDrawable(if (i == 0) 0xffff0000.toInt() else 0xff00ff00.toInt())
                bypassRenderCache = i == 0
            })
        }
        wheel.layoutIfDirty(96f, 128f)
        val samples = UiSampleWindow(1, 2, traceDraws = true)
        val root = UiSampleWindow.Root("hud", "wheel", 1, 1, 1)
        for (id in 1L..2L) {
            lateinit var canvas: Canvas
            samples.record(id, root) {
                canvas = measure(UiSampleWindow.Stage.RECORD) { Canvas().apply { drawWidget(wheel) } }
            }
            val draws = BatchProcessor.plan(canvas.commands, canvas.mode, RenderViewport.UNBOUNDED)
                .flatMap { it.ops }.map { checkNotNull(it.occurrence) }
            assertEquals(listOf("1:1", "0:1", "1:2", "0:2", "1:3", "0:3", "1:4"), draws.take(7).map {
                "${it.path.substringAfterLast('/')}:${it.ordinal}"
            })
            assertEquals(wheel.nodeId, draws.last().nodeId)
            assertTrue(draws.all { it.frameId == id && it.root == root })
            val quads = canvas.quads()
            assertEquals(8, quads.size)
            assertEquals(listOf(0, 255, 0, 255, 0, 255, 0), quads.take(7).map { it[12].toInt() and 255 })
            val alphas = quads.map { it[15].toInt() and 255 }
            assertEquals(listOf(38, 50, 153, 255, 153, 50, 38, 51), alphas)
            assertTrue(wheel.children.getValue("0").bypassRenderCache)
            assertFalse(wheel.children.getValue("1").bypassRenderCache)
        }
        for (sample in samples.samples()) {
            assertEquals(5, sample.occurrences.count { it.path == "wheel/0" })
            assertEquals(6, sample.occurrences.count { it.path == "wheel/1" })
        }
    }
}
