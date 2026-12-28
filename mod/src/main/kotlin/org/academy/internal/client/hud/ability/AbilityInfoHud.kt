package org.academy.internal.client.hud.ability

import org.academy.api.client.render.gpu.Graphics
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuTextureView
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.input.MouseScrollEvent
import org.academy.api.client.util.ClientUtil
import org.academy.AcademyCraftClient
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.ability.AbilitySystemClient.SkillInfo
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.VertexWriter
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.widget.*
import org.academy.api.client.hud.ability.CpBarGeometry
import org.academy.api.client.hud.ability.CpDisplayController
import org.academy.api.client.input.InputSystem
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.ability.ClientAddonHooks
import org.academy.api.client.resources.R
import org.academy.api.common.ability.AbilityCategory
import org.academy.api.common.util.L10n
import org.academy.api.client.hud.HudLayout
import org.academy.internal.client.ability.aeromanip.AeromanipChargeHud
import org.academy.internal.common.ability.AbilityCategories
import org.joml.Vector3f
import kotlin.math.roundToInt

private data class Color(val r: Int, val g: Int, val b: Int)

private data class ProgColor(val prog: Float, val color: Color)

private val cpColors = listOf(
    ProgColor(0.0f, Color(240, 103, 103)),
    ProgColor(0.35f, Color(255, 174, 68)),
    ProgColor(1.0f, Color(255, 255, 255)),
)

private const val WHEEL_ITEM_ENTRANCE_DURATION = 200L
private const val WHEEL_ITEM_ENTRANCE_STAGGER = 30L
private const val WHEEL_ITEM_ENTRANCE_MAX_DELAY = 240L

private const val SP_TEXTURE_WIDTH = 960f
private const val SP_TEXTURE_HEIGHT = 108f
private const val SP_SOURCE_LEFT = 497f
private const val SP_SOURCE_TOP = 69f
private const val SP_SOURCE_RIGHT = 883f
private const val SP_SOURCE_BOTTOM = 84f
private const val SP_SOURCE_SCALE = 0.25f

private const val MP_LABEL_WIDTH = 72f
private const val MP_LABEL_HEIGHT = 8f
private const val MP_LABEL_MARGIN_RIGHT = 156f
private const val MP_LABEL_MARGIN_BOTTOM = 1f

private const val CATEGORY_BADGE_WIDTH = 92f
private const val CATEGORY_BADGE_HEIGHT = 8f
private const val CATEGORY_BADGE_OFFSET_Y = 100f

private fun isAltDown() = InputConstants.isKeyDown(Minecraft.getInstance().window.window, InputConstants.KEY_LALT)
        || InputConstants.isKeyDown(Minecraft.getInstance().window.window, InputConstants.KEY_RALT)

internal fun shouldShowAbilityResource(category: AbilityCategory, maximum: Float): Boolean {
    return category.resourceSpec.isPresent && maximum.isFinite() && maximum > 0f
}

private fun autoLerpColor(progress: Float): Color {
    val p = progress.coerceIn(0f, 1f)
    for (i in cpColors.indices) {
        val cur = cpColors[i]
        if (cur.prog >= p) {
            if (i == 0) return cur.color
            val last = cpColors[i - 1]
            val factor = (p - last.prog) / (cur.prog - last.prog)
            return Color(
                (last.color.r + (cur.color.r - last.color.r) * factor).roundToInt(),
                (last.color.g + (cur.color.g - last.color.g) * factor).roundToInt(),
                (last.color.b + (cur.color.b - last.color.b) * factor).roundToInt(),
            )
        }
    }
    return cpColors.last().color
}

class AbilityInfoHud private constructor() {
    private val context = Context()
    private val uiContext = UiContext()
    private val combatUiContext = UiContext()
    private var activeSelectedSkill: SkillInfo? = null

    val root: WidgetContainer
        get() = context.get()

    fun perform(mouseX: Double, mouseY: Double, deltaPartialTick: Float) {
        combatUiContext.perform(context.combatRoot, mouseX, mouseY, deltaPartialTick)
        if (context.get().alpha == 0f) return
        uiContext.perform(context.get(), mouseX, mouseY, deltaPartialTick)
    }

