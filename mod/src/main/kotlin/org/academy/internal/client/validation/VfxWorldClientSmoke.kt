package org.academy.internal.client.validation

import net.minecraft.client.CameraType
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.BackupConfirmScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.LevelResource
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.compatibility.IrisIntegration
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect
import org.academy.api.client.render.vfxgraph.runtime.TemporalGraphFrame
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager
import org.academy.api.client.render.vfxgraph.shape.FirstPersonHandSurface
import org.academy.api.server.time.TemporalTimeline.Mode
import org.academy.internal.client.ability.SkillVfxStates
import org.academy.internal.client.time.TemporalEffectHistory
import org.academy.internal.client.time.TemporalReplayClient
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrikeVisualPacket
import org.academy.internal.common.ability.electromaster.skills.lv4.BioelectricOperation
import org.academy.internal.common.network.SkillVfxPacket
import org.academy.internal.common.network.SkillVfxState
import org.academy.internal.common.network.TemporalReplayState
import org.academy.internal.server.ability.ElectromasterGraphEffects
import org.misaka.MisakaNetworkServer
import java.util.*

class VfxWorldClientSmoke {
    private enum class Step { START, LOAD, FIRST, THIRD, RETURN, RECORD, MOVE, SECOND, REWIND, PAUSE, DIMENSION, ARRIVED, FOLLOW, EXIT, REOPEN }

    private val mc = Minecraft.getInstance()
    private val manager = VfxGraphManager.INSTANCE
    private val logger = AcademyCraft.getLogger()
    private val trackId = UUID.randomUUID()
    private var step = Step.START
    private var ticks = 0
    private var frames = 0
    private var round = 0
    private val rounds = System.getenv("ACADEMY_WORLD_ROUNDS")?.toInt()?.coerceIn(2, 100) ?: 2
    private var world = ""
    private var confirmed = false
    private var handles = listOf<ActiveEffect>()
    private lateinit var firstOrigin: Vec3
    private lateinit var ground: ActiveEffect
    private lateinit var shaft: ActiveEffect
    private lateinit var surface: ActiveEffect
    private lateinit var firstGround: List<ByteArray>
    private var firstMatrix = byteArrayOf()
    private var received = 0L
    private var turns = 0
    private var maxMuzzleLag = 0.0

    private fun advance(next: Step) {
        logger.info("VFX_WORLD round={} step={} frames={} stats={}", round, step, frames, manager.frameStatistics())
        step = next
        frames = 0
    }

