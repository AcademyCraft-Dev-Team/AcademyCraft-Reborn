package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.inventory.SlotGroup
import net.minecraft.client.gui.components.inventory.SlotWidget
import net.minecraft.client.InputType
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.EntityEquipment
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.RenderHudEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.screen.ScreenDispatcher
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.vanilla.WorldCompositeEvent
import org.academy.internal.client.gui.screen.RecordingNodeScreen
import org.academy.internal.common.world.level.block.Blocks
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity
import org.joml.Vector2f
import org.joml.Vector4f
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

class InventoryClientSmoke {
    private enum class Step(val scale: Float, val dy: Int, val center: Int) {
        FULL(1f, 0, 92), HALF(0.5f, 0, 35), DOWN(1f, 20, 112), BOTH(0.5f, 20, 55),
        MACHINE(1f, 0, -3), ZERO(0f, 0, 92), HIDDEN(1f, 0, 92), RETURN(1f, 20, 112);

        val visible get() = this != ZERO && this != HIDDEN
    }

    private data class Click(val slot: Int, val button: Int, val input: ContainerInput)
    private data class Item(val x: Float, val y: Float, val sx: Float, val sy: Float)
    private data class Sample(
        val frame: Long,
        val step: Step,
        val hover: Int?,
        val items: List<Item>,
        val actions: List<Click>
    )

    @Suppress("CONFLICTING_INHERITED_JVM_DECLARATIONS")
    private class Scene(inventory: Inventory, pos: BlockPos) : RecordingNodeScreen(
        inventory, WirelessNodeBlockEntity(pos, Blocks.WIRELESS_NODE.get().defaultBlockState())
    ) {
        private val main get() = root.children.getValue("main") as WidgetContainer
        private val buttons get() = main.children.getValue("button_group_page") as WidgetContainer
        private val page get() = (main.children.getValue("content") as WidgetContainer).children.getValue("page_inv")
        private val actions = mutableListOf<Click>()
        var step = Step.FULL
            private set
        val pointerX get() = leftPos + if (step == Step.MACHINE) 52 else 16
        val pointerY get() = topPos + step.center

        override fun recordClick(slotId: Int, buttonNum: Int, containerInput: ContainerInput) {
            actions.add(Click(slotId, buttonNum, containerInput))
        }

        override fun extractRenderState(graphics: GuiGraphicsExtractor) {
            val state = minecraft.gameRenderer.gameRenderState().guiRenderState
            super.extractRenderState(GuiGraphicsExtractor(minecraft, state, pointerX, pointerY))
        }

        private var input: MouseButtonEvent? = null

        override fun getHoveredSlot(): SlotWidget? {
            val x = input?.x() ?: pointerX.toDouble()
            val y = input?.y() ?: pointerY.toDouble()
            return children().filterIsInstance<SlotGroup>().flatMap { it.children() }.firstOrNull { it.isMouseOver(x, y) }
        }

        override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean =
            withInput(e) { super.mouseClicked(e, isDoubleClick) }

        override fun mouseReleased(e: MouseButtonEvent): Boolean = withInput(e) { super.mouseReleased(e) }

        override fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean =
            withInput(e) { super.mouseDragged(e, mouseX, mouseY) }

        private inline fun withInput(event: MouseButtonEvent, handle: () -> Boolean): Boolean {
            input = event
            return try {
                handle()
            } finally {
                input = null
            }
        }

        private fun event(x: Int, y: Int) = MouseButtonEvent(
            (leftPos + x).toDouble(), (topPos + y).toDouble(), MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)
        )

        private fun switchPage(wireless: Boolean) {
            val button = event(-8, if (wireless) 2 else -14)
            check(mouseClicked(button, false)) { "Page press $wireless" }
            check(isHandleContainer != wireless && isRenderInventory != wireless && withInput(button) { hoveredSlot == null })
            val slot = event(16, 112)
            mouseDragged(slot, 24.0, 126.0)
            mouseReleased(slot)
            check(actions.isEmpty()) { "Page switch: $actions" }
        }

        fun prepare(next: Step) {
            step = next
            minecraft.lastInputType = InputType.MOUSE
            main.cancelAnimations()
            main.alpha = 1f
            main.revealY = 1f
            buttons.cancelAnimations()
            buttons.translationY = 0f
            buttons.alpha = 1f
            menu.carried = ItemStack(Items.REDSTONE)
            if (step == Step.HIDDEN) switchPage(true)
            if (step == Step.RETURN) switchPage(false)
            page.cancelAnimations()
            page.alpha = 1f
            page.scaleY = step.scale
            page.translationY = step.dy.toFloat()
            menu.getSlot(2).set(ItemStack(Items.IRON_INGOT))
        }