    fun render(target: RenderTarget) {
        combatUiContext.upload(target, false)
        if (context.get().alpha == 0f) return
        uiContext.upload(target, false)
    }

    fun toggleActive() {
        context.get().cancelAnimations()
        context.get().startAnimation(
            ObjectAnimator.ofFloat(
                {
                    context.get().alpha = it
                },
                context.get().alpha, if (AbilitySystemClient.isActiveHUD()) 1f else 0f
            ).setDuration(200L).setInterpolator(EasingFunctions.EASE_IN_OUT_CUBIC)
        )
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    fun onMouseScroll(event: MouseScrollEvent) {
        if (event.yOffset == 0.0 || !AbilitySystemClient.isActiveHUD() || selectedSkill == null
            || !ClientUtil.hasNoScreen() || TerminalHud.isActive || !isAltDown()
        ) return
        event.setCanceled(true)
        if (event.isCanceled) scrollWheel(if (event.yOffset > 0) -1 else 1)
    }

    fun scrollWheel(direction: Int) {
        context.skillWheel.scrollByItems(direction)
    }

    val selectedSkill: SkillInfo?
        get() = context.skillWheel.selectedSkillInfo

    private fun triggerSelectedSkill(binding: InputSystem.BindingContext) {
        val info = when (binding.action()) {
            InputConstants.PRESS -> selectedSkill.also { activeSelectedSkill = it }
            InputConstants.RELEASE -> activeSelectedSkill.also { activeSelectedSkill = null }
            else -> null
        } ?: return
        InputSystem.triggerPrimaryBindingForSkill(info.skill, binding)
    }

    fun rebuildLayout() {
        context.rebuildLayout()
    }

    fun resize() {
        context.rebuildLayout()
    }

    private class CpBarBackgroundWidget(
        private val hudAlpha: () -> Float,
    ) : ImageWidget(IdentifierTextureSource(R.textures.hud.cp_bar_background)) {
        override fun renderInternal(context: Canvas) {
            val tint = autoLerpColor(hudAlpha())
            setColor(tint.r / 255f, tint.g / 255f, tint.b / 255f)
            super.renderInternal(context)
        }
    }

    private class CpBarWidget(
        private val hudAlpha: () -> Float,
    ) : AbstractWidget() {
        private val controller = CpDisplayController()
        private var textureView: GpuTextureView? = null

        init {
            setFrameUpdate {
                controller.update(
                    AbilitySystemClient.getAvailableCP(),
                    AbilitySystemClient.getMaxCP()
                )
                true
            }
        }

        override fun renderInternal(context: Canvas) {
            super.renderInternal(context)
            val tint = autoLerpColor(hudAlpha())
            val view = resolveTexture() ?: return
            controller.render(
                context,
                CpBarGeometry(width, height),
                Render.SamplerCaches.LINEAR_CLAMP_TO_EDGE,
                view,
                tint.r,
                tint.g,
                tint.b,
                alpha * context.accumulatedAlpha,
                hudAlpha()
            )
        }

        private fun resolveTexture(): GpuTextureView? {
            val current = textureView
            if (current != null && !current.isClosed) return current
            return try {
                Minecraft.getInstance().textureManager
                    .getTexture(R.textures.hud.cp_bar_value)
                    .let(Graphics::textureView)
                    .also { textureView = it }
            } catch (_: Exception) {
                null
            }
        }
    }

    private class SpBarWidget(
        private val hudAlpha: () -> Float,
    ) : AbstractWidget() {
        private var textureView: GpuTextureView? = null

        override fun renderInternal(context: Canvas) {
            super.renderInternal(context)
            val maximum = AbilitySystemClient.getMaxSP()
            if (maximum <= 0) return
            val progress = (AbilitySystemClient.getCurrSP().toFloat() / maximum).coerceIn(0f, 1f)
            if (progress <= 0f) return
            val view = resolveTexture() ?: return
            val tint = autoLerpColor(hudAlpha())

            val destLeft = SP_SOURCE_LEFT * SP_SOURCE_SCALE
            val destTop = SP_SOURCE_TOP * SP_SOURCE_SCALE
            val fullWidth = (SP_SOURCE_RIGHT - SP_SOURCE_LEFT) * SP_SOURCE_SCALE
            val destHeight = (SP_SOURCE_BOTTOM - SP_SOURCE_TOP) * SP_SOURCE_SCALE
            val fillWidth = fullWidth * progress
            val destFillLeft = fullWidth - fillWidth
            val sourceFillLeft = SP_SOURCE_RIGHT - (SP_SOURCE_RIGHT - SP_SOURCE_LEFT) * progress
            val finalAlpha = alpha * context.accumulatedAlpha

            context.pose().pushPose()
            context.pose().translate(destLeft + destFillLeft, destTop)
            context.submit(object : DrawCommand(
                Render.RenderPipelines.IMAGE,
                listOf(
                    TextureBinding(
                        "Sampler0", view,
                        Render.SamplerCaches.LINEAR_CLAMP_TO_EDGE
                    )
                ),
                mutableListOf()
            ) {
                override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) {
                    val matrix = pose.pose()
                    val dest = Vector3f()
                    val u0 = sourceFillLeft / SP_TEXTURE_WIDTH
                    val u1 = SP_SOURCE_RIGHT / SP_TEXTURE_WIDTH
                    val v0 = SP_SOURCE_TOP / SP_TEXTURE_HEIGHT
                    val v1 = SP_SOURCE_BOTTOM / SP_TEXTURE_HEIGHT
                    val a = (finalAlpha * alphaMul * 255f).toInt()

                    writer.beginVertex()
                    matrix.transformPosition(0f, 0f, 0f, dest)
                    writer.putVec3f(dest.x, dest.y, dest.z)
                    writer.putVec2f(u0, v0)
                    writer.putColor(tint.r, tint.g, tint.b, a)

                    writer.beginVertex()
                    matrix.transformPosition(0f, destHeight, 0f, dest)
                    writer.putVec3f(dest.x, dest.y, dest.z)
                    writer.putVec2f(u0, v1)
                    writer.putColor(tint.r, tint.g, tint.b, a)

                    writer.beginVertex()
                    matrix.transformPosition(fillWidth, destHeight, 0f, dest)
                    writer.putVec3f(dest.x, dest.y, dest.z)
                    writer.putVec2f(u1, v1)
                    writer.putColor(tint.r, tint.g, tint.b, a)

                    writer.beginVertex()
                    matrix.transformPosition(fillWidth, 0f, 0f, dest)
                    writer.putVec3f(dest.x, dest.y, dest.z)
                    writer.putVec2f(u1, v0)
                    writer.putColor(tint.r, tint.g, tint.b, a)
                }
            })
            context.pose().popPose()
        }

        private fun resolveTexture(): GpuTextureView? {
            val current = textureView
            if (current != null && !current.isClosed) return current
            return try {
                Minecraft.getInstance().textureManager
                    .getTexture(R.textures.SP_BAR_VALUE)
                    .let(Graphics::textureView)
                    .also { textureView = it }
            } catch (_: Exception) {
                null
            }
        }
    }

