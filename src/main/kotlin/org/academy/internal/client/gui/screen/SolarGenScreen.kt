package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.image
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.spriteSheet
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.ContainerUiScreen
import org.academy.api.client.gui.util.infoArea
import org.academy.api.client.gui.util.infoRow
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.ItemStackWidget
import org.academy.api.client.gui.widget.RadioButtonWidget
import org.academy.api.client.gui.widget.RadioGroupWidget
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
        buttonGroupPage: RadioGroupWidget,
        buttonInv: RadioButtonWidget,
        content: FrameLayoutWidget,
        pageInv: FrameLayoutWidget
    ) {
        pageInv.apply {
            image(R.textures.gui.element.ui_gen, "ui") {
                lp {
                    matchParent()
                }
            }

            if (blockEntity.isGeothermal) {
                add("geothermal_icon", ItemStackWidget(blockEntity.blockState.block.asItem().defaultInstance).apply {
                    lp {
                        size(26f, 26f)
                        gravity(Gravity.CENTER_TOP)
                        marginTop = 25f
                    }
                })
            } else {
                addSolarEffect()
            }
        }

        setupWirelessPage(
            buttonGroupPage, buttonInv, content, pageInv, mainPos,
            createButtonPage(R.textures.gui.icon.icon_wireless)
        )

        root.infoArea((leftPos + imageWidth).toFloat(), (topPos - 22).toFloat()) {
            val buffer = infoRow("BUFFER", "icon_buffer", -0xda3b01, "0 AF")
            val generation = generationRows(menu.energy, if (blockEntity.isGeothermal) "no_heat" else "no_sun")
            updateEnergy = {
                buffer.text = WindGenScreen.AF.format(menu.energy.stored())
                generation()
            }
        }

        updateEnergy()

        buttonGroupPage.animatePageButtons()
    }

    private fun FrameLayoutWidget.addSolarEffect() {
        val effect = spriteSheet(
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
            return SolarGenScreen(menu, playerInventory, title, entity)
        }
    }
}
