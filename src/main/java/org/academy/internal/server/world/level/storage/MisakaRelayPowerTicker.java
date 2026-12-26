package org.academy.internal.server.world.level.storage;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import org.academy.internal.common.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.UUID;

/**
 * Per-tick power feed, coverage index, and force-crash countdown for {@link MisakaRelayRegistry}.
 */
final class MisakaRelayPowerTicker {
    private final MisakaRelayRegistry registry;

    MisakaRelayPowerTicker(MisakaRelayRegistry registry) {
        this.registry = registry;
    }

    /**
     * True if the satellite is powered for coverage, including a feed already queued this tick
     * (before {@link #endTick} flips the persistent {@code powered} flag).
     * Crash phase rejects power; force-crash countdown still accepts feed.
     */
    boolean isReceivingPower(UUID satelliteId) {
        if (satelliteId == null || !acceptsPowerFeed(satelliteId)) {
            return false;
        }
        if (registry.fedThisTick.contains(satelliteId)) {
            return true;
        }
        var entry = registry.byId.get(satelliteId);
        return entry != null && entry.powered;
    }

    /**
     * Lasers may drain and call {@link MisakaRelayRegistry#feed} only while the satellite still accepts power.
     * Launch ascent and non-orbit phases refuse feed. Armed force-crash countdown still accepts power
     * until {@link MisakaRelayLifecycle#beginCrash} actually starts the dive.
     */
    boolean acceptsPowerFeed(UUID satelliteId) {
        if (satelliteId == null) {
            return false;
        }
        var entry = registry.byId.get(satelliteId);
        return entry != null && entry.phase == MisakaRelayEntry.Phase.ORBIT;
    }

    /**
     * True while the satellite is in orbit with unpaid crash debt ({@code unpoweredTicks > 0}).
     * Lasers should drain maintain + recovery energy and call {@link MisakaRelayRegistry#feed(UUID, boolean)} with recover.
     */
    boolean needsCrashRecovery(UUID satelliteId) {
        if (satelliteId == null || !acceptsPowerFeed(satelliteId)) {
            return false;
        }
        var entry = registry.byId.get(satelliteId);
        return entry != null && entry.unpoweredTicks > 0;
    }

    /** Maintain-only feed (coverage). Does not reduce crash debt. */
    void feed(UUID satelliteId) {
        feed(satelliteId, false);
    }

    /**
     * Queue a feed pulse for this tick.
     * @param recoverCrashDebt when true and the satellite has debt, {@link #endTick} reduces
     *                         {@code unpoweredTicks} by 1 (requires the laser to have paid extra drain).
     */
    void feed(UUID satelliteId, boolean recoverCrashDebt) {
        if (satelliteId != null && acceptsPowerFeed(satelliteId)) {
            registry.fedThisTick.add(satelliteId);
            if (recoverCrashDebt) {
                registry.recoveryFedThisTick.add(satelliteId);
            }
        }
    }

    void endTick(@Nullable MinecraftServer server) {
        int crashTicks = crashTimeout(server);
        var toCrash = new ArrayList<UUID>();
        var forceDue = new ArrayList<UUID>();
        for (var entry : registry.byId.values()) {
            boolean forceArmed = entry.forceCrashCountdownTicks > 0;
            boolean forceExpiring = false;
            if (forceArmed) {
                if (!entry.phase.isActive()) {
                    entry.forceCrashCountdownTicks = 0;
                    forceArmed = false;
                } else {
                    entry.forceCrashCountdownTicks--;
                    if (entry.forceCrashCountdownTicks <= 0) {
                        forceExpiring = true;
                        forceDue.add(entry.satelliteId);
                    }
                }
            }
            if (!entry.phase.isActive()) {
                continue;
            }
            // Launch ascent stays dark. Force-crash countdown still runs normal feed so the laser
            // keeps supplying until beginCrash frees the tower.
            if (entry.phase == MisakaRelayEntry.Phase.LAUNCHING) {
                if (entry.powered) {
                    entry.powered = false;
                    bumpPoweredCount(entry, -1);
                    registry.markPersistentDirty();
                }
                continue;
            }
            boolean liveFeed = registry.fedThisTick.contains(entry.satelliteId);
            boolean towerSleeping = !liveFeed && isTowerSleeping(server, entry);
            entry.maintenanceOnly = towerSleeping && Boolean.TRUE.equals(entry.lastLaserFeed);
            if (liveFeed || entry.maintenanceOnly) {
                if (!entry.powered) {
                    entry.powered = true;
                    bumpPoweredCount(entry, +1);
                    registry.markPersistentDirty();
                }
                // Crash debt only heals when the laser paid recovery energy this tick (1 tick per tick).
                if (registry.recoveryFedThisTick.contains(entry.satelliteId) && entry.unpoweredTicks > 0) {
                    entry.unpoweredTicks--;
                }
            } else {
                if (entry.powered) {
                    entry.powered = false;
                    bumpPoweredCount(entry, -1);
                    registry.markPersistentDirty();
                }
                // Force countdown owns the crash trigger — do not race an unpowered timeout crash.
                if (forceArmed || forceExpiring || (towerSleeping && entry.lastLaserFeed == null)) {
                    continue;
                }
                entry.unpoweredTicks++;
                if (entry.unpoweredTicks >= crashTicks) {
                    toCrash.add(entry.satelliteId);
                }
            }
        }
        registry.fedThisTick.clear();
        registry.recoveryFedThisTick.clear();
        for (UUID id : forceDue) {
            registry.lifecycle.beginCrash(server, id);
        }
        for (UUID id : toCrash) {
            registry.lifecycle.beginCrash(server, id);
        }
        if (server != null && ++registry.respawnCheckTick >= 100) {
            registry.respawnCheckTick = 0;
            registry.lifecycle.tryRespawnMissing(server);
        }
    }

