package org.academy.internal.client.gui.screen

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.neoforged.neoforge.common.NeoForge
import org.academy.api.client.ability.AbilityDescriptionResolver
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.gui.animation.*
import org.academy.api.client.gui.command.ImageDrawCommand
import org.academy.api.client.gui.command.SkillProgressDrawCommand
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.util.wirelessPanel
import org.academy.api.client.gui.widget.*
import org.academy.api.client.input.KeyEvent
import org.academy.api.client.render.Render.RenderPipelines
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import org.academy.api.client.render.gpu.RenderPipeline
import org.academy.api.client.resources.R
import org.academy.api.client.resources.R.textures.gui.developer.*
import org.academy.api.client.resources.R.ui.ability_developer
import org.academy.api.common.ability.*
import org.academy.api.common.registries.Registries
import org.academy.api.common.util.L10n
import org.academy.api.common.wireless.GetCurrentNodePacket
import org.academy.internal.common.ability.development.AbilityDevelopmentAccess
import org.academy.internal.common.ability.level0.Level0
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy
import org.academy.internal.common.world.item.AbilityControlTabletItem
import org.academy.internal.common.world.item.Items
import org.academy.internal.common.world.level.block.entity.AbilityDeveloperBlockEntity
import org.apache.commons.lang3.RandomStringUtils
import org.misaka.MisakaNetworkClient
import java.util.concurrent.atomic.AtomicReference

internal enum class PropsConfirmationAnswer {
    ACCEPT,
    RANDOM,
    INVALID
}

internal fun parsePropsConfirmation(input: String): PropsConfirmationAnswer = when (input.trim().lowercase()) {
    "y" -> PropsConfirmationAnswer.ACCEPT
    "n" -> PropsConfirmationAnswer.RANDOM
    else -> PropsConfirmationAnswer.INVALID
}

internal fun WidgetContainer.abilityLogo(icon: ResourceLocation, available: (ResourceLocation) -> Boolean) =
    frame("logo_ability") {
        lp {
            gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
            size(32f, 32f)
        }

        val glow = icon.withPath(icon.path.removeSuffix(".png") + "_glow.png")

        image(R.textures.gui.icon.icon_box, "icon_box") {
            lp { matchParent() }
        }

        image(if (available(glow)) glow else icon, "icon") {
            lp { matchParent() }
        }
    }

internal fun animateSkillPage(nodes: Collection<Widget>, lines: Collection<Widget>) {
    val initialDelay = 200L
    val nodeStagger = 25L
    val nodeDuration = 400L
    val lineStagger = 60L
    val lineDuration = 300L

    nodes.forEachIndexed { index, node ->
        node.startPlacementAnimation(
            ObjectAnimator.ofFloat({ node.alpha = it }, 0f, node.alpha)
                .setDuration(nodeDuration)
                .setStartDelay(initialDelay + index * nodeStagger)
                .setInterpolator(EasingFunctions.EASE_OUT_SINE)
        )
    }

    val linesStart = initialDelay + (nodes.size - 1).coerceAtLeast(0) * nodeStagger + nodeDuration
    lines.forEachIndexed { index, line ->
        val targetAlpha = line.alpha
        line.startPlacementAnimation(
            ObjectAnimator.ofFloat({ progress ->
                line.alpha = progress * targetAlpha
                line.scaleX = progress
            }, 0f, 1f)
                .setDuration(lineDuration)
                .setStartDelay(linesStart + index * lineStagger)
                .setInterpolator(EasingFunctions.EASE_OUT_SINE)
        )
    }
}

class AbilityDeveloperScreen(val developmentSource: DevelopmentSource) : UiScreen(Component.empty()) {
    private val blockEntity: AbilityDeveloperBlockEntity? = when (developmentSource) {
        is DevelopmentSource.TabletDevelopmentSource -> {
            val player = Minecraft.getInstance().player ?: throw RuntimeException("Player is null")
            if (!player.getItemInHand(developmentSource.hand).`is`(Items.ABILITY_CONTROL_TABLET.get())) {
                throw RuntimeException("Ability control tablet is no longer held")
            }
            null
        }

        is DevelopmentSource.BlockDevelopmentSource -> {
            val level = Minecraft.getInstance().level ?: throw RuntimeException("Level is null")
            val entity = level.getBlockEntity(developmentSource.blockPos)
            if (entity is AbilityDeveloperBlockEntity) {
                entity.setOpen(true)
                entity
            } else {
                throw RuntimeException("Invalid block entity at ${developmentSource.blockPos}")
            }
        }
    }
    private lateinit var mainWidget: FrameLayoutWidget
    private lateinit var area: FrameLayoutWidget
    private var isConsoleMode: Boolean = false
    private lateinit var consoleOutputs: LinearLayoutWidget
    private lateinit var consoleScrollPanel: ScrollPanelWidget
    private var pendingPropsRecommendation: ResourceLocation? = null
    private lateinit var covers: CoverHost
    private val skillLineBindings = mutableListOf<SkillLineBinding>()
    private var coursePage = CoursePage.ABILITY
    private var viewedSkillInfo: AbilitySystemClient.SkillInfo? = null
    private val consoleSteps = ArrayDeque<ConsoleStep>()
    private var consoleStepActive = false

    private fun currentEnergy(): Int {
        val developer = blockEntity
        if (developer != null) return developer.energyStored
        val player = Minecraft.getInstance().player ?: return 0
        return AbilityControlTabletItem.storedEnergy(
            player.getItemInHand((developmentSource as DevelopmentSource.TabletDevelopmentSource).hand)
        )
    }

    private fun maxEnergy(): Int = blockEntity?.maxEnergyStorage ?: AbilityControlTabletItem.ENERGY_CAPACITY

    override fun isPauseScreen(): Boolean = false

    override fun onClose() {
        super.onClose()
        blockEntity?.setOpen(false)
        NeoForge.EVENT_BUS.unregister(this)
        MisakaNetworkClient.send(StopDevPacket(developmentSource))
        AbilitySystemClient.resetDevState()
    }

    override fun tick() {
        super.tick()
        refreshCompletedSkillDevelopment()
    }

    override fun keyPressed(e: KeyEvent): Boolean {
        if (e.key() == InputConstants.KEY_ESCAPE && viewedSkillInfo != null) {
            rebuildSkillTree()
            return true
        }
        return super.keyPressed(e)
    }

    override fun onInit() {
        isConsoleMode = false
        pendingPropsRecommendation = null
        skillLineBindings.clear()
        viewedSkillInfo = null
        consoleSteps.clear()
        consoleStepActive = false

        root.apply {
            mainWidget = frame("main") {
                lp {
                    gravity(Gravity.CENTER)
                    size(ability_developer.panel_main_width, ability_developer.panel_main_height)
                }

                frame("parent_left") {
                    lp {
                        gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                        margin(4f, 0f, 0f, 0f)
                        size(ability_developer.panel_left_width, ability_developer.panel_main_height)
                    }

                    image(
                        parent_background_developerleft,
                        "left_bg"
                    ) {
                        lp {
                            matchParent()
                        }
                    }

                    image(ui_developerleft, "ui_left") {
                        lp {
                            gravity(Gravity.RIGHT or Gravity.CENTER_VERTICAL)
                            size(ability_developer.panel_left_width, ability_developer.panel_main_height)
                        }
                    }

                    frame("panel_machine") {
                        lp {
                            gravity(Gravity.TOP_LEFT)
                            size(ability_developer.panel_left_width, ability_developer.panel_main_height)
                        }

                        fillMachinePanel(this)
                    }

                    frame("panel_ability") {
                        lp {
                            gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                            margin(2f, -20f, 0f, 0f)
                            size(104f, 32f)
                        }

                        fillAbilityPanel(this)
                    }
                }

                frame("parent_right") {
                    lp {
                        gravity(Gravity.RIGHT or Gravity.CENTER_VERTICAL)
                        margin(0f, 0f, 4f, 0f)
                        size(ability_developer.panel_right_width, ability_developer.panel_main_height)
                    }

                    image(
                        parent_background_developerright,
                        "right_bg"
                    ) {
                        lp {
                            matchParent()
                        }
                    }

                    image(ui_developerright, "ui_right") {
                        lp {
                            gravity(Gravity.RIGHT or Gravity.CENTER_VERTICAL)
                            size(ability_developer.panel_right_width, ability_developer.panel_main_height)
                        }
                    }
                    val category = AbilitySystemClient.getCategory()
                    frame("area") {
                        lp {
                            gravity(Gravity.TOP_LEFT)
                            margin(10f, 18f, 0f, 0f)
                            size(ability_developer.tree_area_width, ability_developer.tree_area_height)
                        }

                        area = this
                        if (category !is Level0) {
                            fillSkillTreeArea(area)
                        } else {
                            isConsoleMode = true
                            fillConsoleArea(area)
                        }
                    }
                }
            }
        }

        covers = CoverHost(root, mainWidget, rebuildSkillTree = ::rebuildSkillTree)
        val anim = ObjectAnimator.ofFloat(
            { mainWidget.translationY = it },
            -ability_developer.panel_main_height, 0f
        ).setDuration(500L).setInterpolator(EasingFunctions.EASE_OUT_EXPO)
        anim.addListener(object : AnimatorListener {
            override fun onAnimationEnd(animation: Animator) {
                if (isConsoleMode) {
                    startConsoleBoot()
                }
            }
        })
        mainWidget.startPlacementAnimation(anim)
    }

