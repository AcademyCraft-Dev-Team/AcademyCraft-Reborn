package org.academy.desktop.platform

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import org.academy.api.client.gui.command.ItemStackDrawCommand
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.environment.UiItemRenderer
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.SeekBarWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.render.graph.registry.SimpleNodeRegistry
import org.academy.api.client.render.shader.codegen.GlslNodeRegistry
import org.academy.api.client.render.shader.nodes.ShaderNodes
import org.academy.desktop.grapheditor.canvas.GraphEditorModel
import org.academy.desktop.grapheditor.canvas.GraphEditorModelRef
import org.academy.desktop.grapheditor.preview.ShaderPreview
import org.academy.desktop.grapheditor.viewport.OrbitCamera
import org.academy.desktop.grapheditor.viewport.ViewportPanel
import org.lwjgl.sdl.SDLEvents.*
import org.lwjgl.sdl.SDL_Event
import org.slf4j.LoggerFactory
import java.nio.file.Path

fun main(args: Array<String>) {
    val project = Path.of(args.single { it.startsWith("--project-root=") }.substringAfter('='))
    val scenario = checkNotNull(System.getenv("ACADEMY_DESKTOP_SMOKE"))
    check(Path.of("").toAbsolutePath().endsWith("build/ui-smoke/$scenario"))
    val empty = scenario == "empty"
    val environment = DesktopEnvironment(project, 1600, 900, if (empty) null else 1.25f)
    val previous = UiEnvironment.get()
    if (scenario == "failure") {
        val app = FailingApp(environment)
        val failure = runCatching { DesktopApplication.run(app, environment) }.exceptionOrNull()
        check(UiEnvironment.get() === previous)
        app.verify(failure)
    } else {
        val app = DesktopUiSmoke(environment, empty)
        DesktopApplication.run(app, environment)
        check(UiEnvironment.get() === previous)
        check(app.quitRequested())
        app.verify()
    }
}

private class FailingApp(private val environment: DesktopEnvironment) : EditorApp {
    override var title = "Desktop UI failure smoke"
    private var skippedItems = 0
    private val root = object : FrameLayoutWidget(), UiItemRenderer.Source {
        override val stack: ItemStack get() = error("Desktop must not read a game stack")

        override fun renderInternal(context: Canvas) {
            check(environment.itemRenderer == null)
            check(ItemStackDrawCommand.extract(this, 16f, 16f, 1f) == null)
            skippedItems++
            super.renderInternal(context)
        }
    }
    private val views = mutableListOf<GpuTextureView>()
    private val drawFailure = IllegalStateException("drawing")
    private val disposeFailure = IllegalStateException("disposal")
    private var disposals = 0

    override fun createRoot(): FrameLayoutWidget = root

    override fun renderBackground(target: RenderTarget) {
        check(UiEnvironment.get() === environment && root.isAttached())
        val icon = Identifier.fromNamespaceAndPath("academy", "textures/ability/accelerator/icon.png")
        val view = environment.loadTexture(icon)
        check(view === environment.loadTexture(icon) && view.getWidth(0) > 1)
        views += view
        views += environment.loadTexture(icon.withPath("missing.png"))
        views += checkNotNull(target.colorTextureView)
        throw drawFailure
    }

    override fun onDispose() {
        disposals++
        check(!root.isAttached() && UiEnvironment.get() === environment)
        throw disposeFailure
    }

    fun verify(failure: Throwable?) {
        if (failure !== drawFailure) throw IllegalStateException("Expected a drawing failure", failure)
        if (failure.suppressed.singleOrNull() !== disposeFailure) throw failure
        check(skippedItems == 1)
        check(disposals == 1 && views.size == 3 && views.all { it.isClosed && it.texture().isClosed })
        check(FontRepository.glyphExecutor.isShutdown)
        LoggerFactory.getLogger(javaClass).info(
            "DESKTOP_FAILURE_SMOKE_PASSED views={} disposals={} skippedItems={}", views.size, disposals, skippedItems
        )
    }
}

