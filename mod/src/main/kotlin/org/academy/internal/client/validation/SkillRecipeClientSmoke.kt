package org.academy.internal.client.validation

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.RenderGuiEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.command.SkillProgressDrawCommand
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.screen.ScreenDispatcher
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.widget.*
import org.academy.api.client.render.Render.RenderPipelines
import org.academy.api.client.resources.R
import org.academy.api.client.vanilla.WorldCompositeEvent
import org.academy.internal.client.app.tutorial.TutorialUi
import org.academy.internal.client.gui.screen.AbilityDeveloperScreen.SkillTreeImage
import org.joml.Vector4f
import java.nio.file.Path
import kotlin.math.abs
import kotlin.math.roundToInt

class SkillRecipeClientSmoke {
    private enum class Step(val line: Boolean, val zoom: Float = 1f, val offset: Float = 0f, val opacity: Float = 1f) {
        LINE(true), NODES(false), BOTH(true),
        ZOOM_NODES(false, 1.2f, opacity = 0.5f), ZOOM(true, 1.2f, opacity = 0.5f),
        MOVE_NODES(false, 1.2f, 10f, 0f), MOVE(true, 1.2f, 10f, 0f), CLEAR(true)
    }

    private class Scene : UiScreen(Component.empty()) {
        private val references = listOf(Items.IRON_INGOT, Items.REDSTONE, Items.GLASS_PANE, Items.STAINED_GLASS.red())
        private lateinit var nodes: List<Widget>
        private lateinit var icons: List<ItemStackWidget>
        private lateinit var line: Widget

        private class Progress : AbstractWidget() {
            override fun renderInternal(context: Canvas) {
                val textures = Minecraft.getInstance().textureManager
                context.submit(
                    SkillProgressDrawCommand(
                        textures.getTexture(R.textures.gui.developer.skill_outline).textureView,
                        textures.getTexture(R.textures.gui.developer.skill_radial_mask).textureView,
                        width, height, 0.9f, context.accumulatedAlpha, RenderPipelines.SKILL_NODE_PROGRESS
                    )
                )
            }
        }

        private fun Widget.tree(): Sequence<Widget> = sequence {
            yield(this@tree)
            if (this@tree is WidgetContainer) for (child in children.values) yieldAll(child.tree())
        }

        private fun recipeGrid(): Widget {
            val guide = TutorialUi.create {}
            val recipes = guide.tree().single { it.name == "tab_recipes" } as ButtonWidget
            checkNotNull(recipes.onClickListener).onClick(recipes)
            return guide.tree().single { it.name == "grid" }
        }

        override fun onInit() {
            root.apply {
                val layers = listOf(
                    SkillTreeImage(R.textures.gui.developer.skill_back, RenderPipelines.SKILL_NODE) to 23f,
                    SkillTreeImage(R.textures.thunder_lance_icon, RenderPipelines.SKILL_NODE_ICON) to 14f,
                    Progress() to 31f
                )

                nodes = layers.mapIndexed { index, (layer, size) ->
                    add("node_$index", layer) {
                        lp {
                            size(size, size)
                            margin(24f + index * 48f - size / 2, 24f - size / 2, 0f, 0f)
                        }
                    }
                }

                line = add("line", SkillTreeImage(R.textures.gui.element.line, RenderPipelines.SKILL_LINE)) {
                    lp {
                        size(96f, 5.5f)
                        margin(24f, 21.25f, 0f, 0f)
                    }
                }

                add("recipe", recipeGrid()) {
                    lp {
                        gravity(Gravity.TOP_LEFT)
                        margin(0f, 56f, 0f, 0f)
                    }
                }

                fill(-1) {
                    lp {
                        size(16f, 16f)
                        margin(64f, 56f, 0f, 0f)
                    }
                }

                for (y in listOf(56, 80)) {
                    add("glass_$y", ItemStackWidget(ItemStack(references.last()))) {
                        lp {
                            size(16f, 16f)
                            margin(64f, y.toFloat(), 0f, 0f)
                        }
                    }
                }
            }
            icons = root.tree().filterIsInstance<ItemStackWidget>().toList()
            check(icons.size == 11)
        }