        fun checkInput(): List<Click> {
            val first = event(16, step.center)
            val second = event(34, step.center)
            menu.carried = ItemStack.EMPTY
            menu.getSlot(2).set(ItemStack.EMPTY)
            val click = if (step == Step.MACHINE) event(52, -3) else first
            mouseClicked(click, false)
            mouseReleased(click)
            if (!step.visible) {
                check(actions.isEmpty()) { "$step: $actions" }
                return emptyList()
            }
            val id = if (step == Step.MACHINE) 0 else 2
            check(actions == listOf(Click(id, 0, ContainerInput.PICKUP))) { "$step: $actions" }
            check(!hasClickedOutside(click.x(), click.y()))
            val pickup = actions.single()
            actions.clear()
            if (step == Step.MACHINE) return listOf(pickup)
            menu.carried = ItemStack(Items.REDSTONE, 8)
            fun drag() {
                check(mouseClicked(first, false))
                check(mouseDragged(first, 0.0, 0.0))
                check(mouseDragged(second, 18.0, 0.0))
            }
            drag()
            mouseReleased(second)
            mouseReleased(second)
            check(actions.size == 4 && actions.all { it.input == ContainerInput.QUICK_CRAFT } &&
                    actions.first().slot == -999 && actions.last().slot == -999 &&
                    actions.map { it.button } == listOf(0, 1, 1, 2) &&
                    actions.subList(1, 3).map { it.slot }.toSet() == setOf(2, 3)) { "$step drag: $actions" }
            val result = listOf(pickup) + actions
            actions.clear()
            drag()
            cancelScreenPointer()
            mouseReleased(second)
            drag()
            isRenderInventory = false
            mouseReleased(second)
            isRenderInventory = true
            check(actions.isEmpty() && !isQuickCrafting() && quickCraftSlots.isEmpty()) { "$step cancelled: $actions" }
            return result
        }
    }

    private val mc = Minecraft.getInstance()
    private val snapshot by lazy { createUiSnapshot() }
    private lateinit var scene: Scene
    private var loading = false
    private var ticks = 0
    private var warmup = 0
    private val samples = mutableListOf<Sample>()
    private val captures = mutableMapOf<Step, IntArray>()
    private val extracted = mutableListOf<Item>()

    @SubscribeEvent
    fun tick(@Suppress("unused") event: ClientTickEvent.Post) {
        check(++ticks < 3600) { "Inventory timeout: ${mc.gui.screen()}" }
        if (!loading) loading = mc.startSmokeWorld("inventory")
    }

    @SubscribeEvent
    fun hideHud(event: RenderHudEvent.Pre) {
        if (::scene.isInitialized) event.isCanceled = true
    }

    @SubscribeEvent
    fun beforeRender(@Suppress("unused") event: RenderFrameEvent.Pre) {
        if (!::scene.isInitialized || samples.size == Step.entries.size) return
        extracted.clear()
        mc.gameRenderer.gameRenderState().guiRenderState.forEachItem { item ->
            val pose = item.pose()
            val center = pose.transformPosition(item.x() + 8f, item.y() + 8f, Vector2f())
            extracted.add(Item(center.x - scene.leftPos, center.y - scene.topPos, pose.m00(), pose.m11()))
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun beforeSampling(@Suppress("unused") event: WorldCompositeEvent) {
        if (!::scene.isInitialized) return
        val stats = checkNotNull(ScreenDispatcher.accounting(scene))
        check(stats.published == stats.consumed + 1 && stats.outstanding == 1) { "Before sampling: $stats" }
        val color = checkNotNull(mc.gameRenderer.mainRenderTarget().colorTexture)
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(color, Vector4f(0f))
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!::scene.isInitialized) {
            val player = mc.player ?: return
            if (!loading || mc.gui.screen() != null || mc.gui.overlay() != null || ++warmup < 60) return
            check(mc.window.guiScale == 2)
            scene = Scene(Inventory(player, EntityEquipment()), player.blockPosition())
            mc.gui.setScreen(scene)
        } else {
            check(mc.gui.screen() === scene)
            val stats = checkNotNull(ScreenDispatcher.accounting(scene))
            check(stats.published == stats.consumed && stats.outstanding == 0) { "After sampling: $stats" }
            if (samples.size == Step.entries.size) {
                if (captures.size != samples.size) return
                Files.newBufferedWriter(Path.of("inventory.json")).use { Gson().toJson(samples, it) }
                verifyPixels()
                AcademyCraft.getLogger().info("UI_INVENTORY_SMOKE_PASSED readbacks={}", captures.size)
                UiContext.retire(snapshot::destroyBuffers)
                NeoForge.EVENT_BUS.unregister(this)
                mc.stop()
                return
            }
            val step = scene.step
            val hover = scene.rawHoveredSlot?.index
            val expected = when {
                !step.visible -> null
                step == Step.MACHINE -> 0
                else -> 2
            }
            check(hover == expected && extracted.size == if (step.visible) 2 else 0) { "$step hover=$hover $extracted" }
            if (step.visible) {
                val slot = extracted.single { it.sx < 1f }
                val hand = extracted.single { it.sx == 1f }
                val y = if (step == Step.MACHINE) 92 else step.center
                check(
                    abs(slot.x - 16) < 0.001f && abs(slot.y - y) < 0.001f &&
                            abs(slot.sx - 2f / 3) < 0.001f && abs(slot.sy - step.scale * 2 / 3) < 0.001f
                ) { "$step $slot" }
                check(
                    hand == Item(
                        if (step == Step.MACHINE) 52f else 16f,
                        step.center.toFloat(),
                        1f,
                        1f
                    )
                ) { "$step $hand" }
            }
            snapshot.readMainSnapshot(mc.window.width, mc.window.height) { image ->
                image.writeToFile(Path.of("$step.png"))
                captures[step] = image.pixels
            }
            samples.add(Sample(UiFrame.currentFrameId, step, hover, extracted.toList(), scene.checkInput()))
        }
        Step.entries.getOrNull(samples.size)?.let(scene::prepare)
    }

    private fun verifyPixels() {
        for (step in Step.entries.filter { it.visible }) {
            val pixels = captures.getValue(step)
            val cx = (scene.leftPos + if (step == Step.MACHINE) 52 else 16) * 2
            val cy = (scene.topPos + step.center) * 2
            var red = 0
            for (y in cy - 16 until cy + 16) for (x in cx - 16 until cx + 16) {
                val pixel = pixels[y * mc.window.width + x]
                if ((pixel shr 16 and 255) > (pixel shr 8 and 255) + 40) red++
            }
            check(red >= 100) { "$step redstone coverage $red" }
        }
    }
}
