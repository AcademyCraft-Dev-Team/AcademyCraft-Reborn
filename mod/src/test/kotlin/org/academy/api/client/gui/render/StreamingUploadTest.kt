package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.MeshData
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import com.mojang.renderpearl.api.commands.GpuFence
import com.mojang.renderpearl.api.pipeline.IndexType
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.textures.GpuTextureView
import com.mojang.renderpearl.api.vertex.VertexFormat
import net.minecraft.client.renderer.DynamicGpuDataStorage.DynamicGpuData
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.RoundedRectWidget
import org.academy.api.client.render.Render
import org.academy.api.client.render.UniformPayload
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.ByteBuffer

class StreamingUploadTest {
    @Test
    fun `old views survive missing and incomplete fences and close exactly once`() = FrameReplay().use {
        var available = false
        val fence = Fence()
        val queue = UiRetirementQueue { check(available); fence }
        val log = mutableListOf<String>()
        queue.retire { log += "first" }
        queue.poll()
        available = true
        queue.retire { log += "second" }
        queue.poll()
        queue.poll()
        assertTrue(log.isEmpty())
        fence.done = true
        queue.poll()
        assertEquals(listOf("first", "second"), log)
        queue.retire { log += "shutdown" }
        queue.shutdown()
        queue.shutdown()
        assertEquals(listOf("first", "second", "shutdown"), log)
        assertEquals(1, fence.releases)
    }

    @Test
    fun `normal widget trees reuse unchanged geometry while one sibling animates`() = Device().use { device ->
        val root = FrameLayoutWidget()
        val left = FillWidget(-1)
        val right = FillWidget(-1)
        root.addChild("left", left)
        root.addChild("right", right)
        root.layout(0f, 0f, 60f, 20f)
        left.layout(0f, 0f, 20f, 20f)
        right.layout(20f, 0f, 40f, 20f)
        right.revealX = 0.5f
        val window = UiSampleWindow(0L, 5)
        val key = UiSampleWindow.Root("screen", "test", 1, 1, 1)
        fun draw(frame: Long): List<GpuBufferSlice> {
            val canvas = Canvas()
            canvas.drawWidget(root)
            val plan = BatchProcessor.plan(canvas.commands, RenderMode.NORMAL, RenderViewport.UNBOUNDED)
            assertEquals(2, plan.size)
            val slices = mutableListOf<GpuBufferSlice>()
            window.record(frame, key) {
                device.executor.beginFrame(RenderMode.NORMAL)
                device.executor.executePlan(plan, NoUniforms) { calls ->
                    assertEquals(canvas.commands.map { it.scissorRect }, calls.map { it.scissorArea })
                    slices.addAll(calls.map { it.vertexSlices.single() })
                }
            }
            return slices
        }

        val first = draw(0)
        right.revealX = 0.75f
        assertEquals(first, draw(1))
        device.fences.first().done = true
        right.alpha = 0.5f
        val faded = draw(2)
        assertEquals(first.first(), faded.first())
        assertNotEquals(first.last(), faded.last())
        right.translationX = 3f
        val moved = draw(3)
        assertEquals(first.first(), moved.first())
        assertNotEquals(faded.last(), moved.last())
        assertEquals(listOf(0L until 128, 128L until 192, 192L until 256), device.buffers.single().ranges)
        right.setColor(0xff00ff00.toInt())
        val changed = draw(4)
        assertEquals(2, device.buffers.size)
        assertTrue(changed.all { it.buffer() === device.buffers.last() })
        assertEquals(0, device.buffers.first().releases)
        val samples = window.samples()
        assertEquals(listOf(2L, 0L, 1L, 1L, 2L), samples.map { it.counters.getOrDefault("meshesBuilt", 0L) })
        assertEquals(
            listOf(128L, 0L, 64L, 64L, 128L),
            samples.map { it.counters.getOrDefault("vertexUploadBytes", 0L) })
        assertTrue(samples.all { it.counters["meshesBuilt"] == it.counters["meshesReleased"] })
    }

    @Test
    fun `same planned batches reuse resident geometry`() = Device().use { device ->
        val command = FillRectDrawCommand(1f, 1f, 1f, 1f, 1f, 1f)
        val batch = BatchProcessor.DrawBatch(SubmittedCommand(command, PoseStack().last(), null), null)
        val window = UiSampleWindow(0, 2)
        val root = UiSampleWindow.Root("screen", "stable", 1, 1, 1)
        repeat(2) { frame ->
            window.record(frame.toLong(), root.copy(rootGeneration = frame.toLong() + 1)) {
                device.executor.beginFrame(RenderMode.NORMAL)
                device.executor.executePlan(listOf(batch), NoUniforms) {}
            }
        }

        val samples = window.samples()
        assertEquals(listOf(1L, 0L), samples.map { it.counters.getOrDefault("meshesBuilt", 0L) })
        assertEquals(listOf(0L, 1L), samples.map { it.counters.getOrDefault("residentBatches", 0L) })
    }