    private fun fillAbilityPanel(panel: FrameLayoutWidget) {
        val category = AbilitySystemClient.getCategory()
        val level = AbilitySystemClient.getLevel()
        val isLevel0 = category is Level0
        val displayedLevel = if (isLevel0) AbilityLevel.LEVEL0 else level
        val levelProgress = if (isLevel0) 0f else AbilitySystemClient.getAbilityProgress()

        panel.abilityLogo(category.icon) { requireNotNull(minecraft).resourceManager.getResource(it).isPresent }

        val translationKey = category.descriptionId
        val translatedName = Language.getInstance().getOrDefault(translationKey)
            .takeUnless { it == translationKey }
            ?: category.getDisplayName()
        panel.text(translatedName, "text_abilityname") {
            lp {
                gravity(Gravity.TOP_LEFT)
                margin(31f, 2f, 0f, 0f)
                size(70f, 12f)
            }

            textSize = 13f
            this.gravity = Gravity.TOP_LEFT
        }

        panel.progress("logo_progress_back") {
            lp {
                gravity(Gravity.TOP_LEFT)
                margin(31f, 13.25f, 0f, 0f)
                size(70f, 1.5f)
            }

            colors(0x4C666666, 0x4C666666)
            value(100f)
        }

        panel.progress("logo_progress") {
            lp {
                gravity(Gravity.TOP_LEFT)
                margin(31f, 13.25f, 0f, 0f)
                size(70f, 1.5f)
            }

            colors(0x00000000, -0x1)
            value(levelProgress * 100f)
        }

        panel.text("EXP ${(levelProgress * 100f).toInt()}%", "text_exp") {
            lp {
                gravity(Gravity.TOP_LEFT)
                margin(30f, 15.5f, 0f, 0f)
                size(42f, 10f)
            }

            this.gravity = Gravity.TOP_LEFT
        }

        if (!isLevel0 && AbilitySystemClient.canLevelUp()) {
            val targetLevel = level.levelCode + 1
            val machineRequired = !AbilityDevelopmentAccess.canDevelopAbilityLevel(
                developmentSource, targetLevel
            )

            panel.button("btn_upgrade") {
                lp {
                    gravity(Gravity.TOP_LEFT)
                    margin(60f, 14.5f, 0f, 0f)
                    size(48f, 15f)
                }

                onClick { addCover(createLevelUpCover()) }
                if (machineRequired) {
                    tooltipText = L10n["academy.ability_developer.portable.level_restricted"]
                }

                image(button_learn, "tex") {
                    lp {
                        matchParent()
                    }

                    alpha = if (machineRequired) 0.4f else 1.0f
                }
            }
        } else {
            panel.text("Level ${displayedLevel.levelCode}", "text_level") {
                lp {
                    gravity(Gravity.TOP_RIGHT)
                    margin(0f, 16f, 3f, 0f)
                    size(42f, 12f)
                }

                textSize = 9f
                rgb(0.09f, 0.46f, 0.84f)
                this.gravity = Gravity.TOP_RIGHT
            }
        }
    }

    private fun fillMachinePanel(panel: FrameLayoutWidget) {
        panel.image(
            parent_background_developermachine,
            "machine_bg"
        ) {
            lp {
                matchParent()
            }
        }

        val developer = blockEntity
        if (developer != null) {
            panel.text("Current Node:", "text_wireless") {
                lp {
                    gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                    margin(4.25f, 34f, 0f, 0f)
                    size(100f, 12f)
                }

                this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
                this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            }

            panel.button("button_wireless") {
                lp {
                    gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                    margin(4.25f, 58f, 0f, 0f)
                    size(100f, 16f)
                }

                onClick {
                    val cover = createCover()
                    cover.wirelessPanel(developer.blockPos, true, "wireless_page") {
                        lp {
                            gravity(Gravity.CENTER)
                        }
                    }
                    addCover(cover)
                }
                image(
                    R.textures.gui.element.element_background300x32,
                    "bar"
                ) {
                    lp {
                        matchParent()
                    }
                }

                val nodeName = text("N/A", "text_nodename") {
                    lp {
                        gravity(Gravity.CENTER_LEFT)
                        margin(26f, 0f, 0f, 0f)
                        size(70f, 12f)
                    }

                    this.gravity = Gravity.CENTER_LEFT
                }

                image(R.textures.gui.icon.icon_node, "logo_node") {
                    lp {
                        gravity(Gravity.TOP_LEFT)
                        margin(7f, 2f, 0f, 0f)
                        size(12f, 12f)
                    }
                }

                MisakaNetworkClient.FUTURE_MANAGER.send(GetCurrentNodePacket(developer.blockPos)) {
                    if (it != null) nodeName.text = it.nodeName
                }
            }
        } else {
            panel.text(L10n["academy.ability_developer.energy_source"], "text_energy_source") {
                lp {
                    gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                    margin(4.25f, 34f, 0f, 0f)
                    size(100f, 12f)
                }

                this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
                this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            }

            panel.text(L10n["academy.ability_developer.energy_source.tablet"], "text_tablet") {
                lp {
                    gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                    margin(4.25f, 58f, 0f, 0f)
                    size(100f, 16f)
                }

                this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
                this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            }
        }

        panel.text("Power:", "text_power") {
            lp {
                gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                margin(4.25f, 86f, 0f, 0f)
                size(100f, 12f)
            }

            this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        }

        panel.add("progress_power", ProgressBarWidget().apply {
            setFrameUpdate {
                val capacity = maxEnergy()
                setProgress(
                    if (capacity > 0)
                        currentEnergy().toFloat() / capacity * 100f
                    else 0f
                )
                true
            }
        }) {
            lp {
                gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                margin(5.75f, 111f, 0f, 0f)
                size(97f, 8f)
            }

            colors(0x40000000, 0xFFFFD45A.toInt())
        }

        panel.text("Sync Rate:", "text_syncrate") {
            lp {
                gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                margin(4.25f, 132f, 0f, 0f)
                size(100f, 12f)
            }

            this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            this.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        }

        panel.progress("progress_syncrate") {
            lp {
                gravity(Gravity.LEFT or Gravity.CENTER_VERTICAL)
                margin(5.75f, 155f, 0f, 0f)
                size(97f, 8f)
            }

            colors(0x40000000, 0xFF64C0FF.toInt())
            value(100f)
        }
    }

    private fun fillConsoleArea(area: FrameLayoutWidget) {
        consoleScrollPanel = area.scrollPanel(name = "scroll_panel") {
            lp {
                matchParent()
            }

            consoleOutputs = column("outputs", spacing = 4f) {
                lp {
                    matchParent()
                    padding(4f)
                }
            }
        }
    }

    private fun startConsoleBoot() {
        val outputs = consoleOutputs
        addOutput(outputs, L10n["academy.ability_developer.console.welcome"]) {
            addOutput(outputs, L10n["academy.ability_developer.console.copyright"]) {
                val playerName = Minecraft.getInstance().player?.name?.string ?: "Unknown"
                addOutput(
                    outputs,
                    L10n["academy.ability_developer.console.user_detected"].format(playerName)
                ) {
                    val progressSequence = (1..6).map { it * 10 + (-3..2).random() } + (64..67).random()

                    val label = outputs.text("", "label_progress") {
                        lp {
                            gravity(Gravity.BOTTOM_LEFT)
                        }

                        this.gravity = Gravity.BOTTOM_LEFT
                    }

                    val bootAnim = ObjectAnimator.ofFloat(
                        { f ->
                            val index = f.toInt().coerceIn(0, progressSequence.size)
                            label.text = if (index < progressSequence.size) {
                                "${progressSequence[index]}%"
                            } else {
                                L10n["academy.ability_developer.console.boot_failed"]
                            }
                            label.invalidate()
                            consoleScrollPanel.scrollToEnd()
                        }, 0f, progressSequence.size.toFloat()
                    ).setDuration((progressSequence.size + 1) * 300L).setStartDelay(400L)

                    bootAnim.addListener(object : AnimatorListener {
                        override fun onAnimationEnd(animation: Animator) {
                            addOutput(
                                outputs,
                                L10n["academy.ability_developer.console.invalid_category"]
                            ) {
                                addOutput(outputs, L10n["academy.ability_developer.console.learn_hint"]) {
                                    attachCommandInput(outputs)
                                }
                            }
                        }
                    })

                    label.startAnimation(bootAnim)
                }
            }
        }
    }

