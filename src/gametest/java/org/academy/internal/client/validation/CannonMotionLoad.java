package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.skills.lv4.ParticleWaveCannon;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Client position and rotation travel via vanilla movement packets during a single held cast. */
final class CannonMotionLoad {
    private static volatile int poseTick = -1;
    private static HighSpeedElectronBeam beam;
    private static final int HALF = 600;
    private static final long[] walk = new long[HALF], sweep = new long[HALF];
    private static Set<BlockPos> walked, swept;
    private static double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
    private static double minAim = 1, maxAim = -1;
    private static long started, stopped;
    private static float range;
    private static volatile long sampledTickStart;
    private static volatile Thread tickThread;
    private static volatile String slowStack = "";
    private static final StringBuilder slowTicks = new StringBuilder();
    private static long beforeWorld;

    static void begin(long start) {
        if (tickThread == null) return;
        slowStack = "";
        sampledTickStart = start;
    }

    static void beforeWorld() { beforeWorld = System.nanoTime(); }

    private static void observeSlowTicks() {
        tickThread = Thread.currentThread();
        Thread.ofPlatform().daemon().name("Erosion fixture sampler").start(() -> {
            long last = 0;
            while (tickThread != null) {
                long start = sampledTickStart;
                var server = tickThread;
                if (server != null && start != 0 && start != last && System.nanoTime()-start >= 25_000_000) {
                    last = start;
                    var frames = server.getStackTrace();
                    if (sampledTickStart == start) slowStack = Arrays.stream(frames).limit(10)
                            .map(StackTraceElement::toString).collect(java.util.stream.Collectors.joining(" <- "));
                }
                java.util.concurrent.locks.LockSupport.parkNanos(3_000_000);
            }
        });
    }

    static void move(Minecraft mc, BlockPos wall) {
        int tick = poseTick;
        if (tick < 0) return;
        double x = 3 + 34 * Math.acos(Math.cos(Math.PI * Math.min(tick, HALF) / 240)) / Math.PI;
        var player = mc.player;
        player.setPos(wall.getX() + x, wall.getY() + 3, wall.getZ() + .5);
        player.setDeltaMovement(Vec3.ZERO);
        player.setYRot(tick < HALF ? 0 : (float)(82 * Math.sin((tick-HALF) * Math.PI / 60)));
        player.setXRot(tick < HALF ? 89 : 55);
    }

    static boolean tick(ServerPlayer player, BlockPos wall, int sample, int samples, long tickStart,
                        Path directory, long waitMs, String affinity) throws IOException {
        if (sample == -40) {
            var skill = Skills.PARTICLE_WAVE_CANNON.get();
            var system = AbilitySystemServer.getSystem(player);
            var id = player.getUUID();
            system.setPlayerAbilityCategory(id, skill.getCategory());
            system.setPlayerLevel(id, 5);
            system.addPlayerSkill(player, skill.getKeyString());
            system.setPlayerSkillProficiency(id, skill, 3000);
            system.setPlayerBaseMaxCP(id, 100000);
            system.setPlayerAvailableCP(id, 100000);
            if (!skill.isEnabled(player)) system.toggleSkill(id, skill.getKeyString());
            DestroyBlocksSetting.setDestroyBlocksEnabled(player, true);
            DestroyBlocksSetting.setSkillDestroyBlocksEnabled(player, skill, true);
            range = ParticleWaveCannon.beamRange(player, skill.getEffectiveProficiencyMilestone(player));
            require(range >= 96, "effective range " + range);
            var packet = ParticleWaveCannon.StartPacket.INSTANCE;
            packet.setPacketListener(player.connection);
            ParticleWaveCannon.Server.handleStart(packet);
        }
        if (sample < 0) return false;
        if (sample < samples) {
            poseTick = sample;
            if (sample == 0) {
                observeSlowTicks();
                started = System.nanoTime();
                beam = player.level().getEntitiesOfClass(HighSpeedElectronBeam.class, player.getBoundingBox().inflate(8),
                        HighSpeedElectronBeam::isContinuous).stream().findFirst().orElseThrow();
            }
            require(beam.isAlive() && beam.distanceToSqr(player) < 9, "held beam stopped following the player");
            if (sample < HALF) {
                minX = Math.min(minX, beam.getX());
                maxX = Math.max(maxX, beam.getX());
            } else {
                double aim = beam.getLookAngle().x;
                minAim = Math.min(minAim, aim);
                maxAim = Math.max(maxAim, aim);
            }
            if (sample == HALF-1) walked = changedSurface(player, wall);
            long nanos = System.nanoTime() - tickStart;
            sampledTickStart = 0;
            (sample < HALF ? walk : sweep)[sample % HALF] = nanos;
            if (nanos >= 40_000_000) slowTicks.append(String.format(Locale.ROOT,
                    "sample=%d totalMs=%.2f preWorldMs=%.2f stack=%s%n", sample, nanos/1e6,
                    (beforeWorld-tickStart)/1e6, slowStack));
            return false;
        }
        if (sample == samples) {
            sampledTickStart = 0;
            tickThread = null;
            stopped = System.nanoTime();
            var packet = ParticleWaveCannon.StopPacket.INSTANCE;
            packet.setPacketListener(player.connection);
            ParticleWaveCannon.Server.handleStop(packet);
            poseTick = -1;
            swept = changedSurface(player, wall);
            return false;
        }
        if (sample < samples + 10) return false;
        var exposed = new HashSet<>(swept);
        exposed.removeAll(walked);
        long chunks = walked.stream().mapToLong(net.minecraft.world.level.ChunkPos::pack).distinct().count();
        var report = String.format(Locale.ROOT, "realHeldCast=1, sceneWaitMs=%d, range=%.2f, processors=%d, affinity=%s, TPS=%.2f%n"
                        + "walk samples=%d damagedSurface=%d chunks=%d muzzleTravel=%.2f %s%n"
                        + "sweep samples=%d newlyDamagedSurface=%d aimX=[%.3f,%.3f] %s%n",
                waitMs, range, Runtime.getRuntime().availableProcessors(), affinity, samples * 1e9 / (stopped-started),
                HALF, walked.size(), chunks, maxX-minX, BeamErosionLoad.stats(walk),
                HALF, exposed.size(), minAim, maxAim, BeamErosionLoad.stats(sweep));
        Files.writeString(directory.resolve("erosion-perf.txt"), report + slowTicks);
        require(beam.isRemoved() && changedSurface(player, wall).equals(swept), "continued changes after release");
        require(chunks >= 2 && maxX-minX > 24 && walked.size() >= 24, "walk did not cut across chunks");
        require(exposed.size() >= 3 && maxAim-minAim > .35, "turning failed to damage fresh terrain");
        require(Arrays.stream(walk).max().orElseThrow() < 40_000_000 && Arrays.stream(sweep).max().orElseThrow() < 40_000_000,
                "server tick reached 40 ms");
        Files.writeString(directory.resolve("erosion-result.txt"), "PASS");
        return true;
    }

    private static Set<BlockPos> changedSurface(ServerPlayer player, BlockPos wall) {
        var result = new HashSet<BlockPos>();
        for (var pos : BlockPos.betweenClosed(wall.offset(-2,0,-2), wall.offset(50,0,25))) {
            if (player.level().getBlockState(pos).isAir() || ErodedBlocks.at(player.level(), pos) != null)
                result.add(pos.immutable());
        }
        return result;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
