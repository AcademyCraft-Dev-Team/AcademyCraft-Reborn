package org.academy.internal.client.validation

import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.ability.AbilitySystemClient
import org.academy.api.common.ability.LearnSkillPacket
import org.academy.api.common.ability.StartLevelDevPacket
import org.academy.api.common.ability.StartSkillDevPacket
import org.academy.api.common.ability.data.SkillData
import org.academy.api.common.ability.packet.SkillDataUpdate
import org.academy.api.common.skilldata.OutputControlData
import org.academy.api.common.sync.packet.SyncDataPacket
import org.academy.api.common.wireless.GetAvailableNodesPacket
import org.academy.api.common.wireless.GetCurrentNodePacket
import org.academy.internal.common.ability.Skills
import org.academy.internal.common.ability.electromaster.skills.lv4.Railgun
import org.academy.internal.common.network.SkillVfxPacket
import org.academy.internal.common.network.SkillVfxState
import org.academy.internal.common.sync.SyncKeys
import org.academy.internal.server.ability.AbilitySystemServer
import org.misaka.MisakaNetworkClient
import org.misaka.MisakaNetworkServer
import org.misaka.api.client.network.ClientReceiveContext
import org.misaka.api.common.network.annotation.SubscribePacket
import org.misaka.api.common.network.packet.ClientboundBatch
import org.misaka.api.common.network.packet.S2CPacket

class NetworkClientSmoke {
    private enum class Step { START, LOAD, BASELINE, CUSTOM, PROGRESS, REMOVE, RECONNECT, EMPTY, ORDER }

    private val mc = Minecraft.getInstance()
    private var step = Step.START
    private var ticks = 0
    private lateinit var unchanged: SkillData
    private val received = mutableListOf<Long>()

    @SubscribePacket
    fun observe(packet: SkillVfxPacket, receivedOn: ClientReceiveContext) {
        if (packet.id != Long.MAX_VALUE) return
        check(mc.isSameThread && receivedOn.listener() === mc.connection)
        received.add(packet.revision)
    }

    private val replies = mutableListOf<String>()

    private fun requestAll(position: BlockPos) {
        val connection = checkNotNull(mc.connection)
        val rpc = MisakaNetworkClient.FUTURE_MANAGER
        fun record(name: String, valid: Boolean) {
            replies.add(if (valid && mc.isSameThread && mc.connection === connection) name else "invalid-$name")
        }
        rpc.send(GetCurrentNodePacket(position)) {
            record("current", it != null && it.isNone && it.nodeName == "None")
        }
        rpc.send(GetAvailableNodesPacket(position)) {
            record("available", it != null && it.availableNodeNames.isEmpty())
        }
        rpc.send(LearnSkillPacket("academy:arc_generate", position.asLong())) {
            record("learn", it != null && !it.isSuccess)
        }
        rpc.send(StartSkillDevPacket("academy:arc_generate", position.asLong())) {
            record("skill", it != null && !it.isSuccess && it.message == "Invalid developer")
        }
        rpc.send(StartLevelDevPacket(position.asLong())) {
            record("level", it != null && !it.isSuccess && it.message == "Invalid developer")
        }
    }

    private fun repliesComplete(round: Int): Boolean {
        if (replies.size < 5 * round) return false
        val expected = listOf("current", "available", "learn", "skill", "level")
        check(replies == List(round) { expected }.flatten()) { "Unexpected RPC replies $replies" }
        return true
    }

    private fun orderedBurst(player: ServerPlayer, base: Long) {
        check(ClientboundBatch.CHANNEL.supportedBy(player))
        fun frame(index: Int) = SkillVfxPacket(
            player.level().dimension().identifier(), Long.MAX_VALUE,
            base + index, SkillVfxState.End(Vec3.ZERO, true)
        )
        MisakaNetworkServer.send(player, SyncDataPacket.of(SyncKeys.RAILGUN_CHARGING.get(), base == 0L))
        MisakaNetworkServer.send(player, frame(1))
        MisakaNetworkServer.sendBatch(player, (2..67).map { S2CPacket(frame(it)) })
        MisakaNetworkServer.send(player, frame(68))
    }

