package org.academy.internal.client.validation

import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.block.BlockAndTintGetter
import net.minecraft.client.renderer.block.ModelBlockRenderer
import net.minecraft.client.renderer.block.MovingBlockRenderState
import net.minecraft.client.renderer.chunk.RenderRegionCache
import net.minecraft.client.renderer.chunk.RenderSectionRegion
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.ModList
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.common.structure.BlockStructureSnapshot
import org.academy.api.common.structure.StructurePose
import org.academy.internal.client.renderer.entity.ProjectionBatchVertexChecks
import org.academy.internal.client.renderer.entity.state.BlockStructureRenderState
import org.academy.internal.client.renderer.entity.state.NativeStructureProjectionRenderState
import org.academy.internal.common.structure.space.NativeStructureView
import org.academy.internal.common.world.entity.EntityTypes
import org.academy.internal.common.world.entity.structure.BlockStructureEntity
import org.academy.internal.common.world.entity.structure.NativeStructureProjectionEntity

class StructureLightingClientSmoke {
    private data class Vertex(val x: Int, val z: Int, val color: Int, val light: Int)

    private val mc = Minecraft.getInstance()
    private val interactions = StructureUseRoundTrip()
    private var started = false
    private var ticks = 0
    private var phase = 0
    private lateinit var floor: BlockPos
    private lateinit var projection: NativeStructureProjectionEntity
    private lateinit var structure: BlockStructureEntity
    private lateinit var shadedRegion: RenderSectionRegion
    private lateinit var clear: Set<Vertex>
    private lateinit var shaded: Set<Vertex>

    @SubscribeEvent
    fun tick(@Suppress("unused") event: ClientTickEvent.Post) {
        check(++ticks < 2000) { "Structure lighting timeout" }
        if (!started) {
            started = mc.startSmokeWorld("structure-lighting")
            return
        }
        val level = mc.level ?: return
        val player = mc.player ?: return
        if (mc.gui.screen() != null || mc.gui.overlay() != null || !player.onGround()) return
        if (phase != 0) {
            verifyTerrain(level)
            return
        }
        if (!interactions.advance(mc)) return
        val origin = player.blockPosition().above(6)
        ErodedTerrainClientChecks.verify(level, origin)
        ErosionLightingChecks.verify(level, BlockPos(origin.x and -16, origin.y + 12, (origin.z and -16) + 8))
        StructureErosionChecks.verify(level)
        val stone = Blocks.STONE.defaultBlockState()
        check(level.setBlock(origin.east(), stone, Block.UPDATE_CLIENTS))
        check(level.setBlock(origin.east().above(), stone, Block.UPDATE_CLIENTS))
        check(level.setBlock(origin.north().above(), Blocks.LIGHT.defaultBlockState(), Block.UPDATE_CLIENTS))
        val ao = mc.options.ambientOcclusion()
        val original = ao.get()
        try {
            ao.set(true)
            compare(level, origin, stone)
            compare(level, origin, Blocks.GRASS_BLOCK.defaultBlockState())
            compare(level, origin, Blocks.GLOWSTONE.defaultBlockState())
            compareCorner(level, origin, stone)
            ao.set(false)
            compare(level, origin, stone)
        } finally {
            ao.set(original)
        }
        check(original)
        floor = BlockPos((origin.x and -16) + 15, origin.y + 32, (origin.z and -16) + 8)
        val neighbor = floor.east().above()
        check(level.setBlock(floor, stone, Block.UPDATE_CLIENTS))
        clear = top(region(level), floor, stone)
        check(level.setBlock(neighbor, stone, Block.UPDATE_CLIENTS))
        shaded = top(region(level), floor, stone)
        check(shaded != clear)
        check(level.setBlock(neighbor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS))
        projection = NativeStructureProjectionEntity(EntityTypes.NATIVE_STRUCTURE_PROJECTION.get(), level)
        projection.id = -2_000_001
        projection.markClientOnly()
        val view = NativeStructureView(listOf(NativeStructureView.Cell(BlockPos.ZERO, stone)))
        projection.applyClientTeleport(view, StructurePose.identity(Vec3.atLowerCornerOf(neighbor)), 1)
        level.addEntity(projection)
        phase = 1
    }

    private fun region(level: ClientLevel) = RenderRegionCache().createRegion(level, SectionPos.asLong(floor))

