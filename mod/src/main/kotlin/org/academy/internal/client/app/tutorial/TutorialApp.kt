package org.academy.internal.client.app.tutorial

import net.minecraft.client.Minecraft
import net.minecraft.locale.Language
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import org.academy.AcademyCraft
import org.academy.api.client.app.App
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContext
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.resources.R
import org.academy.api.common.util.L10n
import java.util.concurrent.CancellationException
import java.util.concurrent.Executor

@EventBusSubscriber(Dist.CLIENT)
object TutorialApp : App {
    override val transition = App.Transition.FADE_THROUGH
    private val opening = TutorialOpening()

    @SubscribeEvent
    fun registerNavigationTextures(event: RegisterClientReloadListenersEvent) {
        event.registerReloadListener(ResourceManagerReloadListener {
            val textures = Minecraft.getInstance().textureManager
            textures.getTexture(R.textures.gui.icon.arrow_back)
            textures.getTexture(R.textures.gui.icon.arrow_foward)
        })
    }

    internal fun prepareOpening() = opening.prepare(FontRepository.glyphExecutor)

    internal fun discardOpening() = opening.discard()

    override fun createContext(): WidgetContext = object : WidgetContext {
        private val root = opening.take() ?: createHome()

        override fun get(): Widget = root
    }

    override fun name(): String = L10n["app.academy.tutorial.name"]

    override fun icon(): ResourceLocation = R.textures.gui.app.tutorial.icon
}

private fun createHome() = TutorialUi.create { TerminalHud.INSTANCE.closeApp() }

internal class TutorialOpening {
    private class Request {
        val language = Language.getInstance()
        val generation = ShapingCache.generation

        @Volatile
        var page: Widget? = null

        fun current() = language === Language.getInstance() && generation == ShapingCache.generation
    }

    @Volatile
    private var pending: Request? = null
    private var opened = false

    fun prepare(executor: Executor) {
        if (opened || pending?.current() == true) return
        val request = Request()
        pending = request
        executor.execute {
            fun valid() = pending === request && request.current() && !Thread.currentThread().isInterrupted
            if (!valid()) return@execute
            try {
                val start = System.nanoTime()
                val page = createHome()
                if (!valid()) return@execute
                val width = R.ui.terminal_hud.unfolded_main_width
                val height = R.ui.terminal_hud.main_height
                FontRepository.prepareLayout(::valid) {
                    page.layoutParams = FrameLayoutWidget.LayoutParams(page.layoutParams)
                    page.measure(
                        MeasureSpec(MeasureSpec.Mode.EXACTLY, width),
                        MeasureSpec(MeasureSpec.Mode.EXACTLY, height)
                    )
                    page.layout(0f, 0f, width, height)
                }
                if (!valid()) return@execute
                request.page = page
                AcademyCraft.getLogger()
                    .debug("Prepared tutorial opening in {} ms", (System.nanoTime() - start) / 1_000_000)
            } catch (_: CancellationException) {
            } catch (failure: Exception) {
                AcademyCraft.getLogger().warn("Could not prepare tutorial opening", failure)
            }
        }
    }

    fun take(): Widget? {
        opened = true
        val request = pending
        discard()
        return request?.takeIf { it.current() }?.page
    }

    fun discard() {
        pending = null
    }
}
