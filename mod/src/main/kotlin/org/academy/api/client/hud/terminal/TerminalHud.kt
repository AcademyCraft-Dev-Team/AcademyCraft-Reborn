package org.academy.api.client.hud.terminal

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.InputConstants
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.sign
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import org.academy.api.client.gui.event.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraftClient
import org.academy.AcademyCraftConfig
import org.academy.api.client.app.App
import org.academy.api.client.gui.animation.*
import org.academy.api.client.gui.animation.ObjectAnimator.Companion.ofFloat
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.event.MouseEvent.Companion.createMoveEvent
import org.academy.api.client.gui.event.MouseEvent.Companion.createPressEvent
import org.academy.api.client.gui.event.MouseEvent.Companion.createReleaseEvent
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.widget.*
import org.academy.api.client.input.*
import org.academy.api.client.input.CharacterEvent
import org.academy.api.client.render.Render
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuBufferSlice
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import org.academy.api.client.resources.R
import org.academy.api.client.thread.MainThread
import org.academy.api.client.util.ClientUtil
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.glfw.GLFW
import java.util.*
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer

class TerminalHud private constructor() {
    private val context: Context
    private val uiContext: UiContext
    private val config: TerminalConfig

    val root: WidgetContainer
        get() = context.get()

    private val frames = TerminalFrames()
    private var cursor = TerminalCursor(0.0, 0.0)
    private var pressedButton = -1
    private var posChanged = false

    init {
        AcademyCraftConfig.registerTypeHandler(CONFIG_KEY, TerminalConfig.Action.INSTANCE)
        config = AcademyCraftClient.Config.INSTANCE.getConfig(CONFIG_KEY)
        context = Context(config)

        val defaultKey = InputSystem.combo(
            InputSystem.InputType.KEYBOARD,
            InputConstants.KEY_RALT,
            InputConstants.PRESS
        )
        InputSystem.addTapKeyBinding(
            KEY_NAME_TOGGLE,
            config.getKeyBinding(KEY_NAME_TOGGLE, defaultKey)
        ) {
            InputSystem.afterSharedInput { if (!isActive) toggleActive() }
        }

        uiContext = UiContext()
    }

    @MainThread
    fun toggleActive() {
        val mc = Minecraft.getInstance()
        when (mc.screen) {
            null -> mc.setScreen(TerminalScreen())
            is TerminalScreen -> mc.setScreen(null)
        }
    }

    private inner class TerminalScreen : Screen(Component.translatable("app.academy.settings.keybind.group.terminal")) {
        private val input by lazy { EditBox(font, 1, font.lineHeight, title).apply { setBordered(false) } }

        override fun init() {
            addWidget(input)
        }

        override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, a: Float) {
            val target = TextInputFocus.focusedWithin(context.get())
            if (target == null) {
                if (focused === input) setFocused(null)
                return
            }
            val caret = target.caretBounds()
            input.setPosition(
                (target.getAbsoluteX() + target.getAbsoluteTranslationX() + caret.x).toInt(),
                (target.getAbsoluteY() + target.getAbsoluteTranslationY() + caret.y).toInt()
            )
            input.height = caret.height.toInt().coerceAtLeast(1)
            if (focused !== input) setFocused(input)
            graphics.enableScissor(0, 0, 0, 0)
            try {
                input.render(graphics, mouseX, mouseY, a)
            } finally {
                graphics.disableScissor()
            }
        }

        override fun isPauseScreen(): Boolean = false

        override fun added() {
            super.added()
            setActive(true)
        }