    private fun server(action: (ServerPlayer, AbilitySystemServer) -> Unit) {
        val server = checkNotNull(mc.singleplayerServer)
        val id = checkNotNull(mc.player).uuid
        server.execute {
            val player = checkNotNull(server.playerList.getPlayer(id))
            check(SkillDataUpdate.CHANNEL.supportedBy(player))
            action(player, AbilitySystemServer.getSystem(player))
        }
    }

    @SubscribeEvent
    fun tick(@Suppress("unused") event: ClientTickEvent.Post) {
        check(++ticks < 3000) { "Network sync timeout at $step" }
        if (step == Step.START || step == Step.RECONNECT) {
            if (mc.startSmokeWorld("network")) step = if (step == Step.START) Step.LOAD else Step.EMPTY
            return
        }
        val player = mc.player ?: return
        if (mc.gui.screen() != null || mc.gui.overlay() != null || player.tickCount < 10) return
        val arc = Skills.ARC_GENERATE.get()
        val output = Skills.OUTPUT_CONTROL.get()
        val progress = AbilitySystemClient.getSkillData(arc).orElse(null)
        val control = AbilitySystemClient.getSkillData(output, OutputControlData::class.java).orElse(null)
        when (step) {
            Step.LOAD -> {
                MisakaNetworkClient.NETWORK_MANAGER.register(this)
                requestAll(player.blockPosition())
                server { subject, system ->
                    orderedBurst(subject, 0)
                    system.addPlayerSkill(subject, arc.keyString)
                    system.addPlayerSkill(subject, output.keyString)
                    check(system.setPlayerSkillProficiency(subject.uuid, arc, 123f))
                }
                step = Step.BASELINE
            }

            Step.BASELINE -> {
                if (progress?.proficiency != 123f || control == null) return
                check(AbilitySystemClient.isSkillLearned(arc) && AbilitySystemClient.isSkillLearned(output))
                if (received.size < 68 || !repliesComplete(1)) return
                check(Railgun.Client.isCharging())
                check(received == (1L..68L).toList())
                unchanged = progress
                server { subject, system ->
                    check(system.updatePlayerSkillData(subject.uuid, output, OutputControlData::class.java) {
                        it.movementSpeed = 0.375f
                    })
                }
                step = Step.CUSTOM
            }

            Step.CUSTOM -> {
                if (control?.movementSpeed != 0.375f) return
                check(progress === unchanged)
                server { subject, system -> check(system.setPlayerSkillProficiency(subject.uuid, arc, 1234.5f)) }
                step = Step.PROGRESS
            }

            Step.PROGRESS -> {
                if (progress?.proficiency != 1234.5f) return
                check(control?.movementSpeed == 0.375f)
                server { subject, system -> system.removePlayerSkill(subject.uuid, arc.keyString) }
                step = Step.REMOVE
            }

            Step.REMOVE -> {
                if (progress != null) return
                check(!AbilitySystemClient.isSkillLearned(arc) && control?.movementSpeed == 0.375f)
                step = Step.RECONNECT
                mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE)
            }

            Step.EMPTY -> {
                check(progress == null && control == null && !AbilitySystemClient.isSkillLearned(output))
                requestAll(player.blockPosition())
                if (received.size == 68) server { subject, _ -> orderedBurst(subject, 68) }
                step = Step.ORDER
            }

            Step.ORDER -> {
                if (received.size < 136 || !repliesComplete(2)) return
                check(!Railgun.Client.isCharging())
                check(received == (1L..136L).toList())
                MisakaNetworkClient.NETWORK_MANAGER.unregister(this)
                AcademyCraft.getLogger().info("NETWORK_RPC_PASSED replies={} reconnect main-thread sync-field", replies)
                AcademyCraft.getLogger()
                    .info("NETWORK_BATCH_PASSED messages={} reconnect order main-thread", received.size)
                AcademyCraft.getLogger().info("NETWORK_SYNC_PASSED full custom progress removal reconnect")
                NeoForge.EVENT_BUS.unregister(this)
                mc.stop()
            }

            else -> Unit
        }
    }
}
