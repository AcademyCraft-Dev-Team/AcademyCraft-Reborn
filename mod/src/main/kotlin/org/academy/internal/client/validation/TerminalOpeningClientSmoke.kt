package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.world.Difficulty
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.frame.UiSampleWindow.Detail
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.widget.*
import org.academy.api.client.hud.terminal.AppOpening
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.input.MouseButtonEvent
import org.academy.api.client.input.MouseMoveEvent
import org.academy.api.client.input.MouseScrollEvent
import org.academy.api.client.render.Render
import org.academy.api.client.resources.R
import org.academy.api.common.util.L10n
import org.academy.internal.client.app.settings.ui.SettingsApp
import org.academy.internal.client.app.settings.ui.SkillSettingsApp
import org.academy.internal.client.app.tutorial.TutorialApp
import org.academy.internal.client.app.tutorial.TutorialCatalog
import org.academy.internal.client.hud.HudManager
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

class TerminalOpeningClientSmoke {
    private enum class Phase { START, LOAD, WARMUP, MENU, OPEN, IDLE, DRAIN, STABLE, SCROLL, RECIPES, NEXT, BACK, CLOSE, SETTINGS }

    private data class Article(val page: String, val scrollY: Float, val maxScroll: Float)

    private data class Sample(
        val frame: Long, val round: Int, val phase: Phase, val intervalNanos: Long,
        val visibleWidth: Float, val glyphVersion: Long, val stages: Map<Stage, Long>, val counts: Map<String, Long>,
        val details: Map<Stage, Map<Detail, Long>>, val article: Article?
    )

    private val mc = Minecraft.getInstance()
    private val logger = AcademyCraft.getLogger()
    private val tutorial = AcademyCraft.academy("smoke_tutorial")
    private val samples = mutableListOf<Sample>()
    private val buildNanos = mutableListOf<Long>()
    private var phase = Phase.START
    private var frames = 0
    private var previous = 0L
    private var ticks = 0
    private val previews = ArrayDeque<AppOpening>()
    private var previousWidth = R.ui.terminal_hud.main_width
    private lateinit var drained: CompletableFuture<Void>

    private fun newRecorder() = UiSampleWindow.Recorder(null).apply {
        onDraw = { call ->
            if (call.pipeline === Render.RenderPipelines.SDF_CIRCLE_GLOW) count("cursorDraws")
            else check("cursorDraws" !in counters) { "Draw after cursor: ${call.pipeline}" }
            when (call.pipeline) {
                Render.RenderPipelines.BITMAP_TEXT -> count("bitmapInstances", call.instanceCount.toLong())
                Render.RenderPipelines.MSDF_TEXT -> count("msdfInstances", call.instanceCount.toLong())
            }
        }
    }