    private fun addOutput(outputs: LinearLayoutWidget, text: String, onEnd: () -> Unit = {}) {
        val label = outputs.add(
            "label_${text.hashCode()}_${RandomStringUtils.randomAlphabetic(4)}",
            TextWidget(text)
        ) {
            lp {
                gravity(Gravity.BOTTOM_LEFT)
            }
        }

        label.startConsoleReveal {
            scrollConsoleToEndAfterLayout()
            onEnd()
        }
    }

    private fun TextWidget.startConsoleReveal(onEnd: () -> Unit = {}) {
        val len = ability_developer.console_reveal_fade_len
        val textWidth = TextWidget.getTextWidth(text, textSize)
        val viewportWidth = textWidth + len * 2f

        fadeLength = len
        fadeLeftStrength = 0f
        fadeRightStrength = 1f
        fadeViewportWidth = viewportWidth
        fadeViewportLeft = -viewportWidth

        val anim = ObjectAnimator.ofFloat(
            { p -> fadeViewportLeft = p }, -viewportWidth, 0f
        )
            .setDuration(text.length * ability_developer.console_char_delay_ms)
            .addListener(object : AnimatorListener {
                override fun onAnimationEnd(animation: Animator) {
                    fadeLength = 0f
                    fadeViewportWidth = 0f
                    fadeViewportLeft = 0f
                    onEnd()
                }
            })
        startAnimation(anim)
    }

    private fun attachCommandInputNow(outputs: LinearLayoutWidget) {
        outputs.removeChild("input_area")

        outputs.row("input_area") {
            lp {
                gravity(Gravity.BOTTOM_LEFT)
                height(12f)
                widthMode(SizeMode.MATCH_PARENT)
            }

            text(L10n["academy.ability_developer.console.prompt"], "label") {
                lp {
                    gravity(Gravity.BOTTOM_LEFT)
                }

                this.gravity = Gravity.BOTTOM_LEFT
            }

            val command = textBox(8, "text_box") {
                lp {
                    gravity(Gravity.BOTTOM_LEFT)
                    width(0f)
                    heightMode(SizeMode.MATCH_PARENT)
                    weight(1f)
                }

                gravity = Gravity.BOTTOM_LEFT
                background = null
                enter { input ->
                    outputs.removeChild("input_area")
                    addConsoleLineInstant(
                        outputs,
                        "${L10n["academy.ability_developer.console.prompt"]}$input"
                    )
                    val normalizedInput = input.trim().lowercase()
                    if (pendingPropsRecommendation != null) {
                        when (parsePropsConfirmation(normalizedInput)) {
                            PropsConfirmationAnswer.ACCEPT -> {
                                pendingPropsRecommendation = null
                                requestInitialDevelopment(outputs, StartLevelDevPacket.Mode.ACCEPT_PROPS)
                            }

                            PropsConfirmationAnswer.RANDOM -> {
                                pendingPropsRecommendation = null
                                requestInitialDevelopment(outputs, StartLevelDevPacket.Mode.RANDOM)
                            }

                            PropsConfirmationAnswer.INVALID -> {
                                enqueueConsoleLine(
                                    outputs,
                                    L10n["academy.ability_developer.console.props_invalid_answer"]
                                )
                                attachCommandInput(outputs)
                            }
                        }
                        return@enter
                    }

                    when (normalizedInput) {
                        "learn" -> {
                            enqueueConsoleLine(outputs, L10n["academy.ability_developer.console.dev_begin"])
                            AbilitySystemClient.resetDevState()
                            requestInitialDevelopment(outputs, StartLevelDevPacket.Mode.DIRECT)
                        }

                        "exit" -> {
                            onClose()
                        }

                        else -> {
                            enqueueConsoleLine(outputs, L10n["academy.ability_developer.console.invalid_command"])
                            attachCommandInput(outputs)
                        }
                    }
                }
            }

            focusedChild = command
        }

        scrollConsoleToEndAfterLayout()
    }

    private fun requestInitialDevelopment(
        outputs: LinearLayoutWidget,
        mode: StartLevelDevPacket.Mode
    ) {
        MisakaNetworkClient.FUTURE_MANAGER.send(StartLevelDevPacket(developmentSource, mode)) { response ->
            when {
                response == null -> {
                    enqueueConsoleLine(outputs, "Unknown error")
                    attachCommandInput(outputs)
                }

                response.isSuccess -> enqueueConsoleAction { startInitialDevelopmentProgress(outputs) }

                response.requiresConfirmation() -> {
                    val recommendation = response.recommendedCategory
                    if (recommendation == null) {
                        enqueueConsoleLine(outputs, response.message)
                        attachCommandInput(outputs)
                        return@send
                    }
                    pendingPropsRecommendation = recommendation
                    enqueueConsoleLine(
                        outputs,
                        L10n["academy.ability_developer.console.props_expected"].format(
                            localizedAbilityCategoryName(recommendation)
                        )
                    )
                    enqueueConsoleLine(outputs, L10n["academy.ability_developer.console.props_confirm"])
                    attachCommandInput(outputs)
                }

                response.message == "P.R.O.P.S recommendation expired" -> {
                    pendingPropsRecommendation = null
                    enqueueConsoleLine(outputs, L10n["academy.ability_developer.console.props_expired"])
                    attachCommandInput(outputs)
                }

                else -> {
                    pendingPropsRecommendation = null
                    enqueueConsoleLine(outputs, response.message)
                    attachCommandInput(outputs)
                }
            }
        }
    }

    private fun startInitialDevelopmentProgress(outputs: LinearLayoutWidget) {
        pendingPropsRecommendation = null
        val progressLabel = outputs.text(L10n["academy.ability_developer.progress"] + " 0%", "dev_progress") {
            lp {
                gravity(Gravity.BOTTOM_LEFT)
            }

            this.gravity = Gravity.BOTTOM_LEFT
        }
        consoleScrollPanel.scrollToEnd()

        fun poll() {
            when (AbilitySystemClient.getDevState()) {
                DevState.DEVELOPING -> {
                    progressLabel.text =
                        L10n["academy.ability_developer.progress"] + " " +
                                (AbilitySystemClient.getDevProgress() * 100).toInt() + "%"
                    consoleScrollPanel.pollNextFrame { poll() }
                }

                DevState.DONE -> {
                    progressLabel.text = L10n["academy.ability_developer.dev_successful"]
                    rebuildAfterCategoryLearned()
                }

                DevState.FAILED -> {
                    progressLabel.text = developmentFailureMessage()
                    attachCommandInput(outputs)
                }

                else -> consoleScrollPanel.pollNextFrame { poll() }
            }
        }
        poll()
    }

    private fun localizedAbilityCategoryName(category: ResourceLocation): String {
        val key = Registries.ABILITY_CATEGORIES.get(category)?.descriptionId
            ?: "ability_category.${category.namespace}.${category.path}"
        return Language.getInstance().getOrDefault(key).takeUnless { it == key }
            ?: category.path
    }

    private fun attachCommandInput(outputs: LinearLayoutWidget) {
        outputs.removeChild("input_area")
        enqueueConsoleAction { attachCommandInputNow(outputs) }
    }

    private fun addConsoleLineInstant(outputs: LinearLayoutWidget, text: String) {
        outputs.text(text) {
            lp {
                gravity(Gravity.BOTTOM_LEFT)
            }

            this.gravity = Gravity.BOTTOM_LEFT
        }
        scrollConsoleToEndAfterLayout()
    }

    private fun enqueueConsoleLine(outputs: LinearLayoutWidget, text: String) {
        consoleSteps.addLast(ConsoleStep.Line(outputs, text))
        drainConsoleSteps()
    }

    private fun enqueueConsoleAction(block: () -> Unit) {
        consoleSteps.addLast(ConsoleStep.Action(block))
        drainConsoleSteps()
    }

