package org.academy.internal.client.app.misaka

import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import org.academy.api.client.app.App
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.common.misaka.MisakaComputeDevices
import org.academy.api.common.util.L10n
import org.academy.internal.client.misaka.MisakaDeviceQuotaClient
import org.academy.internal.client.misaka.MisakaEquipmentEnergyClient
import org.academy.internal.client.misaka.MisakaEquipmentClient
import org.academy.internal.common.network.misaka.MisakaEquipmentActionPacket
import org.academy.internal.common.world.item.MisakaEquipmentItem
import org.academy.internal.common.network.misaka.MisakaEquipmentChargingPacket
import org.academy.internal.common.network.misaka.MisakaEquipmentEnergyPacket
import org.academy.internal.common.network.misaka.RenameMisakaNetworkPacket
import org.academy.internal.common.network.misaka.MisakaDeviceQuotaSyncPacket
import org.academy.internal.common.network.misaka.SetMisakaDeviceAllocationPacket
import org.misaka.MisakaNetworkClient
import kotlin.math.max
import kotlin.math.roundToInt
import java.util.Locale
import java.util.UUID

/**
 * Terminal app: allocate the player's Misaka compute budget across present devices.
 * Un-equipped last% is shown but not counted toward the sum.
 */
object MisakaDeviceQuotaApp : App.Targeted {
    private const val ROW_HEIGHT = 34f
    private const val INPUT_WIDTH = 22f
    private const val INPUT_HEIGHT = 10f
    private const val PCT_WIDTH = 10f
    private const val SLIDER_HEIGHT = 6f
    private const val ROW_PLANE = 0x28000000
    private const val SLIDER_TRACK = 0xFF2A3038.toInt()
    private const val PRIMARY = 0xFFE8EEF5.toInt()

    override fun createContext(): WidgetContext = Context()
    override fun createContext(target: Identifier): WidgetContext = Context(target)

    override fun name(): String = L10n["app.academy.misaka_device_quota.name"]

    override fun icon(): Identifier = R.textures.gui.app.abilitysettings.ability_settings

    private class Context(private var targetDevice: Identifier? = null) : WidgetContext {
        private val localPercents = linkedMapOf<Identifier, Int>()
        private val seekBars = linkedMapOf<Identifier, SeekBarWidget>()
        private val inputs = linkedMapOf<Identifier, TextInputWidget>()
        private var suppress = false
        private var lastSyncRevision = -1
        private var lastEnergyState: MisakaEquipmentEnergyPacket? = null
        private var editingNetwork: UUID? = null
        private var nextEnergyRequest = 0L
        private var energySelected = targetDevice == null
        private val computeScroll = ScrollPanelWidget(Orientation.VERTICAL)
        private val energyRows = LinearLayoutWidget().apply {
            orientation = Orientation.VERTICAL
            spacing = 3f
            layoutParams = LinearLayoutWidget.LayoutParams()
                .widthMode(SizeMode.MATCH_PARENT).heightMode(SizeMode.WRAP_CONTENT)
        }
        private val energyPage = ScrollPanelWidget(Orientation.VERTICAL).apply {
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
            visibility = if (energySelected) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            isEnabled = energySelected
            setContent(energyRows)
        }
        private val computePage = LinearLayoutWidget().apply {
            orientation = Orientation.VERTICAL
            spacing = 3f
            visibility = if (energySelected) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
            isEnabled = !energySelected
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
        }

