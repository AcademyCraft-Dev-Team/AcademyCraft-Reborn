package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerLevelAccess
import org.academy.api.client.gui.animation.EasingFunctions
import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.util.infoArea
import org.academy.api.client.gui.util.infoRow
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.internal.common.world.inventory.SolarGenMenu
import org.academy.internal.common.world.level.block.entity.SolarGenBlockEntity

class SolarGenScreen private constructor(
    menu: SolarGenMenu,
    playerInventory: Inventory,
    title: Component,
    private val blockEntity: SolarGenBlockEntity
) : ContainerUiScreen<SolarGenMenu>(menu, playerInventory, title) {
    private val mainPos: BlockPos = blockEntity.blockPos
    private var stateConsumer: (SolarGenBlockEntity.State) -> Unit = {}
    override val infoPanelWidth = 128
    private var updateEnergy: () -> Unit = {}

    override fun onInit(
        pageButtons: RadioGroupWidget,
        invButton: RadioButtonWidget,
        content: FrameLayoutWidget,
        invPage: FrameLayoutWidget
    ) {
        val duration = 600L
        val childDuration = duration - 100

        invPage.image(R.textures.gui.element.ui_gen, "ui") {
            matchParent()
        }

        if (blockEntity.isGeothermal) {
            invPage.addChild("geothermal_icon", ItemStackWidget(blockEntity.blockState.block.asItem().defaultInstance).apply {
                layoutParams = FrameLayoutWidget.LayoutParams().apply {
                    size(26f, 26f)
                    gravity(Gravity.CENTER_TOP)
                    marginTop = 25f
                }
            })
        } else {
            addSolarEffect(invPage)
        }

        setupWirelessPage(pageButtons, invButton, content, invPage, mainPos, createButton(R.textures.gui.icon.icon_wireless))

        root.infoArea((leftPos + imageWidth).toFloat(), (topPos - 22).toFloat()) {
            val buffer = infoRow("BUFFER", "icon_buffer", -0xda3b01, "0 AF")
            val generation = generationRows(menu.energy, if (blockEntity.isGeothermal) "no_heat" else "no_sun")
            updateEnergy = {
                buffer.text = WindGenScreen.AF.format(menu.energy.stored())
                generation()
            }
        }
        updateEnergy()

        pageButtons.startAnimation(
            ObjectAnimator.ofFloat({ pageButtons.alpha = it }, 0f, 1f).setDuration(childDuration)
        )
        pageButtons.startAnimation(
            ObjectAnimator.ofFloat
                (
                { pageButtons.translationY = it }, 20f, 0f
            ).setDuration(duration).setInterpolator(EasingFunctions.EASE_OUT_CUBIC)
        )
    }

    private fun addSolarEffect(invPage: FrameLayoutWidget) {
        val effect = invPage.spriteSheet(
            R.textures.gui.solar_gen.icon_solar_gen_sunny,
            Orientation.VERTICAL,
            48, 96,
            48, 48,
            2,
            "effect"
        ) {
            lp {
                heightMode(SizeMode.MATCH_PARENT)
                width(48f)
                gravity(Gravity.CENTER_HORIZONTAL)
                padding(0f, 21f, 0f, 118f)
            }
            var lastTime = System.currentTimeMillis()
            setFrameUpdate {
                val time = System.currentTimeMillis()
                if (time - lastTime > 500) {
                    nextFrame()
                    lastTime = time
                }
                true
            }
        }
        stateConsumer = {
            effect.setTexture(
                when (it) {
                    SolarGenBlockEntity.State.SUNNY -> R.textures.gui.solar_gen.icon_solar_gen_sunny
                    SolarGenBlockEntity.State.RAINY -> R.textures.gui.solar_gen.icon_solar_gen_rainy
                    SolarGenBlockEntity.State.NIGHT -> R.textures.gui.solar_gen.icon_solar_gen_night
                }
            )
        }
    }

    override fun containerTick() {
        super.containerTick()
        stateConsumer(blockEntity.state)
        updateEnergy()
    }

    companion object {
        fun create(
            menu: SolarGenMenu,
            playerInventory: Inventory,
            title: Component,
            mainPos: BlockPos
        ): SolarGenScreen? {
            val level = Minecraft.getInstance().level ?: return null
            val entity = level.getBlockEntity(mainPos)
            if (entity !is SolarGenBlockEntity) {
                return null
            }
            val boundMenu = SolarGenMenu(
                menu.containerId,
                playerInventory,
                ContainerLevelAccess.create(level, mainPos),
                entity
            )
            return SolarGenScreen(boundMenu, playerInventory, title, entity)
        }
    }
}
