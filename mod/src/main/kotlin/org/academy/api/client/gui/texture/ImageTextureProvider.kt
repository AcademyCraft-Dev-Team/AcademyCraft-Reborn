package org.academy.api.client.gui.texture

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.renderer.texture.TextureContents
import net.minecraft.client.renderer.texture.TextureProvider2d
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.resources.ResourceManager

internal class ImageTextureProvider(private val bytes: ByteArray) : TextureProvider2d() {
    override fun prepareState(resourceManager: ResourceManager, identifier: Identifier): TextureContents =
        TextureContents(NativeImage.read(bytes.inputStream()), null)
}
