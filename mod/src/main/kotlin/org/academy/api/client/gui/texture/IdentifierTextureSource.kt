package org.academy.api.client.gui.texture

import net.minecraft.resources.ResourceLocation
import org.academy.AcademyCraft
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView

class IdentifierTextureSource(
    val identifier: ResourceLocation,
    private val environment: UiEnvironment? = null
) : TextureSource {
    private var cachedEnvironment: UiEnvironment? = null
    private var cachedView: GpuTextureView? = null

    internal fun isCurrent(view: GpuTextureView): Boolean {
        val current = UiEnvironment.get()
        if (environment != null && environment !== current) return false
        val binding = current.dynamicTextures[identifier]
        return if (binding != null) binding.view === view else cachedEnvironment === current && cachedView === view
    }

    override fun getTextureView(): GpuTextureView? {
        val current = UiEnvironment.get()
        if (environment != null && environment !== current) return null
        current.dynamicTextures[identifier]?.let { return it.view }
        if (cachedEnvironment === current) cachedView?.let { if (!it.isClosed) return it }
        return try {
            current.loadTexture(identifier).also {
                cachedEnvironment = current
                cachedView = it
            }
        } catch (e: Exception) {
            cachedView = null
            logger.error("Failed to resolve texture view for {}", identifier, e)
            null
        }
    }

    override fun getPreferredSampler(): GpuSampler? = null

    override fun toString(): String = "IdentifierTextureSource($identifier)"

    companion object {
        private val logger = AcademyCraft.getLogger()
    }
}