    private fun verifyTerrain(level: ClientLevel) {
        val stone = Blocks.STONE.defaultBlockState()
        val neighbor = floor.east().above()
        val region = region(level)
        check(region.getBlockState(neighbor).isAir && level.getBlockState(neighbor).isAir)
        val actual = top(region, floor, stone)
        if (ModList.get().isLoaded("sodium")) verifySodium(level, neighbor, phase == 1 || phase == 3)
        when (phase++) {
            1 -> {
                check(actual == shaded) { "Projection did not shade neighboring section $actual vs $shaded" }
                shadedRegion = region
                projection.applyClientTeleport(
                    projection.view(),
                    StructurePose.identity(Vec3.atLowerCornerOf(floor.above(5))),
                    2
                )
            }

            2 -> {
                check(actual == clear && top(shadedRegion, floor, stone) == shaded) { "Stale or unstable AO snapshot" }
                projection.discard()
                structure = BlockStructureEntity(EntityTypes.BLOCK_STRUCTURE.get(), level)
                structure.id = -2_000_002
                structure.setPos(Vec3.atLowerCornerOf(neighbor))
                structure.initialize(
                    BlockStructureSnapshot(
                        listOf(
                            BlockStructureSnapshot.BlockData(
                                BlockPos.ZERO,
                                stone,
                                null
                            )
                        )
                    ), false, false
                )
                level.addEntity(structure)
            }

            3 -> {
                check(actual == shaded) { "Block structure did not shade terrain" }
                structure.discard()
            }

            4 -> {
                check(actual == clear) { "Terrain kept discarded structure AO" }
                AcademyCraft.getLogger().info("STRUCTURE_LIGHTING_PASSED terrain={} restored={}", shaded, clear)
                NeoForge.EVENT_BUS.unregister(this)
                mc.stop()
            }
        }
    }

    private fun verifySodium(level: ClientLevel, neighbor: BlockPos, occupied: Boolean) {
        fun sodium(name: String) = Class.forName("net.caffeinemc.mods.sodium.client.$name")
        val sliceType = sodium("world.LevelSlice")
        val cacheType = sodium("world.cloned.ClonedChunkSectionCache")
        val section = SectionPos.of(floor)
        val cache = cacheType.getConstructor(Level::class.java).newInstance(level)
        val context = sliceType.getMethod("prepare", Level::class.java, SectionPos::class.java, cacheType)
            .invoke(null, level, section, cache)
        val slice = sliceType.getConstructor(ClientLevel::class.java).newInstance(level) as BlockAndTintGetter
        sliceType.getMethod("copyData", context.javaClass).invoke(slice, context)
        check(slice.getBlockState(neighbor).isAir)
        val lightType = sodium("model.light.data.ArrayLightDataCache")
        val light = lightType.getConstructor(BlockAndTintGetter::class.java).newInstance(slice)
        lightType.getMethod("reset", SectionPos::class.java).invoke(light, section)
        val packed = lightType.getMethod("get", BlockPos::class.java).invoke(light, neighbor)
        val ao = lightType.getMethod("unpackAO", Integer.TYPE).invoke(null, packed) as Float
        check(kotlin.math.abs(ao - (if (occupied) 0.2f else 1f)) < 0.001f) { "Sodium AO $ao occupied=$occupied" }
        sliceType.getMethod("reset").invoke(slice)
        AcademyCraft.getLogger().info("STRUCTURE_LIGHTING_SODIUM occupied={} ao={}", occupied, ao)
    }

    private fun compare(level: ClientLevel, origin: BlockPos, block: BlockState) {
        val expected = top(level, origin, block)
        val ao = mc.options.ambientOcclusion().get()
        val shaded = ao && !block.`is`(Blocks.GLOWSTONE)
        check((expected.map { it.color }.distinct().size > 1) == shaded) { "Unexpected reference AO $expected" }
        if (shaded) check(expected.map { it.light }.distinct().size > 1) { "Missing light gradient $expected" }
        val projection = NativeStructureProjectionRenderState()
        val view = NativeStructureView(listOf(NativeStructureView.Cell(BlockPos.ZERO, block)))
        val snapshot = BlockStructureSnapshot(listOf(BlockStructureSnapshot.BlockData(BlockPos.ZERO, block, null)))
        val structure = BlockStructureRenderState().apply {
            x = origin.x.toDouble()
            y = origin.y.toDouble()
            z = origin.z.toDouble()
        }
        val center = Vec3(snapshot.pivotX(), 0.0, snapshot.pivotZ())
        val position = Vec3.atLowerCornerOf(origin)
        projection.updateBlocks(view, level, StructurePose.identity(position)) { 0.0 }
        val geometry = projection.solidBatches + projection.cutoutBatches
        check(geometry.sumOf { it.quads.size } >= 6) { "Host wall culled cached faces" }
        check(batchTop(projection) == expected) { "Batch differs from terrain for $block, AO=$ao" }
        structure.updateBlocks(snapshot, level)
        check(movingTop(structure.blocks.single().renderState()) == expected)
        check(movingTop(projection.blocks.single().renderState()) == expected)

        val rotated = expected.map { it.copy(x = it.z, z = 1 - it.x) }.toSet()
        projection.updateBlocks(view, level, StructurePose.fromYawAroundPivot(position, 90.0, center)) { 0.0 }
        structure.yawDegrees = 90f
        structure.updateBlocks(snapshot, level)
        check(batchTop(projection) == rotated) { "Batch did not follow rotation for $block" }
        check(movingTop(structure.blocks.single().renderState()) == rotated)

        val clear = origin.above(5)
        projection.updateBlocks(view, level, StructurePose.identity(Vec3.atLowerCornerOf(clear))) { 0.0 }
        check(geometry == projection.solidBatches + projection.cutoutBatches)
        check(batchTop(projection) == top(level, clear, block)) { "Lighting stayed attached to cached geometry" }
        AcademyCraft.getLogger().info("STRUCTURE_LIGHTING block={} ao={} top={}", block, ao, expected)
    }