    private class Context : WidgetContext {
        private lateinit var info: FrameLayoutWidget
        lateinit var skillWheel: SkillWheelWidget
        private val root: FrameLayoutWidget = standaloneFrame { alpha = 0f }
        val combatRoot: FrameLayoutWidget = standaloneFrame {}

        init {
            rebuildLayout()
            root.dispatchAttached()
            combatRoot.dispatchAttached()
        }

        override fun get(): WidgetContainer {
            return root
        }

        fun rebuildLayout() {
            root.clearChildren()
            combatRoot.clearChildren()
            buildContent()
            root.requestLayout()
            combatRoot.requestLayout()
        }

        private fun buildContent() {
            val aminBase = HudLayout.Region.INFO.baseRect()
            info = root.frame("info") {
                lp {
                    size(HudLayout.Region.INFO.nominalWidth, HudLayout.Region.INFO.nominalHeight)
                    gravity(Gravity.TOP_LEFT)
                    marginLeft(aminBase.x)
                    marginTop(aminBase.y)
                }
                origin = 0f
                translationX = HudLayout.Region.INFO.translateX
                translationY = HudLayout.Region.INFO.translateY
                scaleX = HudLayout.Region.INFO.scaleXY
                scaleY = HudLayout.Region.INFO.scaleXY
                visibility = if (HudLayout.Region.INFO.hidden) {
                    Widget.Visibility.GONE
                } else {
                    Widget.Visibility.VISIBLE
                }

                add("background", CpBarBackgroundWidget { root.alpha }) {
                    sizeMode(SizeMode.MATCH_PARENT)
                    sampler(FilterMode.LINEAR, false)
                }

                add("cp", CpBarWidget { root.alpha })
                add("sp", SpBarWidget { root.alpha })
                frame("cp_readout") {
                    lp {
                        size(110f, 7f)
                        gravity(Gravity.BOTTOM_LEFT)
                        marginLeft(30f)
                        marginBottom(8f)
                    }
                    setFrameUpdate {
                        visibility = if (isAltDown()) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
                        true
                    }
                    for (shadow in listOf(true, false)) {
                        text("") {
                            lp { sizeMode(SizeMode.MATCH_PARENT) }
                            translationX = if (shadow) 0.5f else 0f
                            translationY = if (shadow) 0.5f else 0f
                            gravity = Gravity.BOTTOM_LEFT
                            textSize = 6f
                            if (shadow) textColor = 0xE0000000.toInt()
                            setFrameUpdate {
                                val current = AbilitySystemClient.getAvailableCP().roundToInt()
                                val maximum = AbilitySystemClient.getMaxCP().roundToInt()
                                text = "$current/$maximum"
                                true
                            }
                        }
                    }
                }
                image(null) {
                    lp {
                        size(10f, 10f)
                        gravity(Gravity.BOTTOM_RIGHT)
                        marginRight(6f)
                        marginBottom(6f)
                    }

                    red = 0.2f
                    blue = 0.2f
                    green = 0.2f

                    setFrameUpdate {
                        texture(
                            AbilitySystemClient.category.icon
                        )
                        true
                    }
                }

                text("") {
                    setFrameUpdate {
                        val category = AbilitySystemClient.getCategory()
                        val maximum = AbilitySystemClient.getMaxMP()
                        val shouldShow = shouldShowAbilityResource(category, maximum)
                        visibility = if (shouldShow) {
                            Widget.Visibility.VISIBLE
                        } else {
                            Widget.Visibility.GONE
                        }
                        text = if (shouldShow) {
                            val current = AbilitySystemClient.getCurrMP().roundToInt()
                            val maxValue = maximum.roundToInt()
                            val label = if (category == AbilityCategories.ELECTROMASTER.get())
                                Component.translatable("hud.academy.iron_sand.mass").string else "MP"
                            "$label $current/$maxValue"
                        } else {
                            ""
                        }
                        true
                    }

                    textSize = 7f
                    rgb(0.84f, 0.80f, 1.0f)
                    lp {
                        size(MP_LABEL_WIDTH, MP_LABEL_HEIGHT)
                        gravity(Gravity.BOTTOM_RIGHT)
                        marginRight(MP_LABEL_MARGIN_RIGHT)
                        marginBottom(MP_LABEL_MARGIN_BOTTOM)
                    }
                    gravity = Gravity.BOTTOM_RIGHT
                }

                text("") {
                    setFrameUpdate {
                        val category = AbilitySystemClient.getCategory()
                        val categoryKey = category.key
                val badgeText = ClientAddonHooks.categoryHudBadge(categoryKey)
                        visibility = if (badgeText.isNotEmpty()) {
                            Widget.Visibility.VISIBLE
                        } else {
                            Widget.Visibility.GONE
                        }
                        text = badgeText
                        true
                    }

                    textSize = 7f
                    rgb(0.84f, 0.80f, 1.0f)
                    lp {
                        size(CATEGORY_BADGE_WIDTH, CATEGORY_BADGE_HEIGHT)
                        gravity(Gravity.CENTER)
                    }
                    gravity = Gravity.CENTER
                    translationY = CATEGORY_BADGE_OFFSET_Y
                }
            }

            addCombatStatus(HudLayout.Region.AEROMANIP_CHARGE, AeromanipChargeHud::laminarStatus)
            val darkmatter = HudLayout.Region.DARKMATTER_COMBAT
            if (ClientAddonHooks.hasCombatStatus(darkmatter.configKey)) {
                addCombatStatus(darkmatter) { ClientAddonHooks.combatStatus(darkmatter.configKey) }
            }

            val wheelBase = HudLayout.Region.SKILL_WHEEL.baseRect()
            skillWheel = root.add("skill_wheel", SkillWheelWidget()) {
                widthMode(SizeMode.WRAP_CONTENT)
                height(HudLayout.Region.SKILL_WHEEL.nominalHeight)
                gravity(Gravity.TOP_RIGHT)
                marginTop(wheelBase.y)

                originX = 1f
                originY = 0f
                translationX = HudLayout.Region.SKILL_WHEEL.translateX
                translationY = HudLayout.Region.SKILL_WHEEL.translateY
                scaleX = HudLayout.Region.SKILL_WHEEL.scaleXY
                scaleY = HudLayout.Region.SKILL_WHEEL.scaleXY

                visibleItemCount = 7
                isCyclic = true
                isCurtain = true
                isAtmospheric = true
            }
            HudLayout.registerLiveSize(HudLayout.Region.SKILL_WHEEL.configKey) {
                HudLayout.Rect(0f, 0f, skillWheel.width, skillWheel.height)
            }
        }

