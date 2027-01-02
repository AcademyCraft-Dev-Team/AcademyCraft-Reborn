package org.academy.internal.client.app.settings.ui

import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FastColor.ARGB32
import net.neoforged.fml.ModList
import org.academy.AcademyCraft
import org.academy.AcademyCraftClient
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.client.app.App
import org.academy.api.client.config.KeyBindingConfig
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator.Companion.ofFloat
import org.academy.api.client.gui.animation.StateListAnimator
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.KeyEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.hud.terminal.AppOpening
import org.academy.api.client.hud.terminal.TerminalConfig
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.input.InputSystem
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.resources.R
import org.academy.api.common.util.L10n
import org.academy.internal.client.ability.program.AbilityProgramEditorClient
import org.academy.internal.client.hud.HudLayoutEditorScreen
import org.academy.internal.common.ability.level0.skills.OutputControl
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting
import org.academy.internal.common.world.damagesource.FriendlyFireSetting
import org.academy.internal.common.world.damagesource.PvpSetting
import org.misaka.MisakaNetworkClient
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer

object SettingsApp : App {
    private const val PAGE_GENERAL = 0
    private const val PAGE_KEYBINDINGS = 1
    private const val PAGE_ABOUT = 2

    override fun createContext(): WidgetContext {
        return Context()
    }

    override fun name(): String {
        return L10n["app.academy.settings.name"]
    }

    override fun icon(): ResourceLocation {
        return R.textures.gui.icon.icon_settings
    }

    private class Context : WidgetContext, CaptureHost {
        private lateinit var panelContainer: FrameLayoutWidget
        private var capturing: CaptureTarget? = null
        override val captureTarget: CaptureTarget? get() = capturing
        private var pendingType: InputSystem.InputType? = null
        private val pendingKeys: MutableSet<Int> = linkedSetOf()
        private var pendingMouseButton: Int = -1
        private var pendingModifiers: Int = 0
        private var pendingSidePin: Int = InputSystem.SIDE_ANY

        private val captureHint: TextWidget = TextWidget("").apply {
            setFrameUpdate {
                updateHint()
                true
            }
        }

        private val sidePinLabelWidget = TextWidget("").apply {
            lp {
                matchParent()
                gravity(Gravity.CENTER)
            }

            scaleX = 0.7f
            scaleY = 0.7f
            gravity = Gravity.CENTER
        }

        private val sidePinButton = ButtonWidget().apply {
            add("text", sidePinLabelWidget)
            onClickListener = {
                pendingSidePin = nextSidePin(pendingSidePin)
                updateHint()
            }
        }
        private val captureLayer = createCaptureLayer()

        private val root: FrameLayoutWidget = createRoot()

        override fun get(): Widget {
            return root
        }

        private data class BindingSection(
            val id: String,
            val title: String,
            val icon: ResourceLocation,
            override val config: KeyBindingConfig,
            val hiddenBindings: Set<String> = emptySet(),
            override val persist: (KeyBindingConfig) -> Unit
        ) : KeyBindingSection

        private fun createRoot(): FrameLayoutWidget {
            return standaloneFrame {
                lp {
                    matchParent()
                }

                column("content") {
                    lp {
                        matchParent()
                    }

                    spacing = 1f

                    row("top_bar") {
                        lp {
                            sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                        }

                        button("back_button") {
                            lp {
                                margin(2f, 2f, 2f, 0f)
                                size(16f, 16f)
                            }

                            onClick {
                                TerminalHud.INSTANCE.closeApp()
                            }

                            image(R.textures.gui.icon.arrow, "arrow") {
                                lp {
                                    matchParent()
                                }

                                sampler(FilterMode.LINEAR, false)
                            }
                        }

                        text(name(), "title") {
                            lp {
                                weight(1f)
                                height(0f)
                                gravity(Gravity.CENTER)
                            }

                            gravity = Gravity.CENTER
                        }
                    }

                    fill(-0x1, "split_line") {
                        lp {
                            height(1f)
                            widthMode(SizeMode.MATCH_PARENT)
                            padding(2f, 0f)
                        }
                    }

                    createTabBar()

                    add("capture_hint", captureHint) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(10f)
                            gravity(Gravity.CENTER)
                        }
                    }

                    panelContainer = frame("panel") {
                        lp {
                            weight(1f)
                            widthMode(SizeMode.MATCH_PARENT)
                            padding(2f)
                        }
                    }

                    showPage(PAGE_GENERAL)
                }