    private fun compareCorner(level: ClientLevel, origin: BlockPos, stone: BlockState) {
        val cells = listOf(BlockPos.ZERO, BlockPos.ZERO.south(), BlockPos.ZERO.south().above())
        val view = NativeStructureView(cells.map { NativeStructureView.Cell(it, stone) })
        val snapshot = BlockStructureSnapshot(cells.map { BlockStructureSnapshot.BlockData(it, stone, null) })
        val pose = StructurePose.identity(Vec3.atLowerCornerOf(origin))
        val projection = NativeStructureProjectionRenderState()
        val structure = BlockStructureRenderState().apply {
            x = origin.x.toDouble()
            y = origin.y.toDouble()
            z = origin.z.toDouble()
            updateBlocks(snapshot, level)
        }
        val single = top(level, origin, stone)
        projection.updateBlocks(view, level, pose) { 0.0 }
        check(projection.solidBatches.sumOf { it.quads.size } == 14)
        val combined = batchTop(projection)
        check(combined != single && combined == movingTop(structure.blocks.first().renderState()))
        check(level.setBlock(origin.south().above(), stone, Block.UPDATE_CLIENTS))
        check(combined == top(level, origin, stone)) { "Local and terrain occlusion must combine exactly once" }
        check(level.setBlock(origin.south().above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS))
        check(level.setBlock(origin.east().above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS))
        projection.updateBlocks(view, level, pose) { 0.0 }
        val localOnly = batchTop(projection)
        check(localOnly != combined && localOnly == movingTop(structure.blocks.first().renderState()))
        check(level.setBlock(origin.east().above(), stone, Block.UPDATE_CLIENTS))
        AcademyCraft.getLogger().info("STRUCTURE_LIGHTING corner={} local={}", combined, localOnly)
    }

    private fun movingTop(input: MovingBlockRenderState) = top(input, input.blockPos, input.blockState)

    private fun top(level: BlockAndTintGetter, pos: BlockPos, state: BlockState): Set<Vertex> {
        val result = mutableSetOf<Vertex>()
        val renderer = ModelBlockRenderer(mc.options.ambientOcclusion().get(), true, mc.blockColors)
        renderer.tesselateBlock({ _, _, _, quad, instance ->
            if (quad.direction() == Direction.UP) for (i in 0..3) {
                val v = quad.position(i)
                result += Vertex(v.x().toInt(), v.z().toInt(), net.minecraft.util.ARGB.scaleRGB(instance.color, instance.getBrightness(i).toInt()), instance.getLightCoords(i))
            }
        }, 0f, 0f, 0f, level, pos, state, mc.modelManager.blockStateModelSet.get(state), state.getSeed(BlockPos.ZERO))
        check(result.size == 4)
        return result
    }

    private fun batchTop(state: NativeStructureProjectionRenderState): Set<Vertex> {
        ProjectionBatchVertexChecks.run(state)
        val result = mutableSetOf<Vertex>()
        for (batch in state.solidBatches + state.cutoutBatches) {
            for ((index, quad) in batch.quads.withIndex()) {
                if (quad.direction() != Direction.UP || quad.position0().y() != 1f) continue
                for (i in 0..3) {
                    val v = quad.position(i)
                    result += Vertex(
                        v.x().toInt(),
                        v.z().toInt(),
                        batch.vertexColor(index, i),
                        batch.vertexLight(index, i)
                    )
                }
            }
        }
        return result
    }
}