    private fun drainConsoleSteps() {
        if (consoleStepActive) return
        val step = consoleSteps.removeFirstOrNull() ?: return
        when (step) {
            is ConsoleStep.Line -> {
                consoleStepActive = true
                val label = step.outputs.text(step.text) {
                    lp {
                        gravity(Gravity.BOTTOM_LEFT)
                    }

                    this.gravity = Gravity.BOTTOM_LEFT
                }
                label.startConsoleReveal {
                    consoleStepActive = false
                    drainConsoleSteps()
                }
                scrollConsoleToEndAfterLayout()
            }

            is ConsoleStep.Action -> {
                step.block()
                drainConsoleSteps()
            }
        }
    }

    private sealed interface ConsoleStep {
        class Line(val outputs: LinearLayoutWidget, val text: String) : ConsoleStep
        class Action(val block: () -> Unit) : ConsoleStep
    }

    private fun scrollConsoleToEndAfterLayout() {
        consoleOutputs.requestLayout()
        consoleScrollPanel.pollNextFrame { consoleScrollPanel.scrollToEnd() }
    }

    private fun rebuildAfterCategoryLearned() {
        var attempts = 0
        fun poll() {
            val categoryReady = AbilitySystemClient.getCategory() !is Level0
            val levelReady = AbilitySystemClient.getLevel().levelCode >= AbilityLevel.LEVEL1.levelCode
            if ((categoryReady && levelReady) || attempts++ >= 1200) {
                init()
            } else {
                consoleScrollPanel.pollNextFrame { poll() }
            }
        }
        poll()
    }

    private fun fillSkillTreeArea(area: FrameLayoutWidget) {
        val category = AbilitySystemClient.getCategory()

        area.add("area_bg", object : ParallaxImageWidget(skill_panel_back) {
            override fun updateParallax() {
                setParallaxEnabled(!AbilityDeveloperLayoutEditor.isDebugMode())
                super.updateParallax()
            }
        }) {
            lp {
                matchParent()
            }

            imageToViewRatio(0.9f, 0.9f)
            sampler(FilterMode.LINEAR, true)
        }

        val pager = area.add("pager", PagerLayoutWidget()) {
            lp {
                matchParent()
            }

            switchDuration(150)
            interpolator(EasingFunctions.EASE_OUT_CUBIC)
        }

        skillLineBindings.clear()
        for (page in CoursePage.entries) {
            val pageContainer = pager.add("page_${page.name.lowercase()}", FrameLayoutWidget()) {
                lp {
                    matchParent()
                }
            }
            fillSkillPage(pageContainer, page, category)
        }

        pager.jumpToPage(coursePage.ordinal)

        lateinit var buttonLeft: ButtonWidget
        lateinit var buttonRight: ButtonWidget

        fun switchPage(delta: Int) {
            val target = (pager.currentPage + delta).coerceIn(0, pager.pageCount - 1)
            if (target == pager.currentPage) return
            coursePage = CoursePage.entries[target]
            pager.switchToPage(target)
            updatePagerButtons(pager, buttonLeft, buttonRight)
        }

        buttonLeft = area.add("pager_left", createSkillPagerButton(-1) { switchPage(-1) })

        buttonRight = area.add("pager_right", createSkillPagerButton(1) { switchPage(1) })

        updatePagerButtons(pager, buttonLeft, buttonRight)
    }

    private fun fillSkillPage(
        container: FrameLayoutWidget,
        page: CoursePage,
        category: AbilityCategory
    ) {
        val skillInfos = when (page) {
            CoursePage.COMMON -> AbilitySystemClient.getCommonSkillInfos()
            CoursePage.ABILITY -> AbilitySystemClient.getCategorySkillInfos(category)
        }.filter { info ->
            SkillTreeVisibility.shouldDisplay(
                info.skill.scope,
                AbilitySystemClient.isSkillLearned(info.skill),
                info.dependencies.all { AbilitySystemClient.isSkillLearned(it.skill) },
                info.skill.devConditions.all { it.accepts() }
            )
        }

        val nodeMap = mutableMapOf<String, Widget>()
        for (info in skillInfos) {
            val node = createSkillNode(category, info)
            val key = "node_${info.skill.getKeyString()}"
            container.add(key, node)
            nodeMap[key] = node
        }

        val lineMap = mutableMapOf<String, Widget>()
        for (info in skillInfos) {
            for (dep in info.dependencies) {
                val line = createSkillLine(category, dep, info)
                val key = "line_${info.skill.getKeyString()}_${dep.skill.getKeyString()}"
                container.add(key, line)
                lineMap[key] = line
                skillLineBindings.add(SkillLineBinding(line, category, dep, info))
            }
        }

        val layoutDebugStatus = TextWidget("")
        container.add("layout_debug_status", layoutDebugStatus) {
            lp {
                gravity(Gravity.TOP_LEFT)
                margin(2f, 1f, 0f, 0f)
                size(250f, 8f)
            }

            textSize = 6f
            isEnabled = false
            this.gravity = Gravity.TOP_LEFT
        }
        layoutDebugStatus.setFrameUpdate {
            val status = if (AbilityDeveloperLayoutEditor.isDebugMode()) {
                "LAYOUT: ${category.key} / ${page.name.lowercase()}  (drag icons; snap 0.5px)"
            } else {
                ""
            }
            if (layoutDebugStatus.text != status) layoutDebugStatus.text = status
            true
        }

        animateSkillPage(nodeMap.values, lineMap.values)
    }

    internal class SkillTreeImage(texture: ResourceLocation, private val pipeline: RenderPipeline) :
        ImageWidget(IdentifierTextureSource(texture)) {
        override val stableImage = true

        override fun generateDrawCommand(
            texture: GpuTextureView, sampler: GpuSampler, width: Float, height: Float,
            u0: Float, v0: Float, u1: Float, v1: Float, u2: Float, v2: Float, u3: Float, v3: Float,
            red: Float, green: Float, blue: Float, alpha: Float
        ) = ImageDrawCommand(
            texture, sampler, width, height, u0, v0, u1, v1, u2, v2, u3, v3, red, green, blue, alpha, pipeline
        )
    }

    private fun createSkillLine(
        category: AbilityCategory,
        child: AbilitySystemClient.SkillInfo,
        dep: AbilitySystemClient.SkillInfo
    ): Widget {
        val isChildLearned = AbilitySystemClient.isSkillLearned(child.skill)
        val isDepLearned = AbilitySystemClient.isSkillLearned(dep.skill)
        val mAlpha = when {
            isChildLearned -> 1.0f
            isDepLearned -> 0.7f
            else -> 0.25f
        }
        val alpha = mAlpha * (if (isChildLearned) 1.0f else 0.4f)

        val line = SkillTreeImage(R.textures.gui.element.line, RenderPipelines.SKILL_LINE)
        line.isEnabled = false
        line.setFrameUpdate {
            if (AbilityDeveloperLayoutEditor.isDebugMode()) {
                line.translationX = 0f
                line.translationY = 0f
            } else {
                applySkillTreeParallax(line)
            }
            true
        }
        line.lp {
            gravity(Gravity.TOP_LEFT)
            size(0f, 5.5f)
        }
        line.originX = 0f
        line.originY = 0.5f
        line.alpha = alpha
        updateSkillLineGeometry(line, category, child, dep)
        return line
    }

    private fun updateSkillLineGeometry(
        line: Widget,
        category: AbilityCategory,
        child: AbilitySystemClient.SkillInfo,
        dep: AbilitySystemClient.SkillInfo
    ) {
        val childPos = AbilityDeveloperLayoutEditor.getPosition(category, child)
        val depPos = AbilityDeveloperLayoutEditor.getPosition(category, dep)
        val childCx = childPos.x + 8f
        val childCy = childPos.y + 8f
        val depCx = depPos.x + 8f
        val depCy = depPos.y + 8f
        val dx = depCx - childCx
        val dy = depCy - childCy
        val dist = Mth.sqrt(dx * dx + dy * dy)
        line.lp {
            marginLeft = childCx
            marginTop = childCy - height / 2f
            width(dist)
        }
        line.rotation = if (dist > 0f) (Mth.atan2(dy.toDouble(), dx.toDouble()) * Mth.RAD_TO_DEG).toFloat() else 0f
    }

    private fun updateSkillLines() {
        for ((widget, category, child, dependency) in skillLineBindings) {
            updateSkillLineGeometry(widget, category, child, dependency)
        }
    }