        private val sumLabel = TextWidget("").apply {
            textSize = 8f * (0.75f)
            alpha = 0.85f
            layoutParams = LinearLayoutWidget.LayoutParams()
                .widthMode(SizeMode.MATCH_PARENT)
                .height(12f)
        }
        private val budgetLabel = TextWidget("").apply {
            textSize = 8f * (0.68f)
            alpha = 0.75f
            layoutParams = LinearLayoutWidget.LayoutParams()
                .widthMode(SizeMode.MATCH_PARENT)
                .height(10f)
        }
        private val rowsHost = LinearLayoutWidget().apply {
            orientation = Orientation.VERTICAL
            spacing = 2f
            layoutParams = LinearLayoutWidget.LayoutParams()
                .widthMode(SizeMode.MATCH_PARENT)
                .heightMode(SizeMode.WRAP_CONTENT)
        }
        private val root = object : FrameLayoutWidget() {
            init {
                layoutParams = WidgetContainer.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
                setFrameUpdate {
                    val now = System.nanoTime()
                    if (now >= nextEnergyRequest) {
                        nextEnergyRequest = now + 1_000_000_000L
                        MisakaNetworkClient.send(MisakaEquipmentChargingPacket(false, false, null))
                    }
                    val energy = MisakaEquipmentEnergyClient.state()
                    if (energy !== lastEnergyState && energy.networks().none { it.id() == editingNetwork && it.canRename() }) {
                        editingNetwork = null
                        lastEnergyState = energy
                        rebuildEnergy(energy)
                    }
                    val revision = MisakaDeviceQuotaClient.allRows().hashCode() xor
                        MisakaDeviceQuotaClient.remainingPercentSlots() xor
                        MisakaDeviceQuotaClient.playerBudgetMskPerSec().toBits()
                    if (revision != lastSyncRevision) {
                        lastSyncRevision = revision
                        rebuildFromCache()
                    }
                    true
                }
            }
        }

        init {
            val column = LinearLayoutWidget().apply {
                orientation = Orientation.VERTICAL
                spacing = 3f
                layoutParams = FrameLayoutWidget.LayoutParams()
                    .sizeMode(SizeMode.MATCH_PARENT)
                    .padding(6f, 5f)
            }
            val heading = LinearLayoutWidget().apply {
                orientation = Orientation.HORIZONTAL
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .widthMode(SizeMode.MATCH_PARENT).height(16f)
            }
            column.addChild("heading", heading)
            heading.addChild("back", ButtonWidget().apply {
                layoutParams = LinearLayoutWidget.LayoutParams().size(16f, 16f)
                onClickListener = { TerminalHud.INSTANCE.closeApp() }
                addChild("icon", ImageWidget(R.textures.gui.icon.arrow_back).apply {
                    layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
                })
            })
            heading.addChild("title", TextWidget(name()).apply {
                textSize = 8f
                gravity = Gravity.CENTER
                layoutParams = LinearLayoutWidget.LayoutParams().weight(1f).height(16f)
            })
            column.addChild("rule", FillWidget(0x66FFFFFF).apply {
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .widthMode(SizeMode.MATCH_PARENT)
                    .height(1f)
            })
            val tabs = LinearLayoutWidget().apply {
                orientation = Orientation.HORIZONTAL
                spacing = 3f
                layoutParams = LinearLayoutWidget.LayoutParams().widthMode(SizeMode.MATCH_PARENT).height(16f)
            }
            for ((id, key) in listOf("energy" to "app.academy.misaka_energy.tab", "compute" to "app.academy.misaka_device_quota.title")) {
                val showEnergy = id == "energy"
                val tab = action(L10n[key]) {
                    energySelected = showEnergy
                    targetDevice = null
                    energyPage.visibility = if (showEnergy) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
                    computePage.visibility = if (showEnergy) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
                    energyPage.isEnabled = showEnergy
                    computePage.isEnabled = !showEnergy
                }
                tab.layoutParams = LinearLayoutWidget.LayoutParams().weight(1f).height(16f)
                tab.setFrameUpdate {
                    tab.alpha = if (energySelected == showEnergy) 1f else 0.55f
                    true
                }
                tabs.addChild(id, tab)
            }
            column.addChild("tabs", tabs)
            val pages = FrameLayoutWidget().apply {
                layoutParams = LinearLayoutWidget.LayoutParams().weight(1f)
                    .widthMode(SizeMode.MATCH_PARENT).height(0f)
            }
            column.addChild("pages", pages)
            pages.addChild("energy", energyPage)
            pages.addChild("compute", computePage)
            computePage.addChild("budget", budgetLabel)
            computePage.addChild("sum", sumLabel)
            val scroll = computeScroll.apply {
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .weight(1f)
                    .widthMode(SizeMode.MATCH_PARENT)
                    .height(0f)
            }
            scroll.setContent(rowsHost)
            val scrollRow = LinearLayoutWidget().apply {
                orientation = Orientation.HORIZONTAL
                spacing = 2f
                layoutParams = LinearLayoutWidget.LayoutParams().weight(1f)
                    .widthMode(SizeMode.MATCH_PARENT).height(0f)
            }
            scroll.layoutParams = LinearLayoutWidget.LayoutParams().weight(1f)
                .width(0f).heightMode(SizeMode.MATCH_PARENT)
            scrollRow.addChild("scroll", scroll)
            scrollRow.addChild("scrollbar", ScrollBarWidget(scroll, Orientation.VERTICAL).apply {
                layoutParams = LinearLayoutWidget.LayoutParams().width(3f).heightMode(SizeMode.MATCH_PARENT)
            })
            computePage.addChild("compute_scroll", scrollRow)
            root.addChild("column", column)
            rebuildFromCache()
        }

