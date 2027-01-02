package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.util.WirelessPanelUtil
import org.academy.api.client.gui.util.attributeRow
import org.academy.api.client.gui.util.infoArea
import org.academy.api.client.gui.util.infoRow
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.api.client.util.AnimationUtil
import org.academy.internal.common.world.inventory.EnergyLaserTowerMenu
import org.academy.internal.common.world.level.block.entity.EnergyLaserTowerBlockEntity

class EnergyLaserTowerScreen private constructor(
    menu: EnergyLaserTowerMenu,
    playerInventory: Inventory,
    title: Component,
    private val blockEntity: EnergyLaserTowerBlockEntity
) : ContainerUiScreen<EnergyLaserTowerMenu>(menu, playerInventory, title) {
    private val mainPos: BlockPos = blockEntity.blockPos
    private lateinit var energyValueLabel: TextWidget
    private lateinit var statusValueLabel: TextWidget
    private lateinit var feedValueLabel: TextWidget
    private var assetPage: DeviceAssetPage? = null

    override fun onInit(
        buttonGroupPage: RadioGroupWidget,
        buttonInv: RadioButtonWidget,
        content: FrameLayoutWidget,
        pageInv: FrameLayoutWidget
    ) {
        val duration = 600L
        val childDuration = duration - 100

        pageInv.text(Component.translatable("gui.academy.energy_laser_tower.hint").string, "hint") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                heightMode(SizeMode.WRAP_CONTENT)
                gravity(Gravity.TOP)
                margin(8f, 8f, 8f, 0f)
            }

            gravity = Gravity.TOP
            textSize = 8f * (0.75f)
            alpha = 0.78f
        }

        val pageWireless = content.add("page_wireless", WirelessPanelUtil.create(mainPos, true)) {
            visibility = Widget.Visibility.GONE
            isEnabled = false
        }

        buttonGroupPage.add("wireless", createButtonPage(R.textures.gui.icon.icon_wireless)) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(MisakaMachineUi.RAIL_BUTTON_HEIGHT)
            }
        }

        val asset = DeviceAssetPage.attach(
            pageButtons = buttonGroupPage,
            invButton = buttonInv,
            content = content,
            devicePos = mainPos,
            isOwner = { viewerOwnsTower() },
            createRailButton = { createButtonPage(R.textures.gui.icon.icon_settings) }
        )
        assetPage = asset

        buttonGroupPage.onSelectionChanged = {
            when (it.name) {
                "inv" -> {
                    AnimationUtil.hide(pageWireless)
                    asset.hide()
                    AnimationUtil.show(pageInv)
                    isHandleContainer = true
                    isRenderInventory = true
                }

                "wireless" -> {
                    AnimationUtil.hide(pageInv)
                    asset.hide()
                    AnimationUtil.show(pageWireless)
                    isHandleContainer = false
                    isRenderInventory = false
                }

                "asset" -> {
                    AnimationUtil.hide(pageInv)
                    AnimationUtil.hide(pageWireless)
                    asset.show()
                    isHandleContainer = false
                    isRenderInventory = false
                }
            }
        }
        buttonGroupPage.selectButton(buttonInv)
        MisakaMachineUi.playOpenReveal(buttonGroupPage, 1f, duration, childDuration)

        root.infoArea((leftPos + imageWidth).toFloat(), (topPos - 22).toFloat()) {
            energyValueLabel = infoRow("ENERGY", "icon_energy", -0xda3b01, "0 AF", name = "energy_layout")

            text("Information", "label_info") {
                lp {
                    sizeMode(SizeMode.WRAP_CONTENT)
                    paddingLeft(6.5f)
                }

                textSize = 8f * 0.75f
            }

            attributeRow("Status", "status_layout") {
                statusValueLabel = valueLabel()
            }

            attributeRow("Feed", "feed_layout") {
                feedValueLabel = valueLabel()
            }
        }
    }

    private fun WidgetContainer.valueLabel() = text("", "value") {
        lp {
            gravity(Gravity.CENTER_RIGHT)
            sizeMode(SizeMode.WRAP_CONTENT)
        }
    }

    override fun containerTick() {
        super.containerTick()
        assetPage?.tick(viewerOwnsTower())
        energyValueLabel.text = "${blockEntity.energyStored} / ${blockEntity.maxEnergyStorage} AF"
        statusValueLabel.text = when {
            !blockEntity.hasClearSky() -> Component.translatable("gui.academy.energy_laser_tower.status_blocked").string
            blockEntity.connectedNodePosition == null -> Component.translatable("gui.academy.energy_laser_tower.status_unlinked").string
            blockEntity.energyStored <= 0 -> Component.translatable("gui.academy.energy_laser_tower.status_nopower").string
            else -> Component.translatable("gui.academy.energy_laser_tower.status_ok").string
        }
        feedValueLabel.text = Component.translatable(
            when {
                blockEntity.isStrikeAiming -> "gui.academy.energy_laser_tower.feed_strike"
                blockEntity.isOrbiting && blockEntity.isOrbitHyper -> "gui.academy.energy_laser_tower.feed_hyper"
                blockEntity.isOrbiting -> "gui.academy.energy_laser_tower.feed_orbit"
                blockEntity.isBeamActive -> "gui.academy.energy_laser_tower.feed_beam"
                else -> "gui.academy.energy_laser_tower.feed_idle"
            }
        ).string
    }

    private fun viewerOwnsTower(): Boolean {
        val player = Minecraft.getInstance().player
        return menu.viewerIsOwner() || (player != null && blockEntity.isOwner(player))
    }

    companion object {
        fun create(
            menu: EnergyLaserTowerMenu,
            playerInventory: Inventory,
            title: Component,
            mainPos: BlockPos
        ): EnergyLaserTowerScreen? {
            val entity = Minecraft.getInstance().level?.getBlockEntity(mainPos)
            return if (entity is EnergyLaserTowerBlockEntity) {
                EnergyLaserTowerScreen(menu, playerInventory, title, entity)
            } else {
                null
            }
        }
    }
}
