package org.academy.api.client.gui.text.record

import com.mojang.renderpearl.api.textures.GpuTextureView
import org.academy.api.client.gui.text.atlas.AtlasSpec
import org.academy.api.client.gui.text.device.GlyphExpander
import org.academy.api.client.gui.text.model.GlyphKind
import org.academy.api.client.gui.text.model.TextBlob

object SubRunBuilder {
    fun make(
        blob: TextBlob,
        fontSize: Float, thickness: Float,
        red: Float, green: Float, blue: Float, alpha: Float,
        contentScale: Float, deviceScale: Float, guiScale: Float,
        revealCodeUnits: Int = Int.MAX_VALUE,
        fadeViewportLeft: Float = 0f, fadeViewportWidth: Float = 0f,
        fadeLength: Float = 0f, fadeLeftStrength: Float = 0f, fadeRightStrength: Float = 0f,
        bitmapOriginX: Double = 0.0, bitmapOriginY: Double = 0.0
    ): MutableList<GlyphRunDrawCommand> {
        val deviceGlyphs = GlyphExpander.layout(
            blob, fontSize, contentScale, deviceScale, guiScale, revealCodeUnits,
            fadeViewportLeft, fadeViewportWidth, fadeLength, fadeLeftStrength, fadeRightStrength,
            bitmapOriginX, bitmapOriginY
        )

        val groups = consecutiveRuns(deviceGlyphs, { RunKey(it.kind, it.textureView) }) { g ->
            if (g.x.isFinite() && g.y.isFinite() && g.width.isFinite() && g.height.isFinite()) {
                GlyphQuad(
                    g.x, g.y, g.width, g.height, g.u0, g.v0, g.u1, g.v1,
                    red, green, blue, alpha, g.fadeLeft, g.fadeRight
                )
            } else null
        }

        val commands: MutableList<GlyphRunDrawCommand> = ArrayList(groups.size)
        for ((key, quads) in groups) {
            commands.add(
                GlyphBatchDrawCommand(
                    key.kind,
                    key.texture,
                    quads,
                    AtlasSpec.DEFAULT_PX_RANGE,
                    thickness
                )
            )
        }
        return commands
    }

    internal inline fun <T, K, V : Any> consecutiveRuns(
        items: List<T>,
        keyOf: (T) -> K,
        convert: (T) -> V?
    ): List<Pair<K, MutableList<V>>> {
        val runs = ArrayList<Pair<K, MutableList<V>>>()
        for (item in items) {
            val value = convert(item) ?: continue
            val key = keyOf(item)
            val last = runs.lastOrNull()
            if (last == null || last.first != key) runs.add(key to arrayListOf(value))
            else last.second.add(value)
        }
        return runs
    }

    private data class RunKey(val kind: GlyphKind, val texture: GpuTextureView)
}