        private fun rebuildEnergy(state: MisakaEquipmentEnergyPacket) {
            energyRows.clearChildren()
            energyRows.addChild("status", energyLabel(L10n["app.academy.misaka_energy.state.${state.state()}"]))
            val settings = LinearLayoutWidget().apply {
                orientation = Orientation.HORIZONTAL
                spacing = 4f
                layoutParams = LinearLayoutWidget.LayoutParams().widthMode(SizeMode.MATCH_PARENT).height(16f)
            }
            settings.addChild("label", energyLabel(L10n["app.academy.misaka_energy.automatic"]).apply {
                layoutParams = LinearLayoutWidget.LayoutParams().weight(1f).height(16f)
            })
            settings.addChild("enabled", ToggleButtonWidget().apply {
                setChecked(state.enabled())
                layoutParams = LinearLayoutWidget.LayoutParams().size(20f, 12f).gravity(Gravity.CENTER)
                setOnCheckedChangeListener(object : ToggleButtonWidget.OnCheckedChangeListener {
                    override fun onCheckedChanged(toggle: ToggleButtonWidget, isChecked: Boolean) {
                        MisakaNetworkClient.send(MisakaEquipmentChargingPacket(true, isChecked, state.networkId()))
                    }
                })
            })
            energyRows.addChild("settings", settings)
            energyRows.addChild("network_label", energyLabel(L10n["app.academy.misaka_energy.network"]))
            for (network in state.networks()) {
                val id = network.id()
                val row = LinearLayoutWidget().apply {
                    orientation = Orientation.HORIZONTAL
                    spacing = 3f
                    layoutParams = LinearLayoutWidget.LayoutParams().widthMode(SizeMode.MATCH_PARENT).height(16f)
                }
                energyRows.addChild("network_row_$id", row)
                if (editingNetwork == id) {
                    val input = TextInputWidget(24).apply {
                        text = network.name()
                        textSize = 7f
                        gravity = Gravity.CENTER_VERTICAL
                        background = StateListDrawable().apply {
                            addState(Widget.FOCUSED, ColorDrawable(0x5F5A5A5A))
                            setDefault(ColorDrawable(0x5F1F1F1F))
                        }
                        layoutParams = LinearLayoutWidget.LayoutParams().weight(1f).height(16f).paddingHorizontal(3f)
                    }
                    row.addChild("network_name", input)
                    row.addChild("save", action(L10n["app.academy.misaka_energy.save"]) {
                        MisakaNetworkClient.send(RenameMisakaNetworkPacket(id, input.text))
                        editNetwork(null)
                    }.apply { layoutParams = LinearLayoutWidget.LayoutParams().size(40f, 16f) })
                    row.addChild("cancel", action(L10n["app.academy.misaka_energy.cancel"]) {
                        editNetwork(null)
                    }.apply { layoutParams = LinearLayoutWidget.LayoutParams().size(40f, 16f) })
                    continue
                }
                val label = "${network.name()} #${id.toString().take(8)}"
                row.addChild("network_$id", action(label) {
                    MisakaNetworkClient.send(MisakaEquipmentChargingPacket(true, state.enabled(), id))
                }.apply {
                    layoutParams = LinearLayoutWidget.LayoutParams().weight(1f).height(16f)
                    alpha = if (state.networkId() == id) 1f else 0.65f
                })
                if (network.canRename()) {
                    row.addChild("rename_$id", action(L10n["app.academy.misaka_energy.rename"]) {
                        editNetwork(id)
                    }.apply { layoutParams = LinearLayoutWidget.LayoutParams().size(48f, 16f) })
                }
            }
            if (state.networks().isEmpty()) {
                energyRows.addChild("no_networks", energyLabel(L10n["app.academy.misaka_energy.no_networks"]))
            }
            energyRows.addChild("limit", energyLabel(Component.translatable(
                "app.academy.misaka_energy.limit", state.transferred(), state.chargeLimit()
            ).string))
            energyRows.addChild("equipment_label", energyLabel(L10n["app.academy.misaka_energy.equipment"]))
            for (item in state.equipment()) {
                val name = Component.translatable(item.nameKey()).string
                energyRows.addChild(item.slot(), energyLabel(Component.translatable(
                    "app.academy.misaka_energy.item", name, item.stored(), item.capacity()
                ).string).apply { background = ColorDrawable(ROW_PLANE) })
            }
            if (state.equipment().isEmpty()) {
                energyRows.addChild("no_equipment", energyLabel(L10n["app.academy.misaka_energy.state.no_equipment"]))
            }
        }