    private fun applySkillTreeParallax(widget: Widget) {
        val mc = Minecraft.getInstance()
        val mh = mc.mouseHandler
        val w = mc.window
        val mouseX = mh.xpos() * w.guiScaledWidth / w.screenWidth
        val mouseY = mh.ypos() * w.guiScaledHeight / w.screenHeight
        val skillTreeMouseX = (mouseX / w.width).toFloat().coerceIn(0f, 1f)
        val skillTreeMouseY = (mouseY / w.height).toFloat().coerceIn(0f, 1f)
        widget.translationX = -((skillTreeMouseX - 0.5f) * ability_developer.max_du_skills)
        widget.translationY = -((skillTreeMouseY - 0.5f) * ability_developer.max_du_skills)
    }

    private fun createSkillNode(category: AbilityCategory, info: AbilitySystemClient.SkillInfo): ButtonWidget {
        return SkillNode(category, info).apply { buildNode() }
    }

    private inner class SkillNode(
        private val category: AbilityCategory,
        private val info: AbilitySystemClient.SkillInfo
    ) : ButtonWidget() {
        private val isLearned = AbilitySystemClient.isSkillLearned(info.skill)
        private val machineRequired =
            !isLearned && info.skill !is ProgressionReward && !AbilityDevelopmentAccess.canLearnSkill(
                developmentSource, info.skill.recommendedLevel.levelCode
            )
        private val hasDepsLearned = info.dependencies.isEmpty() || info.dependencies.all {
            AbilitySystemClient.isSkillLearned(it.skill)
        }
        private val baseAlpha = when {
            isLearned -> 1.0f
            hasDepsLearned -> 0.7f
            else -> 0.25f
        }
        private val mAlpha = if (machineRequired) minOf(baseAlpha, 0.4f) else baseAlpha

        private var skillProgress = if (isLearned) AbilitySystemClient.getSkillProficiencyProgress(info.skill) else 0f
        private var isLayoutDragging = false
        private var dragOffsetX = 0f
        private var dragOffsetY = 0f
        private lateinit var outlineTexView: GpuTextureView
        private lateinit var maskTexView: GpuTextureView

        fun buildNode() {
            lp {
                val initialPosition = AbilityDeveloperLayoutEditor.getPosition(category, info)
                gravity(Gravity.TOP_LEFT)
                margin(initialPosition.x, initialPosition.y, 0f, 0f)
                size(16f, 16f)
            }

            clipChildren = false
            alpha = mAlpha

            add("icon_bg", SkillTreeImage(skill_back, RenderPipelines.SKILL_NODE)) {
                lp {
                    gravity(Gravity.CENTER)
                    size(23f, 23f)
                }
            }

            if (isLearned) {
                add("learned_highlight", SkillTreeImage(skill_back, RenderPipelines.SKILL_NODE)) {
                    lp {
                        gravity(Gravity.CENTER)
                        size(25f, 25f)
                    }

                    brightnessOf(1.25f)
                    alpha = 0.32f
                }
            }

            val outline = add("outline_bg", SkillTreeImage(skill_outline, RenderPipelines.SKILL_NODE)) {
                lp {
                    gravity(Gravity.CENTER)
                    size(31f, 31f)
                }

                brightnessOf(0.2f)
                alpha = mAlpha * 0.6f
            }

            add("icon", SkillTreeImage(info.texture, RenderPipelines.SKILL_NODE_ICON)) {
                lp {
                    gravity(Gravity.CENTER)
                    size(14f, 14f)
                }
            }

            add("outline", object : AbstractWidget() {
                override fun renderInternal(context: Canvas) {
                    val lp = layoutParams
                    if (skillProgress <= 0f || width <= lp.paddingLeft + lp.paddingRight ||
                        height <= lp.paddingTop + lp.paddingBottom
                    ) return

                    val texManager = Minecraft.getInstance().textureManager
                    if (!::outlineTexView.isInitialized || outlineTexView.isClosed) {
                        outlineTexView = Graphics.textureView(texManager.getTexture(skill_outline))
                    }
                    if (!::maskTexView.isInitialized || maskTexView.isClosed) {
                        maskTexView = Graphics.textureView(texManager.getTexture(skill_radial_mask))
                    }

                    val finalAlpha = context.accumulatedAlpha

                    context.pose().pushPose()
                    context.pose().translate(lp.paddingLeft, lp.paddingTop)
                    context.submit(
                        SkillProgressDrawCommand(
                            outlineTexView, maskTexView,
                            width, height, skillProgress, finalAlpha, RenderPipelines.SKILL_NODE_PROGRESS
                        )
                    )
                    context.pose().popPose()
                }
            }) {
                lp {
                    gravity(Gravity.CENTER)
                    size(31f, 31f)
                }
            }

            val progressRef = AtomicReference(0f)
            val updater = { p: Float ->
                progressRef.set(p)
                val s = 1.0f + 0.2f * p
                scaleX = s
                scaleY = s
            }
            val animator = StateListAnimator()
            animator.addState(
                Widget.HOVERED,
                ObjectAnimator.ofFloat({ progressRef.get() }, updater, 1.0f)
                    .setDuration(100).setInterpolator(EasingFunctions.EASE_OUT_SINE)
            )
            animator.addState(
                Widget.NONE,
                ObjectAnimator.ofFloat({ progressRef.get() }, updater, 0.0f)
                    .setDuration(100).setInterpolator(EasingFunctions.EASE_OUT_SINE)
            )
            stateListAnimator = animator

            setFrameUpdate {
                val position = AbilityDeveloperLayoutEditor.getPosition(category, info)
                if (layoutParams.marginLeft != position.x || layoutParams.marginTop != position.y) {
                    applyPosition(position.x, position.y)
                }
                if (isLearned) skillProgress = AbilitySystemClient.getSkillProficiencyProgress(info.skill)
                val full = skillProgress >= 1f
                outline.setBrightness(if (full) 1.4f else 0.2f)
                outline.alpha = if (full) 1f else mAlpha * 0.6f
                val tooltip = buildTooltip()
                if (tooltipText != tooltip) tooltipText = tooltip
                updateParallax()
                true
            }
            onClick {
                viewedSkillInfo = info
                area.clearChildren()
                area.add("skill_view", createSkillViewCover(info))
            }
        }

        override fun onMousePressed(event: MouseEvent) {
            if (!AbilityDeveloperLayoutEditor.isDebugMode()) {
                super.onMousePressed(event)
                return
            }
            if (event.button == InputConstants.MOUSE_BUTTON_LEFT && isMouseOver(event.x, event.y)) {
                val position = AbilityDeveloperLayoutEditor.getPosition(category, info)
                dragOffsetX = event.x.toFloat() - area.getAbsoluteX() - position.x
                dragOffsetY = event.y.toFloat() - area.getAbsoluteY() - position.y
                isLayoutDragging = true
                event.consume()
            }
        }

        override fun onMouseDragged(event: MouseEvent) {
            if (!isLayoutDragging || event.button != InputConstants.MOUSE_BUTTON_LEFT) return
            val maxX = (area.width - 16f).coerceAtLeast(0f)
            val maxY = (area.height - 16f).coerceAtLeast(0f)
            val x = AbilityDeveloperLayoutEditor.snap(
                event.x.toFloat() - area.getAbsoluteX() - dragOffsetX
            ).coerceIn(0f, maxX)
            val y = AbilityDeveloperLayoutEditor.snap(
                event.y.toFloat() - area.getAbsoluteY() - dragOffsetY
            ).coerceIn(0f, maxY)
            AbilityDeveloperLayoutEditor.setPosition(category, info, x, y)
            applyPosition(x, y)
            event.consume()
        }

        override fun onMouseReleased(event: MouseEvent) {
            if (AbilityDeveloperLayoutEditor.isDebugMode() && isLayoutDragging) {
                isLayoutDragging = false
                event.consume()
                return
            }
            super.onMouseReleased(event)
        }

        private fun applyPosition(x: Float, y: Float) {
            lp {
                marginLeft = x
                marginTop = y
            }

            updateSkillLines()
            area.requestLayout()
        }

        private fun buildTooltip(): String {
            if (AbilityDeveloperLayoutEditor.isDebugMode()) {
                val position = AbilityDeveloperLayoutEditor.getPosition(category, info)
                return "${category.key}\n${info.skill.getKeyString()}  (${position.x}, ${position.y})"
            }
            if (info.skill is ProgressionReward) return info.skill.translatedName
            if (isLearned) {
                val proficiency = AbilitySystemClient.getSkillProficiency(info.skill)
                return "${info.skill.translatedName}\n${L10n["academy.ability_developer.skill_exp"]}" +
                        String.format("%.2f/3000 (%.2f%%)", proficiency, proficiency / 30f)
            }
            if (machineRequired) {
                return "${info.skill.translatedName}\n" +
                        L10n["academy.ability_developer.portable.skill_restricted"]
            }
            return info.skill.translatedName
        }

        private fun updateParallax() {
            if (AbilityDeveloperLayoutEditor.isDebugMode()) {
                translationX = 0f
                translationY = 0f
                return
            }
            applySkillTreeParallax(this)
        }
    }

