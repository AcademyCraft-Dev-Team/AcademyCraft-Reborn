package org.academy.api.client.gui.widget

import org.academy.api.client.gui.texture.GpuTextureViewSource
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuSampler
import com.mojang.blaze3d.textures.GpuTextureView
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.ImageDrawCommand
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.LocalDrawing
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.texture.TextureSource

open class ImageWidget : AbstractWidget {
    internal override fun canReuseDrawing(drawing: LocalDrawing, backgroundKey: Long, foregroundKey: Long): Boolean {
        if (!super.canReuseDrawing(drawing, backgroundKey, foregroundKey)) return false
        val source = textureSource as? IdentifierTextureSource ?: return false
        val view = drawing.ops.singleOrNull()?.command?.textures?.singleOrNull()?.view ?: return false
        return source.isCurrent(view)
    }

    protected open val stableImage get() = javaClass == ImageWidget::class.java

    override val canRecordLocally
        get() = stableImage && textureSource is IdentifierTextureSource && background == null && foreground == null

    var textureSource: TextureSource? = null
        set(value) {
            if (field === value) return
            field?.close()
            field = value
            invalidate()
        }

    var sampler: GpuSampler? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var u0: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var v0: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var u1: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var v1: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var u2: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var v2: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var u3: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var v3: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var red: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var green: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var blue: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    constructor()

    constructor(textureView: GpuTextureView?) : this(textureView?.let { GpuTextureViewSource(it) })

    constructor(textureIdentifier: Identifier?) : this(textureIdentifier?.let { IdentifierTextureSource(it) })

    constructor(textureSource: TextureSource?) {
        this.textureSource = textureSource
    }

    private fun effectiveSampler(): GpuSampler {
        sampler?.let { return it }
        textureSource?.getPreferredSampler()?.let { return it }
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
    }

    override fun drawLocal(context: Canvas) {
        background?.draw(context, this)
        val source = textureSource ?: return
        val textureView = source.getTextureView()
        if (textureView == null || textureView.isClosed) return

        val lp = layoutParams
        val paddedWidth = width - lp.paddingLeft - lp.paddingRight
        val paddedHeight = height - lp.paddingTop - lp.paddingBottom

        if (paddedWidth <= 0 || paddedHeight <= 0) return

        val finalAlpha = context.accumulatedAlpha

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
        return setSampler(RenderSystem.getSamplerCache().getClampToEdge(mode, useMipmap))
    }

    fun setSampler(sampler: GpuSampler?): ImageWidget {
        if (this.sampler != sampler) {
            this.sampler = sampler
        }
        return this
    }

    fun setTextureSource(source: TextureSource?): ImageWidget {
        textureSource = source
        return this
    }

    fun setTexture(textureLocation: Identifier?): ImageWidget {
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
        }
        return this
    }

    fun setColor(red: Float, green: Float, blue: Float): ImageWidget {
        if (this.red != red || this.green != green || this.blue != blue) {
            this.red = red
            this.green = green
            this.blue = blue
        }
        return this
    }

    fun setColor(color: Int): ImageWidget {
        return setColor(
            ARGB.red(color) / 255.0f,
            ARGB.green(color) / 255.0f,
            ARGB.blue(color) / 255.0f
        )
    }

    fun setBrightness(value: Float): ImageWidget {
        if (red != value || green != value || blue != value) {
            red = value
            green = value
            blue = value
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
