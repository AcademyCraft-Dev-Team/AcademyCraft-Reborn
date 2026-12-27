package org.academy.internal.client.app.tutorial

import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import org.academy.api.client.app.App
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContext
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.resources.R
import org.academy.api.common.util.L10n

@EventBusSubscriber(Dist.CLIENT)
object TutorialApp : App {
    @SubscribeEvent
    fun registerNavigationTextures(event: RegisterClientReloadListenersEvent) {
        event.registerReloadListener(ResourceManagerReloadListener {
            val textures = Minecraft.getInstance().textureManager
            textures.getTexture(R.textures.gui.icon.arrow_back)
            textures.getTexture(R.textures.gui.icon.arrow_foward)
        })
    }

    override fun createContext(): WidgetContext = object : WidgetContext {
        private val root = TutorialUi.create { TerminalHud.INSTANCE.closeApp() }

        override fun get(): Widget = root
    }

    override fun name(): String = L10n["app.academy.tutorial.name"]

    override fun icon(): ResourceLocation = R.textures.gui.app.tutorial.icon
}
