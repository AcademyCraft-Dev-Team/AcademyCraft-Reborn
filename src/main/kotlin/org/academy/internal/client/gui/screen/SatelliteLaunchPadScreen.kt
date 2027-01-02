package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerLevelAccess
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.util.WirelessPanelUtil
import org.academy.api.client.gui.util.infoArea
import org.academy.api.client.gui.util.infoRow
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.api.client.util.AnimationUtil
import org.academy.internal.common.world.inventory.SatelliteLaunchPadMenu
import org.academy.internal.common.world.item.NetworkRelaySatelliteItem
import org.academy.internal.common.world.level.block.entity.SatelliteLaunchPadBlockEntity
import org.academy.internal.server.misaka.MisakaNetworkLasers.LaserRow

class SatelliteLaunchPadScreen private constructor(
    menu: SatelliteLaunchPadMenu,
    playerInventory: Inventory,
    title: Component,
    private val blockEntity: SatelliteLaunchPadBlockEntity
) : ContainerUiScreen<SatelliteLaunchPadMenu>(menu, playerInventory, title) {
    private val mainPos: BlockPos = blockEntity.blockPos
    private lateinit var labelDimension: TextWidget
    private lateinit var labelWater: TextWidget
    private lateinit var labelWarning: TextWidget
    private lateinit var labelFeedback: TextWidget
    private lateinit var energyValueLabel: TextWidget
    private var laserListColumn: LinearLayoutWidget? = null
    private var lastLaserList: List<LaserRow>? = null
    private var assetPage: DeviceAssetPage? = null
    private var forceConfirmOverlay: FrameLayoutWidget? = null
    private var forceConfirmOpen: Boolean = false
    override fun onInit(
        buttonGroupPage: RadioGroupWidget,
        buttonInv: RadioButtonWidget,
        content: FrameLayoutWidget,
        pageInv: FrameLayoutWidget
    ) {
        val duration = 600L
        val childDuration = duration - 100
        lateinit var pageLaunch: FrameLayoutWidget
        lateinit var pageWireless: FrameLayoutWidget

        pageInv.apply {
            val hint = text(Component.translatable("gui.academy.satellite_launch_pad.hint").string, "hint") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(28f)
                    gravity(Gravity.TOP)
                    margin(8f, 2f, 8f, 0f)
                }

                gravity = Gravity.TOP
                textSize = 8f * 0.7f
            }

            MisakaMachineUi.playOpenReveal(hint, 1f, duration, childDuration)

            addPadSlotGuides()
        }

        content.apply {
            pageLaunch = add("page_launch", createLaunchPage()) {
                visibility = Widget.Visibility.GONE
                isEnabled = false
            }

            pageWireless = add("page_wireless", WirelessPanelUtil.create(mainPos, true)) {
                visibility = Widget.Visibility.GONE
                isEnabled = false
            }
        }

        buttonGroupPage.apply {
            add("launch", createButtonPage(R.textures.gui.icon.icon_teleporter)) {
                MisakaMachineUi.sizeRailButton(this)
            }

            add("wireless", createButtonPage(R.textures.gui.icon.icon_wireless)) {
                MisakaMachineUi.sizeRailButton(this)
            }
        }

        val asset = DeviceAssetPage.attach(
            pageButtons = buttonGroupPage,
            invButton = buttonInv,
            content = content,
            devicePos = mainPos,
            isOwner = { viewerOwnsPad() },
            createRailButton = { createButtonPage(R.textures.gui.icon.icon_settings) }
        )
        assetPage = asset
        buttonGroupPage.onSelectionChanged = {
            when (it.name) {
                "inv" -> {
                    closeForceConfirm()
                    AnimationUtil.hide(pageLaunch)
                    AnimationUtil.hide(pageWireless)
                    asset.hide()

                    pageInv.cancelAnimations()
                    pageInv.visibility = Widget.Visibility.VISIBLE
                    pageInv.isEnabled = true
                    pageInv.alpha = 1f
                    pageInv.translationY = 0f
                    isHandleContainer = true
                    isRenderInventory = true
                }

                "launch" -> {
                    AnimationUtil.hide(pageInv)
                    AnimationUtil.hide(pageWireless)
                    asset.hide()
                    refreshLaserListUi(force = true)
                    AnimationUtil.show(pageLaunch)
                    isHandleContainer = false
                    isRenderInventory = false
                }

                "wireless" -> {
                    closeForceConfirm()
                    AnimationUtil.hide(pageInv)
                    AnimationUtil.hide(pageLaunch)
                    asset.hide()
                    AnimationUtil.show(pageWireless)
                    isHandleContainer = false
                    isRenderInventory = false
                }

                "asset" -> {
                    closeForceConfirm()
                    AnimationUtil.hide(pageInv)
                    AnimationUtil.hide(pageLaunch)
                    AnimationUtil.hide(pageWireless)
                    asset.show()
                    isHandleContainer = false
                    isRenderInventory = false
                }
            }
        }
        buttonGroupPage.selectButton(buttonInv)
        MisakaMachineUi.playOpenReveal(buttonGroupPage, 1f, duration, childDuration)

        pageInv.translationY = 0f
        pageInv.alpha = 1f
        isHandleContainer = true
        isRenderInventory = true
        val info = root.infoArea((leftPos + imageWidth).toFloat(), (topPos - 22).toFloat())
        energyValueLabel = info.infoRow("ENERGY", "icon_energy", -0xda3b01, "0 AF", name = "energy_layout")
    }

    private fun FrameLayoutWidget.addPadSlotGuides() {
        val labels = listOf(
            "gui.academy.satellite_launch_pad.slot_satellite",
            "gui.academy.satellite_launch_pad.slot_obsidian",
            "gui.academy.satellite_launch_pad.slot_tnt"
        )
        for (index in 0 until SatelliteLaunchPadMenu.PAD_SLOT_COUNT) {
            val slot = menu.getSlot(index)
            val pageX = slot.x.toFloat()
            val pageY = slot.y + INV_PAGE_SLOT_Y_OFFSET
            frame("pad_slot_$index") {
                lp {
                    size(18f, 18f)
                    gravity(Gravity.TOP_LEFT)
                    margin(pageX - 1f, pageY - 1f, 0f, 0f)
                }

                fill(0xD9FFFFFF.toInt(), "rim") {
                    lp {
                        matchParent()
                    }

                    alpha = 0.85f
                }

                fill(0xE6000000.toInt(), "recess") {
                    lp {
                        size(16f, 16f)
                        gravity(Gravity.CENTER)
                    }

                    alpha = 0.72f
                }
            }

            text(Component.translatable(labels[index]).string, "pad_slot_label_$index") {
                lp {
                    width(62f)
                    height(16f)
                    gravity(Gravity.TOP_LEFT)
                    margin(pageX - 68f, pageY, 0f, 0f)
                }

                gravity = Gravity.TOP_LEFT
                textSize = 8f * 0.65f
                alpha = 0.9f
            }
        }
    }

    private fun createLaunchPage(): FrameLayoutWidget = standaloneFrame {
        lp {
            matchParent()
        }

        blendQuad("back") {
            lp {
                matchParent()
            }

            alpha = 0.5f
        }

        column(spacing = 2f) {
            lp {
                matchParent()
                gravity(Gravity.TOP)
                margin(6f)
            }

            text(Component.translatable("gui.academy.satellite_launch_pad.ops_title").string, "title") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(12f)
                }

                textSize = 8f * 0.8f
                alpha = 0.95f
            }

            labelDimension = text(launchDimText(), "dim") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(12f)
                }

                textSize = 8f * MisakaMachineUi.SCALE_BODY
                alpha = 0.88f
            }

            labelWater = text(waterStatusText(), "water") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(12f)
                }

                textSize = 8f * MisakaMachineUi.SCALE_BODY
                alpha = 0.88f
            }

            labelWarning = text(waterWarnText(), "water_warn") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(18f)
                }

                textSize = 8f * 0.7f
                alpha = if (blockEntity.hasEnoughLaunchWater()) 0f else 0.95f
                rgb(1f, 0.45f, 0.4f)
            }

            row("actions", spacing = 4f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                add(
                    "cycle_dim",
                    MisakaMachineUi.menuActionButton(
                        menu,
                        "gui.academy.satellite_launch_pad.cycle_dim",
                        SatelliteLaunchPadMenu.BUTTON_CYCLE_DIM
                    )
                ) {
                    lp {
                        weight(1f)
                        height(16f)
                    }
                }

                add("launch", MisakaMachineUi.localActionButton("gui.academy.satellite_launch_pad.launch") {
                    onLaunchClicked()
                }) {
                    lp {
                        weight(1f)
                        height(16f)
                    }
                }
            }

            labelFeedback = text(launchFeedbackText(), "feedback") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * 0.7f
                alpha = 0.78f
            }

            text(Component.translatable("gui.academy.satellite_launch_pad.laser_pick").string, "laser_section") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                    marginTop(2f)
                }

                textSize = 8f * 0.7f
                alpha = 0.7f
            }

            frame("lasers") {
                lp {
                    weight(1f)
                    widthMode(SizeMode.MATCH_PARENT)
                    height(0f)
                }

                blendQuad("frame") {
                    lp {
                        matchParent()
                    }

                    alpha = 0.22f
                }

                scrollPanel {
                    lp {
                        matchParent()
                        margin(2f)
                    }

                    laserListColumn = column("content", spacing = 1f) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }
                    }
                }
            }
        }

        forceConfirmOverlay = add("force_confirm", createForceConfirmOverlay()) {
            visibility = Widget.Visibility.GONE
            isEnabled = false
        }

        refreshLaserListUi(force = true)
    }

    private fun createForceConfirmOverlay(): FrameLayoutWidget = MisakaMachineUi.confirmationOverlay(
        key = "gui.academy.satellite_launch_pad.force_confirm",
        panelWidth = 168f,
        panelHeight = 108f,
        dismiss = { closeForceConfirm() }
    ) {
        closeForceConfirm()
        sendLaunch()
    }

    private fun onLaunchClicked() {
        if (blockEntity.hasEnoughLaunchWater()) {
            sendLaunch()
        } else {
            openForceConfirm()
        }
    }

    private fun sendLaunch() {
        Minecraft.getInstance().gameMode?.handleInventoryButtonClick(
            menu.containerId,
            SatelliteLaunchPadMenu.BUTTON_LAUNCH
        )
    }

    private fun openForceConfirm() {
        val overlay = forceConfirmOverlay ?: return
        forceConfirmOpen = true
        overlay.cancelAnimations()
        overlay.visibility = Widget.Visibility.VISIBLE
        overlay.isEnabled = true
        overlay.alpha = 1f
        overlay.translationY = 0f
    }

    private fun closeForceConfirm() {
        val overlay = forceConfirmOverlay ?: return
        forceConfirmOpen = false
        overlay.cancelAnimations()
        overlay.visibility = Widget.Visibility.GONE
        overlay.isEnabled = false
        overlay.alpha = 0f
        overlay.translationY = 0f
    }

    override fun containerTick() {
        super.containerTick()
        assetPage?.tick(viewerOwnsPad())
        labelDimension.text = launchDimText()
        labelWater.text = waterStatusText()
        labelWarning.text = waterWarnText()
        labelWarning.alpha = if (blockEntity.hasEnoughLaunchWater()) 0f else 0.95f
        labelFeedback.text = launchFeedbackText()
        refreshLaserListUi()
        if (::energyValueLabel.isInitialized) {
            energyValueLabel.text = "${blockEntity.energyStored} / ${blockEntity.maxEnergyStorage} AF"
        }
    }

    private fun viewerOwnsPad(): Boolean {
        val player = Minecraft.getInstance().player
        return menu.viewerIsOwner() || (player != null && blockEntity.isOwner(player))
    }

    private fun refreshLaserListUi(force: Boolean = false) {
        val column = laserListColumn ?: return
        val rows = blockEntity.laserPickList
        if (!force && rows == lastLaserList) {
            return
        }
        lastLaserList = rows
        column.clearChildren()
        if (rows.isEmpty()) {
            val emptyKey = if (blockEntity.connectedNodePosition == null) {
                "gui.academy.satellite_launch_pad.laser_need_wireless"
            } else {
                "gui.academy.satellite_launch_pad.no_lasers"
            }

            column.text(Component.translatable(emptyKey).string, "empty") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                textSize = 8f * 0.75f
                alpha = 0.85f
            }
            return
        }
        val selected = blockEntity.selectedLaserPos
        rows.forEachIndexed { index, entry ->
            if (index >= SatelliteLaunchPadMenu.BUTTON_SELECT_LASER_MAX) {
                return@forEachIndexed
            }
            val pos = entry.pos
            val coords = "${pos.x},${pos.y},${pos.z}"
            val current = selected != null && selected == pos
            val label = when {
                current && entry.ready -> Component.translatable(
                    "gui.academy.satellite_launch_pad.laser_row_current_ready",
                    coords
                ).string

                current -> Component.translatable(
                    "gui.academy.satellite_launch_pad.laser_row_current_unready",
                    coords
                ).string

                entry.ready -> Component.translatable(
                    "gui.academy.satellite_launch_pad.laser_row_ready",
                    coords
                ).string

                else -> Component.translatable(
                    "gui.academy.satellite_launch_pad.laser_row_unready",
                    coords
                ).string
            }
            val button = MisakaMachineUi.menuListSelectButton(
                menu = menu,
                label = label,
                buttonId = SatelliteLaunchPadMenu.BUTTON_SELECT_LASER_BASE + index,
                enabled = !current,
                selected = current
            )
            button.alpha = if (current) 0.7f else if (entry.ready) 1f else 0.55f
            column.add("laser_$index", button)
        }
    }

    private fun launchDimText(): String {
        val stack = menu.getSlot(SatelliteLaunchPadMenu.SLOT_SATELLITE).item
        if (!NetworkRelaySatelliteItem.isSatellite(stack)) {
            return Component.translatable("gui.academy.satellite_launch_pad.dim_idle").string
        }
        if (!NetworkRelaySatelliteItem.isHyper(stack)) {
            return Component.translatable("gui.academy.satellite_launch_pad.dim_overworld_only").string
        }
        val path = NetworkRelaySatelliteItem.targetDimension(stack).identifier().path
        return Component.translatable(
            "gui.academy.satellite_launch_pad.dim_target",
            AerospaceCabinOpsUi.formatDimPathFull(path)
        ).string
    }

    private fun waterStatusText(): String {
        val buckets = blockEntity.waterMb / SatelliteLaunchPadBlockEntity.WATER_BUCKET_MB
        val capacityBuckets =
            SatelliteLaunchPadBlockEntity.WATER_CAPACITY_MB / SatelliteLaunchPadBlockEntity.WATER_BUCKET_MB
        return Component.translatable(
            "gui.academy.satellite_launch_pad.water_status",
            buckets,
            capacityBuckets,
            blockEntity.waterMb,
            SatelliteLaunchPadBlockEntity.WATER_CAPACITY_MB
        ).string
    }

    private fun waterWarnText(): String {
        return if (blockEntity.hasEnoughLaunchWater()) {
            ""
        } else {
            Component.translatable("gui.academy.satellite_launch_pad.water_low_warn").string
        }
    }

    private fun launchFeedbackText(): String {
        val key = blockEntity.launchFeedbackKey
        return if (key.isBlank()) "" else Component.translatable(key).string
    }

    companion object {

        private const val INV_PAGE_SLOT_Y_OFFSET = 22f

        fun create(
            menu: SatelliteLaunchPadMenu,
            playerInventory: Inventory,
            title: Component,
            mainPos: BlockPos
        ): SatelliteLaunchPadScreen? {
            val level = Minecraft.getInstance().level ?: return null
            val entity = level.getBlockEntity(mainPos)
            if (entity !is SatelliteLaunchPadBlockEntity) {
                return null
            }

            val boundMenu = if (menu.blockEntity === entity) {
                menu
            } else {
                SatelliteLaunchPadMenu(
                    menu.containerId,
                    playerInventory,
                    ContainerLevelAccess.create(level, mainPos),
                    entity
                )
            }
            return SatelliteLaunchPadScreen(boundMenu, playerInventory, title, entity)
        }
    }
}