    @Test
    fun `a hit cannot cross a rotation caused by a pending range beyond the wrap point`() = Device().use { device ->
        repeat(4) { device.quad() }
        device.fences.first().done = true
        val op = SubmittedCommand(FillRectDrawCommand(1f, 1f, 1f, 1f, 1f, 1f), PoseStack().last(), null)
        val batch = BatchProcessor.DrawBatch(op, null)
        device.executor.beginFrame(RenderMode.NORMAL)
        device.executor.executePlan(listOf(batch), NoUniforms) {
            assertSame(device.buffers.single(), it.single().vertexSlices.single().buffer())
        }
        device.executor.beginFrame(RenderMode.NORMAL)
        device.executor.executePlan(listOf(batch, batch), NoUniforms) { calls ->
            assertEquals(2, device.buffers.size)
            assertEquals(2, calls.size)
            assertTrue(calls.all { it.vertexSlices.single().buffer() === device.buffers.last() })
        }
    }

    @Test
    fun `custom commands stay dynamic and reference mode never reuses a previous upload`() = Device().use { device ->
        val fill = FillRectDrawCommand(1f, 1f, 1f, 1f, 1f, 1f)
        var builds = 0
        val custom = object : DrawCommand(fill.pipeline, emptyList(), emptyList()) {
            override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) {
                builds++
                fill.generateVertices(writer, pose, alphaMul)
            }
        }
        val batch = BatchProcessor.DrawBatch(SubmittedCommand(custom, PoseStack().last(), null), null)
        repeat(2) {
            device.executor.beginFrame(RenderMode.NORMAL)
            device.executor.executePlan(listOf(batch), NoUniforms) {}
        }
        assertEquals(2, builds)
        val stable = BatchProcessor.DrawBatch(SubmittedCommand(fill, PoseStack().last(), null), null)
        for (mode in listOf(RenderMode.NORMAL, RenderMode.NORMAL, RenderMode.REFERENCE)) {
            device.executor.beginFrame(mode)
            device.executor.executePlan(listOf(stable), NoUniforms) {}
        }
        assertEquals(4, device.buffers.single().ranges.size)
    }

    private class Buffer(val capacity: Long) : GpuBuffer {
        private val data = ByteBuffer.allocate(capacity.toInt())
        var failMap = false
        var releases = 0
        val ranges = mutableListOf<LongRange>()

        override fun usage() = GpuBuffer.USAGE_VERTEX or GpuBuffer.USAGE_MAP_WRITE
        override fun size() = capacity
        override fun isClosed() = releases != 0
        override fun close() {
            releases++
        }

        override fun map(offset: Long, length: Long, read: Boolean, write: Boolean): GpuBufferSlice.MappedView {
            check(!isClosed && !failMap) { "map" }
            ranges += offset until offset + length
            return GpuBufferSlice.MappedView(slice(offset, length), data.slice(offset.toInt(), length.toInt())) {}
        }
    }

    private class Fence : GpuFence {
        var done = false
        var onClose: () -> Unit = {}
        var releases = 0
        override fun awaitCompletion(timeoutNS: Long) = done
        override fun close() {
            releases++
            onClose()
        }
    }

    private class Device : AutoCloseable {
        val buffers = mutableListOf<Buffer>()
        val fences = mutableListOf<Fence>()
        var failFence = false
        val executor = CommandExecutor(256, { Buffer(it).also(buffers::add) }, {
            check(!failFence) { "fence" }
            Fence().also(fences::add)
        }, isolationLimit = 256)
        private val builder = ByteBufferBuilder(256)
        private val releases = mutableListOf<Int>()

        private fun batch(stride: Int, count: Int): PendingBatch {
            val format = VertexFormat.builder(0).addAttribute("Position", stride, GpuFormat.RGB32_FLOAT).build()
            builder.reserve(stride * count)
            val state = MeshData.DrawState(format, count, 6, PrimitiveTopology.QUADS, IndexType.SHORT)
            val id = releases.size
            releases.add(0)
            val mesh = object : MeshData(checkNotNull(builder.build()), state) {
                override fun close() {
                    releases[id]++
                    super.close()
                }
            }
            return PendingBatch(
                listOf(mesh), listOf(0), Render.RenderPipelines.POS_COLOR, null, emptyList(), emptyList(), 6, stride, 1
            )
        }

        fun quad(submit: (List<CommandExecutor.DrawCall>) -> Unit = {}) = executor.execute(listOf(batch(16, 4)), submit)

        fun mixed() = executor.execute(listOf(batch(12, 4), batch(60, 2))) { calls ->
            assertEquals(listOf(72L, 120L), calls.map { it.vertexSlices.single().offset() })
        }

        fun partial() = executor.execute(listOf(batch(16, 2), batch(16, 2))) { calls ->
            assertEquals(2, calls.size)
            error("draw 2")
        }

        override fun close() {
            fences.forEach { it.done = true }
            executor.pollRetiredResources()
            executor.close()
            executor.close()
            builder.close()
            assertEquals(List(releases.size) { 1 }, releases)
            assertEquals(List(fences.size) { 1 }, fences.map { it.releases })
            assertEquals(List(buffers.size) { 1 }, buffers.map { it.releases })
        }
    }

    @Test
    fun `mapping failure reuses the reservation without evicting earlier work`() = Device().use { device ->
        device.quad()
        val buffer = device.buffers.single()
        buffer.failMap = true
        assertEquals("map", assertThrows<IllegalStateException> { device.mixed() }.message)
        assertEquals(CommandExecutor.Capacity(256, 64, 0, 0), device.executor.capacity())
        buffer.failMap = false
        device.mixed()
        assertEquals(listOf(0L until 64, 64L until 240), buffer.ranges)
    }

    @Test
    fun `wraparound after success or partial submission waits for exactly the overlapping range`() {
        for (partial in listOf(false, true)) for (done in listOf(false, true)) {
            Device().use { device ->
                if (partial) assertEquals("draw 2", assertThrows<IllegalStateException> { device.partial() }.message)
                else device.quad()
                val first = device.buffers.single()
                device.mixed()
                assertEquals(240L, device.executor.capacity().inFlight)
                device.fences.first().done = done
                device.quad {
                    val slice = it.single().vertexSlices.single()
                    assertEquals(0L, slice.offset())
                    assertEquals(done, slice.buffer() === first)
                }
                assertEquals(if (done) 1 else 2, device.buffers.size)
                assertEquals(if (done) 0L else 256L, device.executor.capacity().retired)
                assertEquals(0, first.releases)
            }
        }
    }

    @Test
    fun `a hidden root retires a rotated buffer on updates without another submission`() = FrameReplay().use { host ->
        Device().use { device ->
            val cancel = device.executor.pollAfterUpdate()
            try {
                device.quad()
                device.mixed()
                device.quad()
                val first = device.buffers.first()
                device.fences[0].done = true
                host.frame(0)
                assertEquals(0, first.releases)
                device.fences[1].done = true
                host.frame(1)
                host.frame(2)
                assertEquals(1, first.releases)
                assertEquals(CommandExecutor.Capacity(256, 64, 0, 0), device.executor.capacity())
            } finally {
                cancel()
            }
        }
    }

    @Test
    fun `missing fence quarantines even a buffer without older draws until recovery completes`() {
        for (partial in listOf(false, true)) Device().use { device ->
            device.failFence = true
            val failure = assertThrows<IllegalStateException> {
                if (partial) device.partial() else device.quad()
            }
            assertEquals(if (partial) "draw 2" else "fence", failure.message)
            if (partial) assertEquals("fence", failure.suppressed.single().message)
            val old = device.buffers.single()
            assertThrows<IllegalStateException> { device.quad() }
            assertEquals(CommandExecutor.Capacity(0, 0, 0, 256), device.executor.capacity())
            device.failFence = false
            device.executor.pollRetiredResources()
            assertEquals(0, old.releases)
            device.fences.single().done = true
            device.quad()
            assertEquals(1, old.releases)
            assertNotSame(old, device.buffers.last())
        }
    }

    @Test
    fun `second uniform failure releases both built meshes and the next recording is clean`() {
        val canvas = Canvas()
        repeat(2) { RoundedRectWidget().apply { layout(0f, 0f, 10f, 10f) }.render(canvas) }
        val buffer = Buffer(4096)
        var writes = 0
        val uploader = object : BatchProcessor.UboUploader {
            override fun <T : DynamicGpuData> upload(payload: UniformPayload<T>): GpuBufferSlice {
                if (++writes == 2) error("uniform")
                return buffer.slice()
            }
        }
        val window = UiSampleWindow(1, 1)
        window.record(1, UiSampleWindow.Root("screen", "upload", 1, 1, 1)) {
            assertEquals("uniform", assertThrows<IllegalStateException> {
                BatchProcessor.process(canvas.commands, uploader, RenderMode.REFERENCE)
            }.message)
        }
        val counts = window.samples().single().counters
        assertEquals(2L, counts["meshesBuilt"])
        assertEquals(2L, counts["meshesReleased"])
        BatchProcessor.process(canvas.commands.take(1), uploader).single().use {
            assertEquals(4 * it.vertexStride, it.bytes().size)
        }
    }

    @Test
    fun `retirement reports the first close failure after draining fenced and pending owners`() = FrameReplay().use {
        val fence = Fence()
        val queue = UiRetirementQueue { fence }
        val released = mutableListOf<String>()
        queue.retire { released += "first"; error("first") }
        queue.retire { released += "second" }
        queue.poll()
        queue.retire { released += "pending"; error("pending") }
        val failure = assertThrows<IllegalStateException> { queue.shutdown() }
        queue.shutdown()
        assertEquals("first", failure.message)
        assertEquals("pending", failure.suppressed.single().message)
        assertEquals(1, fence.releases)
        assertEquals(listOf("first", "second", "pending"), released)
    }

    @Test
    fun `a throwing fence is released once and cannot strand other fences or buffers`() {
        var closed = 0
        val device = Device()
        device.use {
            device.quad()
            device.quad()
            device.fences.first().onClose = { closed++; error("fence") }
            assertEquals("fence", assertThrows<IllegalStateException> { device.executor.close() }.message)
            device.executor.close()
            assertEquals(1, closed)
            assertEquals(listOf(1, 1), device.fences.map { it.releases })
            assertEquals(1, device.buffers.single().releases)
        }
    }

    @Test
    fun `poll removes completed fences before calling a failing release`() = Device().use { device ->
        device.quad()
        val fence = device.fences.single()
        fence.done = true
        fence.onClose = { error("poll") }
        assertEquals("poll", assertThrows<IllegalStateException> { device.executor.pollRetiredResources() }.message)
        fence.onClose = {}
        device.executor.pollRetiredResources()
        assertEquals(1, fence.releases)
        assertEquals(0L, device.executor.capacity().inFlight)
    }

    @Test
    fun `cached screen to recipe to missing and failed slots to recovery never revives an old plan or view`() {
        val renderer = TestItemRenderer()
        val viewport = RenderViewport(32, 32, 16f, 16f)
        val contract = UiRecordingContract()
        val target = Any()
        val item = TestItem("recipe")
        val canvas = Canvas(viewport = viewport)
        canvas.submit(FillRectDrawCommand(4f, 4f, 1f, 0f, 0f, 1f))
        val stable = canvas.commands.toList()
        val views = mutableListOf<GpuTextureView>()
        var clears = 0
        UiEnvironment.bind(ItemHost(renderer)).use {
            Device().use { device ->
                ItemCommandResolver().use { resolver ->
                    fun draw(frame: Long, recipe: Boolean): List<BatchProcessor.DrawBatch> {
                        val commands = if (recipe) stable + stable.single().copy(
                            command = checkNotNull(item.extract()), commandIndex = 1
                        ) else stable
                        val packet = UiRecording(commands, emptyList(), viewport, 2f, frame)
                        var plan = emptyList<BatchProcessor.DrawBatch>()
                        val result = contract.submit(packet, target, frame, 32, 32, true, { clears++ }) {
                            plan = contract.prepare(
                                packet, resolver.prepare(packet), emptyList(), RenderMode.NORMAL,
                                BatchProcessor.PlanningOptions(), true
                            ).single().batches
                            device.executor.beginFrame(RenderMode.NORMAL)
                            device.executor.executePlan(plan, NoUniforms) { calls ->
                                for (call in calls) call.textures.forEach { views += it.view }
                            }
                            true
                        }
                        assertEquals(UploadResult.CONSUMED, result)
                        if (recipe) assertTrue(contract.planCache.prefix.isEmpty())
                        return plan
                    }

                    val first = draw(1, false)
                    assertSame(first, draw(2, false))
                    assertEquals(2, draw(3, true).size)
                    renderer.missing = true
                    assertEquals(1, draw(4, true).size)
                    renderer.failures += "prepare"
                    assertEquals("prepare", assertThrows<IllegalStateException> { draw(5, true) }.message)
                    assertEquals(1, clears)
                    renderer.missing = false
                    renderer.failures.clear()
                    assertEquals(2, draw(6, true).size)
                    assertEquals(renderer.pages.map { it.slot.view }, views)
                    assertEquals(2, views.size)
                    assertNotSame(views.first(), views.last())
                    val back = draw(7, false)
                    assertNotSame(first.single(), back.single())
                    assertSame(back, draw(8, false))
                }
                assertEquals(renderer.pages, renderer.retired)
            }
        }
    }
}
