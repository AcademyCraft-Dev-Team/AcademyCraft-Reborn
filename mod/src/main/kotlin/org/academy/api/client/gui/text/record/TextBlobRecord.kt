package org.academy.api.client.gui.text.record

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.ExpandableDrawCommand
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.VertexWriter
import org.academy.api.client.gui.text.atlas.AtlasManager
import org.academy.api.client.gui.text.atlas.AtlasPage
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.gui.text.device.GlyphExpander
import org.academy.api.client.gui.text.glyph.RasterPathPolicy
import org.academy.api.client.gui.text.model.TextShapingOptions
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.render.Render
import kotlin.math.floor

class TextBlobRecord : DrawCommand(
    Render.RenderPipelines.BITMAP_TEXT,
    emptyList(),
    emptyList()
), ExpandableDrawCommand {
    var text: String = ""
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var fontSize: Float = 0f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }

    var shapingOptions: TextShapingOptions = TextShapingOptions.DEFAULT
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }

    var thickness: Float = 0f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var red: Float = 1f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var green: Float = 1f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var blue: Float = 1f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var alpha: Float = 1f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }

    var contentScale: Float = 1f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var revealCodeUnits: Int = Int.MAX_VALUE
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }

    var fadeViewportLeft: Float = 0f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var fadeViewportWidth: Float = 0f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var fadeLength: Float = 0f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var fadeLeftStrength: Float = 0f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }
    var fadeRightStrength: Float = 0f
        set(value) {
            if (field != value) {
                field = value; cache = null
            }
        }

    private var cache: List<DrawCommand>? = null
    private var cachedGuiScale = -1f
    private var cachedDeviceScale = -1f
    private var cachedHasBitmap = false
    private var cachedBitmapOriginX = 0.0
    private var cachedBitmapOriginY = 0.0
    private var cachedVersion = -1L
    private var cachedGeneration = -1L
    private var cachedAtlas = -1L

    override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) {
    }

    override fun expand(pose: PoseStack.Pose, alphaMul: Float, guiScale: Float): List<DrawCommand> {
        UiSampleWindow.count("textExpandRequests", 1)
        val matrix = pose.pose()
        val generation = ShapingCache.generation
        val deviceScale = contentScale * Canvas.maxScale(matrix)
        val rasterPx = GlyphExpander.rasterSize(fontSize, deviceScale, guiScale)
        val version = if (rasterPx > RasterPathPolicy.BITMAP_PX_THRESHOLD) GlyphSignal.version else 0L
        val uniformAxisAligned = matrix.m00() > 0f && matrix.m00() == matrix.m11() &&
                matrix.m01() == 0f && matrix.m10() == 0f
        val bitmapOriginX = if (uniformAxisAligned) pixelFraction(matrix.m30(), guiScale) else 0.0
        val bitmapOriginY = if (uniformAxisAligned) pixelFraction(matrix.m31(), guiScale) else 0.0

        val cached = cache
        when {
            cached == null -> UiSampleWindow.count("textExpandCold", 1)
            generation != cachedGeneration || cachedAtlas != AtlasManager.generation -> UiSampleWindow.count(
                "textExpandFontChanged",
                1
            )

            guiScale != cachedGuiScale || deviceScale != cachedDeviceScale -> UiSampleWindow.count(
                "textExpandScaleChanged",
                1
            )

            cachedHasBitmap && (bitmapOriginX != cachedBitmapOriginX || bitmapOriginY != cachedBitmapOriginY) ->
                UiSampleWindow.count("textExpandPhaseChanged", 1)

            version != cachedVersion -> UiSampleWindow.count("textExpandGlyphChanged", 1)
            else -> {
                UiSampleWindow.count("textExpandHits", 1)
                cached.forEach { draw -> draw.textures.forEach { AtlasPage.touch(it.view) } }
                return cached
            }
        }

        val shaped = ShapingCache.blob(text, fontSize, shapingOptions)

        val generated = UiSampleWindow.timed(UiSampleWindow.Detail.GLYPHS) {
            SubRunBuilder.make(
                shaped, fontSize, thickness, red, green, blue, alpha,
                contentScale, deviceScale, guiScale,
                revealCodeUnits,
                fadeViewportLeft, fadeViewportWidth, fadeLength, fadeLeftStrength, fadeRightStrength,
                bitmapOriginX, bitmapOriginY
            )
        }
        cache = generated
        cachedGuiScale = guiScale
        cachedDeviceScale = deviceScale
        cachedHasBitmap = generated.any { it.pipeline == Render.RenderPipelines.BITMAP_TEXT }
        cachedBitmapOriginX = bitmapOriginX
        cachedBitmapOriginY = bitmapOriginY
        cachedVersion = version
        cachedGeneration = generation
        cachedAtlas = AtlasManager.generation
        return generated
    }

    private fun pixelFraction(value: Float, guiScale: Float): Double {
        val pixels = value.toDouble() * guiScale
        return pixels - floor(pixels)
    }
}