    private data class SkillLineBinding(
        val widget: Widget,
        val category: AbilityCategory,
        val child: AbilitySystemClient.SkillInfo,
        val dependency: AbilitySystemClient.SkillInfo
    )

    private enum class CoursePage {
        COMMON,
        ABILITY
    }

    private fun addCover(cover: Cover) = covers.show(cover)

    private fun removeCover(rebuild: Boolean = false) {
        if (!covers.dismiss(rebuild)) return
        if (AbilitySystemClient.getDevState() == DevState.DEVELOPING) {
            MisakaNetworkClient.send(StopDevPacket(developmentSource))
            AbilitySystemClient.resetDevState()
        }
    }

    internal class CoverHost(
        private val root: FrameLayoutWidget,
        private val main: FrameLayoutWidget,
        private val millis: () -> Long = UiClock::millis,
        private val rebuildSkillTree: () -> Unit
    ) {
        var activeCover: Cover? = null
            private set
        private var closing = false
        private var rebuildRequested = false

        fun show(cover: Cover) {
            if (activeCover != null) return
            closing = false
            rebuildRequested = false
            activeCover = cover
            main.isEnabled = false
            cover.isEnabled = true
            cover.alpha = 0f
            cover.blur.blurRadius = 0f
            cover.addOnDetach {
                if (activeCover === cover) {
                    activeCover = null
                    main.isEnabled = true
                }
            }
            root.add("cover", cover)
            val start = millis()
            cover.setFrameUpdate {
                val elapsed = (millis() - start).toFloat() / ability_developer.cover_anim_ms
                val progress = EasingFunctions.EASE_OUT_CUBIC.getInterpolation(elapsed.coerceIn(0f, 1f))
                cover.alpha = progress
                cover.blur.blurRadius = ability_developer.blur_max_radius * progress
                elapsed < 1f
            }
        }

        fun dismiss(rebuild: Boolean = false): Boolean {
            val cover = activeCover ?: return false
            rebuildRequested = rebuildRequested || rebuild
            if (closing) return false
            closing = true
            val start = millis()
            val alpha = cover.alpha
            val radius = cover.blur.blurRadius
            cover.isEnabled = false
            cover.cancelAnimations()
            cover.blur.cancelAnimations()
            cover.setFrameUpdate {
                val elapsed = (millis() - start).toFloat() / (ability_developer.cover_anim_ms / 2)
                val remaining = 1f - elapsed.coerceIn(0f, 1f)
                cover.alpha = alpha * remaining
                cover.blur.blurRadius = radius * remaining
                if (remaining > 0f) return@setFrameUpdate true
                if (activeCover === cover && root.children["cover"] === cover) {
                    val shouldRebuild = rebuildRequested
                    root.removeChild("cover")
                    if (shouldRebuild) rebuildSkillTree()
                }
                false
            }
            return true
        }
    }

    internal class Cover(dismiss: () -> Unit) : FrameLayoutWidget() {
        val blur: BlurPanelWidget

        init {
            lp {
                matchParent()
            }

            blur = blurPanel {
                lp {
                    matchParent()
                }

                onClick = dismiss
            }
        }
    }

    private fun createCover(dismiss: () -> Unit = { removeCover() }) = Cover(dismiss)

    private fun rebuildSkillTree() {
        viewedSkillInfo = null
        area.clearChildren()
        fillSkillTreeArea(area)
    }

    private fun refreshCompletedSkillDevelopment() {
        if (AbilitySystemClient.getDevState() != DevState.DONE) return
        val targetId = AbilitySystemClient.getDevTargetId()
        if (targetId.isBlank() || targetId == DevelopAction.LEVEL_TARGET_ID) return
        if (!AbilitySystemClient.isSkillLearned(targetId)) return

        AbilitySystemClient.resetDevState()
        if (::area.isInitialized && !isConsoleMode) {
            rebuildSkillTree()
        }
    }

    private fun updatePagerButtons(pager: PagerLayoutWidget, left: ButtonWidget, right: ButtonWidget) {
        left.visibility = if (pager.currentPage > 0) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
        right.visibility =
            if (pager.currentPage < pager.pageCount - 1) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
    }

    private fun createSkillPagerButton(direction: Int, onClick: () -> Unit): ButtonWidget {
        return ButtonWidget().apply {
            lp {
                gravity(if (direction < 0) Gravity.LEFT or Gravity.CENTER_VERTICAL else Gravity.RIGHT or Gravity.CENTER_VERTICAL)
                margin(2f, 0f, 2f, 0f)
                size(10f, 16f)
            }

            tooltipText = if (direction < 0) {
                L10n["academy.ability_developer.course.common"]
            } else {
                L10n["academy.ability_developer.course.ability"]
            }

            onClick { onClick() }

            image(if (direction < 0) R.textures.gui.icon.arrow_back else R.textures.gui.icon.arrow_foward) {
                lp {
                    matchParent()
                }

                isEnabled = false
            }
        }
    }

    private fun createDevButton(): ButtonWidget {
        val btnTex = ImageWidget(IdentifierTextureSource(button))
        val btnWid = ButtonWidget().apply {
            setFrameUpdate {
                btnTex.setBrightness(if (isHovered || isFocused || isPressed) 1.1f else 0.85f)
                true
            }
        }
        btnWid.lp {
            size(32f, 16f)
            gravity(Gravity.CENTER_HORIZONTAL)
        }

        btnWid.add("tex", btnTex) {
            lp {
                matchParent()
            }

            brightnessOf(0.85f)
        }
        return btnWid
    }

    private fun createSkillBackButton(): ButtonWidget {
        val label = TextWidget("<")
        val button = ButtonWidget()
        button.lp {
            gravity(Gravity.TOP_RIGHT)
            margin(0f, 3f, 3f, 0f)
            size(22f, 14f)
        }
        button.tooltipText = L10n["academy.ability_developer.back"]
        button.onClick { rebuildSkillTree() }

        label.textSize = 9f
        label.isEnabled = false
        button.add("label", label) {
            lp {
                gravity(Gravity.CENTER)
                size(10f, 10f)
            }
        }
        return button
    }

    private fun renderSkillIcon(context: Canvas, finalAlpha: Float, progress: Float, iconTexture: ResourceLocation) {
        val texManager = Minecraft.getInstance().textureManager
        val outlineTex = if (progress >= 1.0f) skill_view_outline_glow else skill_view_outline
        val backView = Graphics.textureView(texManager.getTexture(skill_back))
        val outlineView = Graphics.textureView(texManager.getTexture(outlineTex))
        val maskView = Graphics.textureView(texManager.getTexture(skill_radial_mask))
        val iconView = Graphics.textureView(texManager.getTexture(iconTexture))
        val sampler = Graphics.getSamplerCache().getClampToEdge(FilterMode.NEAREST)

        context.pose().pushPose()
        context.submit(
            ImageDrawCommand(
                backView,
                sampler,
                50f,
                50f,
                0f,
                0f,
                1f,
                1f,
                1f,
                1f,
                1f,
                finalAlpha
            )
        )
        context.pose().translate(11.5f, 11.5f)
        context.submit(
            ImageDrawCommand(
                iconView,
                sampler,
                27f,
                27f,
                0f,
                0f,
                1f,
                1f,
                1f,
                1f,
                1f,
                finalAlpha
            )
        )
        context.pose().translate(-11.5f, -11.5f)
        context.submit(
            SkillProgressDrawCommand(
                outlineView,
                maskView,
                50f,
                50f,
                progress,
                finalAlpha
            )
        )
        context.pose().popPose()
    }