        private fun addCombatStatus(region: HudLayout.Region, getLines: () -> List<String>) {
            val bounds = region.rect()
            combatRoot.frame(region.configKey) {
                layoutParams = FrameLayoutWidget.LayoutParams().apply {
                    size(region.nominalWidth, region.nominalHeight)
                    gravity(Gravity.TOP_LEFT)
                    marginLeft = bounds.x
                    marginTop = bounds.y
                }
                origin = 0f
                scaleX = region.scaleXY
                scaleY = region.scaleXY
                var lines = emptyList<String>()
                setFrameUpdate {
                    lines = if (region.hidden) emptyList() else getLines()
                    visibility = if (lines.isEmpty()) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
                    true
                }
                for (shadow in listOf(true, false)) {
                    repeat(3) { row ->
                        text("") {
                            val offset = if (shadow) 1f else 0f
                            layoutParams = FrameLayoutWidget.LayoutParams().apply {
                                size(region.nominalWidth, 9f)
                                gravity(Gravity.TOP_LEFT)
                                marginLeft = offset
                                marginTop = row * 9f + offset
                            }
                            gravity = Gravity.CENTER
                            textSize = 8f
                            if (shadow) textColor = 0xb0000000.toInt()
                            setFrameUpdate {
                                text = lines.getOrNull(row).orEmpty()
                                true
                            }
                        }
                    }
                }
            }
        }
    }

