package org.academy.internal.client.app.misaka

import kotlin.math.max
import kotlin.math.roundToInt
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import org.academy.api.client.app.App
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.widget.*
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.resources.R
import org.academy.api.common.misaka.MisakaComputeDevices
import org.academy.api.common.util.L10n
import org.academy.internal.client.misaka.MisakaDeviceQuotaClient
import org.academy.internal.client.misaka.MisakaEquipmentClient
import org.academy.internal.client.misaka.MisakaEquipmentEnergyClient
import org.academy.internal.common.network.misaka.*
import org.academy.internal.common.world.item.MisakaEquipmentItem
import org.misaka.MisakaNetworkClient
import java.util.*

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
    override fun createContext(target: ResourceLocation): WidgetContext = Context(target)

    override fun name(): String = L10n["app.academy.misaka_device_quota.name"]

    override fun icon(): ResourceLocation = R.textures.gui.app.ability_settings.ability_settings

    private class Context(private var targetDevice: ResourceLocation? = null) : WidgetContext {
        private val localPercents = linkedMapOf<ResourceLocation, Int>()
        private val seekBars = linkedMapOf<ResourceLocation, SeekBarWidget>()
        private val inputs = linkedMapOf<ResourceLocation, TextInputWidget>()
        private var suppress = false
        private var lastSyncRevision = -1
        private var lastEnergyState: MisakaEquipmentEnergyPacket? = null
        private var editingNetwork: UUID? = null
        private var nextEnergyRequest = 0L
        private var energySelected = targetDevice == null
        private val computeScroll = ScrollPanelWidget(Orientation.VERTICAL)
        private val energyRows = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                heightMode(SizeMode.WRAP_CONTENT)
            }

            orientation = Orientation.VERTICAL
            spacing = 3f
        }
        private val energyPage = ScrollPanelWidget(Orientation.VERTICAL).apply {
            lp {
                matchParent()
            }

            visibility = if (energySelected) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            isEnabled = energySelected
            setContent(energyRows)
        }
        private val computePage = LinearLayoutWidget().apply {
            lp {
                matchParent()
            }

            orientation = Orientation.VERTICAL
            spacing = 3f
            visibility = if (energySelected) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
            isEnabled = !energySelected
        }

        private val sumLabel = TextWidget("").apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(12f)
            }

            textSize = 8f * (0.75f)
            alpha = 0.85f
        }
        private val budgetLabel = TextWidget("").apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(10f)
            }

            textSize = 8f * (0.68f)
            alpha = 0.75f
        }
        private val rowsHost = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                heightMode(SizeMode.WRAP_CONTENT)
            }

            orientation = Orientation.VERTICAL
            spacing = 2f
        }
        private val root = object : FrameLayoutWidget() {
            init {
                lp {
                    matchParent()
                }

                setFrameUpdate {
                    val now = System.nanoTime()
                    if (now >= nextEnergyRequest) {
                        nextEnergyRequest = now + 1_000_000_000L
                        MisakaNetworkClient.send(MisakaEquipmentChargingPacket(false, false, null))
                    }
                    val energy = MisakaEquipmentEnergyClient.state()
                    if (energy !== lastEnergyState && energy.networks()
                            .none { it.id() == editingNetwork && it.canRename() }
                    ) {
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
                lp {
                    matchParent()
                    padding(6f, 5f)
                }

                orientation = Orientation.VERTICAL
                spacing = 3f
            }
            val heading = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                orientation = Orientation.HORIZONTAL
            }
            column.add("heading", heading)
            heading.button("back") {
                lp {
                    size(16f, 16f)
                }

                onClickListener = { TerminalHud.INSTANCE.closeApp() }
                image(R.textures.gui.icon.arrow, "icon") {
                    lp {
                        matchParent()
                    }
                }
            }

            heading.text(name(), "title") {
                lp {
                    weight(1f)
                    height(16f)
                }

                textSize = 8f
                gravity = Gravity.CENTER
            }

            column.fill(0x66FFFFFF, "rule") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(1f)
                }
            }
            val tabs = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                orientation = Orientation.HORIZONTAL
                spacing = 3f
            }
            for ((id, key) in listOf(
                "energy" to "app.academy.misaka_energy.tab",
                "compute" to "app.academy.misaka_device_quota.title"
            )) {
                val showEnergy = id == "energy"
                val tab = action(L10n[key]) {
                    energySelected = showEnergy
                    targetDevice = null
                    energyPage.visibility = if (showEnergy) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
                    computePage.visibility = if (showEnergy) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
                    energyPage.isEnabled = showEnergy
                    computePage.isEnabled = !showEnergy
                }
                tab.lp {
                    weight(1f)
                    height(16f)
                }

                tab.setFrameUpdate {
                    tab.alpha = if (energySelected == showEnergy) 1f else 0.55f
                    true
                }
                tabs.add(id, tab)
            }
            column.add("tabs", tabs)
            val pages = FrameLayoutWidget().apply {
                lp {
                    weight(1f)
                    widthMode(SizeMode.MATCH_PARENT)
                    height(0f)
                }
            }
            column.add("pages", pages)
            pages.add("energy", energyPage)
            pages.add("compute", computePage)
            computePage.add("budget", budgetLabel)
            computePage.add("sum", sumLabel)
            val scroll = computeScroll.apply {
                lp {
                    weight(1f)
                    widthMode(SizeMode.MATCH_PARENT)
                    height(0f)
                }
            }
            scroll.setContent(rowsHost)
            val scrollRow = LinearLayoutWidget().apply {
                lp {
                    weight(1f)
                    widthMode(SizeMode.MATCH_PARENT)
                    height(0f)
                }

                orientation = Orientation.HORIZONTAL
                spacing = 2f
            }
            scroll.lp {
                weight(1f)
                width(0f)
                heightMode(SizeMode.MATCH_PARENT)
            }

            scrollRow.add("scroll", scroll)
            scrollRow.add("scrollbar", ScrollBarWidget(scroll, Orientation.VERTICAL).apply {
                lp {
                    width(3f)
                    heightMode(SizeMode.MATCH_PARENT)
                }
            })
            computePage.add("compute_scroll", scrollRow)
            root.add("column", column)
            rebuildFromCache()
        }

        private fun rebuildEnergy(state: MisakaEquipmentEnergyPacket) {
            energyRows.clearChildren()
            energyRows.add("status", energyLabel(L10n["app.academy.misaka_energy.state.${state.state()}"]))
            val settings = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                orientation = Orientation.HORIZONTAL
                spacing = 4f
            }

            settings.add("label", energyLabel(L10n["app.academy.misaka_energy.automatic"]).apply {
                lp {
                    weight(1f)
                    height(16f)
                }
            })

            settings.add("enabled", ToggleButtonWidget().apply {
                lp {
                    size(20f, 12f)
                    gravity(Gravity.CENTER)
                }

                setChecked(state.enabled())
                setOnCheckedChangeListener(object : ToggleButtonWidget.OnCheckedChangeListener {
                    override fun onCheckedChanged(toggle: ToggleButtonWidget, isChecked: Boolean) {
                        MisakaNetworkClient.send(MisakaEquipmentChargingPacket(true, isChecked, state.networkId()))
                    }
                })
            })
            energyRows.add("settings", settings)
            energyRows.add("network_label", energyLabel(L10n["app.academy.misaka_energy.network"]))
            for (network in state.networks()) {
                val id = network.id()
                val row = LinearLayoutWidget().apply {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(16f)
                    }

                    orientation = Orientation.HORIZONTAL
                    spacing = 3f
                }
                energyRows.add("network_row_$id", row)
                if (editingNetwork == id) {
                    val input = TextInputWidget(24).apply {
                        lp {
                            weight(1f)
                            height(16f)
                            paddingHorizontal(3f)
                        }

                        text = network.name()
                        textSize = 7f
                        gravity = Gravity.CENTER_VERTICAL
                        background = StateListDrawable().apply {
                            addState(Widget.FOCUSED, ColorDrawable(0x5F5A5A5A))
                            setDefault(ColorDrawable(0x5F1F1F1F))
                        }
                    }
                    row.add("network_name", input)
                    row.add("save", action(L10n["app.academy.misaka_energy.save"]) {
                        MisakaNetworkClient.send(RenameMisakaNetworkPacket(id, input.text))
                        editNetwork(null)
                    }.apply {
                        lp {
                            size(40f, 16f)
                        }
                    })

                    row.add("cancel", action(L10n["app.academy.misaka_energy.cancel"]) {
                        editNetwork(null)
                    }.apply {
                        lp {
                            size(40f, 16f)
                        }
                    })
                    continue
                }
                val label = "${network.name()} #${id.toString().take(8)}"
                row.add("network_$id", action(label) {
                    MisakaNetworkClient.send(MisakaEquipmentChargingPacket(true, state.enabled(), id))
                }.apply {
                    lp {
                        weight(1f)
                        height(16f)
                    }

                    alpha = if (state.networkId() == id) 1f else 0.65f
                })
                if (network.canRename()) {
                    row.add("rename_$id", action(L10n["app.academy.misaka_energy.rename"]) {
                        editNetwork(id)
                    }.apply {
                        lp {
                            size(48f, 16f)
                        }
                    })
                }
            }
            if (state.networks().isEmpty()) {
                energyRows.add("no_networks", energyLabel(L10n["app.academy.misaka_energy.no_networks"]))
            }
            energyRows.add(
                "limit", energyLabel(
                    Component.translatable(
                        "app.academy.misaka_energy.limit", state.transferred(), state.chargeLimit()
                    ).string
                )
            )
            energyRows.add("equipment_label", energyLabel(L10n["app.academy.misaka_energy.equipment"]))
            for (item in state.equipment()) {
                val name = Component.translatable(item.nameKey()).string
                energyRows.add(
                    item.slot(), energyLabel(
                        Component.translatable(
                            "app.academy.misaka_energy.item", name, item.stored(), item.capacity()
                        ).string
                    ).apply { background = ColorDrawable(ROW_PLANE) })
            }
            if (state.equipment().isEmpty()) {
                energyRows.add("no_equipment", energyLabel(L10n["app.academy.misaka_energy.state.no_equipment"]))
            }
        }

        private fun editNetwork(id: UUID?) {
            editingNetwork = id
            lastEnergyState = MisakaEquipmentEnergyClient.state()
            rebuildEnergy(MisakaEquipmentEnergyClient.state())
        }

        private fun energyLabel(value: String) = TextWidget(value).apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(14f)
            }

            textSize = 6f
            gravity = Gravity.CENTER_VERTICAL
            ellipsize = Ellipsize.END
            tooltipText = value
        }

        private fun action(
            label: String,
            bindLabel: (TextWidget) -> Unit = {},
            clicked: () -> Unit
        ) = ButtonWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(16f)
            }

            background = StateListDrawable().apply {
                addState(Widget.PRESSED, ColorDrawable(0x4FFFFFFF))
                addState(Widget.FOCUSED, ColorDrawable(0x38FFFFFF))
                addState(Widget.HOVERED, ColorDrawable(0x28FFFFFF))
                setDefault(ColorDrawable(ROW_PLANE))
            }
            tooltipText = label
            onClickListener = { clicked() }

            val caption = text(label, "label") {
                lp {
                    matchParent()
                }

                textSize = 6f
                gravity = Gravity.CENTER
                ellipsize = Ellipsize.END
            }

            bindLabel(caption)
        }

        override fun get(): Widget = root

        private fun rebuildFromCache() {
            localPercents.clear()
            seekBars.clear()
            inputs.clear()
            rowsHost.clearChildren()

            val rows = MisakaDeviceQuotaClient.allRows().sortedBy { it.id().toString() }
            if (rows.isEmpty()) {
                rowsHost.text(L10n["app.academy.misaka_device_quota.empty"], "empty") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(14f)
                    }

                    textSize = 8f * (0.72f)
                    alpha = 0.7f
                }
            } else {
                for (row in rows) {
                    val initial = if (row.present()) row.effectivePercent() else row.lastPercent()
                    localPercents[row.id()] = initial
                    val item = deviceRow(row)
                    rowsHost.add(row.id().toString(), item)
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
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(if (equipmentKind == null) ROW_HEIGHT else 48f)
                }

                background = ColorDrawable(ROW_PLANE)
            }
            val column = LinearLayoutWidget().apply {
                lp {
                    matchParent()
                    padding(4f, 3f)
                }

                orientation = Orientation.VERTICAL
                spacing = 2f
            }
            frame.add("column", column)

            val heading = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(INPUT_HEIGHT)
                }

                orientation = Orientation.HORIZONTAL
                spacing = 4f
            }
            column.add("heading", heading)
            heading.text(name, "name") {
                lp {
                    weight(1f)
                    height(INPUT_HEIGHT)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                gravity = Gravity.CENTER_VERTICAL
                textSize = 8f * (0.7f)
                alpha = if (row.present()) 0.95f else 0.55f
            }
            val input = TextInputWidget(3).apply {
                lp {
                    size(INPUT_WIDTH, INPUT_HEIGHT)
                    gravity(Gravity.CENTER)
                }

                setInputValidator { text -> text.isEmpty() || text.all { it.isDigit() } }
                text = (localPercents[row.id()] ?: 0).toString()
            }
            inputs[row.id()] = input
            heading.add("input", input)
            heading.text("%", "pct") {
                lp {
                    size(PCT_WIDTH, INPUT_HEIGHT)
                    gravity(Gravity.CENTER)
                }

                gravity = Gravity.CENTER
                textSize = 8f * (0.7f)
                alpha = 0.8f
            }

            val seek = SeekBarWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(SLIDER_HEIGHT)
                }

                setMin(0f)
                setMax(100f)
                setProgress((localPercents[row.id()] ?: 0).toFloat())
                setKeyProgressIncrement(1)
                setBackgroundColor(SLIDER_TRACK)
                setProgressColor(PRIMARY)
            }
            seekBars[row.id()] = seek
            column.add("seek", seek)

            if (equipmentKind != null) {
                val controls = LinearLayoutWidget().apply {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(14f)
                    }

                    orientation = Orientation.HORIZONTAL
                    spacing = 4f
                }
                val status = energyLabel("").apply {
                    lp {
                        weight(1f)
                        height(14f)
                    }

                    setFrameUpdate {
                        val current = MisakaEquipmentClient.state().rows()[equipmentKind.ordinal]
                        text = Component.translatable(
                            "app.academy.misaka_equipment.rate",
                            String.format(Locale.ROOT, "%.1f", current.mskPerSecond())
                        ).string
                        true
                    }
                }
                controls.add("rate", status)
                lateinit var labelEnabled: TextWidget
                val button = action("", bindLabel = { labelEnabled = it }) {
                    val current = MisakaEquipmentClient.state().rows()[equipmentKind.ordinal]
                    MisakaNetworkClient.send(MisakaEquipmentActionPacket(equipmentKind.ordinal, !current.enabled()))
                }.apply {
                    lp {
                        size(42f, 14f)
                    }

                    setFrameUpdate {
                        val current = MisakaEquipmentClient.state().rows()[equipmentKind.ordinal]
                        isEnabled = current.worn()
                        labelEnabled.text = L10n[if (current.enabled())
                            "message.academy.equipment.on" else "message.academy.equipment.off"]
                        alpha = if (current.worn()) 1f else 0.4f
                        true
                    }
                }
                controls.add("enabled", button)
                column.add("equipment", controls)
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
                column.text(
                    Component.translatable(
                        "tooltip.academy.misaka_device_quota_unequipped",
                        row.lastPercent()
                    ).string, "hint"
                ) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(8f)
                    }

                    textSize = 8f * (0.58f)
                    alpha = 0.6f
                }
            }
            return frame
        }

        private fun setPercent(id: ResourceLocation, requested: Int, presentOnly: Boolean) {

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
