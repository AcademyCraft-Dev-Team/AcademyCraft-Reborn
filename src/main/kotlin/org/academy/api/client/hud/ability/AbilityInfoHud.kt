package org.academy.api.client.hud.ability

import org.academy.internal.common.ability.darkmatter.skills.lv3.DarkmatterRadiation
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterPhaseTuning
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuTextureView
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.common.NeoForge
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
import org.academy.api.client.gui.render.VertexWriter
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.widget.*
import org.academy.internal.client.hud.HudLayout
import org.academy.api.client.hud.ability.CpBarGeometry
import org.academy.api.client.hud.ability.CpDisplayController
import org.academy.api.client.hud.ability.SelectedSkillKey
import org.academy.api.client.hud.ability.SkillWheelWidget
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.input.InputSystem
import org.academy.api.client.input.MouseScrollEvent
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.resources.R
import org.academy.api.client.util.ClientUtil
import org.academy.api.common.ability.AbilityCategory
import org.academy.api.common.util.L10n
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

private fun isAltDown() = InputConstants.isKeyDown(Minecraft.getInstance().window, InputConstants.KEY_LALT)
        || InputConstants.isKeyDown(Minecraft.getInstance().window, InputConstants.KEY_RALT)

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
    private val selectedSkillKey = SelectedSkillKey { selectedSkill }

    val root: WidgetContainer
        get() = context.get()

    val combatRoot: WidgetContainer
        get() = context.combatRoot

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
        InputSystem.cancelPendingTaps()
        event.setCanceled(true)
        if (event.isCanceled) scrollWheel(if (event.yOffset > 0) -1 else 1)
    }

    fun scrollWheel(direction: Int) {
        context.skillWheel.scrollByItems(direction)
    }

    val selectedSkill: SkillInfo?
        get() = context.skillWheel.selectedSkillInfo

    private fun triggerSelectedSkill(binding: InputSystem.BindingContext) {
        val info = selectedSkillKey.target(binding.action()) ?: return
        InputSystem.triggerPrimaryBindingForSkill(info.skill, binding)
    }

    fun rebuildLayout() {
        context.rebuildLayout()
    }

    private class CpBarBackgroundWidget(
        private val hudAlpha: () -> Float,
    ) : ImageWidget(IdentifierTextureSource(R.textures.hud.cp_bar_background)) {
        init {
            setFrameUpdate {
                val tint = autoLerpColor(hudAlpha())
                setColor(tint.r / 255f, tint.g / 255f, tint.b / 255f)
                true
            }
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
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                view,
                tint.r,
                tint.g,
                tint.b,
                context.accumulatedAlpha,
                hudAlpha()
            )
        }

        private fun resolveTexture(): GpuTextureView? {
            val current = textureView
            if (current != null && !current.isClosed) return current
            return try {
                Minecraft.getInstance().textureManager
                    .getTexture(R.textures.hud.cp_bar_value)
                    .getTextureView()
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

        private var progress = 0f

        init {
            setFrameUpdate {
                val maximum = AbilitySystemClient.getMaxSP()
                progress =
                    if (maximum > 0) (AbilitySystemClient.getCurrSP().toFloat() / maximum).coerceIn(0f, 1f) else 0f
                true
            }
        }

        override fun renderInternal(context: Canvas) {
            super.renderInternal(context)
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
            val finalAlpha = context.accumulatedAlpha

            context.pose().pushPose()
            context.pose().translate(destLeft + destFillLeft, destTop)
            context.submit(object : DrawCommand(
                Render.RenderPipelines.IMAGE,
                listOf(
                    TextureBinding(
                        "Sampler0", view,
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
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
                    .getTextureView()
                    .also { textureView = it }
            } catch (_: Exception) {
                null
            }
        }
    }

    private class Context : WidgetContext {
        private lateinit var info: FrameLayoutWidget
        lateinit var skillWheel: SkillWheelWidget<SkillInfo>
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
            val aminBase = HudLayout.Region.CP.baseRect(Minecraft.getInstance())
            info = root.frame("info") {
                lp {
                    size(HudLayout.Region.CP.nominalWidth, HudLayout.Region.CP.nominalHeight)
                    gravity(Gravity.TOP_LEFT)
                    marginLeft(aminBase.x)
                    marginTop(aminBase.y)
                }

                origin = 0f
                translationX = HudLayout.Region.CP.translateX
                translationY = HudLayout.Region.CP.translateY
                scaleX = HudLayout.Region.CP.scaleXY
                scaleY = HudLayout.Region.CP.scaleXY
                visibility = if (HudLayout.Region.CP.hidden) {
                    Widget.Visibility.GONE
                } else {
                    Widget.Visibility.VISIBLE
                }

                add("background", CpBarBackgroundWidget { root.alpha }) {
                    lp {
                        matchParent()
                    }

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
                            AbilitySystemClient.category.developerIcon
                        )
                        true
                    }
                }

                text("") {
                    lp {
                        size(MP_LABEL_WIDTH, MP_LABEL_HEIGHT)
                        gravity(Gravity.BOTTOM_RIGHT)
                        marginRight(MP_LABEL_MARGIN_RIGHT)
                        marginBottom(MP_LABEL_MARGIN_BOTTOM)
                    }

                    textSize = 7f
                    gravity = Gravity.BOTTOM_RIGHT
                    rgb(0.84f, 0.80f, 1.0f)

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
                }

                text("") {
                    lp {
                        size(CATEGORY_BADGE_WIDTH, CATEGORY_BADGE_HEIGHT)
                        gravity(Gravity.CENTER)
                    }

                    textSize = 7f
                    gravity = Gravity.CENTER
                    translationY = CATEGORY_BADGE_OFFSET_Y
                    rgb(0.84f, 0.80f, 1.0f)

                    setFrameUpdate {
                        val category = AbilitySystemClient.getCategory()
                        val badgeText = if (category == AbilityCategories.DARKMATTER.get()) AbilitySystemClient.getDarkmatterTotalPoints().toString() else ""
                        visibility = if (badgeText.isNotEmpty()) {
                            Widget.Visibility.VISIBLE
                        } else {
                            Widget.Visibility.GONE
                        }
                        text = badgeText
                        true
                    }
                }
            }

            addCombatStatus(HudLayout.Region.AEROMANIP_CHARGE, AeromanipChargeHud::laminarStatus)
            addCombatStatus(HudLayout.Region.DARKMATTER_COMBAT) {
                if (AbilitySystemClient.getCategory() != AbilityCategories.DARKMATTER.get()) return@addCombatStatus emptyList()
                val alpha = (AbilitySystemClient.getDarkmatterAlpha() * 100f).roundToInt()
                val target = DarkmatterPhaseTuning.Client.activePresetTarget()
                val exposure = DarkmatterRadiation.Client.aimedExposure()
                val channeling = DarkmatterRadiation.Client.channelActive()
                if (!AbilitySystemClient.isActiveHUD() && target < 0 && !channeling) return@addCombatStatus emptyList()
                buildList {
                    add("α $alpha%   β ${100 - alpha}%")
                    if (target >= 0) {
                        add(Component.translatable("hud.academy.darkmatter_status.preset", target, 100 - target).string)
                    }
                    if (exposure >= 0) add(Component.translatable("hud.academy.darkmatter_status.exposure", exposure).string)
                    else if (channeling) add(Component.translatable("hud.academy.darkmatter_status.channeling").string)
                }
            }

            val wheelBase = HudLayout.Region.SKILL_WHEEL.baseRect(Minecraft.getInstance())
            val wheel = SkillWheelWidget(::buildSkills, { HudLayout.Region.SKILL_WHEEL.hidden }, ::createSkillItem)
            skillWheel = root.add("skill_wheel", wheel) {
                lp {
                    widthMode(SizeMode.WRAP_CONTENT)
                    height(HudLayout.Region.SKILL_WHEEL.nominalHeight)
                    gravity(Gravity.TOP_RIGHT)
                    marginTop(wheelBase.y)
                }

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
            val bounds = region.rect(Minecraft.getInstance())
            combatRoot.frame(region.configKey) {
                lp {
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
                    val offset = if (shadow) 1f else 0f

                    repeat(3) { row ->
                        text("") {
                            lp {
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

        private fun buildSkills(): List<SkillInfo> {
            val category = AbilitySystemClient.getCategory()
            return AbilitySystemClient.getSkillInfosForCategory(category)
                .filter { AbilitySystemClient.isSkillLearned(it.skill) }
                .filter { InputSystem.hasActiveBindingForSkill(it.skill) }
        }
    }

    companion object {
        internal fun createSkillItem(info: SkillInfo): LinearLayoutWidget {
            return standaloneRow(spacing = 2f) {
                lp {
                    height(16f)
                    widthMode(SizeMode.WRAP_CONTENT)
                }

                image(info.texture) {
                    lp {
                        size(16f, 16f)
                        gravity(Gravity.CENTER_VERTICAL)
                    }
                }

                column {
                    lp {
                        weight(1f)
                        marginRight(2f)
                    }

                    fun bindingLabel() = InputSystem.formatBindingsForSkill(info.skill).ifBlank {
                        L10n["app.academy.settings.keybind.format.none"]
                    }

                    val name = text(info.skill.translatedName) { textSize = 10f }
                    val binding = text(bindingLabel()) {
                        textSize = 6f
                        rgb(0.72f, 0.82f, 0.9f)
                    }
                    setFrameUpdate {
                        name.text = info.skill.translatedName
                        binding.text = bindingLabel()
                        true
                    }
                }
            }
        }

        private lateinit var INSTANCE: AbilityInfoHud

        val instance: AbilityInfoHud get() = INSTANCE

        private const val KEY_NAME_WHEEL_UP = "academy_ability_hud_wheel_up"
        private const val KEY_NAME_WHEEL_DOWN = "academy_ability_hud_wheel_down"
        const val KEY_NAME_RELEASE_SELECTED = "academy_ability_hud_release_selected"

        fun initMain() {
            INSTANCE = AbilityInfoHud()
            NeoForge.EVENT_BUS.register(INSTANCE)
            val config = AcademyCraftClient.Config.INSTANCE
                .getConfig<AbilitySystemClient.Config>(AbilitySystemClient.CONFIG_KEY_ABILITY_SYSTEM)

            InputSystem.addKeyBinding(
                KEY_NAME_WHEEL_UP,
                getHudBindingMigratingDefaults(
                    config,
                    KEY_NAME_WHEEL_UP,
                    InputConstants.KEY_Z,
                    InputConstants.PRESS,
                    InputConstants.KEY_UP
                )
            ) { if (AbilitySystemClient.isActiveHUD()) INSTANCE.scrollWheel(-1) }
            InputSystem.addKeyBinding(
                KEY_NAME_WHEEL_DOWN,
                getHudBindingMigratingDefaults(
                    config,
                    KEY_NAME_WHEEL_DOWN,
                    InputConstants.KEY_X,
                    InputConstants.PRESS,
                    InputConstants.KEY_DOWN
                )
            ) { if (AbilitySystemClient.isActiveHUD()) INSTANCE.scrollWheel(1) }
            InputSystem.addExclusiveKeyBinding(
                KEY_NAME_RELEASE_SELECTED,
                getHudBindingMigratingDefaults(
                    config,
                    KEY_NAME_RELEASE_SELECTED,
                    InputConstants.KEY_C,
                    InputSystem.ANY_ACTION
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