        private fun editNetwork(id: UUID?) {
            editingNetwork = id
            lastEnergyState = MisakaEquipmentEnergyClient.state()
            rebuildEnergy(MisakaEquipmentEnergyClient.state())
        }

        private fun energyLabel(value: String) = TextWidget(value).apply {
            textSize = 6f
            gravity = Gravity.CENTER_VERTICAL
            ellipsize = Ellipsize.END
            tooltipText = value
            layoutParams = LinearLayoutWidget.LayoutParams().widthMode(SizeMode.MATCH_PARENT).height(14f)
        }

        private fun action(label: String, clicked: () -> Unit) = ButtonWidget().apply {
            background = StateListDrawable().apply {
                addState(Widget.PRESSED, ColorDrawable(0x4FFFFFFF))
                addState(Widget.FOCUSED, ColorDrawable(0x38FFFFFF))
                addState(Widget.HOVERED, ColorDrawable(0x28FFFFFF))
                setDefault(ColorDrawable(ROW_PLANE))
            }
            tooltipText = label
            layoutParams = LinearLayoutWidget.LayoutParams().widthMode(SizeMode.MATCH_PARENT).height(16f)
            onClickListener = { clicked() }
            addChild("label", TextWidget(label).apply {
                textSize = 6f
                gravity = Gravity.CENTER
                ellipsize = Ellipsize.END
                layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
            })
        }

        override fun get(): Widget = root

        private fun rebuildFromCache() {
            localPercents.clear()
            seekBars.clear()
            inputs.clear()
            rowsHost.clearChildren()

            val rows = MisakaDeviceQuotaClient.allRows().sortedBy { it.id().toString() }
            if (rows.isEmpty()) {
                rowsHost.addChild("empty", TextWidget(L10n["app.academy.misaka_device_quota.empty"]).apply {
                    textSize = 8f * (0.72f)
                    alpha = 0.7f
                    layoutParams = LinearLayoutWidget.LayoutParams()
                        .widthMode(SizeMode.MATCH_PARENT)
                        .height(14f)
                })
            } else {
                for (row in rows) {
                    val initial = if (row.present()) row.effectivePercent() else row.lastPercent()
                    localPercents[row.id()] = initial
                    val item = deviceRow(row)
                    rowsHost.addChild(row.id().toString(), item)
                    if (row.id() == targetDevice) {
                        item.postLayout {
                            if (item.parent === rowsHost && row.id() == targetDevice) {
                                computeScroll.scrollTo(0f, item.y)
                                computeScroll.setScrollTarget(item.y)
                                targetDevice = null
                            }
                        }
                    }
                }
            }
            refreshLabels()
        }

