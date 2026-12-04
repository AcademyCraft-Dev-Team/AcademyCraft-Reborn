package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.LoadingErrorScreen;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalScope;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ControlTerminalSmoke {
    private static final boolean HEAD_ONLY = Boolean.getBoolean("academy.controlTerminal.headOnly");
    private static final float[] TARGETS = {100.0F, 179.0F, -170.0F};
    private static boolean opened;
    private static boolean stopped;
    private static int ticks;
    private static int wait = 15;
    private static int phase;
    private static Mob turningMob;
    private static int turningMobId;
    private static float turningHeadYaw = TARGETS[0];
    private static float lastRenderedHeadYaw;
    private static int headSamples;
    private static CompletableFuture<Void> serverStep;

    private ControlTerminalSmoke() {}

    @SubscribeEvent
    public static void moveTurningMob(EntityTickEvent.Post event) {
        if (event.getEntity() != turningMob) return;
        turningMob.setPos(turningMob.position().add(0.04, 0, 0));
        turningMob.setYBodyRot(turningHeadYaw - 55);
        turningMob.setYHeadRot(turningHeadYaw);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!HEAD_ONLY || stopped) return;
        var client = Minecraft.getInstance();
        try {
            require(++ticks < 1800, "Timed out in head pose smoke test");
            var server = client.getSingleplayerServer();
            if (server == null || client.player == null || client.level == null) {
                openWorld(client);
                return;
            }
            if (serverStep != null) {
                if (!serverStep.isDone()) return;
                serverStep.join();
                serverStep = null;
            }
            if (wait-- > 0) return;
            if (phase == 0) {
                var playerId = client.player.getUUID();
                serverStep = server.submit(() -> startTurningMob(server.getPlayerList().getPlayer(playerId)));
                wait = 6;
                phase++;
                return;
            }
            sampleTurningMob(client);
            if (++headSamples < (phase == 1 ? 55 : 24)) return;
            float target = TARGETS[phase - 1];
            require(Math.abs(Mth.wrapDegrees(lastRenderedHeadYaw - target)) <= 1.0F,
                    "Client head did not reach the server's direction: expected " + target + ", saw " + lastRenderedHeadYaw);
            if (phase == TARGETS.length) {
                AcademyCraft.LOGGER.info("CONTROL_TERMINAL_HEAD_SMOKE_PASSED");
                stopped = true;
                client.stop();
            } else {
                float next = TARGETS[phase++];
                headSamples = 0;
                serverStep = server.submit(() -> {
                    turningHeadYaw = next;
                });
            }
        } catch (Throwable failure) {
            AcademyCraft.LOGGER.error("CONTROL_TERMINAL_HEAD_SMOKE_FAILED", failure);
            stopped = true;
            client.stop();
        }
    }

    private static void openWorld(Minecraft client) {
        if (client.gui.screen() instanceof AccessibilityOnboardingScreen screen) screen.onClose();
        if (client.gui.screen() instanceof LoadingErrorScreen warning) {
            for (var widget : warning.children()) {
                if (widget instanceof Button button && button.getMessage().getString().equals("Proceed to main menu")) {
                    button.onPress(new MouseButtonEvent(0, 0, new MouseButtonInfo(0, 0)));
                    break;
                }
            }
        }
        if (!opened && client.isGameLoadFinished() && client.gui.overlay() == null
                && client.gui.screen() instanceof TitleScreen screen) {
            opened = true;
            client.options.pauseOnLostFocus = false;
            client.createWorldOpenFlows().createFreshLevel("temporal-head-" + System.currentTimeMillis(),
                    new LevelSettings("Temporal head validation", GameType.CREATIVE,
                            new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
                            true, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(7314L, false, false), WorldPresets::createNormalWorldDimensions, screen);
        }
    }

    private static void startTurningMob(ServerPlayer player) {
        turningMob = EntityTypes.ZOMBIE.create(player.level(), EntitySpawnReason.COMMAND);
        require(turningMob != null, "Could not create slow head fixture");
        turningMob.setNoAi(true);
        turningMob.setNoGravity(true);
        turningMob.snapTo(player.getX() - 3, player.getY() + 4, player.getZ(), 0, 0);
        require(player.level().addFreshEntity(turningMob), "Could not spawn slow head fixture");
        turningMobId = turningMob.getId();
        TemporalApi.get(player).acquireField(TemporalField.scale(
                TemporalScope.entities(Set.of(turningMob.getUUID())), Set.of(TemporalChannel.ENTITY), 0.25));
    }

    private static void sampleTurningMob(Minecraft client) {
        var turning = client.level.getEntity(turningMobId);
        require(turning != null, "The slow moving head fixture was not tracked");
        for (int sample = 0; sample <= 2; sample++) {
            var pose = (LivingEntityRenderState) client.getEntityRenderDispatcher().extractEntity(turning, sample / 2.0F);
            float yaw = Mth.wrapDegrees(pose.yRot + pose.bodyRot);
            float step = Mth.wrapDegrees(yaw - lastRenderedHeadYaw);
            require(step >= -0.1F, "The slow moving mob looked backwards: " + lastRenderedHeadYaw + " -> " + yaw);
            require(headSamples == 0 || step <= 20.0F,
                    "The slow moving mob snapped between frames: " + lastRenderedHeadYaw + " -> " + yaw);
            lastRenderedHeadYaw = yaw;
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
