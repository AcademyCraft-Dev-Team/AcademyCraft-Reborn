package org.academy.internal.client.gui.text.debug

import org.academy.api.client.render.gpu.Graphics
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import org.academy.api.client.render.gpu.GpuBuffer
import org.academy.AcademyCraft
import org.academy.api.client.gui.text.atlas.AtlasPage
import org.academy.api.client.gui.text.glyph.bitmap.BitmapAtlas
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

object BitmapAtlasDebugger {
    private val logger = AcademyCraft.getLogger()

    fun dumpAtlas(atlas: BitmapAtlas, outputDir: Path, fileNamePrefix: String): List<Path> {
        RenderSystem.assertOnRenderThread()
        val pages = atlas.getPages()
        val written = ArrayList<Path>(pages.size)
        for (pageIndex in pages.indices) {
            written.add(dumpPage(pages[pageIndex], pageIndex, outputDir, fileNamePrefix))
        }
        return written
    }

    private fun dumpPage(page: AtlasPage, pageIndex: Int, outputDir: Path, fileNamePrefix: String): Path {
        val size = page.size
        val bufferLength = size.toLong() * size.toLong()
        require(bufferLength <= Int.MAX_VALUE) { "Bitmap atlas page is too large to export: $bufferLength bytes" }

        val file = outputDir.resolve("$fileNamePrefix$pageIndex.png")
        val buffer = Graphics.getDevice().createBuffer(
            { "Bitmap atlas output buffer" },
            GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_MAP_READ,
            bufferLength
        )
        val encoder = Graphics.getDevice().createCommandEncoder()
        encoder.copyTextureToBuffer(page.texture, buffer, 0, {
            try {
                Files.createDirectories(outputDir)
                buffer.map(true, false).use { view ->
                    val data = view.data()
                    NativeImage(NativeImage.Format.RGBA, size, size, false).use { image ->
                        for (y in 0 until size) {
                            for (x in 0 until size) {
                                val gray = data.get(y * size + x).toInt() and 0xFF
                                image.setPixelRGBA(
                                    x, y,
                                    (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
                                )
                            }
                        }
                        image.writeToFile(file)
                    }
                }
            } catch (e: IOException) {
                logger.error("Unable to write bitmap atlas page {}", pageIndex, e)
            } finally {
                buffer.close()
            }
        }, 0)
        return file
    }
}