        private fun deviceRow(row: MisakaDeviceQuotaSyncPacket.DeviceQuotaRow): FrameLayoutWidget {
            val equipmentKind = MisakaEquipmentItem.Kind.entries.firstOrNull { it.id == row.id() }
            val device = MisakaComputeDevices.get(row.id())
            val name = device?.displayName()?.string ?: row.id().toString()
            val frame = FrameLayoutWidget().apply {
                background = ColorDrawable(ROW_PLANE)
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .widthMode(SizeMode.MATCH_PARENT)
                    .height(if (equipmentKind == null) ROW_HEIGHT else 48f)
            }
            val column = LinearLayoutWidget().apply {
                orientation = Orientation.VERTICAL
                spacing = 2f
                layoutParams = FrameLayoutWidget.LayoutParams()
                    .sizeMode(SizeMode.MATCH_PARENT)
                    .padding(4f, 3f)
            }
            frame.addChild("column", column)

            val heading = LinearLayoutWidget().apply {
                orientation = Orientation.HORIZONTAL
                spacing = 4f
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .widthMode(SizeMode.MATCH_PARENT)
                    .height(INPUT_HEIGHT)
            }
            column.addChild("heading", heading)
            heading.addChild("name", TextWidget(name).apply {
                gravity = Gravity.CENTER_VERTICAL
                textSize = 8f * (0.7f)
                alpha = if (row.present()) 0.95f else 0.55f
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .weight(1f)
                    .height(INPUT_HEIGHT)
                    .gravity(Gravity.CENTER_VERTICAL)
            })
            val input = TextInputWidget(3).apply {
                setInputValidator { text -> text.isEmpty() || text.all { it.isDigit() } }
                text = (localPercents[row.id()] ?: 0).toString()
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .size(INPUT_WIDTH, INPUT_HEIGHT)
                    .gravity(Gravity.CENTER)
            }
            inputs[row.id()] = input
            heading.addChild("input", input)
            heading.addChild("pct", TextWidget("%").apply {
                gravity = Gravity.CENTER
                textSize = 8f * (0.7f)
                alpha = 0.8f
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .size(PCT_WIDTH, INPUT_HEIGHT)
                    .gravity(Gravity.CENTER)
            })

            val seek = SeekBarWidget().apply {
                setMin(0f)
                setMax(100f)
                setProgress((localPercents[row.id()] ?: 0).toFloat())
                setKeyProgressIncrement(1)
                setBackgroundColor(SLIDER_TRACK)
                setProgressColor(PRIMARY)
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .widthMode(SizeMode.MATCH_PARENT)
                    .height(SLIDER_HEIGHT)
            }
            seekBars[row.id()] = seek
            column.addChild("seek", seek)

            if (equipmentKind != null) {
                val controls = LinearLayoutWidget().apply {
                    orientation = Orientation.HORIZONTAL
                    spacing = 4f
                    layoutParams = LinearLayoutWidget.LayoutParams().widthMode(SizeMode.MATCH_PARENT).height(14f)
                }
                val status = energyLabel("").apply {
                    layoutParams = LinearLayoutWidget.LayoutParams().weight(1f).height(14f)
                    setFrameUpdate {
                        val current = MisakaEquipmentClient.state().rows()[equipmentKind.ordinal]
                        text = Component.translatable("app.academy.misaka_equipment.rate",
                            String.format(Locale.ROOT, "%.1f", current.mskPerSecond())).string
                        true
                    }
                }
                controls.addChild("rate", status)
                val button = action("") {
                    val current = MisakaEquipmentClient.state().rows()[equipmentKind.ordinal]
                    MisakaNetworkClient.send(MisakaEquipmentActionPacket(equipmentKind.ordinal, !current.enabled()))
                }.apply {
                    layoutParams = LinearLayoutWidget.LayoutParams().size(42f, 14f)
                    setFrameUpdate {
                        val current = MisakaEquipmentClient.state().rows()[equipmentKind.ordinal]
                        isEnabled = current.worn()
                        (children["label"] as? TextWidget)?.text = L10n[if (current.enabled())
                            "message.academy.equipment.on" else "message.academy.equipment.off"]
                        alpha = if (current.worn()) 1f else 0.4f
                        true
                    }
                }
                controls.addChild("enabled", button)
                column.addChild("equipment", controls)
            }

            seek.setOnSeekBarChangeListener(object : SeekBarWidget.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {
                    if (suppress || !fromUser) return
                    setPercent(row.id(), progress.roundToInt(), presentOnly = row.present())
                    val clamped = localPercents[row.id()] ?: 0
                    if (seekBar.progress.roundToInt() != clamped) {
                        suppress = true
                        seekBar.setProgress(clamped.toFloat())
                        suppress = false
                    }
                    suppress = true
                    inputs[row.id()]?.text = clamped.toString()
                    suppress = false
                }

                override fun onStartTrackingTouch(seekBar: SeekBarWidget) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBarWidget) {
                    if (!suppress) commit()
                }
            })
            input.setOnFocusLost {
                if (suppress) return@setOnFocusLost
                val parsed = input.text.toIntOrNull() ?: (localPercents[row.id()] ?: 0)
                setPercent(row.id(), parsed, presentOnly = row.present())
                suppress = true
                seekBars[row.id()]?.setProgress((localPercents[row.id()] ?: 0).toFloat())
                inputs[row.id()]?.text = (localPercents[row.id()] ?: 0).toString()
                suppress = false
                commit()
            }

