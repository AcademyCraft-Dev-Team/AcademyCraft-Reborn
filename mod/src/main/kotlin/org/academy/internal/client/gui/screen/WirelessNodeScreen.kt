package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerLevelAccess
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.util.attributeRow
import org.academy.api.client.gui.util.infoArea
import org.academy.api.client.gui.util.infoRow
import org.academy.api.client.gui.util.inputRow
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.api.common.wireless.SetNodeNamePacket
import org.academy.api.common.wireless.SetNodePassPacket
import org.academy.internal.common.world.inventory.WirelessNodeMenu
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity
import org.misaka.MisakaNetworkClient

class WirelessNodeScreen(
    menu: WirelessNodeMenu,
    playerInventory: Inventory,
    title: Component,
    private val wirelessNodeBlockEntity: WirelessNodeBlockEntity
) : ContainerUiScreen<WirelessNodeMenu>(menu, playerInventory, title) {
    private val mainPos: BlockPos = wirelessNodeBlockEntity.blockPos
    private var ticks = 0
    private var energyValueSetter = { _: String -> }
    private var capacityValueSetter = { _: String -> }
    private var rangeValueSetter = { _: String -> }
    override val infoPanelWidth = 128
    private var updateInput: () -> Unit = {}
    private var updateOutput: () -> Unit = {}
    private val faceUpdates = mutableListOf<() -> Unit>()

    override fun onInit(
        buttonGroupPage: RadioGroupWidget,
        buttonInv: RadioButtonWidget,
        content: FrameLayoutWidget,
        pageInv: FrameLayoutWidget
    ) {
        val duration = 600L
        val childDuration = duration - 100

        pageInv.image(R.textures.gui.node.ui_node, "ui") {
            matchParent()
        }

        pageInv.spriteSheet(
            R.textures.gui.node.state_node,
            Orientation.VERTICAL,
            186, 750,
            186, 75,
            10,
            "effect"
        ) {
            lp {
                matchHeight()
                width(186 / 2f)
                gravity(Gravity.CENTER_HORIZONTAL)
                padding(0f, 33.5f, 0f, 116f)
            }
            setFrameUpdate {
                var progressCapacity =
                    wirelessNodeBlockEntity.connectedUsersCount.toFloat() / wirelessNodeBlockEntity.maxConnectedUsers

                if (progressCapacity.isNaN()) progressCapacity = 0f
                frameIndex = if (wirelessNodeBlockEntity.connectedUsersCount == 0) {
                    if ((ticks / 20) % 2 == 0) 8 else 9
                } else {
                    Mth.clamp((progressCapacity * 8 - 1).toInt(), 0, 7)
                }

                true
            }
        }

        setupWirelessPage(buttonGroupPage, buttonInv, content, pageInv, mainPos, createButtonPage(R.textures.gui.icon.icon_wireless))

        root.infoArea((leftPos + imageWidth).toFloat(), (topPos - 22).toFloat()) {
            val energyValueLabel = infoRow("ENERGY", "icon_energy", -0xda3b01, "0 AF")
            energyValueSetter = { energyValueLabel.text = it }
            updateInput = rateRow("input", -0xda3b01, menu.energy::inputTotal)
            updateOutput = rateRow("output", -0x9400, menu.energy::outputTotal)

            val capacityValueLabel = infoRow("CAPACITY", "icon_capacity", -0x9400, "0 / 0")
            capacityValueSetter = { capacityValueLabel.text = it }

            text("Information", "label_info") {
                lp { padding(8f, 0f, 0f, 0f) }
            }

            attributeRow("Trans. Range") {
                val rangeValueLabel = text("0", "range_value") {
                    lp {
                        gravity(Gravity.CENTER)
                    }
                    gravity = Gravity.CENTER
                }
                rangeValueSetter = { rangeValueLabel.text = it }
            }

            attributeRow("Node Name") {
                inputRow(12, "name_text_box") {
                    background = null
                    enter { value ->
                        MisakaNetworkClient.send(SetNodeNamePacket(wirelessNodeBlockEntity.blockPos, value))
                    }
                }
            }

            attributeRow("Password") {
                inputRow(12, "pass_text_box") {
                    background = null
                    enter { value ->
                        MisakaNetworkClient.send(SetNodePassPacket(wirelessNodeBlockEntity.blockPos, value))
                    }
                }
            }

            text(energyLabel("faces"), "face_title") {
                lp { paddingLeft(8f) }
            }
            faceUpdates.clear()
            for (pair in Direction.entries.chunked(2)) {
                row(spacing = 2f) {
                    lp { padding(8f, 0f) }
                    for (side in pair) faceButton(side)
                }
            }
        }

        buttonGroupPage.startAnimation(
            ObjectAnimator.ofFloat(
                { buttonGroupPage.alpha = it }, 0f, 1f
            ).setDuration(childDuration)
        )
        buttonGroupPage.startAnimation(
            ObjectAnimator.ofFloat(
                { buttonGroupPage.translationY = it }, 20f, 0f
            ).setDuration(duration).setInterpolator(EasingFunctions.EASE_OUT_CUBIC)
        )

        updateInfo()
    }

    private fun WidgetContainer.faceButton(side: Direction) {
        val control = button("face_${side.name}") {
            lp { size(55f, 14f) }
            background = MisakaNetworkPanelScreen.actionBackground(false)
            onClickListener = OnClickListener {
                Minecraft.getInstance().gameMode?.handleInventoryButtonClick(menu.containerId, side.ordinal)
            }
        }
        val label = control.text("") {
            lp { matchParent() }
            textSize = 7f
            gravity = Gravity.CENTER
        }
        val direction = energyLabel(side.name.lowercase())
        var lastMode: WirelessNodeBlockEntity.FaceMode? = null
        faceUpdates += {
            val mode = wirelessNodeBlockEntity.faceMode(side)
            if (mode != lastMode) {
                lastMode = mode
                label.text = direction + "  " + energyLabel(mode.name.lowercase())
            }
            control.isEnabled = menu.canEditFaces()
            control.alpha = if (control.isEnabled) 1f else 0.5f
        }
    }

    private fun updateInfo() {
        ticks++

        capacityValueSetter(wirelessNodeBlockEntity.connectedUsersCount.toString() + " / " + wirelessNodeBlockEntity.maxConnectedUsers)
        energyValueSetter(WindGenScreen.AF.format(menu.energy.stored()))
        rangeValueSetter(wirelessNodeBlockEntity.radius.toString() + "")
        updateInput()
        updateOutput()
        faceUpdates.forEach { it() }
    }

    override fun containerTick() {
        super.containerTick()
        updateInfo()
    }

    companion object {
        fun create(
            menu: WirelessNodeMenu,
            playerInventory: Inventory,
            title: Component,
            mainPos: BlockPos
        ): WirelessNodeScreen? {
            val level = Minecraft.getInstance().level ?: return null
            val entity = level.getBlockEntity(mainPos)
            if (entity !is WirelessNodeBlockEntity) {
                return null
            }
            val boundMenu = WirelessNodeMenu(
                menu.containerId,
                playerInventory,
                ContainerLevelAccess.create(level, mainPos),
                entity
            )
            return WirelessNodeScreen(boundMenu, playerInventory, title, entity)
        }
    }
}
