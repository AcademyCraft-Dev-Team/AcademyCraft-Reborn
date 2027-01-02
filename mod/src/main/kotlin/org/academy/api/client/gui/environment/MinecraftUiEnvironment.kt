package org.academy.api.client.gui.environment

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.texture.TextureSource
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Path

class MinecraftUiEnvironment : UiEnvironment {
    private val mc get() = Minecraft.getInstance()

    override val itemRenderer: UiItemRenderer = MinecraftItemRenderer()
    override val dynamicTextures = DynamicUiTextures()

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

    override fun frameDeltaTicks(): Float = mc.timer.gameTimeDeltaTicks
    override fun openResource(namespace: String, path: String): InputStream? =
        mc.resourceManager.getResource(ResourceLocation.fromNamespaceAndPath(namespace, path)).map { it.open() }.orElse(null)

    override fun loadTexture(identifier: ResourceLocation): GpuTextureView =
        dynamicTextures[identifier]?.view ?: Graphics.textureView(mc.textureManager.getTexture(identifier))

    override fun resolveTexture(identifier: ResourceLocation): ResolvedTexture {
        dynamicTextures[identifier]?.let { return it }
        val texture = mc.textureManager.getTexture(identifier)
        return ResolvedTexture(Graphics.textureView(texture), Graphics.sampler(texture))
    }

    override fun createDynamicTextureSource(identifier: ResourceLocation, bytes: ByteArray): TextureSource {
        val image = NativeImage.read(ByteArrayInputStream(bytes))
        val texture = UiImageTexture.create("academy_${identifier.namespace}_${identifier.path}", image)
        try {
            dynamicTextures.stage(identifier, ResolvedTexture(Graphics.textureView(texture), Graphics.sampler(texture)), texture)
        } catch (failure: Throwable) {
            texture.close()
            throw failure
        }
        return IdentifierTextureSource(identifier, this)
    }

    override fun clipboard(): String = mc.keyboardHandler.clipboard
    override fun setClipboard(text: String) {
        mc.keyboardHandler.clipboard = text
    }

    override fun textInputFocusChanged(focused: Boolean) {
        imBlocker?.focusChanged(focused)
    }

    private val imBlocker by lazy {
        try {
            ImBlockerFocus(Class.forName("io.github.reserveword.imblocker.common.gui.FocusContainer"))
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    private class ImBlockerFocus(type: Class<*>) {
        private val container = type.getField("MINECRAFT").get(null)
        private val preferred = type.getMethod("getPreferredState")
        private val setPreferred = type.getMethod("setPreferredState", Boolean::class.javaPrimitiveType)
        private var changed = false

        fun focusChanged(focused: Boolean) {
            try {
                if (focused) {
                    changed = preferred.invoke(container) == false
                    if (changed) setPreferred.invoke(container, true)
                } else if (changed) {
                    changed = false
                    setPreferred.invoke(container, false)
                }
            } catch (_: ReflectiveOperationException) {
                changed = false
            }
        }
    }
}