            if (!row.present() && row.lastPercent() > 0) {
                column.addChild("hint", TextWidget(
                    Component.translatable(
                        "tooltip.academy.misaka_device_quota_unequipped",
                        row.lastPercent()
                    ).string
                ).apply {
                    textSize = 8f * (0.58f)
                    alpha = 0.6f
                    layoutParams = LinearLayoutWidget.LayoutParams()
                        .widthMode(SizeMode.MATCH_PARENT)
                        .height(8f)
                })
            }
            return frame
        }

        private fun setPercent(id: Identifier, requested: Int, presentOnly: Boolean) {
            // Unequipped last% is editable for persistence but does not count toward the live sum.
            if (!presentOnly) {
                localPercents[id] = max(0, minOf(100, requested))
                refreshLabels()
                return
            }
            val others = presentSum() - (localPercents[id] ?: 0)
            localPercents[id] = max(0, minOf(100 - others, requested))
            refreshLabels()
        }

        private fun presentSum(): Int {
            var sum = 0
            for (row in MisakaDeviceQuotaClient.allRows()) {
                if (row.present()) {
                    sum += localPercents[row.id()] ?: 0
                }
            }
            return sum
        }

        private fun refreshLabels() {
            sumLabel.text = Component.translatable(
                "app.academy.misaka_device_quota.allocated",
                presentSum()
            ).string
            budgetLabel.text = Component.translatable(
                "app.academy.misaka_device_quota.budget",
                String.format("%.1f", MisakaDeviceQuotaClient.playerBudgetMskPerSec()),
                MisakaDeviceQuotaClient.remainingPercentSlots()
            ).string
        }

        private fun commit() {
            val payload = localPercents.map { (id, percent) ->
                SetMisakaDeviceAllocationPacket.DevicePercent(id, percent)
            }
            MisakaNetworkClient.send(SetMisakaDeviceAllocationPacket(payload))
        }
    }
}
