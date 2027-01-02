package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.ByteBufferBuilder
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.text.record.GlyphQuad
import org.academy.api.client.gui.text.record.writeGlyphInstances
import org.academy.api.client.render.Render
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class GlyphTransformTest {
    @Test
    fun `mirrored input selection and caret keep their reversed winding visible`() {
        val caret = FillRectDrawCommand(0.5f, 12f, 1f, 1f, 1f, 1f)
        assertFalse(caret.pipeline.isCull)
    }

    @Test
    fun `bitmap and MSDF instances preserve all four corners UVs and local fades`() {
        val glyph = GlyphQuad(2f, 3f, 10f, 10f, 0.1f, 0.2f, 0.7f, 0.9f, 1f, 0.5f, 0.25f, 0.8f, 0.3f, 0.6f)
        val poses = listOf(
            Matrix4f().translation(0.25f, 0.75f, 0f),
            Matrix4f().rotateZ(Math.toRadians(45.0).toFloat()),
            Matrix4f().rotateZ(Math.toRadians(90.0).toFloat()),
            Matrix4f().translate(16f, 4f, 0f).scale(-1f, 2f, 1f),
            Matrix4f().m10(0.25f).m01(-0.75f)
        )
        for (pipeline in listOf(Render.RenderPipelines.BITMAP_TEXT, Render.RenderPipelines.MSDF_TEXT)) {
            assertFalse(pipeline.isCull)
            val format = requireNotNull(pipeline.getVertexFormatBinding(1))
            assertEquals(68, format.vertexSize)
            ByteBufferBuilder(256).use { builder ->
                val writer = MeshBuilder(builder, pipeline.primitiveTopology, format)
                for (pose in poses) {
                    writeGlyphInstances(writer, pose, listOf(glyph), 0.5f)
                    checkNotNull(builder.build()).use { result ->
                        val data = result.byteBuffer()
                        assertEquals(68, data.remaining())
                        val origin = Vector3f(data.float, data.float, data.float)
                        val x = Vector3f(data.float, data.float, 0f)
                        val y = Vector3f(data.float, data.float, 0f)
                        for (u in 0..1) for (v in 0..1) {
                            val actual = Vector3f(origin).fma(u.toFloat(), x).fma(v.toFloat(), y)
                            val expected = pose.transformPosition(2f + u * 10, 3f + v * 10, 0f, Vector3f())
                            assertTrue(expected.equals(actual, 1e-5f), "$expected vs $actual")
                        }
                        assertEquals(
                            listOf(0.1f, 0.2f, 0.7f, 0.9f, 1f, 0.5f, 0.25f, 0.4f, 0.3f, 0.6f),
                            List(10) { data.float }
                        )
                    }
                }
            }
        }
    }
}
