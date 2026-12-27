package org.academy.api.client.gui.widget

import org.academy.api.client.render.gpu.Graphics
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FastColor.ARGB32
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.ImageDrawCommand
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.texture.TextureSource

open class ImageWidget : AbstractWidget {
    var textureSource: TextureSource? = null
        set(value) {
            if (field === value) return
            field?.close()
            field = value
            invalidate()
        }

    var sampler: GpuSampler? = null

    var u0: Float = 0f
    var v0: Float = 0f

    var u1: Float = 0f
    var v1: Float = 1f

    var u2: Float = 1f
    var v2: Float = 1f

    var u3: Float = 1f
    var v3: Float = 0f

    var red: Float = 1.0f
    var green: Float = 1.0f
    var blue: Float = 1.0f

    constructor()

    constructor(textureSource: TextureSource?) {
        this.textureSource = textureSource
    }

    private fun effectiveSampler(): GpuSampler {
        sampler?.let { return it }
        textureSource?.getPreferredSampler()?.let { return it }
        return Graphics.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
    }

    override fun renderInternal(context: Canvas) {
        background?.draw(context, this)
        val source = textureSource ?: return
        val textureView = source.getTextureView()
        if (textureView == null || textureView.isClosed) return

        val lp = layoutParams
        val paddedWidth = width - lp.paddingLeft - lp.paddingRight
        val paddedHeight = height - lp.paddingTop - lp.paddingBottom

        if (paddedWidth <= 0 || paddedHeight <= 0) return

        val finalAlpha = alpha * context.accumulatedAlpha

        context.pose().pushPose()
        run {
            context.pose().translate(lp.paddingLeft, lp.paddingTop)
            val command = generateDrawCommand(
                textureView, effectiveSampler(), paddedWidth, paddedHeight, u0, v0, u1, v1, u2, v2, u3, v3,
                red, green, blue, finalAlpha
            )
            context.submit(command)
        }
        context.pose().popPose()
        foreground?.draw(context, this)
    }

    protected open fun generateDrawCommand(
        texture: GpuTextureView, sampler: GpuSampler,
        width: Float, height: Float,
        u0: Float, v0: Float, u1: Float, v1: Float, u2: Float, v2: Float, u3: Float, v3: Float,
        red: Float, green: Float, blue: Float, alpha: Float
    ): DrawCommand {
        return ImageDrawCommand(
            texture, sampler, width, height, u0, v0, u1, v1, u2, v2, u3, v3, red, green, blue, alpha
        )
    }

    fun setSampler(mode: FilterMode, useMipmap: Boolean): ImageWidget {
        return setSampler(Graphics.getSamplerCache().getClampToEdge(mode, useMipmap))
    }

    fun setSampler(sampler: GpuSampler?): ImageWidget {
        if (this.sampler != sampler) {
            this.sampler = sampler
            invalidate()
        }
        return this
    }

    fun setTextureSource(source: TextureSource?): ImageWidget {
        textureSource = source
        return this
    }

    fun setTexture(textureLocation: ResourceLocation?): ImageWidget {
        textureSource = textureLocation?.let { IdentifierTextureSource(it) }
        return this
    }

    fun setUv(u0: Float, v0: Float, u1: Float, v1: Float): ImageWidget {
        return setUv(u0, v0, u0, v1, u1, v1, u1, v0)
    }

    fun setUv(u0: Float, v0: Float, u1: Float, v1: Float, u2: Float, v2: Float, u3: Float, v3: Float): ImageWidget {
        if (this.u0 != u0 || this.v0 != v0 || this.u1 != u1 || this.v1 != v1 ||
            this.u2 != u2 || this.v2 != v2 || this.u3 != u3 || this.v3 != v3
        ) {
            this.u0 = u0
            this.v0 = v0

            this.u1 = u1
            this.v1 = v1

            this.u2 = u2
            this.v2 = v2

            this.u3 = u3
            this.v3 = v3
            invalidate()
        }
        return this
    }

    fun setColor(red: Float, green: Float, blue: Float): ImageWidget {
        if (this.red != red || this.green != green || this.blue != blue) {
            this.red = red
            this.green = green
            this.blue = blue
            invalidate()
        }
        return this
    }

    fun setColor(color: Int): ImageWidget {
        return setColor(
            ARGB32.red(color) / 255.0f,
            ARGB32.green(color) / 255.0f,
            ARGB32.blue(color) / 255.0f
        )
    }

    fun setBrightness(value: Float): ImageWidget {
        if (red != value || green != value || blue != value) {
            red = value
            green = value
            blue = value
            invalidate()
        }
        return this
    }

    fun rotateUv(): ImageWidget {
        return setUv(
            u0 = 1f - v0, v0 = u0,
            u1 = 1f - v1, v1 = u1,
            u2 = 1f - v2, v2 = u2,
            u3 = 1f - v3, v3 = u3
        )
    }

    fun flipUvU(): ImageWidget {
        return setUv(
            u0 = u3, v0 = v0,
            u1 = u2, v1 = v1,
            u2 = u1, v2 = v2,
            u3 = u0, v3 = v3
        )
    }

    fun flipUvV(): ImageWidget {
        return setUv(
            u0 = u0, v0 = v1,
            u1 = u1, v1 = v0,
            u2 = u2, v2 = v3,
            u3 = u3, v3 = v2
        )
    }
}
