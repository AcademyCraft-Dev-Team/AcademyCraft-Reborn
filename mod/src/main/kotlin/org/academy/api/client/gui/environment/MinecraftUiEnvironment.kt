package org.academy.api.client.gui.environment

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.Minecraft
import net.minecraft.resources.Identifier
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.texture.ImageTextureProvider
import org.academy.api.client.gui.texture.TextureSource
import java.io.InputStream
import java.nio.file.Path

class MinecraftUiEnvironment : UiEnvironment {
    private val mc get() = Minecraft.getInstance()

    override val guiScaledWidth: Int get() = mc.window.guiScaledWidth
    override val guiScaledHeight: Int get() = mc.window.guiScaledHeight
    override val guiScale: Float get() = mc.window.guiScale.toFloat()
    override val physicalWidth: Int get() = mc.window.width
    override val physicalHeight: Int get() = mc.window.height
    override val gameDirectory: Path get() = mc.gameDirectory.toPath()
    override fun runOnMainThread(task: Runnable) = mc.execute(task)

    override fun runOnRenderThread(task: Runnable) = mc.execute(task)

    override fun isOnMainThread(): Boolean = mc.isSameThread
    override fun isOnRenderThread(): Boolean = RenderSystem.isOnRenderThread()

    override fun frameDeltaTicks(): Float = mc.deltaTracker.gameTimeDeltaTicks
    override fun openResource(namespace: String, path: String): InputStream? =
        mc.resourceManager.getResource(Identifier.fromNamespaceAndPath(namespace, path)).map { it.open() }.orElse(null)

    override fun loadTexture(identifier: Identifier): GpuTextureView =
        mc.textureManager.getTexture(identifier).textureView()

    override fun resolveTexture(identifier: Identifier): ResolvedTexture? {
        val texture = mc.textureManager.getTexture(identifier)
        return ResolvedTexture(texture.textureView(), texture.sampler())
    }

    override fun createDynamicTextureSource(identifier: Identifier, bytes: ByteArray): TextureSource {
        mc.textureManager.registerProvider(identifier, ImageTextureProvider(bytes))
        return IdentifierTextureSource(identifier, this)
    }

    override fun clipboard(): String = mc.keyboardHandler.clipboard
    override fun setClipboard(text: String) {
        mc.keyboardHandler.clipboard = text
    }

    override fun textInputFocusChanged(focused: Boolean) {
        mc.textInputManager().onTextInputFocusChange(this, focused)
    }
}
