package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.common.ability.SyncTypes;
import org.academy.api.common.attribute.AbilityFactor;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.client.app.props.PropsApp;
import org.academy.internal.client.app.props.PropsClientState;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.attribute.PropsPackets;
import org.misaka.MisakaNetworkClient;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Opt-in perspective-key and PROPS snapshot-recovery regression in an isolated client. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ReflectionCameraClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.reflectionCameraSmoke");
    private static final ArrayList<Map<String, Object>> RESULTS = new ArrayList<>();
    private static final double[] PROPS_VALUES = {100, 200, 300, 400, 1000};
    private static volatile boolean serverReady;
    private static volatile Throwable serverFailure;
    private static boolean prepared, finished;
    private static int stage, ticks, totalTicks;

    private ReflectionCameraClientSmoke() {
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        try {
            check(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .startsWith("reflection-camera-smoke"), "Isolated directory required");
            check(++totalTicks < 1800, "Camera smoke timed out at stage " + stage);
            if (serverFailure != null) throw new IllegalStateException("Server preparation failed", serverFailure);
            if (!prepared) {
                prepared = true;
                client.options.pauseOnLostFocus = false;
                client.gui.setScreen(null);
                client.options.setCameraType(CameraType.FIRST_PERSON);
                var id = client.player.getUUID();
                client.getSingleplayerServer().execute(() -> {
                    try {
                        var player = client.getSingleplayerServer().getPlayerList().getPlayer(id);
                        var system = AbilitySystemServer.getSystem(player);
                        system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
                        system.setPlayerLevel(id, 5);
                        system.setPlayerBaseMaxCP(id, 1_000_000);
                        system.setPlayerAvailableCP(id, 1_000_000);
                        system.addPlayerSkill(player, Skills.VECTOR_REFLECTION.get().getKeyString());
                        if (Skills.VECTOR_REFLECTION.get().isEnabled(player)) VectorReflection.Server.forceDeactivate(player);
                        var storedPlayer = system.getPlayerData(id);
                        var props = storedPlayer.getPropsData();
                        props.initialize(PROPS_VALUES);
                        props.start();
                        for (var factor : AbilityFactor.values()) props.setLocked(factor, true);
                        storedPlayer.markDirty();
                        system.schedulePlayerSync(id, SyncTypes.PROPS_DATA);
                        serverReady = true;
                    } catch (Throwable failure) {
                        serverFailure = failure;
                    }
                });
                return;
            }
            if (!serverReady || !AbilitySystemClient.isSkillLearned(Skills.VECTOR_REFLECTION.get())) return;
            if (++ticks < 20) return;
            switch (stage) {
                case 0, 1, 2, 4, 5, 6 -> {
                    boolean protectedView = stage >= 4;
                    if (TemporalClientRuntime.isLocalExternallyImmune() != protectedView) return;
                    int index = protectedView ? stage - 4 : stage;
                    var expected = new CameraType[]{CameraType.FIRST_PERSON, CameraType.THIRD_PERSON_BACK,
                            CameraType.THIRD_PERSON_FRONT}[index];
                    check(client.options.getCameraType() == expected, "Perspective key did not select " + expected);
                    var camera = client.gameRenderer.mainCamera();
                    var partialTick = camera.getCameraEntityPartialTicks(client.getDeltaTracker());
                    float yaw = client.player.getViewYRot(partialTick) + (expected.isMirrored() ? 180 : 0);
                    float pitch = client.player.getViewXRot(partialTick) * (expected.isMirrored() ? -1 : 1);
                    var result = new LinkedHashMap<String, Object>();
                    result.put("reflection", protectedView);
                    result.put("perspective", expected.name());
                    result.put("yaw", camera.yRot());
                    result.put("expected_yaw", yaw);
                    result.put("pitch", camera.xRot());
                    result.put("expected_pitch", pitch);
                    result.put("distance", camera.position().distanceTo(client.player.getEyePosition(partialTick)));
                    RESULTS.add(result);
                    Screenshot.grab(client.gameDirectory, "camera-" + stage + ".png",
                            client.gameRenderer.mainRenderTarget(), 1, ignored -> {});
                    check(Math.abs(Mth.wrapDegrees(camera.yRot() - yaw)) < 1f, "Camera yaw is incorrect in " + expected);
                    check(Math.abs(camera.xRot() - pitch) < 1f, "Camera pitch is incorrect in " + expected);
                    KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_F5));
                    next();
                }
                case 3 -> {
                    var id = client.player.getUUID();
                    client.getSingleplayerServer().execute(() -> {
                        try {
                            var player = client.getSingleplayerServer().getPlayerList().getPlayer(id);
                            Skills.VECTOR_REFLECTION.get().toggle(player);
                        } catch (Throwable failure) { serverFailure = failure; }
                    });
                    next();
                }
                case 7 -> {
                    checkProps(client);
                    client.player.getAttribute(PlayerAttributes.NEURAL_ACTIVITY).setBaseValue(0);
                    PropsClientState.sync(new PropsPackets.SyncPacket(new double[5], 0, false));
                    PropsApp.INSTANCE.createContext();
                    next();
                }
                case 8 -> {
                    if (!PropsClientState.isStarted()) return;
                    checkProps(client);
                    RESULTS.add(Map.of("case", "props_app_recovers_lost_snapshot", "passed", true));
                    client.player.getAttribute(PlayerAttributes.NEURAL_ACTIVITY).setBaseValue(0);
                    PropsClientState.sync(new PropsPackets.SyncPacket(new double[5], 0, false));
                    next();
                }
                case 9 -> {
                    if (!PropsClientState.isStarted()) return;
                    checkProps(client);
                    RESULTS.add(Map.of("case", "props_full_locked_snapshot_recovers_without_growth", "passed", true));
                    next();
                }
                case 10 -> {
                    client.player.getAttribute(PlayerAttributes.NEURAL_ACTIVITY).setBaseValue(0);
                    PropsClientState.sync(new PropsPackets.SyncPacket(new double[5], 0, false));
                    MisakaNetworkClient.send(PropsPackets.StartPacket.INSTANCE);
                    next();
                }
                case 11 -> {
                    check(ticks < 100, "Repeated start did not acknowledge the existing PROPS state");
                    if (!PropsClientState.isStarted()) return;
                    checkProps(client);
                    RESULTS.add(Map.of("case", "props_start_retry_preserves_and_resends_progress", "passed", true));
                    finish(client, null);
                }
                default -> throw new IllegalStateException("Unexpected stage " + stage);
            }
        } catch (Throwable failure) {
            finish(client, failure);
        }
    }

    private static void next() {
        stage++;
        ticks = 0;
    }

    private static void checkProps(Minecraft client) {
        check(PropsClientState.isStarted(), "PROPS started flag was lost");
        for (var factor : AbilityFactor.values()) {
            check(PropsClientState.get(factor) == PROPS_VALUES[factor.ordinal()], "PROPS value lost: " + factor);
            check(PropsClientState.isLocked(factor), "PROPS lock lost: " + factor);
        }
        check(client.player.getAttributeValue(PlayerAttributes.NEURAL_ACTIVITY) == 1000,
                "PROPS effective attribute did not recover");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void finish(Minecraft client, Throwable failure) {
        var report = new LinkedHashMap<String, Object>();
        report.put("passed", failure == null);
        report.put("stage", stage);
        report.put("cases", RESULTS);
        if (failure != null) report.put("failure", failure.toString());
        try {
            Files.writeString(client.gameDirectory.toPath().resolve("reflection-camera-smoke.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        } catch (Exception error) { AcademyCraft.LOGGER.error("Failed to write camera smoke", error); }
        if (failure == null) AcademyCraft.LOGGER.info("REFLECTION_CAMERA_SMOKE_PASSED");
        else AcademyCraft.LOGGER.error("REFLECTION_CAMERA_SMOKE_FAILED", failure);
        finished = true;
        client.stop();
    }
}