        override fun removed() {
            setFocused(null)
            setActive(false)
            super.removed()
        }
    }

    private fun setActive(active: Boolean) {
        if (isActive == active) return
        InputSystem.cancelPendingTaps()
        isActive = active
        if (!active) InputSystem.cancelRebind()

        val mc = Minecraft.getInstance()
        val w = mc.window
        heldOnClose.clear()
        for (mapping in listOf(mc.options.keyAttack, mc.options.keyUse, mc.options.keyPickItem)) {
            if (!isActive && InputSystem.isPhysicalDown(mapping)) heldOnClose.add(mapping.key)
            mapping.setDown(false)
            mapping.clickCount = 0
        }
        frames.discard()
        uiContext.invalidateRoot()
        pressedButton = -1
        posChanged = false
        context.reset()
        if (isActive) {
            mc.gameMode?.stopDestroyBlock()
            ClientUtil.playDownSound()
            val width = w.guiScaledWidth
            val height = w.guiScaledHeight
            cursor = TerminalCursor(width / 2.0, height / 2.0)
            GLFW.glfwSetInputMode(w.window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN)
            context.get().requestLayout()
        } else {
            GLFW.glfwSetInputMode(w.window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL)
        }
    }

    @MainThread
    fun perform(deltaPartialTick: Float) {
        if (!isActive) return
        frames.discard()
        val mc = Minecraft.getInstance()
        val window = mc.window
        if (window.width <= 0 || window.height <= 0 || window.guiScaledWidth <= 0 || window.guiScaledHeight <= 0) return
        if (!mc.isWindowActive && pressedButton >= 0) {
            pressedButton = -1
            root.cancelPointerCapture()
        }
        val position = cursor
        val frameRoot = root
        if (posChanged) {
            posChanged = false
            frameRoot.dispatchEvent(createMoveEvent(position.x, position.y))
        }
        if (!isActive || root !== frameRoot) return
        val width = window.width
        val height = window.height
        val guiWidth = window.guiScaledWidth
        val guiHeight = window.guiScaledHeight
        val progress = context.viewStateProgress
        val margin = context.viewMarginRight
        val radius = getBlurRadius()
        val recording = uiContext.record(
            frameRoot, position.x, position.y, deltaPartialTick, guiWidth.toFloat(), guiHeight.toFloat(),
            window.guiScale.toFloat(), width, height, overlay = position::appendTo
        ) ?: return
        if (isActive && root === frameRoot) {
            frames.publish(
                TerminalFrame(
                    width,
                    height,
                    guiWidth,
                    guiHeight,
                    position,
                    progress,
                    margin,
                    radius,
                    recording
                )
            )
        }
    }

    internal fun consumeFrame(width: Int, height: Int, draw: (TerminalFrame) -> Boolean) =
        frames.consume(width, height, draw)

    internal fun accounting() = frames.accounting()

    internal fun render(
        frame: TerminalFrame,
        content: RenderTarget,
        color: GpuTextureView,
        depth: GpuTextureView
    ): Boolean {
        if (!isActive || uiContext.submit(content, false, frame.recording) != UploadResult.CONSUMED) return false
        val terminalView = Graphics.colorView(content)
        val dynamicTransformsSlice = createDynamicTransformsSlice(frame.viewMatrix())
        val projectionUBSlice = createProjectionUboSlice(frame.fovY, frame.aspectRatio)
        val pipeline = Render.RenderPipelines.IMAGE_STENCIL_PREMULTIPLIED_ALPHA
        Graphics.getDevice().createCommandEncoder().createRenderPass(
            { "Blit Pass to $color $depth" },
            color, Optional.empty(), depth, OptionalDouble.of(1.0)
        ).use { renderPass ->
            renderPass.setPipeline(Graphics.getCompiledPipeline(pipeline))
            renderPass.setUniform(
                "Sampler0",
                terminalView,
                Graphics.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
            )
            renderPass.setUniform("Projection", projectionUBSlice)
            renderPass.setUniform("DynamicTransforms", dynamicTransformsSlice)

            renderPass.setVertexBuffer(0, Render.Buffers.getInstance().fsQuadUvColorVBSDC.slice())
            val sequentialBuffer = Graphics.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS)
            renderPass.setIndexBuffer(sequentialBuffer.getBuffer(6), sequentialBuffer.type())
            renderPass.drawIndexed(6, 1, 0, 0, 0)
        }
        UiSampleWindow.recordBlit(pipeline)
        return true
    }

    fun closeApp() {
        context.closeApp()
    }

    internal val appOpening get() = config.appOpening

    @MainThread
    internal fun previewOpening(opening: AppOpening) {
        if (config.appOpening != opening) {
            config.appOpening = opening
            AcademyCraftClient.Config.INSTANCE.save()
        }
        context.replayOpening()
    }

    @MainThread
    @JvmOverloads
    fun openApp(id: ResourceLocation, target: ResourceLocation? = null): Boolean {
        val app = LINKS[id] ?: return false
        if (app is App.Conditional && !app.isAvailable()) return false
        if (!isActive && ClientUtil.hasNoScreen()) toggleActive()
        if (!isActive) return false
        context.openApp(app, target)
        return true
    }

    @SubscribeEvent
    fun onMouseMove(event: MouseMoveEvent) {
        if (isActive) {
            val window = Minecraft.getInstance().window
            if (window.screenWidth > 0 && window.screenHeight > 0) {
                val previous = cursor
                cursor = TerminalCursor.fromWindow(
                    event.xpos, event.ypos, window.screenWidth, window.screenHeight,
                    window.guiScaledWidth, window.guiScaledHeight
                )
                if (previous != cursor) {
                    posChanged = true
                    if (pressedButton >= 0) root.dispatchEvent(cursor.dragFrom(previous, pressedButton))
                }
            }
            event.setCanceled(true)
        }
    }

    @SubscribeEvent
    fun onMouseButton(event: MouseButtonEvent) {
        if (!isActive && event.action == InputConstants.PRESS) InputSystem.cancelPendingTaps()
        if (isActive) {
            if (InputSystem.matchesUiKeyBinding(
                    KEY_NAME_TOGGLE,
                    InputSystem.InputType.MOUSE,
                    event.button,
                    event.action,
                    event.modifiers
                )
            ) {
                toggleActive()
                event.setCanceled(true)
                return
            }
            InputSystem.currentMouseButton = event.button
            InputSystem.currentMouseAction = event.action
            InputSystem.currentMouseModifier = event.modifiers
            if (event.action == GLFW.GLFW_PRESS && pressedButton < 0) {
                pressedButton = event.button
                root.dispatchEvent(createPressEvent(cursor.x, cursor.y, event.button))
            } else if (event.action == GLFW.GLFW_RELEASE && pressedButton == event.button) {
                pressedButton = -1
                root.dispatchEvent(createReleaseEvent(cursor.x, cursor.y, event.button))
            }
            event.setCanceled(true)
        }
    }

    @SubscribeEvent
    fun onMouseScroll(event: MouseScrollEvent) {
        if (!isActive) InputSystem.cancelPendingTaps()
        if (isActive) {
            val options = Minecraft.getInstance().options
            val d0 = ((if (options.discreteMouseScroll().get()) sign(event.yOffset) else
                event.yOffset
                    ) * options.mouseWheelSensitivity().get())
            context.get().dispatchEvent(MouseEvent.createScrollEvent(cursor.x, cursor.y, d0))
            event.setCanceled(true)
        }
    }

    fun onKey(event: KeyInputEvent) {
        if (!isActive) return
        val pressed = event.action == InputConstants.PRESS
        val escape = event.key == InputConstants.KEY_ESCAPE
        if (!escape && !TextInputFocus.isActiveWithin(context.get())) {
            val inventory = pressed && Minecraft.getInstance().options.keyInventory.matches(
                event.key, event.scanCode
            )
            if (inventory || InputSystem.matchesUiKeyBinding(
                    KEY_NAME_TOGGLE, InputSystem.InputType.KEYBOARD, event.key, event.action, event.modifiers
                )
            ) {
                toggleActive()
                return
            }
        }
        val routed = KeyEvent(
            if (event.action == InputConstants.RELEASE) EventType.KEY_RELEASED else EventType.KEY_PRESSED,
            event.key, event.scanCode, event.modifiers
        )
        context.get().dispatchEvent(routed)
        if (escape && pressed && !routed.isConsumed && isActive) toggleActive()
    }

    private fun onCharacterInput(event: CharacterEvent): Boolean {
        if (!isActive) return false
        context.get().dispatchEvent(CharTypedEvent(event.codepoint()))
        return true
    }

    private fun onPreeditInput(event: String?): Boolean {
        return isActive && TextInputFocus.handlePreedit(event)
    }

    @SubscribeEvent
    fun onScreenChange(event: ScreenEvent.Opening) {
        InputSystem.cancelPendingTaps()
    }

    class Context(private val config: TerminalConfig = TerminalConfig()) : WidgetContext {
        var viewStateProgress = 0f
            private set
        val viewMarginRight get() = (1f - viewStateProgress) * 32f
        private var transition = App.Transition.CROSSFADE
        private var main = FrameLayoutWidget()
        private var content = LinearLayoutWidget()
        private var appContainer = FrameLayoutWidget()
        private var root = createRoot().also { it.dispatchAttached() }

        override fun get(): WidgetContainer {
            return root
        }

        fun reset() {
            viewStateProgress = 0f
            transition = App.Transition.CROSSFADE

            if (root.isAttached()) root.dispatchDetached()
            main.cancelAnimations()
            main = FrameLayoutWidget()
            content.cancelAnimations()
            content = LinearLayoutWidget()
            appContainer.cancelAnimations()
            appContainer = FrameLayoutWidget()
            root.cancelAnimations()
            root = createRoot().also { it.dispatchAttached() }
        }

        fun createRoot(): FrameLayoutWidget {
            val visible = (APPS + LAST_APPS).filter { it !is App.Conditional || it.isAvailable() }

            return FrameLayoutWidget().apply {
                onLayoutComplete = { applyViewState(viewStateProgress) }

                main = frame("main") {
                    lp(R.ui.terminal_hud.unfolded_main_width, R.ui.terminal_hud.main_height, Gravity.CENTER)

                    fill(R.ui.terminal_hud.background_color, "back")

                    content = column("content", spacing = 2f) {
                        lp(width = R.ui.terminal_hud.main_width, gravity = Gravity.CENTER)

                        image(R.textures.gui.terminal.icon, "icon") {
                            lp(16f, 16f, Gravity.START) { margin(2f, 2f, 0f, 0f) }
                        }

                        fill(R.ui.terminal_hud.primary_color, "split_line") {
                            lp(height = 1f) { padding(2f, 0f) }
                        }

                        scrollPanel(name = "apps") {
                            lp(gravity = Gravity.CENTER, weight = 1f) { padding(4f, 4f, 4f, 2f) }

                            linearContent(spacing = 4f) {
                                visible.chunked(R.ui.terminal_hud.apps_per_row).forEachIndexed { index, apps ->
                                    row("app_row_$index") {
                                        apps.forEach { app -> add(app.name(), createApp(app)) }
                                    }
                                }
                            }
                        }
                    }

                    appContainer = frame("app_container") {
                        isEnabled = false
                        visibility = Widget.Visibility.INVISIBLE
                        alpha = 0f
                    }
                }
            }
        }

        @JvmOverloads
        fun openApp(app: App, target: ResourceLocation? = null) {
            transition = app.transition
            appContainer.clearChildren()
            val page = if (target != null && app is App.Targeted) app.createContext(target) else app.createContext()
            appContainer.add("current_app", page.get())
            playOpening()
        }

        internal fun replayOpening() {
            if (!appContainer.isVisible()) return
            content.visibility = Widget.Visibility.VISIBLE
            content.alpha = 1f
            appContainer.alpha = 0f
            applyViewState(0f)
            playOpening()
        }

        private fun playOpening() {
            main.cancelAnimations()
            content.cancelAnimations()
            appContainer.cancelAnimations()
            content.isEnabled = false
            appContainer.visibility = Widget.Visibility.VISIBLE

            val opening = config.appOpening
            val start = viewStateProgress
            val menuAlpha = content.alpha
            val pageAlpha = appContainer.alpha
            val distance = maxOf(1f - start, menuAlpha, 1f - pageAlpha)
            val sequential = transition == App.Transition.FADE_THROUGH && menuAlpha > 0f
            val fadeOut = if (sequential) 40f else 60f
            val delay = if (sequential) fadeOut else 0f
            val fadeIn = if (sequential) 80f else 100f
            val animator = ofFloat({ fraction ->
                val elapsed = fraction * opening.durationMillis
                val exit = (elapsed / fadeOut).coerceAtMost(1f)
                val entry = (elapsed - delay).coerceAtLeast(0f)
                content.alpha = menuAlpha * (1f - exit) * (1f - exit)
                if (exit == 1f) content.visibility = Widget.Visibility.INVISIBLE
                val opacity = EasingFunctions.EASE_IN_OUT_SINE.getInterpolation((entry / fadeIn).coerceAtMost(1f))
                appContainer.alpha = Mth.lerp(opacity, pageAlpha, 1f)
                val interactive = appContainer.alpha > 0f
                if (appContainer.isEnabled != interactive) appContainer.isEnabled = interactive
                opening.placePage(appContainer, Mth.lerp(entry / (opening.durationMillis - delay), pageAlpha, 1f))
                applyViewState(Mth.lerp(opening.expansion.getInterpolation(fraction), start, 1f))
            }, 0f, 1f).setDuration((opening.durationMillis * distance).toLong())
            animator.maxFrameStepMillis = OPENING_MAX_STEP_MS
            main.startPlacementAnimation(animator)
        }

        fun closeApp() {
            content.visibility = Widget.Visibility.VISIBLE
            animateAlpha(content, 1f, baseDuration = 75, startDelay = 75)
            content.isEnabled = true

            if (appContainer.visibility == Widget.Visibility.INVISIBLE) return

            appContainer.focusedChild = null
            appContainer.isEnabled = false
            val fadeOut = animateAlpha(appContainer, 0f, baseDuration = 75)
            fadeOut.addListener(object : AnimatorListener {
                override fun onAnimationEnd(animation: Animator) {
                    appContainer.visibility = Widget.Visibility.INVISIBLE
                }
            })

            main.cancelAnimations()
            val animator = ofFloat(::applyViewState, viewStateProgress, 0f)
                .setDuration((400L * viewStateProgress).toLong())
                .setInterpolator(EasingFunctions.EASE_OUT_CUBIC)
            main.startPlacementAnimation(animator)
        }

        private fun applyViewState(progress: Float) {
            viewStateProgress = progress
            val fullWidth = R.ui.terminal_hud.unfolded_main_width
            val visibleWidth = Mth.lerp(progress, R.ui.terminal_hud.main_width, fullWidth)
            main.revealX = visibleWidth / fullWidth
            main.translationX = (1f - progress) * (root.width - R.ui.terminal_hud.main_width) / 2f - viewMarginRight
        }

        private fun animateAlpha(
            widget: Widget,
            targetAlpha: Float,
            baseDuration: Long,
            startDelay: Long = 0
        ): ObjectAnimator {
            val currentAlpha = widget.alpha
            val distance = abs(targetAlpha - currentAlpha)
            val duration = (baseDuration * distance).toLong().coerceAtLeast(1)

            val anim = ofFloat({ widget.alpha = it }, currentAlpha, targetAlpha)
                .setDuration(duration)
                .setStartDelay(startDelay)

            widget.cancelAnimations()
            widget.startPlacementAnimation(anim)
            return anim
        }

        fun createApp(app: App): LinearLayoutWidget {
            val icon = app.icon()
            val name = app.name()

            val size = 48f
            val height = 62f

            return standaloneColumn(spacing = 1f) {
                lp(size, height)

                button("icon_area") {
                    lp(size, size)
                    onClick { openApp(app) }

                    val back = image(R.textures.gui.element.app_back, "back") {
                        rgb(0.8f, 0.8f, 0.8f)
                    }

                    val iconWidget = image(icon, "icon") {
                        lp(size / 2f, size / 2f, Gravity.CENTER)
                        rgb(0.9f, 0.9f, 0.9f)
                    }

                    val progressState = AtomicReference(0f)
                    val updateState = Consumer { progress: Float ->
                        progressState.set(progress)
                        scaleX = 1.0f + 0.2f * progress
                        scaleY = 1.0f + 0.2f * progress
                        back.setBrightness(0.8f + 0.2f * progress)
                        iconWidget.setBrightness(0.9f + 0.1f * progress)
                    }

                    stateListAnimator = StateListAnimator().apply {
                        addState(
                            Widget.HOVERED,
                            ofFloat({ progressState.get()!! }, updateState, 1.0f)
                                .setDuration(100)
                                .setInterpolator(EasingFunctions.EASE_OUT_SINE)
                        )
                        addState(
                            Widget.NONE,
                            ofFloat({ progressState.get()!! }, updateState, 0.0f)
                                .setDuration(100)
                                .setInterpolator(EasingFunctions.EASE_OUT_SINE)
                        )
                    }
                }

                text(name, "name") {
                    lp(height = 0f, gravity = Gravity.CENTER, weight = 1f)
                    gravity = Gravity.CENTER
                    ellipsize = Ellipsize.MARQUEE
                    marqueeFadeSize = 6f
                }
            }
        }
    }

    companion object {
        const val CONFIG_KEY: String = "terminal_hud_config"
        const val KEY_NAME_TOGGLE: String = "terminal_hud_config_toggle"

        private const val OPENING_MAX_STEP_MS = 60L

        @Volatile
        var isActive: Boolean = false
            private set

        private val heldOnClose = mutableSetOf<InputConstants.Key>()

        fun blocksWorldAction(mapping: KeyMapping): Boolean = isActive || mapping.key in heldOnClose

        fun releaseWorldAction(key: InputConstants.Key) {
            heldOnClose.remove(key)
        }

        lateinit var INSTANCE: TerminalHud

        fun handleCharacterInput(event: CharacterEvent): Boolean {
            return ::INSTANCE.isInitialized && INSTANCE.onCharacterInput(event)
        }

        fun handlePreeditInput(event: String?): Boolean {
            return ::INSTANCE.isInitialized && INSTANCE.onPreeditInput(event)
        }

        private val APPS: MutableList<App> = ArrayList<App>()
        private val LAST_APPS: MutableList<App> = ArrayList<App>()
        private val LINKS = mutableMapOf<ResourceLocation, App>()

        fun addApp(id: ResourceLocation, app: App) {
            val previous = LINKS.putIfAbsent(id, app)
            check(previous == null || previous === app) { "Duplicate terminal link: $id" }
            addApp(app)
        }

        fun addApp(app: App) {
            if (app !in APPS && app !in LAST_APPS) APPS.add(app)
        }

        fun addLastApp(app: App) {
            if (app !in APPS && app !in LAST_APPS) LAST_APPS.add(app)
        }

        internal fun openingLabels(): List<String> = (APPS.asSequence() + LAST_APPS.asSequence())
            .filterNot { it is App.Conditional }
            .take(R.ui.terminal_hud.apps_per_row * 3)
            .map { it.name() }
            .filter { it.length in 1..64 }
            .distinct()
            .toList()

        fun initMain() {
            INSTANCE = TerminalHud()
            NeoForge.EVENT_BUS.register(INSTANCE)
        }

        fun getBlurRadius(): Float = INSTANCE.config.blurRadius.coerceIn(0f, 20f)

        fun setBlurRadius(value: Float) {
            val terminal = INSTANCE
            terminal.config.blurRadius = value.coerceIn(0f, 20f)
            AcademyCraftClient.Config.INSTANCE.save()
        }

        private fun createDynamicTransformsSlice(viewMatrix: Matrix4f): GpuBufferSlice {
            return Graphics.getDynamicUniforms()
                .writeTransform(
                    viewMatrix,
                    Vector4f(1.0f, 1.0f, 1.0f, 1.0f),
                    Vector3f(),
                    Matrix4f()
                )
        }

        private fun createProjectionUboSlice(fovY: Float, aspectRatio: Float): GpuBufferSlice {
            val projectionMatrix = Matrix4f().perspective(fovY, aspectRatio, 1.0f, 1000.0f)
            return Render.Buffers.getInstance().getProjectionUB(projectionMatrix).slice()
        }
    }
}
