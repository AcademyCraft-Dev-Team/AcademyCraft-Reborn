package org.academy.api.client.gui.environment

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.texture.TextureSource
import org.academy.api.client.gui.unit.Density
import org.academy.api.client.render.gpu.GpuTextureView
import java.io.InputStream
import java.nio.file.Path

interface UiEnvironment {
    val dynamicTextures: DynamicUiTextures

    val itemRenderer: UiItemRenderer? get() = null

    val guiScaledWidth: Int

    val guiScaledHeight: Int

    val guiScale: Float

    val density: Density get() = Density(guiScale)

    val physicalWidth: Int

    val physicalHeight: Int

    val gameDirectory: Path

    fun runOnMainThread(task: Runnable)

    fun runOnRenderThread(task: Runnable)

    fun isOnMainThread(): Boolean

    fun isOnRenderThread(): Boolean

    fun frameDeltaTicks(): Float

    fun openResource(namespace: String, path: String): InputStream?

    fun loadTexture(identifier: ResourceLocation): GpuTextureView

    /**
     * 解析 [identifier] 对应的可绑定贴图（视图 + 采样器）。
     * 游戏环境走 `TextureManager`，桌面编辑器走自带加载器。找不到时返回 null。
     */
    fun resolveTexture(identifier: ResourceLocation): ResolvedTexture?

    fun createDynamicTextureSource(identifier: ResourceLocation, bytes: ByteArray): TextureSource

    fun clipboard(): String = ""

    fun setClipboard(text: String) {
    }

    fun textInputFocusChanged(focused: Boolean) {
    }

    companion object {
        @Volatile
        private var delegate: UiEnvironment = MinecraftUiEnvironment()

        @JvmStatic
        fun get(): UiEnvironment = delegate

        private var bound = false

        @JvmStatic
        fun set(environment: UiEnvironment) = synchronized(this) {
            check(!bound || delegate === environment) { "The UI device is already bound to another environment" }
            delegate = environment
        }

        @Synchronized
        internal fun bind(environment: UiEnvironment): AutoCloseable {
            check(!bound) { "The UI device already has an owner" }
            val previous = delegate
            bound = true
            delegate = environment
            var released = false
            return AutoCloseable {
                synchronized(this) {
                    if (!released) {
                        released = true
                        delegate = previous
                        bound = false
                    }
                }
            }
        }
    }
}