    @SubscribeEvent
    fun tick(@Suppress("unused") event: ClientTickEvent.Post) {
        check(++ticks < 12000) { "Terminal smoke timed out: $phase ${mc.gui.screen()}" }
        if (phase == Phase.START && mc.startSmokeWorld("terminal")) phase = Phase.LOAD
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (phase == Phase.START) return
        if (phase == Phase.LOAD) {
            if (mc.level == null || mc.player == null || mc.gui.screen() != null || mc.gui.overlay() != null) return
            logger.info(
                "TERMINAL_SMOKE {}x{} scale={} language={} view={} simulation={} vsync={} fps={} blur={}",
                mc.window.width, mc.window.height, mc.window.guiScale, mc.languageManager.selected,
                mc.options.renderDistance().get(), mc.options.simulationDistance().get(),
                mc.options.enableVsync().get(), mc.options.framerateLimit().get(), TerminalHud.getBlurRadius()
            )
            val server = checkNotNull(mc.singleplayerServer)
            server.execute { server.setDifficulty(Difficulty.PEACEFUL, true) }
            TerminalHud.addApp(tutorial, TutorialApp)
            phase = Phase.WARMUP
        }
        val terminal = TerminalHud.INSTANCE
        if (phase == Phase.SETTINGS) {
            verifyOpeningOptions(terminal)
            return
        }
        if (phase == Phase.WARMUP) {
            if (++frames < 60) return
            terminal.toggleActive()
            phase = Phase.MENU
            frames = 0
            previous = System.nanoTime()
            HudManager.terminalRecorder = newRecorder()
            return
        }
        val now = System.nanoTime()
        val recorder = checkNotNull(HudManager.terminalRecorder)
        val panel = terminal.root.children.getValue("main")
        val width = panel.width * panel.revealX * panel.scaleX
        val frame = UiFrame.currentFrameId
        check(Stage.RECORD in recorder.nanos && Stage.SUBMIT in recorder.nanos) {
            "Incomplete terminal frame $frame phase=$phase step=$frames active=${TerminalHud.isActive} " +
                    "screen=${mc.gui.screen()} overlay=${mc.gui.overlay()} stages=${recorder.nanos.keys} " +
                    "counts=${recorder.counters} accounting=${terminal.accounting()}"
        }
        check(samples.isEmpty() || samples.last().frame + 1 == frame)
        val round = if (phase == Phase.MENU) buildNanos.size + 1 else buildNanos.size
        val article = if (phase in Phase.SCROLL..Phase.BACK) article() else null
        samples += Sample(
            frame, round, phase, now - previous, width, GlyphSignal.version,
            recorder.nanos, recorder.counters, recorder.details, article
        )
        previous = now
        frames++
        val next = newRecorder()
        when {
            phase == Phase.MENU && frames >= 15 -> {
                val start = System.nanoTime()
                check(terminal.openApp(tutorial))
                buildNanos += System.nanoTime() - start
                check((guide.width == 384f) == (round == 1)) { "Unexpected prepared guide in round $round" }
                phase = Phase.OPEN
                frames = 0
            }

            phase == Phase.OPEN && panel.revealX == 1f && panel.scaleX == 1f -> {
                phase = Phase.IDLE
                frames = 0
            }

            phase == Phase.IDLE && frames >= 30 && round == 2 -> {
                drained = CompletableFuture.runAsync({}, FontRepository.glyphExecutor)
                phase = Phase.DRAIN
                frames = 0
            }

            phase == Phase.DRAIN && drained.isDone && samples[samples.lastIndex - 1].glyphVersion == GlyphSignal.version -> {
                drained.join()
                phase = Phase.STABLE
                frames = 0
            }

            phase == Phase.STABLE && frames >= 30 -> navigate(Phase.SCROLL, next)
            phase == Phase.SCROLL -> {
                checkNotNull(article)
                check(frames < 240 && article.maxScroll > 0f && Stage.LAYOUT !in recorder.nanos)
                if (article.scrollY == article.maxScroll) navigate(Phase.RECIPES, next)
            }

            phase == Phase.RECIPES && frames == 3 -> navigate(Phase.NEXT, next)
            phase == Phase.NEXT && frames == 3 -> navigate(Phase.BACK, next)
            phase == Phase.BACK || phase == Phase.IDLE && frames >= 30 -> {
                terminal.closeApp()
                phase = Phase.CLOSE
                frames = 0
            }

            phase == Phase.CLOSE && width <= 150.01f -> {
                if (buildNanos.size == 2) {
                    HudManager.terminalRecorder = null
                    Files.newBufferedWriter(Path.of("terminal.json")).use {
                        Gson().toJson(mapOf("buildNanos" to buildNanos, "samples" to samples), it)
                    }
                    verifyOpenings()
                    verifySkillSettings()
                    previews.addAll(AppOpening.entries)
                    previews.add(AppOpening.entries.last())
                    previews.add(terminal.appOpening)
                    phase = Phase.SETTINGS
                    val row = terminal.root.child("main", "content", "apps", "content", "app_row_0")
                    click(row.child(SettingsApp.name(), "icon_area"))
                    return
                }
                phase = Phase.MENU
                frames = 0
            }
        }
        HudManager.terminalRecorder = next
    }