    private boolean isTowerSleeping(@Nullable MinecraftServer server, MisakaRelayEntry entry) {
        if (server == null || !entry.laserBound || Boolean.FALSE.equals(entry.lastLaserFeed)) {
            return false;
        }
        var level = server.getLevel(entry.laserDimension);
        if (level == null) {
            return false;
        }
        var pos = entry.laserPos;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return true;
        }
        if (!chunk.getBlockState(pos).is(Blocks.ENERGY_LASER_TOWER.get())) {
            registry.recordLaserFeed(entry.satelliteId, false);
            return false;
        }
        return !level.getChunkSource().isPositionTicking(ChunkPos.pack(pos));
    }

    /**
     * Arm a forced crash countdown for an active satellite. Fails if already crashing or already armed.
     * Coverage power and laser feed continue until the countdown expires and crash begins.
     */
    boolean scheduleForceCrash(@Nullable MinecraftServer server, UUID satelliteId, int ticks, @Nullable UUID initiator) {
        var entry = registry.get(satelliteId);
        if (entry == null || !entry.phase.isActive() || entry.forceCrashCountdownTicks > 0) {
            return false;
        }
        entry.forceCrashCountdownTicks = Math.max(1, ticks);
        entry.forceCrashInitiator = initiator;
        return true;
    }

    /**
     * Cancel a pending forced-crash countdown. Fails once {@link MisakaRelayEntry.Phase#CRASHING} has started.
     */
    boolean cancelForceCrash(@Nullable MinecraftServer server, UUID satelliteId) {
        var entry = registry.get(satelliteId);
        if (entry == null || entry.phase == MisakaRelayEntry.Phase.CRASHING || entry.forceCrashCountdownTicks <= 0) {
            return false;
        }
        entry.forceCrashCountdownTicks = 0;
        entry.forceCrashInitiator = null;
        return true;
    }

    private static int crashTimeout(@Nullable MinecraftServer server) {
        if (server == null) {
            return 6000;
        }
        var academy = server.getAcademyCraftServer();
        if (academy == null) {
            return 6000;
        }
        return Math.max(1, academy.getGenericConfig().misakaRelayCrashTicks);
    }

    void bumpPoweredCount(MisakaRelayEntry entry, int delta) {
        if (!entry.phase.isActive() || delta == 0) {
            return;
        }
        long key = MisakaRelayRegistry.netDimKey(entry.networkId, entry.dimension);
        int before = registry.poweredCountByNetDim.getOrDefault(key, 0);
        int after = before + delta;
        if (after <= 0) {
            registry.poweredCountByNetDim.remove(key);
            after = 0;
        } else {
            registry.poweredCountByNetDim.put(key, after);
        }
        if ((before == 0) != (after == 0)) {
            registry.markComputeDirty(null);
        }
    }

    /** Test hook: endTick with fixed crash timeout and no live server. */
    void testingEndTick(int crashTimeoutTicks) {
        int crashTicks = Math.max(1, crashTimeoutTicks);
        var toCrash = new ArrayList<UUID>();
        for (var entry : registry.byId.values()) {
            if (!entry.phase.isActive()) {
                continue;
            }
            if (entry.phase == MisakaRelayEntry.Phase.LAUNCHING) {
                if (entry.powered) {
                    entry.powered = false;
                    bumpPoweredCount(entry, -1);
                }
                continue;
            }
            boolean forceArmed = entry.forceCrashCountdownTicks > 0;
            boolean fed = registry.fedThisTick.contains(entry.satelliteId);
            if (fed) {
                if (!entry.powered) {
                    entry.powered = true;
                    bumpPoweredCount(entry, +1);
                }
                if (registry.recoveryFedThisTick.contains(entry.satelliteId) && entry.unpoweredTicks > 0) {
                    entry.unpoweredTicks--;
                }
            } else {
                if (entry.powered) {
                    entry.powered = false;
                    bumpPoweredCount(entry, -1);
                }
                if (forceArmed) {
                    continue;
                }
                entry.unpoweredTicks++;
                if (entry.unpoweredTicks >= crashTicks) {
                    toCrash.add(entry.satelliteId);
                }
            }
        }
        registry.fedThisTick.clear();
        registry.recoveryFedThisTick.clear();
        for (UUID id : toCrash) {
            registry.lifecycle.beginCrash(null, id);
        }
    }
}