                add("capture_layer", captureLayer) {
                    lp {
                        matchParent()
                    }

                    isEnabled = false
                    visibility = Widget.Visibility.INVISIBLE
                }
            }
        }

        private fun WidgetContainer.createTabBar(): RadioGroupWidget {
            return radioGroup("tab_bar") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                }

                orientation = Orientation.HORIZONTAL
                spacing = 2f

                val general = add(
                    "general", createTabButton(
                        L10n["app.academy.settings.tab.general"],
                        PAGE_GENERAL
                    )
                ) {
                    lp {
                        weight(1f)
                        height(14f)
                    }
                }
                add(
                    "keybindings", createTabButton(
                        L10n["app.academy.settings.tab.keybindings"],
                        PAGE_KEYBINDINGS
                    )
                ) {
                    lp {
                        weight(1f)
                        height(14f)
                    }
                }

                add("about", createTabButton("About", PAGE_ABOUT)) {
                    lp {
                        weight(1f)
                        height(14f)
                    }
                }
                selectButton(general)
            }
        }

        private fun createTabButton(text: String, page: Int): RadioButtonWidget {
            return RadioButtonWidget().apply {
                onClick {
                    showPage(page)
                }

                val back = fill(0, "back") {
                    lp {
                        matchParent()
                    }
                }

                text(text, "text") {
                    lp {
                        matchParent()
                        gravity(Gravity.CENTER)
                    }

                    gravity = Gravity.CENTER
                }

                val progressState = AtomicReference(0f)
                val updateState = Consumer<Float> { progress ->
                    progressState.set(progress)
                    val alpha = (progress * 0.5f * 255).toInt()
                    back.setColor(ARGB32.color(alpha, 0, 0, 0))
                }
                val animator = StateListAnimator()
                animator.addState(
                    Widget.SELECTED,
                    ofFloat({ progressState.get() }, updateState, 1.0f)
                        .setDuration(100)
                        .setInterpolator(EasingFunctions.EASE_OUT_SINE)
                )
                animator.addState(
                    Widget.NONE,
                    ofFloat({ progressState.get() }, updateState, 0.0f)
                        .setDuration(100)
                        .setInterpolator(EasingFunctions.EASE_OUT_SINE)
                )
                stateListAnimator = animator
            }
        }

        private fun showPage(page: Int) {
            panelContainer.clearChildren()
            when (page) {
                PAGE_GENERAL -> panelContainer.add("general", createGeneralPage())
                PAGE_KEYBINDINGS -> panelContainer.add("keybindings", createKeybindPage())
                PAGE_ABOUT -> panelContainer.add("about", createAboutPage())
            }
        }

        private fun createGeneralPage(): LinearLayoutWidget {
            return standaloneColumn(3f) {
                lp {
                    matchParent()
                }

                val player = Minecraft.getInstance().player
                val pvpEnabled = player?.let(PvpSetting::isPvpEnabled) ?: true
                add(
                    "pvp", createSettingToggle(
                        L10n["app.academy.settings.general.pvp"],
                        pvpEnabled,
                        authoritativeState = { PvpSetting.clientPvpEnabled(pvpEnabled) }
                    ) { enabled ->
                        PvpSetting.expectClientPvpEnabled(enabled)
                        MisakaNetworkClient.send(PvpSetting.SetPacket(enabled))
                    })
                add(
                    "friendly_fire", createSettingToggle(
                        L10n["app.academy.settings.general.friendly_fire"],
                        player?.let(FriendlyFireSetting::isFriendlyFireEnabled) ?: true
                    ) { enabled ->
                        MisakaNetworkClient.send(FriendlyFireSetting.SetPacket(enabled))
                    })
                add(
                    "destroy_blocks", createSettingToggle(
                        L10n["app.academy.settings.general.destroy_blocks"],
                        player?.let(DestroyBlocksSetting::isDestroyBlocksEnabled) ?: true
                    ) { enabled ->
                        MisakaNetworkClient.send(DestroyBlocksSetting.SetPacket(enabled))
                    })
                add("hud_layout", createHudLayoutRow())
                openingOptions()
            }
        }

        private fun WidgetContainer.openingOptions() {
            val key = "app.academy.settings.general.app_opening"
            val terminal = TerminalHud.INSTANCE
            row("opening_header") {
                lp(height = 12f) { marginTop(4f) }
                text(L10n[key], "label") {
                    lp(width = 0f, weight = 1f) { matchHeight() }
                    gravity = Gravity.CENTER_LEFT
                }
                text(L10n["$key.hint"], "hint") {
                    lp { matchHeight() }
                    textSize = 7f
                    alpha = 0.8f
                    gravity = Gravity.CENTER_RIGHT
                }
            }
            radioGroup("app_opening") {
                lp(height = 26f)
                orientation = Orientation.HORIZONTAL
                spacing = 2f
                val indicators = mutableMapOf<RadioButtonWidget, Widget>()
                onSelectionChanged = Consumer { selected ->
                    indicators.forEach { (button, line) -> line.alpha = if (button === selected) 1f else 0f }
                }
                for (opening in AppOpening.entries) {
                    val id = opening.name.lowercase()
                    val option = add(id, RadioButtonWidget()) {
                        lp(width = 0f, weight = 1f) { matchHeight() }
                        background = StateListDrawable().apply {
                            addState(Widget.SELECTED, ColorDrawable(0x80000000.toInt()))
                            addState(Widget.HOVERED, ColorDrawable(R.ui.terminal_hud.control_hover_color))
                            setDefault(ColorDrawable(R.ui.terminal_hud.control_base_color))
                        }
                        text(L10n["$key.$id"], "name") {
                            lp(height = 14f)
                            gravity = Gravity.CENTER
                        }
                        text("${opening.durationMillis} ms", "duration") {
                            lp(height = 10f, gravity = Gravity.BOTTOM) { marginBottom(2f) }
                            gravity = Gravity.CENTER
                            textSize = 6.5f
                            alpha = 0.75f
                        }
                        indicators[this] = fill(R.ui.terminal_hud.primary_color, "selected") {
                            lp(height = 1f, gravity = Gravity.BOTTOM)
                            alpha = 0f
                        }
                        onClick { terminal.previewOpening(opening) }
                    }
                    if (opening == terminal.appOpening) selectButton(option)
                }
            }
        }

        private fun createHudLayoutRow(): LinearLayoutWidget {
            return standaloneRow(4f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(18f)
                }

                text(L10n["app.academy.settings.general.hud_layout"], "label") {
                    lp {
                        weight(1f)
                        height(0f)
                        gravity(Gravity.CENTER_LEFT)
                    }

                    gravity = Gravity.CENTER_LEFT
                }

                button("open") {
                    lp {
                        size(72f, 14f)
                        gravity(Gravity.CENTER)
                    }

                    onClick {
                        val minecraft = Minecraft.getInstance()
                        minecraft.setScreen(HudLayoutEditorScreen(minecraft.screen))
                    }

                    text(L10n["app.academy.settings.general.hud_layout.open"], "text") {
                        lp {
                            matchParent()
                            gravity(Gravity.CENTER)
                        }

                        scaleX = 0.65f
                        scaleY = 0.65f
                        gravity = Gravity.CENTER
                    }
                }
            }
        }

        private fun createSettingToggle(
            text: String,
            checked: Boolean,
            authoritativeState: (() -> Boolean)? = null,
            onChanged: (Boolean) -> Unit
        ): LinearLayoutWidget {
            return standaloneRow(4f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(18f)
                }

                text(text, "label") {
                    lp {
                        weight(1f)
                        height(0f)
                        gravity(Gravity.CENTER_LEFT)
                    }

                    gravity = Gravity.CENTER_LEFT
                }
                var applyingAuthoritativeState = false
                toggle(checked, "toggle") {
                    lp {
                        size(20f, 10f)
                        gravity(Gravity.CENTER)
                    }

                    setFrameUpdate {
                        val expected = authoritativeState?.invoke()
                        if (expected != null && isChecked != expected) {
                            applyingAuthoritativeState = true
                            setChecked(expected)
                            applyingAuthoritativeState = false
                        }
                        true
                    }
                    onCheckedChange { isChecked ->
                        if (!applyingAuthoritativeState) onChanged(isChecked)
                    }
                }
            }
        }

        private fun createKeybindPage(): LinearLayoutWidget {
            return standaloneColumn(1f) {
                lp {
                    matchParent()
                }

                row("column_header") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(10f)
                    }

                    spacing = 2f

                    fill(0, "spacer") {
                        lp {
                            weight(1f)
                            height(0f)
                        }
                    }

                    fill(0, "key_spacer") {
                        lp {
                            size(44f, 0f)
                        }
                    }
                    text(
                        L10n["app.academy.settings.keybind.toggle"],
                        "toggle_title"
                    ) {
                        lp {
                            size(22f, 10f)
                            gravity(Gravity.CENTER)
                        }

                        scaleX = 0.65f
                        scaleY = 0.65f
                    }

                    fill(0, "rebind_spacer") {
                        lp {
                            size(26f, 0f)
                        }
                    }

                    fill(0, "reset_spacer") {
                        lp {
                            size(26f, 0f)
                        }
                    }
                }

                val list = standaloneColumn(2f) {
                    lp {
                        sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                    }

                    for (section in createGeneralSections()) {
                        if (section.config.keyBindings.keys.all(section.hiddenBindings::contains)) continue
                        add(section.id, createBindingSection(section))
                    }
                }

                scrollPanel(Orientation.VERTICAL, "bindings", list) {
                    lp {
                        weight(1f)
                        widthMode(SizeMode.MATCH_PARENT)
                    }
                }
            }
        }

        private fun createGeneralSections(): List<BindingSection> {
            val terminalConfig = AcademyCraftClient.Config.INSTANCE
                .getConfig<TerminalConfig>(TerminalHud.CONFIG_KEY)
            val abilityConfig = AcademyCraftClient.Config.INSTANCE
                .getConfig<AbilitySystemClient.Config>(AbilitySystemClient.CONFIG_KEY_ABILITY_SYSTEM)
            val outputControlConfig = AcademyCraftClient.Config.INSTANCE
                .getConfig<OutputControl.Client.Config>(OutputControl.Client.CONFIG_KEY)
            val equipmentConfig = AcademyCraftClient.Config.INSTANCE
                .getConfig<InputSystem.Config>(InputSystem.CONFIG_KEY)
            val sections = mutableListOf(
                BindingSection(
                    "general_terminal",
                    L10n["app.academy.settings.keybind.group.terminal"],
                    R.textures.gui.terminal.icon,
                    terminalConfig
                ) { updated ->
                    AcademyCraftClient.Config.INSTANCE.setConfig(TerminalHud.CONFIG_KEY, updated)
                }.copy(hiddenBindings = setOf(TerminalHud.KEY_NAME_TOGGLE)),
                BindingSection(
                    "general_ability_hud",
                    L10n["app.academy.settings.keybind.group.ability_hud"],
                    AbilitySystemClient.getCategory().icon,
                    abilityConfig
                ) { updated ->
                    AcademyCraftClient.Config.INSTANCE.setConfig(
                        AbilitySystemClient.CONFIG_KEY_ABILITY_SYSTEM,
                        updated
                    )
                },
                BindingSection(
                    "general_network_equipment",
                    L10n["app.academy.settings.keybind.group.network_equipment"],
                    R.textures.gui.terminal.icon,
                    equipmentConfig
                ) { updated ->
                    AcademyCraftClient.Config.INSTANCE.setConfig(InputSystem.CONFIG_KEY, updated)
                }.copy(hiddenBindings = equipmentConfig.keyBindings.keys.filterNot { it.startsWith("equipment.") }
                    .toSet()),
                BindingSection(
                    "general_output_control",
                    L10n["app.academy.settings.keybind.group.output_control"],
                    R.textures.ability.level0.skill.output_control.icon,
                    outputControlConfig
                ) { updated ->
                    AcademyCraftClient.Config.INSTANCE.setConfig(
                        OutputControl.Client.CONFIG_KEY,
                        updated
                    )
                }
            )
            if (AbilityProgramEditorClient.canUsePrecisionOperation()) {
                val precisionConfig = AcademyCraftClient.Config.INSTANCE
                    .getConfig<AbilityProgramEditorClient.Config>(AbilityProgramEditorClient.CONFIG_KEY)
                sections += BindingSection(
                    "general_precision_operation",
                    L10n["app.academy.settings.keybind.group.precision_operation"],
                    AbilitySystemClient.getCategory().icon,
                    precisionConfig
                ) { updated ->
                    AcademyCraftClient.Config.INSTANCE.setConfig(
                        AbilityProgramEditorClient.CONFIG_KEY,
                        updated
                    )
                }
            }
            return sections
        }

        private fun createBindingSection(sectionInfo: BindingSection): LinearLayoutWidget {
            return standaloneColumn(1f) {
                lp {
                    sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
                }

                row("header") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                    }

                    spacing = 2f

                    image(sectionInfo.icon, "icon") {
                        lp {
                            size(16f, 16f)
                        }

                        sampler(FilterMode.LINEAR, false)
                    }

                    text(sectionInfo.title, "name") {
                        lp {
                            weight(1f)
                            height(0f)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        gravity = Gravity.CENTER_LEFT
                    }
                }

                for ((bindingName, combo) in sectionInfo.config.keyBindings) {
                    if (bindingName in sectionInfo.hiddenBindings) continue
                    add(bindingName, createBindingRow(sectionInfo, bindingName, combo))
                }
            }
        }

        private fun createBindingRow(
            section: BindingSection,
            bindingName: String,
            combo: InputSystem.KeyCombination
        ): LinearLayoutWidget {
            return standaloneRow(2f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                }

                text(
                    L10n["key.academy.$bindingName"],
                    "name"
                ) {
                    lp {
                        weight(1f)
                        height(10f)
                        gravity(Gravity.CENTER_LEFT)
                    }
                }

                val keyLabel = text(displayBinding(combo), "key") {
                    lp {
                        width(44f)
                        height(10f)
                        gravity(Gravity.CENTER)
                    }

                    scaleX = 0.7f
                    scaleY = 0.7f
                    gravity = Gravity.CENTER
                }

                toggle(section.config.isKeyBindingEnabled(bindingName), "toggle") {
                    lp {
                        size(16f, 9f)
                        gravity(Gravity.CENTER)
                    }

                    onCheckedChange { isChecked ->
                        section.config.setKeyBindingEnabled(bindingName, isChecked)
                        InputSystem.setKeyBindingEnabled(bindingName, isChecked)
                        section.persist(section.config)
                        AcademyCraftClient.Config.INSTANCE.save()
                    }
                }

                button("rebind") {
                    lp {
                        size(26f, 12f)
                        gravity(Gravity.CENTER)
                    }

                    onClick {
                        startCapture(section, bindingName, keyLabel)
                    }
                    text(
                        L10n["app.academy.settings.keybind.rebind"],
                        "text"
                    ) {
                        lp {
                            matchParent()
                            gravity(Gravity.CENTER)
                        }

                        scaleX = 0.7f
                        scaleY = 0.7f
                    }
                }

                button("reset") {
                    lp {
                        size(26f, 12f)
                        gravity(Gravity.CENTER)
                    }

                    onClick {
                        resetKeyBinding(section, bindingName, keyLabel)
                    }
                    text(
                        L10n["app.academy.settings.keybind.reset"],
                        "text"
                    ) {
                        lp {
                            matchParent()
                            gravity(Gravity.CENTER)
                        }

                        scaleX = 0.7f
                        scaleY = 0.7f
                    }
                }
            }
        }

        private fun createAboutPage(): LinearLayoutWidget {
            return standaloneColumn(2f) {
                lp {
                    matchParent()
                }

                image(R.textures.gui.icon.icon_settings, "icon") {
                    lp {
                        size(48f, 48f)
                        gravity(Gravity.CENTER)
                        marginTop(12f)
                    }
                }

                text(AcademyCraft.MOD_NAME, "title") {
                    lp {
                        height(12f)
                        gravity(Gravity.CENTER)
                    }

                    gravity = Gravity.CENTER
                }

                text("Version " + getModVersion(), "version") {
                    lp {
                        height(10f)
                        gravity(Gravity.CENTER)
                    }

                    scaleX = 0.7f
                    scaleY = 0.7f
                    gravity = Gravity.CENTER
                }
            }
        }

        private fun getModVersion(): String {
            return runCatching {
                ModList.get().getModContainerById(AcademyCraft.MOD_ID)
                    .map { it.modInfo.version.toString() }
                    .orElse("unknown")
            }.getOrNull() ?: "unknown"
        }

        private fun createCaptureLayer(): FrameLayoutWidget {
            return object : FrameLayoutWidget() {
                init {
                    sidePinButton.lp {
                        size(38f, 12f)
                        gravity(Gravity.TOP_RIGHT)
                        margin(0f, 2f, 2f, 0f)
                    }

                    add("side_pin", sidePinButton)
                }

                override fun onKeyPressed(event: KeyEvent) {
                    if (handleCaptureEscape(event, this@Context)) return
                    val key = event.keyCode
                    if (isModifierKey(key)) return
                    if (pendingType == InputSystem.InputType.MOUSE) return
                    pendingType = InputSystem.InputType.KEYBOARD
                    pendingKeys.add(key)
                    pendingModifiers = event.modifiers
                    updateHint()
                }

                override fun onKeyReleased(event: KeyEvent) {
                    event.consume()
                    if (isModifierKey(event.keyCode)) return
                    if (pendingType == InputSystem.InputType.KEYBOARD) {
                        finishCapture()
                    }
                }

                override fun onMousePressed(event: MouseEvent) {
                    if (sidePinButton.isVisible() && sidePinButton.isMouseOver(event.x, event.y)) return
                    event.consume()
                    if (pendingType == InputSystem.InputType.KEYBOARD) return
                    pendingType = InputSystem.InputType.MOUSE
                    pendingMouseButton = event.button
                    pendingModifiers = InputSystem.currentMouseModifier
                    updateHint()
                }

                override fun onMouseReleased(event: MouseEvent) {
                    event.consume()
                    if (pendingType == InputSystem.InputType.MOUSE) {
                        finishCapture()
                    }
                }

                private fun finishCapture() {
                    val combo = buildPendingCombo() ?: return
                    resetCaptureState()
                    applyCapture(combo)
                }
            }
        }

        private fun buildPendingCombo(): InputSystem.KeyCombination? {
            val type = pendingType ?: return null
            val target = capturing ?: return null
            val current = target.section.config.getKeyBinding(target.bindingName) ?: return null
            return when (type) {
                InputSystem.InputType.KEYBOARD -> {
                    if (pendingKeys.isEmpty()) return null
                    InputSystem.combo(
                        type, pendingKeys.toSet(),
                        current.action,
                        InputSystem.pinModifierSides(pendingModifiers, pendingSidePin),
                        current.availableWhenScreen
                    )
                }

                InputSystem.InputType.MOUSE -> {
                    if (pendingMouseButton < 0) return null
                    InputSystem.combo(
                        type, pendingMouseButton,
                        current.action,
                        InputSystem.pinModifierSides(pendingModifiers, pendingSidePin),
                        current.availableWhenScreen
                    )
                }
            }
        }

        override fun resetCaptureState() {
            pendingType = null
            pendingKeys.clear()
            pendingMouseButton = -1
            pendingModifiers = 0
            pendingSidePin = InputSystem.SIDE_ANY
        }

        private fun startCapture(
            section: BindingSection,
            bindingName: String,
            keyLabel: TextWidget
        ) {
            if (bindingName in section.hiddenBindings || bindingName == TerminalHud.KEY_NAME_TOGGLE) return
            resetCaptureState()
            capturing = CaptureTarget(section, bindingName, keyLabel)
            captureLayer.isEnabled = true
            captureLayer.visibility = Widget.Visibility.VISIBLE
            updateHint()
        }

        private fun exitCapture() {
            capturing = null
            captureLayer.isEnabled = false
            captureLayer.visibility = Widget.Visibility.INVISIBLE
            updateHint()
        }

        override fun applyCapture(combo: InputSystem.KeyCombination) {
            val target = capturing ?: return
            writeKeyBinding(target.section, target.bindingName, combo, target.keyLabel)
            exitCapture()
        }

        private fun updateHint() {
            val target = capturing
            captureHint.text = if (target != null) {
                val preview = buildPendingCombo()?.let(::displayBinding)
                    ?: L10n["app.academy.skill_settings.capture.key"]
                L10n["app.academy.skill_settings.capture.hint"]
                    .replace($$"%1$s", L10n["key.academy.${target.bindingName}"])
                    .replace($$"%2$s", preview)
            } else {
                ""
            }
            captureHint.visibility = if (target != null) Widget.Visibility.VISIBLE else Widget.Visibility.INVISIBLE
            sidePinLabelWidget.text = sidePinLabel(pendingSidePin)
        }
    }
}
