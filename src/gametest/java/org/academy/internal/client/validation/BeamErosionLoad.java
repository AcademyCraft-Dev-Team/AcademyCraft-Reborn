package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.meltdowner.BeamMeltEffects;
import org.academy.internal.common.ability.meltdowner.skills.lv4.ParticleWaveCannon;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/** Two maximum-range cannon paths fired straight down through fresh full-depth columns. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class BeamErosionLoad {
    private static final boolean ENABLED = "load".equals(System.getenv("ACADEMY_BEAM_EROSION_TEST"));
    private static final boolean FOUR_CORE = Boolean.getBoolean("academy.erosionFourCore");
    private static final boolean MOTION = Boolean.getBoolean("academy.erosionMotion");
    private static final long TARGET_NS = 40_000_000;
    private static final int WARMUP = 70, SAMPLES = FOUR_CORE ? 1200 : 240;
    private static final int LANES = FOUR_CORE ? 48 : 16;
    private static final long[] BEAM = new long[SAMPLES], TICK = new long[SAMPLES];
    private static volatile Path directory;
    private static volatile boolean finished;
    private static volatile BlockPos prepared;
    private static volatile boolean armed;
    private static final ErosionSceneGate scene = new ErosionSceneGate();
    private static long preparedAt, readyWaitMillis;
    private static int exitTicks;
    private static long startTick, startRun;
    private static int ticks;
    private static BlockPos wall;
    private static float range, radius;
    private static int depth, lane, lastLane, longestBore, completed;
    private static long lastLoadNotice;
    private static boolean openedWorld;
    private static boolean optionsApplied;
    private static String affinity = "system";

    private static String limitTestProcess() {
        if (!com.sun.jna.Platform.isWindows()) return "JVM-only";
        var kernel = com.sun.jna.platform.win32.Kernel32.INSTANCE;
        var process = kernel.GetCurrentProcess();
        var available = new com.sun.jna.platform.win32.BaseTSD.ULONG_PTRByReference();
        var system = new com.sun.jna.platform.win32.BaseTSD.ULONG_PTRByReference();
        if (!kernel.GetProcessAffinityMask(process, available, system)) throw new IllegalStateException("Cannot read test CPU affinity");
        long mask = available.getValue().longValue();
        while (Long.bitCount(mask) > 4) mask &= mask - 1;
        if (!kernel.SetProcessAffinityMask(process, new com.sun.jna.platform.win32.BaseTSD.ULONG_PTR(mask)))
            throw new IllegalStateException("Cannot limit test CPU affinity");
        return Long.toHexString(mask);
    }

    static void enterFixture(Minecraft mc) {
        if (mc.level != null) return;
        var screen = mc.gui.screen();
        if (screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen onboarding) onboarding.onClose();
        if (screen instanceof net.neoforged.neoforge.client.gui.LoadingErrorScreen
                || screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen) {
            String label = screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen
                    ? net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString()
                    : "Proceed to main menu";
            for (var child : screen.children()) {
                if (child instanceof net.minecraft.client.gui.components.Button button && button.getMessage().getString().equals(label)) {
                    button.onPress(new net.minecraft.client.input.MouseButtonEvent(0,0,new net.minecraft.client.input.MouseButtonInfo(0,0)));
                    break;
                }
            }
        }
        if (!openedWorld && mc.isGameLoadFinished() && mc.gui.overlay() == null
                && screen instanceof net.minecraft.client.gui.screens.TitleScreen) {
            openedWorld = true;
            mc.options.pauseOnLostFocus = false;
            mc.createWorldOpenFlows().openWorld("test",mc::stop);
        }
        long now = System.nanoTime();
        if (lastLoadNotice == 0 || now - lastLoadNotice >= java.util.concurrent.TimeUnit.MINUTES.toNanos(1)) {
            AcademyCraft.LOGGER.info("Erosion fixture waiting for world, screen={}", screen);
            lastLoadNotice = now;
        }
    }

    @SubscribeEvent public static void client(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        var mc = Minecraft.getInstance();
        if (FOUR_CORE && !optionsApplied && mc.isGameLoadFinished()) {
            affinity = limitTestProcess();
            mc.options.renderDistance().set(6);
            mc.options.simulationDistance().set(5);
            mc.options.particles().set(net.minecraft.server.level.ParticleStatus.MINIMAL);
            optionsApplied = true;
        }
        enterFixture(mc);
        if (finished) {
            if (++exitTicks >= 60) mc.stop();
            return;
        }
        if (mc.level == null || mc.player == null) return;
        if (directory == null && scene.ready(mc, mc.player.blockPosition(), true)) {
            directory = mc.gameDirectory.toPath();
        }
        var target = prepared;
        if (MOTION && armed && !finished) CannonMotionLoad.move(mc, target);
        if (target == null || armed) return;
        boolean received = mc.player.position().distanceToSqr(Vec3.atCenterOf(target)) < 64;
        for (int x : new int[]{-2, LANES+2}) for (int z : new int[]{-2, 5}) {
            var top = target.offset(x, 0, z);
            received &= mc.level.hasChunkAt(top) && mc.level.getBlockState(top).is(Blocks.STONE)
                    && mc.level.getBlockState(top.below(depth+1)).is(Blocks.BEDROCK);
        }
        if (targetScene.ready(mc, target, received)) {
            readyWaitMillis = (System.nanoTime() - preparedAt) / 1_000_000;
            AcademyCraft.LOGGER.info("Erosion load armed after {} ms at the prepared target", readyWaitMillis);
            armed = true;
        }
    }

    private static final ErosionSceneGate targetScene = new ErosionSceneGate();
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST) public static void before(ServerTickEvent.Pre event) {
        if (ENABLED) {
            startTick = System.nanoTime();
            if (MOTION) CannonMotionLoad.begin(startTick);
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST) public static void beforeWorld(ServerTickEvent.Pre event) {
        if (MOTION) CannonMotionLoad.beforeWorld();
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST) public static void after(ServerTickEvent.Post event) throws java.io.IOException {
        if (!ENABLED || directory == null || finished || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        var player = event.getServer().getPlayerList().getPlayers().getFirst();
        var level = player.level();
        if (prepared == null) {
            range = ParticleWaveCannon.beamRange(player, 3);
            radius = ParticleWaveCannon.terrainRadius(3);
            depth = (int)Math.floor(range);
            wall = new BlockPos(64, level.getMaxY()-12, 64);
            player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            player.teleportTo(level,wall.getX()+3,wall.getY()+3,wall.getZ(),java.util.Set.of(),0,87,true);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            for (var p : BlockPos.betweenClosed(wall.offset(-2,-depth-1,-2),wall.offset(LANES+2,0,MOTION ? 25 : 5))) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                level.setBlock(p, (p.getY() == wall.getY()-depth-1 ? Blocks.BEDROCK : Blocks.STONE).defaultBlockState(),2);
            }
            preparedAt = System.nanoTime();
            prepared = wall;
            return;
        }
        if (!armed) return;
        ticks++;
        int sample = ticks - WARMUP;
        if (MOTION) {
            try {
                if (CannonMotionLoad.tick(player, wall, sample, SAMPLES, startTick, directory, readyWaitMillis, affinity)) finished = true;
            } catch (RuntimeException error) {
                AcademyCraft.LOGGER.error("Cannon motion validation failed at sample {}", sample, error);
                Files.writeString(directory.resolve("erosion-result.txt"), "FAIL " + sample + " " + error);
                finished = true;
            }
            return;
        }
        if (sample >= SAMPLES) {
            int opened = 0;
            for (var p : BlockPos.betweenClosed(wall, wall.offset(LANES,-depth+1,3))) if (level.getBlockState(p).isAir()) opened++;
            int[] currentDepth = new int[2];
            for (int beam = 0; beam < 2; beam++) {
                while (currentDepth[beam] < depth && level.getBlockState(wall.offset(lane,-currentDepth[beam],beam*3)).isAir())
                    currentDepth[beam]++;
            }
            var report = String.format(Locale.ROOT,"sceneWaitMs=%d, samples=%d, beams=2, range=%.2f, radius=%.4f, depth=%d, opened=%d, fullBores=%d, currentDepths=%s, slowestPairTicks=%d, TPS=%.2f%nbeam %s%ntick %s%n",
                    readyWaitMillis, SAMPLES, range, radius, depth, opened, completed, Arrays.toString(currentDepth), longestBore, SAMPLES * 1e9 / (System.nanoTime()-startRun), stats(BEAM), stats(TICK));
            report += "processors=" + Runtime.getRuntime().availableProcessors() + ", maxHeapMiB="
                    + (Runtime.getRuntime().maxMemory() >> 20) + ", fourCoreProfile=" + FOUR_CORE + ", affinity=" + affinity + "\n";
            Files.writeString(directory.resolve("erosion-perf.txt"),report);
            Files.writeString(directory.resolve("erosion-result.txt"), completed < 2 ? "FAIL maximum depth not reached"
                    : Arrays.stream(TICK).anyMatch(t -> t >= TARGET_NS) ? "FAIL server tick reached 40 ms" : "PASS");
            finished = true;
            return;
        }
        if (ticks < 20) return;
        if (sample == 0) startRun = System.nanoTime();
        if (sample == 0) { lane = 1; lastLane = 0; }
        long start = System.nanoTime();
        for (int beam = 0; beam < 2; beam++) {
            var from = Vec3.atLowerCornerOf(wall.offset(lane,1,beam*3)).add(.5,0,.5);
            BeamMeltEffects.perforate(level,player,from,from.add(0,-range,0),radius,4);
        }
        if (sample >= 0) {
            BEAM[sample] = System.nanoTime() - start;
            if (lane <= LANES && level.getBlockState(wall.offset(lane,1-depth,0)).isAir()
                    && level.getBlockState(wall.offset(lane,1-depth,3)).isAir()) {
                for (int beam = 0; beam < 2; beam++)
                    for (int y = 0; y < depth; y++)
                        if (!level.getBlockState(wall.offset(lane,-y,beam*3)).isAir())
                            throw new IllegalStateException("Skipped solid material at depth " + y);
                completed += 2;
                longestBore = Math.max(longestBore, sample-lastLane+1);
                lastLane = sample+1;
                lane = Math.min(lane+1,LANES+1);
            }
            TICK[sample] = System.nanoTime() - startTick;
        }
    }

    static String stats(long[] values) {
        var sorted = values.clone();
        Arrays.sort(sorted);
        return String.format(Locale.ROOT,"mean=%.2fms p95=%.2fms max=%.2fms atOrAbove40=%d",
                Arrays.stream(sorted).average().orElseThrow()/1e6, sorted[(int)Math.ceil(sorted.length*.95)-1]/1e6,
                sorted[sorted.length-1]/1e6, Arrays.stream(sorted).filter(v -> v >= TARGET_NS).count());
    }
}