private class DesktopUiSmoke(private val environment: DesktopEnvironment, private val empty: Boolean) : EditorApp {
    override var title = "Desktop UI smoke"
    private val logger = LoggerFactory.getLogger(javaClass)
    private val root = FrameLayoutWidget()
    private val slider = object : SeekBarWidget() {
        val tracking get() = isDragging
        var releases = 0
        val drags = mutableListOf<Pair<Double, Double>>()

        override fun onMouseDragged(event: MouseEvent) {
            drags += event.dragX to event.dragY
            super.onMouseDragged(event)
        }

        override fun onMouseReleased(event: MouseEvent) {
            releases++
            super.onMouseReleased(event)
        }
    }
    private var frames = 0
    private var hiddenFrames = 0
    private var restoring = false
    private var step = 0
    private var resizes = 0
    private var initialResizes = 0
    private var previous: RenderTarget? = null
    private val views = mutableListOf<GpuTextureView>()
    private val edges = mutableMapOf<Int, Int>()

    override fun createRoot(): FrameLayoutWidget {
        if (!empty) {
            slider.setBarColors(0xff0000ff.toInt(), 0xffff0000.toInt())
            root.addChild("panel", FrameLayoutWidget().apply {
                layoutParams = FrameLayoutWidget.LayoutParams().size(100f, 20f).margin(600f, 350f, 0f, 0f)
                clipChildren = true
                addChild("slider", slider)
                addChild("label", TextWidget("UI").apply { isEnabled = false })
            })
        }
        return root
    }

    override fun onResize(guiScaledWidth: Int, guiScaledHeight: Int) {
        resizes++
        logger.info(
            "DESKTOP_RESIZE count={} scale={} gui={}x{}",
            resizes,
            environment.guiScale,
            guiScaledWidth,
            guiScaledHeight
        )
    }

    private fun checkGraphPreview() {
        val registry = SimpleNodeRegistry()
        val glsl = GlslNodeRegistry()
        ShaderNodes.registerAll(registry, glsl)
        repeat(3) {
            val model = GraphEditorModel(registry)
            val ref = GraphEditorModelRef(model)
            val source = model.addNode("texture.sample", 0f, 0f)
            val output = model.addNode("output.color", 0f, 0f)
            check(model.connect(source.id, "rgba", output.id, "color"))
            if (output.id !in model.outputNodeIds) model.outputNodeIds.add(output.id)
            val viewport = ViewportPanel(environment, OrbitCamera(), ref)
            val preview = ShaderPreview(ref, registry, glsl, environment::loadTexture)
            val target = viewport.renderTarget()
            val old = checkNotNull(target.colorTextureView)
            try {
                preview.render(target)
                check(preview.error == null) { preview.error.orEmpty() }
                source.properties["texture"] = "academy:textures/ability/accelerator/icon.png"
                model.markDirty()
                preview.render(target)
                check(preview.error == null) { preview.error.orEmpty() }
            } finally {
                preview.close()
                preview.close()
                viewport.close()
                viewport.close()
            }
            check(old.isClosed)
            check(!environment.loadTexture(Identifier.parse("academy:textures/ability/accelerator/icon.png")).isClosed)
        }
        logger.info("GRAPH_PREVIEW_PASSED cycles=3")
    }

    private fun push(type: Int, x: Int = 0, y: Int = 0) {
        SDL_Event.calloc().use { event ->
            when (type) {
                SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> event.button().type(type).button(1)
                    .x(x.toFloat()).y(y.toFloat())

                SDL_EVENT_MOUSE_MOTION -> event.motion().type(type).x(x.toFloat()).y(y.toFloat())
                else -> event.window().type(type).data1(x).data2(y)
            }
            check(SDL_PushEvent(event))
        }
    }

    override fun onFrame(partialTick: Float) {
        check(++frames < 300) { "Desktop timeout step=$step edges=$edges" }
        if (!empty && step == 10 && !restoring) {
            hiddenFrames++
            if (hiddenFrames >= 2 && edges.size == 8 && views[1].isClosed) {
                push(SDL_EVENT_WINDOW_RESTORED)
                restoring = true
            } else Thread.sleep(1)
        }
    }