    @SubscribeEvent
    fun tick(@Suppress("unused") event: ClientTickEvent.Post) {
        check(++ticks < 2500 * rounds) { "VFX world timeout $step ${mc.gui.screen()}" }
        when (step) {
            Step.START -> if (mc.startSmokeWorld("vfx-world")) advance(Step.LOAD)
            Step.LOAD -> {
                val screen = mc.gui.screen()
                if (round > 0 && !confirmed && screen is BackupConfirmScreen) {
                    confirmed = true
                    screen.children().filterIsInstance<Button>().single {
                        it.message == Component.translatable("selectWorld.backupJoinSkipButton")
                    }.onPress(KeyEvent(40, 0, 0, false))
                }
            }

            Step.EXIT -> {
                advance(Step.REOPEN)
                mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE)
                check(mc.level == null && handles.all { it.isStopped && it.replaySubject() == null })
                check(manager.effectCount() == 0 && !manager.hasGlowData() && !TemporalReplayClient.active())
                check(manager.frameStatistics().active == 0)
                logger.info("VFX_WORLD unloaded round={} stopped={}", round, handles.size)
                if (++round == rounds) {
                    logger.info("VFX_WORLD_PASSED rounds={} shaders={}", round, IrisIntegration.isShaderPackInUse())
                    NeoForge.EVENT_BUS.unregister(this)
                    mc.stop()
                }
            }

            Step.REOPEN -> if (mc.gui.overlay() == null && round in 1 until rounds) {
                confirmed = false
                advance(Step.LOAD)
                mc.createWorldOpenFlows().openWorld(world) { error("Cannot reopen $world") }
            }

            else -> Unit
        }
    }

    private fun server(action: (ServerPlayer) -> Unit) {
        val server = checkNotNull(mc.singleplayerServer)
        val id = checkNotNull(mc.player).uuid
        server.execute { action(checkNotNull(server.playerList.getPlayer(id))) }
    }

    private fun sendBeam(player: ServerPlayer, revision: Long, origin: Vec3, scale: Float) {
        val beam = SkillVfxState.Beam(
            origin, 0f, -90f, 4f, scale, 0f, 1, 1, 15, 3,
            0f, 0f, Vec3.ZERO, 1f, -1, 0, 0
        )
        MisakaNetworkServer.send(player, SkillVfxPacket(player.level().dimension().identifier(), 777, revision, beam))
    }

    private fun cursor(mode: Mode, time: Int) = server { player ->
        TemporalReplayState.CHANNEL.send(
            player, TemporalReplayState(
                player.level().dimension().identifier(),
                trackId, mode, 10, time.toDouble(), null, Vec3.ZERO, 0.0
            )
        )
    }

    private fun effect(name: String) =
        manager.activeEffects().singleOrNull { it.assetKey() == "academy:vfxgraph/$name" }

    private fun groundBytes() = checkNotNull(ground.blockGeometryFrame()).layerVertices().mapNotNull { buffer ->
        buffer?.duplicate()?.let { ByteArray(it.remaining()).also(it::get) }
    }

    private fun originalGround(): Boolean {
        val current = groundBytes()
        return current.size == firstGround.size && current.indices.all { current[it].contentEquals(firstGround[it]) }
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        val level = mc.level ?: return
        val player = mc.player ?: return
        if (mc.gui.screen() != null || mc.gui.overlay() != null) return
        check(++frames < 180) {
            "VFX stuck at $step ${
                manager.activeEffects().map { it.assetKey() }
            } ${manager.frameStatistics()}"
        }
        val track = TemporalReplayClient.get(trackId)
        when (step) {
            Step.LOAD -> {
                if (frames < 20 || !player.onGround()) return
                val name =
                    checkNotNull(mc.singleplayerServer).getWorldPath(LevelResource.ROOT).normalize().fileName.toString()
                check(level.dimension() == Level.OVERWORLD && name.startsWith("vfx-world-"))
                if (round == 0) world = name else check(world == name)
                check(handles.all { it.isStopped } && !TemporalReplayClient.active())
                check(!BioelectricOperation.Client.HandVisuals.hasGlow() && effect("dir_strike_ground") == null)
                logger.info(
                    "VFX_WORLD loaded {} player={} shaders={}",
                    name,
                    player.id,
                    IrisIntegration.isShaderPackInUse()
                )
                mc.options.cameraType = CameraType.FIRST_PERSON
                firstOrigin = player.eyePosition.add(-2.0, 0.0, 4.0)
                received = SkillVfxStates.receivedPackets()
                server {
                    BioelectricOperation.SurfacePacket.broadcast(it, true)
                    sendBeam(it, 1, firstOrigin, 1f)
                    fun nova(id: Long, revision: Long, radius: Float) {
                        ElectromasterGraphEffects.spawnNovaRing(
                            it.level(), it.position(), it.id, 1f, radius,
                            0f, 4f, 0f, 123L, id, revision
                        )
                    }
                    nova(1, 1, 1f)
                    nova(1, 3, 3f)
                    nova(1, 2, 2f)
                    nova(1L + (1L shl 24), 1, 4f)
                }
                advance(Step.FIRST)
            }

            Step.FIRST -> {
                if (frames == 4) logger.info(
                    "VFX_WORLD first captures={} effects={} packets={}",
                    FirstPersonHandSurface.captures().size,
                    manager.effectCount(),
                    SkillVfxStates.receivedPackets() - received
                )
                if (!BioelectricOperation.Client.HandVisuals.hasGlow()) return
                check(FirstPersonHandSurface.captures().isNotEmpty())
                val novas = manager.activeEffects().filter { it.assetKey() == "academy:vfxgraph/lightning_nova" }
                if (novas.size < 2 && frames < 5) return
                check(novas.size == 2 && novas.all { it.replaySubject() === player })
                check(novas.map { it.cullingRadius(0f) }.sorted() == listOf(5f, 6f))
                surface = checkNotNull(effect("bioelectric_surface"))
                shaft = checkNotNull(effect("electron_beam"))
                check(!surface.frameVisible() && !surface.renderVisible())
                check(shaft.renderVisible() && shaft.effect().instanceGeometry()?.origin() == firstOrigin)
                mc.options.cameraType = CameraType.THIRD_PERSON_BACK
                advance(Step.THIRD)
            }

            Step.THIRD -> {
                if (frames < 3) return
                check(!BioelectricOperation.Client.HandVisuals.hasGlow() && surface.frameVisible() && surface.renderVisible())
                mc.options.cameraType = CameraType.FIRST_PERSON
                advance(Step.RETURN)
            }

            Step.RETURN -> {
                if (frames < 2 || !BioelectricOperation.Client.HandVisuals.hasGlow()) return
                check(!surface.frameVisible())
                server {
                    DirStrikeVisualPacket.broadcast(it.level(), it.position(), it.blockPosition(), 3, true, Vec3.ZERO)
                }
                advance(Step.RECORD)
            }

            Step.RECORD -> {
                ground = effect("dir_strike_ground") ?: return
                if ((ground.blockGeometryFrame()?.vertexCount() ?: 0) == 0) return
                check(ground.renderVisible() && ground !in handles)
                cursor(Mode.RECORDING, 10)
                advance(Step.MOVE)
            }

            Step.MOVE -> {
                if (track?.tick() != 10L) return
                firstGround = groundBytes()
                check(firstGround.isNotEmpty())
                firstMatrix = ByteArray(64)
                checkNotNull(shaft.effect().instanceGeometry()?.instances()).duplicate().get(0, firstMatrix)
                server {
                    sendBeam(it, 3, firstOrigin.add(0.0, 1.0, 0.0), 2f)
                    sendBeam(it, 2, firstOrigin, 1f)
                    MisakaNetworkServer.send(
                        it,
                        SkillVfxPacket(Level.NETHER.identifier(), 777, 4, SkillVfxState.End(firstOrigin, false))
                    )
                    DirStrikeVisualPacket.broadcast(it.level(), it.position(), it.blockPosition(), 5, true, Vec3.ZERO)
                }
                advance(Step.SECOND)
            }

            Step.SECOND -> {
                if (frames < 4 || SkillVfxStates.receivedPackets() == received + 1 || originalGround()) return
                check(SkillVfxStates.receivedPackets() == received + 2)
                check(shaft.effect().instanceGeometry()?.origin() == firstOrigin.add(0.0, 1.0, 0.0))
                cursor(Mode.RECORDING, 11)
                advance(Step.REWIND)
            }

            Step.REWIND -> {
                if (track?.tick() != 11L) return
                cursor(Mode.REWINDING, 10)
                advance(Step.PAUSE)
            }

            Step.PAUSE -> {
                if (track?.tick() != 10L || !track.playing()) return
                if (track.time(0f) != 10.0) {
                    cursor(Mode.PAUSED, 10)
                    return
                }
                val replay = mutableListOf<TemporalGraphFrame>()
                TemporalEffectHistory.replayGraphs(1f, replay::add)
                val beams = replay.mapNotNull { it.instances() }
                check(beams.size == 2 && beams.all { it.origin() == firstOrigin && it.instanceCount() == 1 })
                val recorded = beams.single { it.vertexCount() == shaft.effect().instanceGeometry()?.vertexCount() }
                val matrix = ByteArray(64)
                checkNotNull(recorded.instances()).duplicate().get(0, matrix)
                check(matrix.contentEquals(firstMatrix) && !shaft.renderVisible() && manager.hasGlowData())
                check(ground.renderVisible() && originalGround()) { "Ground replay lost or stale" }
                logger.info(
                    "VFX_WORLD replay beams={} groundBytes={} packets={}", beams.map { it.byteSize() },
                    firstGround.sumOf { it.size }, SkillVfxStates.receivedPackets() - received
                )
                handles = manager.activeEffects()
                if (round + 1 < rounds) {
                    advance(Step.EXIT)
                } else {
                    advance(Step.DIMENSION)
                    server {
                        val nether = checkNotNull(it.level().server.getLevel(Level.NETHER))
                        check(it.teleportTo(nether, it.x, it.y, it.z, emptySet(), 0f, 0f, true))
                    }
                }
            }

            Step.DIMENSION -> {
                if (level.dimension() != Level.NETHER) return
                check(handles.all { it.isStopped && it.replaySubject() == null })
                check(!TemporalReplayClient.active() && !BioelectricOperation.Client.HandVisuals.hasGlow())
                check(manager.effectCount() == 0 && !manager.hasGlowData())
                received = SkillVfxStates.receivedPackets()
                server {
                    MisakaNetworkServer.send(
                        it, SkillVfxPacket(
                            Level.OVERWORLD.identifier(), 777, 5,
                            SkillVfxState.End(firstOrigin, false)
                        )
                    )
                    sendBeam(it, 1, firstOrigin, 1f)
                    ElectromasterGraphEffects.spawnNovaRing(
                        it.level(), it.position(), it.id, 1f, 2f,
                        0f, 4f, 0f, 123L, 1, 1
                    )
                }
                advance(Step.ARRIVED)
            }

            Step.ARRIVED -> {
                val fresh = effect("electron_beam") ?: return
                val nova = effect("lightning_nova") ?: return
                check(fresh !== shaft && fresh.renderVisible() && nova.replaySubject() === player)
                check(SkillVfxStates.receivedPackets() == received + 1 && effect("dir_strike_ground") == null)
                logger.info(
                    "VFX_WORLD dimension={} player={} oldStopped={}",
                    level.dimension().identifier(),
                    player.id,
                    handles.size
                )
                handles = manager.activeEffects()
                server {
                    val anchor = SkillVfxState.BeamAnchor(it.uuid, 0f, 0f, 0f, 0f)
                    val beam = SkillVfxState.Beam(
                        firstOrigin, 0f, -90f, 4f, 1f, 0.35f, 1, 1, 15, 2,
                        0f, 0f, Vec3.ZERO, 1f, -1, 0, 0, Optional.of(anchor)
                    )
                    MisakaNetworkServer.send(it, SkillVfxPacket(it.level().dimension().identifier(), 777, 2, beam))
                }
                advance(Step.FOLLOW)
            }

            Step.FOLLOW -> {
                if (SkillVfxStates.receivedPackets() < received + 2) return
                val camera = mc.gameRenderer.mainCamera()
                val right = Vec3.directionFromRotation(0f, camera.yRot()).cross(Vec3(0.0, 1.0, 0.0)).normalize()
                val target = camera.position().add(right.scale(0.35))
                val shaftGeometry = checkNotNull(effect("electron_beam")?.effect()?.instanceGeometry())
                val start = shaftGeometry.origin()
                check(start == effect("electron_beam_muzzle")?.effect()?.instanceGeometry()?.origin())
                maxMuzzleLag = maxOf(maxMuzzleLag, start.distanceTo(target))
                check(maxMuzzleLag <= 0.0551) { "Beam muzzle detached by $maxMuzzleLag" }
                val matrix = checkNotNull(shaftGeometry.instances())
                val end = start.add(
                    matrix.getFloat(16).toDouble(),
                    matrix.getFloat(20).toDouble(),
                    matrix.getFloat(24).toDouble()
                )
                val aim = camera.position().add(Vec3.directionFromRotation(camera.xRot(), camera.yRot()).scale(4.0))
                check(end.distanceTo(aim) < 0.002) { "Beam aim drifted by ${end.distanceTo(aim)}" }
                if (turns < 6) {
                    player.turn(100.0, 0.0)
                    turns++
                    return
                }
                player.turn(-600.0, 0.0)
                logger.info(
                    "VFX_WORLD beam turns={} maxMuzzleLag={} packets={}", turns, maxMuzzleLag,
                    SkillVfxStates.receivedPackets() - received
                )
                advance(Step.EXIT)
            }

            else -> Unit
        }
    }
}