    private class SkillWheelWidget : WheelPickerWidget() {
        private var cachedSignature: String? = null
        private var currentSkills: List<SkillInfo> = emptyList()

        val selectedSkillInfo: SkillInfo?
            get() = currentSkills.getOrNull(targetSelectedPosition)

        init {
            setFrameUpdate {
                refreshItems()
                true
            }
        }

        override fun computeItemScale(distanceRatio: Float): Float {
            return 1f - distanceRatio * 0.07f
        }

        private fun refreshItems() {
            val skills = buildSkills()
            val hidden = HudLayout.Region.SKILL_WHEEL.hidden
            val signature = (if (hidden) "1" else "0") + "|" + skills.joinToString("|") { it.skill.getKeyString() }
            if (signature == cachedSignature) return
            cachedSignature = signature
            currentSkills = skills
            clearChildren()
            if (skills.isEmpty() || hidden) {
                visibility = Widget.Visibility.GONE
                return
            }
            visibility = Widget.Visibility.VISIBLE
            skills.forEachIndexed { index, info ->
                val item = createSkillItem(info)
                item.alpha = 0f
                addChild("skill_$index", item)
                item.startAnimation(
                    ObjectAnimator.ofFloat(
                        { value: Float -> item.alpha = value },
                        0f,
                        1f
                    )
                        .setDuration(WHEEL_ITEM_ENTRANCE_DURATION)
                        .setStartDelay(
                            (index * WHEEL_ITEM_ENTRANCE_STAGGER).coerceAtMost(WHEEL_ITEM_ENTRANCE_MAX_DELAY)
                        )
                        .setInterpolator(EasingFunctions.EASE_OUT_QUAD)
                )
            }
            setSelectedPosition(0)
        }