    private fun createSkillViewCover(info: AbilitySystemClient.SkillInfo): FrameLayoutWidget {
        val isLearned = AbilitySystemClient.isSkillLearned(info.skill)
        val skill = info.skill
        val skillId = skill.getKeyString()
        val machineRequired = !isLearned && skill !is ProgressionReward && !AbilityDevelopmentAccess.canLearnSkill(
            developmentSource, skill.recommendedLevel.levelCode
        )

        val cover = standaloneFrame {
            lp {
                matchParent()
            }

            button("bg") {
                lp {
                    matchParent()
                }

                onClick { rebuildSkillTree() }
            }
        }

        cover.startAnimation(
            ObjectAnimator.ofFloat({ cover.alpha = it }, 0f, 1f).setDuration(500)
                .setInterpolator(EasingFunctions.EASE_OUT_SINE)
        )

        val proficiency = AbilitySystemClient.getSkillProficiency(skill)
        val initialProgress = if (isLearned) AbilitySystemClient.getSkillProficiencyProgress(skill) else 0f

        cover.column("cover_center") {
            lp {
                matchParent()
            }

            add("skill_wid", object : AbstractWidget() {
                private var progress = sampleProgress()

                init {
                    setFrameUpdate {
                        progress = sampleProgress()
                        true
                    }
                }

                private fun sampleProgress(): Float {
                    if (AbilitySystemClient.getDevTargetId() != skillId) return initialProgress
                    return when (AbilitySystemClient.getDevState()) {
                        DevState.DONE -> 1f
                        DevState.DEVELOPING -> AbilitySystemClient.getDevProgress()
                        else -> initialProgress
                    }
                }

                override fun renderInternal(context: Canvas) {
                    renderSkillIcon(context, context.accumulatedAlpha, progress, info.texture)
                }
            }) {
                lp {
                    gravity(Gravity.CENTER)
                    size(50f, 50f)
                }
            }

            column("text_area") {
                lp {
                    gravity(Gravity.CENTER)
                    weight(1f)
                }

                setGravity(Gravity.CENTER)
                if (skill is ProgressionReward) {
                    text(skill.translatedName, "name") {
                        lp {
                            gravity(Gravity.CENTER)
                            width(240f)
                        }

                        textSize = 10f
                        singleLine = false
                        this.gravity = Gravity.CENTER
                    }

                    text(AbilityDescriptionResolver.resolveSkillDescription(skill), "desc") {
                        lp {
                            gravity(Gravity.CENTER)
                            width(228f)
                        }

                        textSize = 8f
                        singleLine = false
                        this.gravity = Gravity.CENTER
                    }
                } else if (isLearned) {
                    text(skill.translatedName, "name") {
                        lp {
                            gravity(Gravity.CENTER)
                            width(240f)
                        }

                        textSize = 10f
                        singleLine = false
                        this.gravity = Gravity.CENTER
                    }

                    text(
                        L10n["academy.ability_developer.skill_exp"] +
                                String.format("%.2f/3000 (%.2f%%)", proficiency, proficiency / 30f),
                        "exp"
                    ) {
                        lp {
                            gravity(Gravity.CENTER)
                            width(240f)
                        }

                        textSize = 8f
                        rgb(0.63f, 0.88f, 1.0f)
                        this.gravity = Gravity.CENTER
                    }

                    val details = standaloneColumn(spacing = 2f) {
                        lp {
                            sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                            paddingHorizontal(6f)
                        }
                    }

                    details.text(AbilityDescriptionResolver.resolveSkillDescription(skill), "desc") {
                        lp {
                            gravity(Gravity.CENTER)
                            width(228f)
                        }

                        textSize = 8f
                        singleLine = false
                        this.gravity = Gravity.CENTER
                    }

                    if (SkillProficiencyProfiles.isDeclared(skill.keyString)) {
                        val milestone = AbilitySystemClient.getSkillProficiencyMilestone(skill)
                        listOf(1000, 2000, 3000).forEachIndexed { index, threshold ->
                            val reached = milestone > index
                            val next = milestone == index
                            val marker = if (reached) "✓" else if (next) "→" else "•"
                            val resolvedText = AbilityDescriptionResolver.resolveSkillProficiency(skill, threshold)
                            details.text(
                                "$marker $threshold  $resolvedText",
                                "proficiency_$threshold"
                            ) {
                                lp {
                                    gravity(Gravity.LEFT)
                                    width(228f)
                                }

                                textSize = 7f
                                singleLine = false
                                when {
                                    reached -> rgb(0.35f, 0.95f, 1.0f)
                                    next -> rgb(1.0f, 0.78f, 0.25f)
                                    else -> rgb(0.55f, 0.58f, 0.63f)
                                }
                            }
                        }
                        if (ProficiencyPolicy.clientHasRestriction(skill)) {
                            details.text(
                                L10n["academy.ability_developer.proficiency_restricted"],
                                "proficiency_restricted"
                            ) {
                                lp {
                                    gravity(Gravity.LEFT)
                                    width(228f)
                                }

                                textSize = 7f
                                singleLine = false
                                rgb(1.0f, 0.38f, 0.3f)
                            }
                        }
                    }

                    scrollPanel(name = "details", content = details) {
                        lp {
                            gravity(Gravity.CENTER)
                            width(240f)
                            height(0f)
                            weight(1f)
                            marginBottom(4f)
                        }
                    }
                } else {
                    text("${skill.translatedName} (LV ${skill.recommendedLevel.levelCode})", "lvl_name") {
                        lp {
                            gravity(Gravity.CENTER)
                            width(240f)
                        }

                        textSize = 10f
                        singleLine = false
                        this.gravity = Gravity.CENTER
                    }

                    text(L10n["academy.ability_developer.skill_not_learned"], "not_learned") {
                        lp {
                            gravity(Gravity.CENTER)
                            width(240f)
                        }

                        textSize = 10f
                        singleLine = false
                        rgb(1.0f, 0.33f, 0.33f)
                        this.gravity = Gravity.CENTER
                    }

                    val conditions = skill.devConditions.filter { it.shouldDisplay() }

                    val condBindings = mutableListOf<Triple<FrameLayoutWidget, DevCondition, Boolean>>()

                    row("req") {
                        lp {
                            gravity(Gravity.CENTER)
                        }

                        empty("left") {
                            lp {
                                weight(1f)
                            }
                        }

                        text(L10n["academy.ability_developer.req"], "label") {
                            lp {
                                gravity(Gravity.CENTER_BOTTOM)
                            }

                            this.gravity = Gravity.CENTER_BOTTOM
                            textSize = 9f
                            alpha = 0.66f
                        }
                        for ((idx, cond) in conditions.withIndex()) {
                            val accepted = cond.accepts()
                            val condWid = frame("cond_$idx") {
                                lp {
                                    gravity(Gravity.CENTER)
                                    size(14f, 14f)
                                }

                                if (accepted) {
                                    image(cond.getIcon() ?: R.textures.gui.icon.close, "icon") {
                                        lp {
                                            matchParent()
                                        }
                                    }
                                } else {
                                    monochromeImage(
                                        cond.getIcon() ?: R.textures.gui.icon.close,
                                        "icon"
                                    ) {
                                        lp {
                                            matchParent()
                                        }
                                    }
                                }
                            }
                            condBindings += Triple(condWid, cond, accepted)
                        }

                        empty("right") {
                            lp {
                                weight(1f)
                            }
                        }

                        text("", "hint") {
                            lp {
                                gravity(Gravity.BOTTOM)
                                size(0f, 0f)
                            }

                            textSize = 9f
                            this.gravity = Gravity.BOTTOM
                            setFrameUpdate {
                                val hovered = condBindings.firstOrNull { (widget, _, _) -> widget.isHovered }
                                if (hovered != null) {
                                    val (widget, condition, accepted) = hovered
                                    val hintText = "(${condition.getHintText()})"
                                    if (text != hintText) text = hintText
                                    rgb(0.93f, if (accepted) 1.0f else 0.35f, if (accepted) 1.0f else 0.35f)
                                    val hintX = widget.x - x + widget.width
                                    val hintY = 0f
                                    val moved = translationX != hintX || translationY != hintY
                                    translationX = hintX
                                    translationY = hintY
                                    if (moved) invalidate()
                                } else if (text.isNotEmpty()) {
                                    text = ""
                                }
                                true
                            }
                        }
                    }

                    val learnQuestion = if (machineRequired) {
                        L10n["academy.ability_developer.portable.skill_restricted"]
                    } else {
                        L10n["academy.ability_developer.learn_question"].format(
                            LearningHelper.getEstimatedSkillConsumption(skill)
                        )
                    }
                    val messageLabel = TextWidget(learnQuestion).apply {
                        setFrameUpdate {
                            if (machineRequired) {
                                text = L10n["academy.ability_developer.portable.skill_restricted"]
                                return@setFrameUpdate true
                            }
                            val targetId = AbilitySystemClient.getDevTargetId()
                            if (targetId == skillId) {
                                text = when {
                                    AbilitySystemClient.isDevRequestPending() ->
                                        L10n["academy.ability_developer.dev_developing"]

                                    AbilitySystemClient.getDevState() == DevState.DEVELOPING ->
                                        L10n["academy.ability_developer.progress"] + " " +
                                                (AbilitySystemClient.getDevProgress() * 100).toInt() + "%"

                                    AbilitySystemClient.getDevState() == DevState.DONE ->
                                        L10n["academy.ability_developer.dev_successful"]

                                    AbilitySystemClient.getDevState() == DevState.FAILED ->
                                        developmentFailureMessage()

                                    else -> learnQuestion
                                }
                            } else if (AbilitySystemClient.isDevelopmentActive()) {
                                text = L10n["academy.ability_developer.already_developing"]
                            }
                            true
                        }
                    }

                    add("message", messageLabel) {
                        lp {
                            gravity(Gravity.CENTER_HORIZONTAL)
                            width(240f)
                        }

                        textSize = if (machineRequired) 8f else 10f
                        singleLine = false
                        alpha = 0.66f
                    }

                    if (!AbilitySystemClient.isDevelopmentActive() && !machineRequired) {
                        val learnBtn = createDevButton()
                        learnBtn.onClick {
                            if (AbilitySystemClient.getDevTargetId() == skillId
                                && AbilitySystemClient.getDevState() == DevState.FAILED
                            ) {
                                AbilitySystemClient.resetDevState()
                            }
                            if (!AbilityDevelopmentAccess.canLearnSkill(
                                    developmentSource, skill.recommendedLevel.levelCode
                                )
                            ) {
                                messageLabel.text =
                                    L10n["academy.ability_developer.portable.skill_restricted"]
                            } else if (currentEnergy() < LearningHelper.getEstimatedSkillConsumption(skill)) {
                                messageLabel.text = L10n["academy.ability_developer.noenergy"]
                            } else if (skill.recommendedLevel.levelCode > AbilitySystemClient.getLevel().levelCode) {
                                messageLabel.text =
                                    L10n["academy.ability_developer.level_fail"].format(skill.recommendedLevel.levelCode)
                            } else if (info.dependencies.any { !AbilitySystemClient.isSkillLearned(it.skill) }) {
                                messageLabel.text = L10n["academy.ability_developer.condition_fail"]
                            } else if (skill.devConditions.any { !it.accepts() }) {
                                messageLabel.text = L10n["academy.ability_developer.condition_fail"]
                            } else if (AbilitySystemClient.isDevelopmentActive()) {
                                messageLabel.text = L10n["academy.ability_developer.already_developing"]
                            } else {
                                learnBtn.isEnabled = false
                                AbilitySystemClient.beginDevelopmentRequest(skillId)
                                MisakaNetworkClient.FUTURE_MANAGER.send(
                                    StartSkillDevPacket(skillId, developmentSource)
                                ) { response ->
                                    if (response != null && response.isSuccess) {
                                        removeChild("learn_btn")
                                    } else {
                                        val failure = response?.message
                                            ?: L10n["academy.ability_developer.dev_failed"]
                                        AbilitySystemClient.rejectDevelopmentRequest(skillId, failure)
                                        learnBtn.isEnabled = true
                                    }
                                }
                            }
                        }
                        add("learn_btn", learnBtn)
                    }
                }
            }
        }
        cover.add("back", createSkillBackButton())
        return cover
    }