    override fun renderBackground(target: RenderTarget) {
        if (previous !== target) views += checkNotNull(target.colorTextureView)
        check(target.width == 1600 && target.height == 900)
        check(root.width == environment.guiScaledWidth.toFloat() && root.height == environment.guiScaledHeight.toFloat())
        if (empty) {
            check(environment.guiScale == 1600f / 720f && root.children.isEmpty())
            check(root.width == 720f && root.height == 405f)
        } else {
            check(environment.guiScale == 1.25f && root.width == 1280f && root.height == 720f)
        }
        if (step == 0) {
            if (empty) checkGraphPreview()
            initialResizes = resizes
            push(SDL_EVENT_WINDOW_FOCUS_GAINED)
            if (!empty) push(SDL_EVENT_MOUSE_BUTTON_DOWN, 800, 450)
        } else if (step == 1) {
            check(previous === target)
            if (!empty) {
                checkBar(40, true)
                push(SDL_EVENT_MOUSE_BUTTON_UP, 800, 450)
            }
            push(SDL_EVENT_WINDOW_RESIZED, 800, 450)
            repeat(2) { push(SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED, 1600, 900) }
        } else if (step == 2) {
            check(previous !== target && resizes == initialResizes + 1)
            if (!empty) push(SDL_EVENT_MOUSE_BUTTON_DOWN, 400, 225)
        } else if (!empty) when (step) {
            3 -> {
                checkBar(40, true)
                push(SDL_EVENT_MOUSE_MOTION, 405, 220)
            }

            4 -> {
                checkBar(48, true)
                check(slider.drags == listOf(8.0 to -8.0))
                repeat(2) { push(SDL_EVENT_MOUSE_BUTTON_UP, 405, 220) }
            }

            5 -> {
                checkBar(48, false)
                check(slider.releases == 2)
                push(SDL_EVENT_MOUSE_BUTTON_DOWN, 400, 225)
            }

            6 -> {
                checkBar(40, true)
                push(SDL_EVENT_WINDOW_FOCUS_LOST)
                push(SDL_EVENT_WINDOW_FOCUS_GAINED)
                push(SDL_EVENT_MOUSE_MOTION, 405, 220)
            }

            7 -> {
                checkBar(40, false)
                push(SDL_EVENT_MOUSE_BUTTON_DOWN, 405, 220)
            }

            8 -> {
                checkBar(48, true)
                push(SDL_EVENT_WINDOW_DISPLAY_CHANGED)
                push(SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED)
                push(SDL_EVENT_MOUSE_MOTION, 800, 450)
            }

            9 -> {
                check(previous !== target && resizes == initialResizes + 2)
                checkBar(48, false)
                check(slider.releases == 2 && slider.drags.size == 1)
                push(SDL_EVENT_WINDOW_MINIMIZED)
            }

            10 -> {
                check(restoring && previous !== target && resizes == initialResizes + 3)
                checkBar(48, false)
            }
        }
        if (step == 1 || !empty && step in 3..10) readEdge(target, step)
        previous = target
        step++
    }

    private fun checkBar(progress: Int, tracking: Boolean) {
        check(slider.progress == progress.toFloat() && slider.tracking == tracking) {
            "step=$step progress=${slider.progress} tracking=${slider.tracking}"
        }
    }

    private fun readEdge(target: RenderTarget, sample: Int) {
        val device = RenderSystem.getDevice()
        val buffer =
            device.createBuffer({ "Desktop row" }, GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_MAP_READ, 128L * 4)
        device.createCommandEncoder().copyTextureToBuffer(checkNotNull(target.colorTexture), buffer, 0, 0, 749, 450, 128, 1)
        RenderSystem.queueFencedTask {
            buffer.use {
                buffer.map(true, false).use { mapped ->
                    val data = mapped.data()
                    val row = IntArray(128) { data.getInt(it * 4) }
                    check(row.first() == 0 && row.last() == 0)
                    if (empty) check(row.all { it == 0 })
                    edges[sample] = if (empty) 0 else 749 + row.indexOfFirst { it == 0xffff0000.toInt() }
                }
            }
        }
    }

    override fun quitRequested(): Boolean {
        if (views.dropLast(1).any { !it.isClosed }) return false
        return if (empty) step >= 3 && edges.size == 1 else step >= 11 && edges.size == 9
    }

    fun verify() {
        check(!root.isAttached())
        check(views.size == (if (empty) 2 else 4) && views.all { it.isClosed })
        if (!empty) check(
            edges.toSortedMap().values.toList() == listOf(
                800,
                800,
                810,
                810,
                800,
                800,
                810,
                810,
                810
            )
        ) { "$edges" }
        logger.info(
            "DESKTOP_UI_SMOKE_PASSED empty={} resizes={} hiddenFrames={} edges={}",
            empty,
            resizes,
            hiddenFrames,
            edges
        )
    }
}
