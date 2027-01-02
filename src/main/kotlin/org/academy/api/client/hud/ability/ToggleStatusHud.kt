package org.academy.api.client.hud.ability

import net.minecraft.client.Minecraft
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.widget.*
import org.academy.internal.client.hud.HudLayout
import org.academy.api.client.input.InputSystem
import org.academy.api.common.ability.LearningHelper
import org.academy.api.common.ability.Skill
import org.academy.api.common.registries.Registries
import org.academy.api.common.util.L10n
import java.util.concurrent.ConcurrentHashMap
import java.util.function.BooleanSupplier
import java.util.function.Supplier

class ToggleStatusHud private constructor() {
    private val context = Context()

    val root: WidgetContainer
        get() = context.get()

    fun rebuildLayout() {
        context.rebuildLayout()
    }

    private class Context : WidgetContext {
        private lateinit var statuses: LinearLayoutWidget
        private var cachedSignature: String? = null
        private val root = FrameLayoutWidget().apply {
            setFrameUpdate {
                refresh()
                true
            }
        }

        init {
            build()
            root.dispatchAttached()
        }

        override fun get(): WidgetContainer = root

        fun rebuildLayout() {
            root.clearChildren()
            build()
            root.requestLayout()
        }

        private fun build() {
            cachedSignature = null
            val region = HudLayout.Region.TOGGLE_STATUS
            val layout = FrameLayoutWidget()
            layout.lp {
                matchParent()
            }

            val mount = LinearLayoutWidget()
            mount.orientation = Orientation.HORIZONTAL
            mount.spacing = 4f
            mount.lp {
                sizeMode(SizeMode.WRAP_CONTENT)
                gravity(Gravity.TOP_LEFT)
            }

            mount.origin = 0f
            mount.scaleX = region.scaleXY
            mount.scaleY = region.scaleXY
            mount.visibility = Widget.Visibility.GONE
            statuses = mount
            HudLayout.registerLiveSize(region.configKey) {
                HudLayout.Rect(0f, 0f, mount.measuredWidth, mount.measuredHeight)
            }
            layout.add("toggle_statuses", mount)
            root.add("layout", layout)
        }

        private fun activeSkills(): List<Skill> {
            if (Minecraft.getInstance().player == null) return emptyList()
            val category = AbilitySystemClient.getCategory()
            return Registries.SKILLS.asSequence()
                .filter { skill -> LearningHelper.isSkillAvailableForCategory(category, skill) }
                .filter(AbilitySystemClient::isSkillLearned)
                .filter { skill ->
                    InputSystem.hasToggleBindingForSkill(skill) || hasStateProvider(skill)
                }
                .filter(::isToggleActive)
                .sortedWith(compareBy<Skill> { it.recommendedLevel.levelCode }.thenBy { it.keyString })
                .toList()
        }

        private fun refresh() {
            val active = activeSkills()
            val region = HudLayout.Region.TOGGLE_STATUS
            val minecraft = Minecraft.getInstance()
            val hidden = region.hidden
            val rect = region.rect(Minecraft.getInstance())
            statuses.translationX = rect.x
            statuses.translationY = rect.y
            val signature = (if (hidden) "1" else "0") + "|" +
                    active.joinToString("|") { "${it.keyString}=${statusText(it)}" }
            if (signature == cachedSignature) return
            cachedSignature = signature
            statuses.clearChildren()
            statuses.visibility = if (hidden || active.isEmpty()) {
                Widget.Visibility.GONE
            } else {
                Widget.Visibility.VISIBLE
            }
            val rows = rowsPerColumn(minecraft.window.guiScaledHeight, region.scaleXY)
            active.chunked(rows).forEachIndexed { index, skills ->
                val column = LinearLayoutWidget().apply {
                    lp {
                        sizeMode(SizeMode.WRAP_CONTENT)
                    }

                    orientation = Orientation.VERTICAL
                    spacing = 2f
                }
                skills.forEachIndexed { row, skill ->
                    column.add("toggle_$row", createStatusRow(skill))
                }
                statuses.add("column_$index", column)
            }
            statuses.requestLayout()
        }

        private fun createStatusRow(skill: Skill): Widget {
            val row = FrameLayoutWidget()
            row.lp {
                sizeMode(SizeMode.WRAP_CONTENT, SizeMode.WRAP_CONTENT)
            }

            val background = FillWidget(0x48343434)
            background.lp {
                matchParent()
            }

            row.add("background", background)

            val content = LinearLayoutWidget()
            content.orientation = Orientation.HORIZONTAL
            content.spacing = 3f
            content.lp {
                sizeMode(SizeMode.WRAP_CONTENT)
                padding(4f, 2f, 5f, 2f)
            }

            row.add("content", content)

            val info = AbilitySystemClient.getSkillInfosForCategory(AbilitySystemClient.getCategory())
                .firstOrNull { it.skill === skill }
            if (info != null) {
                val icon = ImageWidget(IdentifierTextureSource(info.texture))
                icon.lp {
                    size(11f, 11f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                content.add("icon", icon)
            }

            val name = TextWidget(skill.translatedName)
            name.textSize = 8f
            name.lp {
                gravity(Gravity.CENTER_VERTICAL)
            }

            content.add("name", name)

            val state = TextWidget(statusText(skill))
            state.textSize = 7f
            state.rgb(37f / 255f, 196f / 255f, 1f)
            state.lp {
                gravity(Gravity.CENTER_VERTICAL)
                margin(2f, 0f)
            }

            content.add("state", state)
            return row
        }
    }

    companion object {
        @JvmStatic
        fun rowsPerColumn(height: Int, scale: Float): Int =
            (((height - 16f) / scale + 2f) / 17f).toInt().coerceAtLeast(1)

        private val stateProviders = ConcurrentHashMap<Skill, BooleanSupplier>()
        private val detailProviders = ConcurrentHashMap<Skill, Supplier<String>>()
        private lateinit var INSTANCE: ToggleStatusHud

        val instance: ToggleStatusHud
            get() = INSTANCE

        fun registerStateProvider(skill: Skill, provider: BooleanSupplier) {
            stateProviders[skill] = provider
        }

        fun registerDetailProvider(skill: Skill, provider: Supplier<String>) {
            detailProviders[skill] = provider
        }

        private fun statusText(skill: Skill): String {
            return detailProviders[skill]?.get()
                ?: L10n["hud.academy.toggle_status.on"]
        }

        private fun isToggleActive(skill: Skill): Boolean {
            val provider = stateProviders[skill]
            return provider?.asBoolean
                ?: AbilitySystemClient.getSkillData(skill).map { it.isEnabled }.orElse(false)
        }

        private fun hasStateProvider(skill: Skill): Boolean = stateProviders.containsKey(skill)

        fun initMain() {
            INSTANCE = ToggleStatusHud()
        }
    }
}
