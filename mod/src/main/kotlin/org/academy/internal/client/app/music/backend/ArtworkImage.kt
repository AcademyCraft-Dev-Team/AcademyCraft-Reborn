package org.academy.internal.client.app.music.backend

import javax.imageio.ImageIO
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream

internal object ArtworkImage {
    const val MAX_INPUT_BYTES = 16 * 1024 * 1024

    fun png(bytes: ByteArray, limit: Int): ByteArray {
        require(bytes.size in 1..MAX_INPUT_BYTES)
        val image = ImageIO.createImageInputStream(bytes.inputStream()).use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: error("Unsupported image")
            try {
                reader.input = input
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                require(width > 0 && height > 0 && width.toLong() * height <= 64L * 1024 * 1024)
                val step = (maxOf(width, height) / limit).coerceAtLeast(1)
                reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) })
            } finally {
                reader.dispose()
            }
        }
        val longest = maxOf(image.width, image.height)
        val scaled = if (longest <= limit) image else {
            val width = (image.width * limit / longest).coerceAtLeast(1)
            val height = (image.height * limit / longest).coerceAtLeast(1)
            BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).also {
                val graphics = it.createGraphics()
                try {
                    graphics.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC
                    )
                    graphics.drawImage(image, 0, 0, width, height, null)
                } finally {
                    graphics.dispose()
                }
            }
        }
        return ByteArrayOutputStream().use { output ->
            check(ImageIO.write(scaled, "png", output))
            output.toByteArray()
        }
    }
}