        private fun buildSkills(): List<SkillInfo> {
            val category = AbilitySystemClient.getCategory()
            return AbilitySystemClient.getSkillInfosForCategory(category)
                .filter { AbilitySystemClient.isSkillLearned(it.skill) }
                .filter { InputSystem.hasActiveBindingForSkill(it.skill) }
        }

        private fun createSkillItem(info: SkillInfo): Widget {
            return standaloneRow(spacing = 2f) {
                height(16f)
                widthMode(SizeMode.WRAP_CONTENT)

                image(info.texture) {
                    size(16f, 16f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                column {
                    weight(1f)
                    marginRight(2f)

                    text("") {
                        setFrameUpdate {
                            text = info.skill.translatedName
                            true
                        }
                        textSize = 10f
                    }

                    text("") {
                        setFrameUpdate {
                            text = InputSystem.formatBindingsForSkill(info.skill).ifBlank {
                                L10n["app.academy.settings.keybind.format.none"]
                            }
                            true
                        }

                        textSize = 6f
                        rgb(0.72f, 0.82f, 0.9f)
                    }
                }
            }
        }
    }

    companion object {
        private lateinit var INSTANCE: AbilityInfoHud

        val instance: AbilityInfoHud get() = INSTANCE

        private const val KEY_NAME_WHEEL_UP = "academy_ability_hud_wheel_up"
        private const val KEY_NAME_WHEEL_DOWN = "academy_ability_hud_wheel_down"
        const val KEY_NAME_RELEASE_SELECTED = "academy_ability_hud_release_selected"

        fun initMain() {
            INSTANCE = AbilityInfoHud()
            NeoForge.EVENT_BUS.register(INSTANCE)
            AbilitySystemClient.registerHudToggle { instance.toggleActive() }
            val config = AcademyCraftClient.Config.INSTANCE
                .getConfig<AbilitySystemClient.Config>(AbilitySystemClient.CONFIG_KEY_ABILITY_SYSTEM)

            InputSystem.addKeyBinding(
                KEY_NAME_WHEEL_UP,
                config.getKeyBinding(
                    KEY_NAME_WHEEL_UP,
                    InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_Z,
                        InputConstants.PRESS,
                        0
                    )
                )
            ) { if (AbilitySystemClient.isActiveHUD()) INSTANCE.scrollWheel(-1) }
            InputSystem.addKeyBinding(
                KEY_NAME_WHEEL_DOWN,
                config.getKeyBinding(
                    KEY_NAME_WHEEL_DOWN,
                    InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_X,
                        InputConstants.PRESS,
                        0
                    )
                )
            ) { if (AbilitySystemClient.isActiveHUD()) INSTANCE.scrollWheel(1) }
            InputSystem.addExclusiveKeyBinding(
                KEY_NAME_RELEASE_SELECTED,
                config.getKeyBinding(
                    KEY_NAME_RELEASE_SELECTED,
                    InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_C,
                        InputSystem.ANY_ACTION,
                        0
                    )
                ),
                { binding -> INSTANCE.triggerSelectedSkill(binding) },
                { AbilitySystemClient.isActiveHUD() }
            )
            InputSystem.setKeyBindingEnabled(
                KEY_NAME_RELEASE_SELECTED, config.isKeyBindingEnabled(KEY_NAME_RELEASE_SELECTED)
            )
            AcademyCraftClient.Config.INSTANCE.save()
        }
    }
}
