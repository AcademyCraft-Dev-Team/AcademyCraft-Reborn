package org.academy.api.client.gui.environment

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.renderer.texture.DynamicTexture

class UiImageTexture private constructor(pixels: NativeImage) : DynamicTexture(pixels) {
    companion object {
        @JvmStatic
        fun create(label: String, pixels: NativeImage): UiImageTexture {
            try {
                return UiImageTexture(pixels)
            } catch (failure: Throwable) {
                pixels.close()
                throw failure
            }
        }
    }
}