        fun show(step: Step) {
            for (node in nodes) {
                node.visibility = if (step == Step.LINE) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
                node.alpha = if (step == Step.CLEAR) 0f else 0.75f
                node.scaleX = step.zoom
                node.scaleY = step.zoom
            }
            nodes[1].translationY = step.offset
            line.alpha = if (step.line) 1f else 0f
            for (icon in icons) icon.alpha = step.opacity
        }

        override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) = Unit

        override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            super.extractRenderState(graphics, mouseX, mouseY, a)
            graphics.nextStratum()
            references.forEachIndexed { index, item -> graphics.item(ItemStack(item), 96 + index * 20, 56) }
        }
    }

    private val mc = Minecraft.getInstance()
    private val snapshot by lazy { createUiSnapshot() }
    private val logger = AcademyCraft.getLogger()
    private val captures = mutableMapOf<Step, IntArray>()
    private lateinit var scene: Scene
    private var loading = false
    private var ticks = 0
    private var warmup = 0
    private var sampledFrame = 0L
    private var submitted = 0
    private var frames = 0
    private var scale = 0
    private val width get() = 176 * scale
    private val height get() = 120 * scale

    @SubscribeEvent
    fun tick(@Suppress("unused") event: ClientTickEvent.Post) {
        check(++ticks < 3600) { "Pixel smoke timed out: ${mc.gui.screen()}" }
        if (!loading) loading = mc.startSmokeWorld("pixels")
    }

    @SubscribeEvent
    fun hideHud(event: RenderGuiEvent.Pre) {
        if (::scene.isInitialized) event.isCanceled = true
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun beforeSampling(@Suppress("unused") event: WorldCompositeEvent) {
        if (!::scene.isInitialized) return
        val stats = checkNotNull(ScreenDispatcher.accounting(scene))
        check(stats.published == frames + 1 && stats.published == stats.consumed + 1 && stats.outstanding == 1) { "Before sampling: $stats" }
        check(++sampledFrame == UiFrame.currentFrameId)
        val color = checkNotNull(mc.gameRenderer.mainRenderTarget().colorTexture)
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(color, Vector4f(0f))
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!::scene.isInitialized) {
            if (!loading || mc.level == null || mc.player == null || mc.gui.screen() != null || mc.gui.overlay() != null) return
            if (++warmup < 60) return
            sampledFrame = UiFrame.currentFrameId
            scale = mc.window.guiScale
            logger.info("UI_PIXELS {}x{} scale={}", mc.window.width, mc.window.height, scale)
            scene = Scene()
            mc.gui.setScreen(scene)
        } else {
            check(++frames <= 300 && mc.gui.screen() === scene && scale == mc.window.guiScale)
            check(sampledFrame == UiFrame.currentFrameId)
            val stats = checkNotNull(ScreenDispatcher.accounting(scene))
            check(stats.published == stats.consumed && stats.outstanding == 0) { "After sampling: $stats" }
            if (submitted == Step.entries.size) {
                if (captures.size != submitted) return
                verify()
                logger.info("UI_PIXELS_SMOKE_PASSED readbacks={}", submitted)
                UiContext.retire(snapshot::destroyBuffers)
                NeoForge.EVENT_BUS.unregister(this)
                mc.stop()
                return
            }
            val step = Step.entries[submitted++]
            snapshot.readMainSnapshot(width, height) { image ->
                image.writeToFile(Path.of("$step.png"))
                captures[step] = image.pixels
            }
        }
        Step.entries.getOrNull(submitted)?.let(scene::show)
    }

    private fun verify() {
        val line = captures.getValue(Step.LINE)
        val ingredients = listOf(0, 1, 0, 1, 2, 1, 0, 0, 0)
        val coverage = mutableMapOf<Step, IntArray>()
        for (step in Step.entries) {
            val pixels = captures.getValue(step)
            val diff = IntArray(pixels.size)
            var errors = 0
            var maxDelta = 0
            fun compare(index: Int, expected: Int, tolerance: Int) {
                val actual = pixels[index]
                if (expected == actual) return
                val delta = (0..24 step 8).maxOf { abs((actual ushr it and 255) - (expected ushr it and 255)) }
                maxDelta = maxOf(maxDelta, delta)
                if (delta <= tolerance) return
                if (errors++ == 0) logger.error(
                    "UI_PIXELS {} ({},{}) expected={} actual={}", step, index % width, index / width,
                    expected.toHexString(), actual.toHexString()
                )
                diff[index] = 0xffff0000.toInt()
            }

            val covered = IntArray(3)
            if (step.line && step != Step.LINE) {
                val nodes = when (step) {
                    Step.BOTH -> captures.getValue(Step.NODES)
                    Step.ZOOM -> captures.getValue(Step.ZOOM_NODES)
                    Step.MOVE -> captures.getValue(Step.MOVE_NODES)
                    Step.CLEAR -> null
                    else -> error("No control for $step")
                }
                for (i in 0 until 48 * scale * width) {
                    val node = nodes?.get(i) ?: 0
                    val masked = node ushr 24 != 0
                    val region = (i % width) / (48 * scale)
                    if (masked && line[i] ushr 24 != 0 && region in covered.indices) covered[region]++
                    compare(i, if (masked) node else line[i], 0)
                }
                coverage[step] = covered
            }

            val tolerance = if (step.opacity == 0.5f) 1 else 0
            val ink = IntArray(4)
            var translucent = 0
            for (y in 0 until 16 * scale) for (x in 0 until 16 * scale) {
                fun index(left: Int, top: Int) = (top * scale + y) * width + left * scale + x
                val vanilla = IntArray(4) { pixels[index(96 + it * 20, 56)] }
                for (i in vanilla.indices) if (vanilla[i] ushr 24 != 0) ink[i]++
                if (vanilla.last() ushr 24 in 1..254) translucent++
                for ((cell, item) in ingredients.withIndex()) {
                    compare(
                        index(1 + cell % 3 * 20, 57 + cell / 3 * 20),
                        over(vanilla[item], step.opacity, R.ui.tutorial.row_fill), tolerance
                    )
                }
                compare(index(64, 56), over(vanilla.last(), step.opacity, -1), tolerance)
                compare(index(64, 80), over(vanilla.last(), step.opacity, 0), tolerance)
            }
            logger.info(
                "UI_PIXELS {} covered={} ink={} translucent={} maxDelta={} errors={}",
                step, covered.toList(), ink.toList(), translucent, maxDelta, errors
            )
            if (errors > 0) NativeImage(width, height, false).use { image ->
                diff.forEachIndexed { i, color -> image.setPixel(i % width, i / width, color) }
                image.writeToFile(Path.of("$step-diff.png"))
            }
            check(errors == 0 && ink.all { it > 0 } && translucent > 0) { "Invalid pixels: $step" }
        }
        val base = coverage.getValue(Step.BOTH)
        val zoom = coverage.getValue(Step.ZOOM)
        check(base.indices.all { base[it] > 0 && zoom[it] > base[it] })
        check(coverage.getValue(Step.MOVE).contentEquals(intArrayOf(zoom[0], 0, zoom[2])))
    }

    private fun over(source: Int, opacity: Float, background: Int): Int {
        val factor = (opacity * 255).toInt() / 255f
        val remaining = 1f - (source ushr 24) * factor / 255f
        var result = 0
        for (shift in 0..24 step 8) {
            val value = (source ushr shift and 255) * factor + (background ushr shift and 255) * remaining
            result = result or (value.roundToInt().coerceAtMost(255) shl shift)
        }
        return result
    }
}