    private fun AbstractWidget.pollNextFrame(action: () -> Unit) {
        val anim = ObjectAnimator.ofFloat({ }, 0f, 0f).setDuration(1)
        anim.addListener(object : AnimatorListener {
            override fun onAnimationEnd(animation: Animator) {
                action()
            }
        })

        startAnimation(anim)
    }

    private fun developmentFailureMessage(): String {
        val detail = AbilitySystemClient.getDevMessage()
        return if (detail.isBlank() || detail == "Failed") {
            L10n["academy.ability_developer.dev_failed"]
        } else {
            "${L10n["academy.ability_developer.dev_failed"]}: $detail"
        }
    }

    private fun createLevelUpCover(): Cover {
        val level = AbilitySystemClient.getLevel()
        val targetLevel = level.levelCode + 1
        val machineRequired = !AbilityDevelopmentAccess.canDevelopAbilityLevel(
            developmentSource, targetLevel
        )
        val cost = LearningHelper.getEstimatedLevelUpConsumption(level.levelCode)

        var shouldRebuild = false

        val iconProgressRef = AtomicReference(0f)
        val levelIconPath = when (level) {
            AbilityLevel.LEVEL1 -> R.textures.abilities.condition.any2
            AbilityLevel.LEVEL2 -> R.textures.abilities.condition.any3
            AbilityLevel.LEVEL3 -> R.textures.abilities.condition.any4
            else -> R.textures.abilities.condition.any5
        }

        val cover = createCover {
            if (shouldRebuild) onClose()
            else removeCover()
        }

        cover.apply {
            lp {
                gravity(Gravity.CENTER)
            }

            column("cover_center") {
                lp {
                    gravity(Gravity.CENTER)
                    sizeMode(SizeMode.WRAP_CONTENT)
                }

                add("skill_wid", object : AbstractWidget() {
                    override fun renderInternal(context: Canvas) {
                        super.renderInternal(context)
                        val finalAlpha = context.accumulatedAlpha
                        val progress = iconProgressRef.get()
                        try {
                            renderSkillIcon(context, finalAlpha, progress, levelIconPath)
                        } catch (_: Exception) {
                        }
                    }
                }) {
                    lp {
                        gravity(Gravity.CENTER)
                        size(50f, 50f)
                    }
                }

                column("text_area") {
                    lp {
                        gravity(Gravity.CENTER)
                    }

                    text(L10n["academy.ability_developer.uplevel"].format(targetLevel), "title") {
                        lp {
                            gravity(Gravity.CENTER_HORIZONTAL)
                            width(240f)
                        }

                        textSize = 10f
                        singleLine = false
                        this.gravity = Gravity.CENTER_HORIZONTAL
                    }

                    text(L10n["academy.ability_developer.req"] + " " + cost, "req") {
                        lp {
                            gravity(Gravity.CENTER_HORIZONTAL)
                        }

                        textSize = 9f
                        this.gravity = Gravity.CENTER_HORIZONTAL
                    }

                    val hintLabel = text(
                        if (machineRequired) {
                            L10n["academy.ability_developer.portable.level_restricted"]
                        } else {
                            L10n["academy.ability_developer.level_question"]
                        },
                        "hint"
                    ) {
                        lp {
                            gravity(Gravity.CENTER_HORIZONTAL)
                            width(240f)
                        }

                        textSize = if (machineRequired) 8f else 9f
                        singleLine = false
                        gravity = Gravity.CENTER
                    }

                    if (!machineRequired) {
                        val upgBtn = createDevButton()
                        upgBtn.onClick {
                            if (!AbilityDevelopmentAccess.canDevelopAbilityLevel(
                                    developmentSource, targetLevel
                                )
                            ) {
                                hintLabel.text =
                                    L10n["academy.ability_developer.portable.level_restricted"]
                            } else if (currentEnergy() < cost) {
                                hintLabel.text = L10n["academy.ability_developer.noenergy"]
                            } else {
                                AbilitySystemClient.resetDevState()

                                MisakaNetworkClient.FUTURE_MANAGER.send(
                                    StartLevelDevPacket(developmentSource)
                                ) {
                                    if (it != null && it.isSuccess) {
                                        fun poll() {
                                            val state = AbilitySystemClient.getDevState()
                                            when (state) {
                                                DevState.DEVELOPING -> {
                                                    hintLabel.text = L10n["academy.ability_developer.dev_developing"]
                                                    iconProgressRef.set(AbilitySystemClient.getDevProgress())
                                                    cover.pollNextFrame { poll() }
                                                }

                                                DevState.DONE -> {
                                                    iconProgressRef.set(1.0f)
                                                    hintLabel.text = L10n["academy.ability_developer.dev_successful"]
                                                    shouldRebuild = true
                                                }

                                                DevState.FAILED -> {
                                                    hintLabel.text = developmentFailureMessage()
                                                }

                                                else -> {
                                                    cover.pollNextFrame { poll() }
                                                }
                                            }
                                        }
                                        poll()
                                    } else {
                                        hintLabel.text = it?.message ?: L10n["academy.ability_developer.dev_failed"]
                                    }
                                }
                            }
                        }
                        removeChild("upgrade_btn")
                        add("upgrade_btn", upgBtn)
                    }
                }
            }
        }

        return cover
    }

}