    private fun verifyOpeningOptions(terminal: TerminalHud) {
        val panel = terminal.root.child("main")
        val width = panel.width * panel.revealX
        check(panel.scaleX == 1f && width in previousWidth..R.ui.terminal_hud.unfolded_main_width)
        previousWidth = width
        if (panel.revealX < 1f) return
        val app = panel.child("app_container")
        check(app.alpha == 1f && app.isEnabled && app.translationX == 0f && app.translationY == 0f && app.revealY == 1f)
        val page = app.child("current_app")
        val general = page.child("content", "panel", "general")
        val options = general.child("app_opening") as RadioGroupWidget
        check(options.y + options.height <= general.height && options.children.size == 5)
        val selected = checkNotNull(options.selectedButton)
        check(selected.name == terminal.appOpening.name.lowercase() && selected.child("selected").alpha == 1f)
        if (previews.isEmpty()) {
            terminal.toggleActive()
            logger.info(
                "UI_TERMINAL_SMOKE_PASSED samples={} buildNanos={} openings={}",
                samples.size,
                buildNanos,
                AppOpening.entries
            )
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        val opening = previews.removeFirst()
        val option = options.child(opening.name.lowercase())
        check(option.width > 0f && option.height > 0f && option.x + option.width <= options.width + 0.01f)
        click(option)
        check(terminal.appOpening == opening && options.selectedButton === option)
        check(app.child("current_app") === page && app.alpha == 0f)
        previousWidth = R.ui.terminal_hud.main_width
        check(panel.width * panel.revealX == previousWidth)
    }

    private fun click(target: Widget) {
        moveTo(target)
        val terminal = TerminalHud.INSTANCE
        terminal.onMouseButton(MouseButtonEvent(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.PRESS, 0))
        terminal.onMouseButton(MouseButtonEvent(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.RELEASE, 0))
    }

    private fun moveTo(target: Widget) {
        val x = target.getAbsoluteX() + target.getAbsoluteTranslationX() + target.width / 2.0
        val y = target.getAbsoluteY() + target.getAbsoluteTranslationY() + target.height / 2.0
        check(target.isMouseOver(x, y) && target.isVisible() && target.isAbsoluteEnabled())
        val window = mc.window
        val terminal = TerminalHud.INSTANCE
        terminal.onMouseMove(
            MouseMoveEvent(
                x * window.screenWidth / window.guiScaledWidth, y * window.screenHeight / window.guiScaledHeight
            )
        )
    }

    private fun verifySkillSettings() {
        val width = R.ui.terminal_hud.unfolded_main_width
        val height = R.ui.terminal_hud.main_height
        val root = SkillSettingsApp.createContext().get()

        root.measure(MeasureSpec(MeasureSpec.Mode.EXACTLY, width), MeasureSpec(MeasureSpec.Mode.EXACTLY, height))
        root.layout(0f, 0f, width, height)

        val back = root.child("content", "top_bar", "back_button")
        val page = root.child("content", "page", "skills")
        val scroll = page.child("skills") as ScrollPanelWidget
        check(back.width == 16f && back.height == 16f)
        check(page.width > 0f && page.height > 0f && scroll.height > 0f)
        check(scroll.content === scroll.child("content"))
        check(!root.child("capture_layer").isVisible() && !root.child("skill_tooltip").isVisible())
    }

    private fun Widget.child(vararg path: String): Widget =
        path.fold(this) { parent, key -> (parent as WidgetContainer).children.getValue(key) }

    private val guide get() = TerminalHud.INSTANCE.root.child("main", "app_container", "current_app")
    private val scroll get() = guide.child("body", "article", "page", "scroll") as ScrollPanelWidget

    private fun navigate(to: Phase, recorder: UiSampleWindow.Recorder) {
        val terminal = TerminalHud.INSTANCE
        val previousArticle = scroll
        val target = when (to) {
            Phase.SCROLL -> previousArticle
            Phase.RECIPES -> guide.child("section_tabs", "tab_recipes")
            Phase.NEXT -> guide.child("body", "preview", "page", "navigation", "button_next")
            Phase.BACK -> guide.child("header", "button_history_back")
            else -> error("No input for $to")
        }
        recorder.measure(Stage.INPUT) {
            if (to == Phase.SCROLL) {
                moveTo(target)
                terminal.onMouseScroll(MouseScrollEvent(0.0, -100.0))
            } else {
                click(target)
            }
        }
        if (to != Phase.SCROLL) check(!previousArticle.isAttached() && scroll !== previousArticle) { "No page change for $to" }
        phase = to
        frames = 0
    }

    private fun article(): Article {
        val expected = when (phase) {
            Phase.SCROLL, Phase.BACK -> "route"
            Phase.RECIPES -> "recipe_terminal"
            Phase.NEXT -> "recipe_cloud"
            else -> error("No article for $phase")
        }
        val group = guide.child("body", "navigation", "area_entries", "scroll", "group_nav") as RadioGroupWidget
        val selected = checkNotNull(group.selectedButton)
        check(selected.isSelected && selected.name == expected && selected.isAttached())
        val panel = scroll
        val title = panel.child("content", "text_title") as TextWidget
        check(title.text == L10n[checkNotNull(TutorialCatalog.pageById(expected)).keyTitle])
        if (phase != Phase.SCROLL) check(panel.scrollY == 0f)
        return Article(selected.name, panel.scrollY, panel.maxScroll)
    }

    private fun verifyOpenings() {
        val outcomes = listOf("Hits", "Cold", "FontChanged", "ScaleChanged", "PhaseChanged", "GlyphChanged")
        for (sample in samples) {
            for ((stage, times) in sample.details) {
                check(times.values.all { it >= 0 } && times.values.sum() <= sample.stages.getValue(stage))
            }
            for (key in listOf("shape", "textExpand", "bitmap")) {
                check(sample.counts.getOrDefault("${key}Hits", 0L) <= sample.counts.getOrDefault("${key}Requests", 0L))
            }
            check(sample.counts["cursorDraws"] == 2L) { "Missing cursor at ${sample.frame}" }
            val expanded = outcomes.sumOf { sample.counts.getOrDefault("textExpand$it", 0L) }
            check(expanded == sample.counts.getOrDefault("textExpandRequests", 0L))
        }
        for (round in 1..2) {
            val opening = samples.filter { it.round == round && it.phase == Phase.OPEN }
            val first = opening.first()
            check(first.visibleWidth == 150f && opening.last().visibleWidth == 384f)
            check(opening.zipWithNext().all { (a, b) -> a.visibleWidth <= b.visibleWidth }) {
                "Round $round reveal reversed: ${opening.map { it.visibleWidth }}"
            }
            check(first.counts.getValue("bitmapRequests") > 0)
            val layout = first.details.getValue(Stage.LAYOUT)
            check(Detail.MEASURE in layout)
            if (round == 1) {
                check("textWraps" !in first.counts && Detail.WRAP !in layout && Detail.SHAPE !in layout)
                check(first.counts.getValue("shapeHits") == first.counts.getValue("shapeRequests"))
            } else {
                check(first.counts.getValue("textWraps") > 0 && Detail.WRAP in layout)
            }
            check(Detail.GLYPHS in first.details.getValue(Stage.RESOLVE))
            logger.info(
                "TERMINAL_FIRST round={} frame={} details={} counts={}",
                round,
                first.frame,
                first.details,
                first.counts
            )
            check(opening.drop(1).none { "textWraps" in it.counts }) { "Round $round rewrapped during reveal" }
            val idle = samples.filter { it.round == round && it.phase == Phase.IDLE }
            check(idle.size == 30 && idle.all { it.visibleWidth == 384f && Stage.LAYOUT !in it.stages })
        }
        val stable = samples.filter { it.phase == Phase.STABLE }
        check(stable.size == 30 && stable.all { it.glyphVersion == stable.first().glyphVersion })
        val comparison = samples.filter { it.round == 2 && it.phase in Phase.IDLE..Phase.STABLE }
        for (sample in comparison) {
            check(sample.visibleWidth == 384f && Stage.LAYOUT !in sample.stages)
            check(sample.counts.getValue("textExpandRequests") > 0 && sample.counts.getValue("bitmapInstances") > 0)
        }
        for (sample in stable) {
            val reused = sample.counts.getValue("reusedPlacements")
            check(sample.counts.getValue("branchCommands") in 1L..reused)
            check(reused <= sample.counts.getValue("commands") - 2)
            check(sample.counts["textExpandGlyphChanged"] == null)
            check(sample.counts["textExpandHits"] == sample.counts["textExpandRequests"])
            val plans = sample.counts.getValue("batchPlanReused")
            check(plans > 0 && plans + sample.counts.getValue("batchPlanBuilt") == sample.counts.getValue("batches"))
            check(sample.counts.getValue("batchPlanChecks") in 1L..reused + 1)
            check(sample.counts.getValue("batchComparisons") < sample.counts.getValue("batches"))
        }
        val scrolling = samples.filter { it.phase == Phase.SCROLL }.map { checkNotNull(it.article) }
        check(scrolling.first().scrollY > 0f && scrolling.last().scrollY == scrolling.last().maxScroll)
        check(scrolling.zipWithNext().all { (a, b) -> a.maxScroll == b.maxScroll && a.scrollY <= b.scrollY })
        val pages = samples.filter { it.phase in Phase.RECIPES..Phase.BACK }
        val visits = pages.groupBy { it.phase }
        check(visits.values.map { it.first().article?.page } == listOf("recipe_terminal", "recipe_cloud", "route"))
        for ((phase, visit) in visits) {
            check(visit.size == if (phase == Phase.BACK) 1 else 3)
            val requests = when (phase) {
                Phase.RECIPES -> 10L
                Phase.NEXT -> 6L
                Phase.BACK -> 0L
                else -> error(phase)
            }
            for ((index, page) in visit.withIndex()) {
                check((Stage.INPUT in page.stages) == (index == 0))
                check((Stage.LAYOUT in page.stages) == (index == 0))
                check("itemSlotMisses" !in page.counts)
                check(("itemModels" in page.counts) == (phase != Phase.BACK))
                check(page.counts.getOrDefault("itemModelRequests", 0L) == requests)
                if (requests > 0) {
                    check(page.counts["itemModels"] == if (phase == Phase.RECIPES) 4L else 5L)
                    check(page.counts.getValue("batchPlanReused") == 0L)
                }
            }
        }
        logger.info(
            "TERMINAL_NAVIGATION scrollFrames={} end={} pages={}",
            scrolling.size,
            scrolling.last(),
            pages.map { it.article })
        logger.info(
            "TERMINAL_STABLE frame={} version={} counts={}",
            stable.first().frame,
            stable.first().glyphVersion,
            stable.first().counts
        )
    }
}
