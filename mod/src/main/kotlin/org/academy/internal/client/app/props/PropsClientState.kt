package org.academy.internal.client.app.props

import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientPacketListener
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.api.common.attribute.AbilityFactor
import org.academy.api.common.attribute.PropsMath
import org.academy.internal.common.attribute.PropsPackets
import org.misaka.MisakaNetworkClient
import org.misaka.api.common.network.annotation.SubscribePacket

object PropsClientState {
    private val VALUES = DoubleArray(AbilityFactor.entries.size)
    private var lockedMask = 0
    private var started = false
    private var connection: ClientPacketListener? = null
    private var connectedTicks = 0
    private var lastRequestNanos = 0L

    fun init() {
        // register(Class) 只会注册静态方法，object 的 @SubscribePacket 是实例方法，必须传实例喵
        MisakaNetworkClient.NETWORK_MANAGER.register(PropsClientState)
        NeoForge.EVENT_BUS.register(PropsClientState)
    }

    @SubscribeEvent
    fun onClientTick(@Suppress("unused") event: ClientTickEvent.Post) {
        val client = Minecraft.getInstance()
        if (client.player == null || client.connection == null) return
        if (connection !== client.connection) {
            connection = client.connection
            connectedTicks = 0
            lastRequestNanos = 0L
        }
        if (connectedTicks < 20 && ++connectedTicks == 20) requestSync()
    }

    @SubscribeEvent
    fun onLogout(@Suppress("unused") event: ClientPlayerNetworkEvent.LoggingOut) {
        connection = null
        connectedTicks = 0
        lastRequestNanos = 0L
        VALUES.fill(0.0)
        lockedMask = 0
        started = false
    }

    fun requestSync() {
        val client = Minecraft.getInstance()
        if (client.player == null || client.connection == null) return
        val now = System.nanoTime()
        if (lastRequestNanos != 0L && now - lastRequestNanos < 2_000_000_000L) return
        lastRequestNanos = now
        val state = PropsPackets.SyncPacket(VALUES, lockedMask, started)
        MisakaNetworkClient.send(PropsPackets.RequestSyncPacket(state))
    }

    @SubscribePacket
    fun sync(packet: PropsPackets.SyncPacket) {
        val incoming = packet.values()
        System.arraycopy(incoming, 0, VALUES, 0, minOf(incoming.size, VALUES.size))
        lockedMask = packet.lockedMask()
        started = packet.started()
    }

    fun get(factor: AbilityFactor): Double = VALUES[factor.ordinal]

    fun total(): Double = VALUES.sum()

    fun coefficient(): Double = PropsMath.acquisitionCoefficient(total())

    fun isLocked(factor: AbilityFactor): Boolean = (lockedMask and factor.bit()) != 0

    internal fun setLockedLocally(factor: AbilityFactor, locked: Boolean) {
        if (locked) {
            lockedMask = lockedMask or factor.bit()
        } else {
            lockedMask = lockedMask and factor.bit().inv()
        }
    }

    fun isStarted(): Boolean = started
}
