package org.academy.internal.client.validation

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.chunk.ChunkSectionLayer
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.render.graph.model.GraphNode
import org.academy.api.client.render.post.PostEffect
import org.academy.api.client.render.vfxgraph.block.BlockGeometryBuffer
import org.academy.api.client.render.vfxgraph.block.BlockGeometryFrame
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer
import org.academy.api.client.render.vfxgraph.render.GraphCamera
import org.academy.api.client.render.vfxgraph.render.RenderSpec
import org.academy.api.client.render.vfxgraph.render.VfxGraphRenderer
import org.academy.api.client.render.vfxgraph.render.WorldTransform
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import org.joml.Vector4f
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Path

class VfxClientSmoke {
    private lateinit var renderer: VfxGraphRenderer
    private lateinit var target: TextureTarget
    private var frames = 0
    private var reads = 0
    private val size = 128
    private val cases = listOf(
        "ring", "two-rings", "ribbon", "rotated", "glow", "line", "mesh", "arcs",
        "particles-reference", "particles", "depth"
    )
    private val particleImages = mutableListOf<IntArray>()

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        val mc = Minecraft.getInstance()
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        check(++frames < 300) { "VFX readback timeout at $reads" }
        if (frames == 1) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/vfx"))
            renderer = VfxGraphRenderer()
            target = TextureTarget("VFX smoke", size, size, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT)
        }
        if (reads == cases.size) {
            renderer.close()
            target.destroyBuffers()
            AcademyCraft.getLogger().info("VFX_SMOKE_PASSED reads={}", reads)
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
        } else if (frames <= cases.size) {
            draw(cases[frames - 1])
        }
    }

    private fun draw(name: String) {
        renderer.beginFrame()
        val encoder = RenderSystem.getDevice().createCommandEncoder()
        encoder.clearColorTexture(checkNotNull(target.colorTexture), Vector4f())
        encoder.clearDepthTexture(checkNotNull(target.depthTexture), 0.0)
        val color = checkNotNull(target.colorTextureView)
        val view = Matrix4f()
        if (name == "rotated") view.rotateZ(1.5707964f)
        val camera = GraphCamera(Vector3f(4f, 5f, 6f), view, Matrix4f().ortho(-1f, 1f, -1f, 1f, 10f, 0.1f, true))
        val transform = WorldTransform(camera.position(), Quaternionf(), 1f)
        val particles = ParticleBuffer()
        val index = particles.spawn()
        particles.setPosition(index, 0f, 0f, -2f)
        particles.setSize(index, 0.5f)
        particles.setColor(index, 1f, 1f, 1f, 0.75f)
        if (name == "ring" || name == "two-rings") {
            encoder.clearColorTexture(checkNotNull(PostEffect.MAIN_SCENE.colorTexture), Vector4f(1f))
            val ring = output("distortion_ring", "translucent")
            if (name == "two-rings") {
                particles.setPosition(index, -0.5f, 0f, -2f)
                particles.setSize(index, 0.8f)
                val other = particles.spawn()
                particles.setPosition(other, 0.5f, 0f, -2f)
                particles.setSize(other, 0.8f)
            } else particles.setSize(index, 1.5f)
            renderer.renderDistortionRings(color, particles, ring, RenderSpec.DistortionRing.DEFAULT, transform, camera)
        } else if (name == "depth") {
            drawDepthChanges(camera, particles, transform)
        } else if (name.startsWith("particles")) {
            val specs = listOf(RenderSpec.DEFAULT)
            fun drawParticles(active: VfxGraphRenderer) {
                repeat(24) { i ->
                    if (i == 12) camera.viewRotation().rotateZ(0.3f)
                    particles.setPosition(index, (i % 6 - 2.5f) * 0.25f, (i / 6 - 1.5f) * 0.35f, -2f)
                    particles.setColor(index, (i % 3) * 0.5f, i / 24f, 1f, 0.65f)
                    active.render(color, target.depthTextureView, particles, camera, false, specs, transform)
                }
            }

            val batched = name == "particles"
            if (batched) VfxGraphRenderer.Batch { renderer }.use { drawParticles(it.renderer()) }
            else drawParticles(renderer)
            val work = renderer.frameWork()
            AcademyCraft.getLogger().info("VFX {} work {}", name, work)
            check(work.depthCopies == (if (batched) 1 else 24))
            check(work.cameraUploads == (if (batched) 2 else 24))
        } else if (name == "arcs") {
            val curves = listOf(-0.5f, 0.5f).map { x ->
                CurveBuffer().apply {
                    add().apply {
                        setLifetime(1f)
                        setColor(1f, 1f, 1f, 1f)
                        addPoint(x, -0.7f, -2f, 0.05f, 0f)
                        addPoint(x, 0.7f, -2f, 0.05f, 0f)
                    }
                }
            }
            val specs = listOf(output("quad", "translucent"), output("arc", "glow"))
            for (bloom in listOf(false, true)) {
                if (bloom) encoder.clearColorTexture(checkNotNull(target.colorTexture), Vector4f())
                VfxGraphRenderer.Batch { renderer }.use { batch ->
                    val active = batch.renderer()
                    for (curve in curves) {
                        active.setArcBuffer(curve)
                        active.render(color, target.depthTextureView, particles, camera, false, specs, transform, bloom)
                    }
                }
            }
            renderer.clearGeometry()
            val work = renderer.frameWork()
            AcademyCraft.getLogger().info("VFX arc work {}", work)
            check(work.arcBuilds == 2 && work.arcReuses == 2 && work.depthCopies == 1 && work.arcBytes > 0)
            check(work.cameraUploads == 2)
        } else {
            for (k in 0..7) particles.pushTrail(index, -0.875f + k * 0.25f, 0f, -2f)
            val type = if (name == "line" || name == "mesh") name else "ribbon"
            val spec = output(type, if (name == "glow") "glow" else "translucent")
            renderer.render(
                color,
                target.depthTextureView,
                particles,
                camera,
                false,
                listOf(spec),
                transform,
                name == "glow"
            )
        }
        readUiPixels(target, size, size) { image ->
            val quadrants = IntArray(4)
            val pixels = image.pixels
            pixels.forEachIndexed { i, pixel ->
                if ((pixel and 0xffffff) != 0) {
                    quadrants[(i % size) / (size / 2) + 2 * (i / size / (size / 2))]++
                }
            }
            AcademyCraft.getLogger()
                .info("VFX pixels {} {} hash={}", name, quadrants.contentToString(), pixels.contentHashCode())
            if (name.startsWith("particles")) {
                particleImages.add(pixels)
                if (particleImages.size == 2) check(particleImages.first().contentEquals(particleImages.last()))
            }
            when (name) {
                "line" -> check(quadrants.sum() in 108..116)
                "ribbon", "rotated", "glow" -> check(quadrants.all { it in 880..912 })
                "mesh" -> check(quadrants.all { it > 200 })
                "arcs" -> check(quadrants.all { it > 0 })
                "depth" -> {
                    val center = size / 2 * size + size / 2
                    check(pixels[center] and 0xffffff == 0)
                    check(pixels[center + 20] and 0xffffff != 0)
                }

                else -> check(quadrants.all { it > 500 })
            }
            reads++
        }
    }

    private fun drawDepthChanges(camera: GraphCamera, particles: ParticleBuffer, transform: WorldTransform) {
        val encoder = RenderSystem.getDevice().createCommandEncoder()
        val color = checkNotNull(target.colorTextureView)
        val depth = checkNotNull(target.depthTextureView)
        val other = TextureTarget("VFX alternate depth", size, size, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT)
        try {
            encoder.clearDepthTexture(depth.texture(), 1.0)
            encoder.clearDepthTexture(checkNotNull(other.depthTexture), 0.0)
            val specs = listOf(RenderSpec.DEFAULT)
            VfxGraphRenderer.Batch { renderer }.use { batch ->
                val active = batch.renderer()
                active.render(color, depth, particles, camera, false, specs, transform)
                active.render(color, other.depthTextureView, particles, camera, false, specs, transform)
                active.render(color, depth, particles, camera, false, specs, transform)
                check(active.frameWork().depthCopies == 3)
                active.render(color, depth, ParticleBuffer(), camera, true, specs, transform)
                active.render(color, depth, particles, camera, false, specs, transform)
                check(active.frameWork().depthCopies == 4)
                active.render(color, depth, particles, camera, true, specs, transform)
                check(active.frameWork().depthCopies == 5)
            }
            VfxGraphRenderer.Batch { renderer }.use { batch ->
                val active = batch.renderer()
                active.render(color, depth, particles, camera, false, specs, transform)
                check(active.frameWork().depthCopies == 6)
                active.setBlockGeometry(centerBlock(camera.position()))
                active.render(color, depth, particles, camera, false, output("block_geometry", "translucent"))
                active.clearGeometry()
                encoder.clearColorTexture(color.texture(), Vector4f())
                active.render(color, depth, particles, camera, false, specs, transform)
                check(active.frameWork().depthCopies == 7 && active.frameWork().cameraUploads == 2)
            }
            AcademyCraft.getLogger().info("VFX depth work {}", renderer.frameWork())
        } finally {
            renderer.clearGeometry()
            other.destroyBuffers()
        }
    }

    private fun centerBlock(origin: Vector3f): BlockGeometryBuffer {
        val vertices = ByteBuffer.allocateDirect(4 * 44).order(ByteOrder.nativeOrder())
        for ((x, y) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)) {
            vertices.putFloat(origin.x + x * 0.25f).putFloat(origin.y + y * 0.25f).putFloat(origin.z - 2f)
            vertices.putFloat(0f).putFloat(0f)
            repeat(4) { vertices.putFloat(1f) }
            vertices.putShort(240).putShort(240).putInt(0)
        }
        val layers = arrayOfNulls<ByteBuffer>(ChunkSectionLayer.entries.size)
        val counts = IntArray(layers.size)
        layers[ChunkSectionLayer.SOLID.ordinal] = vertices.flip()
        counts[ChunkSectionLayer.SOLID.ordinal] = 4
        return BlockGeometryBuffer().apply { setFrame(BlockGeometryFrame(layers, counts)) }
    }

    private fun output(kind: String, blend: String): RenderSpec = RenderSpec.fromOutputNode(
        GraphNode("test", "vfx.block.output_$kind", mapOf("blend" to blend), emptyList(), 0f, 0f)
    )
}
