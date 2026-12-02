package org.academy.validation;

import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalFieldLease;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.client.time.TemporalClientRuntime;
import org.academy.internal.client.render.vfx.DarkmatterSixWingsVfxClient;
import org.academy.internal.client.render.vfx.IronSandVfxClient;
import org.academy.internal.client.render.vfx.WhiteWingVfxClient;
import org.academy.internal.client.render.vfx.WingAvatarRegistry;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWingStatePacket;
import org.academy.internal.common.ability.electromaster.skills.lv4.IronSandArsenal;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.server.time.TemporalRuntime;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class TemporalPlayerPresentationSmoke {
    private static final TemporalPauseSource SOURCE = TemporalPauseSource.ACADEMY_PAUSE;
    private static final int WARMUP_TICKS = 8;
    private static final int SAMPLE_TICKS = 24;
    private static final float PHASE_EPSILON = 1.0E-4F;
    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario(GameType.SURVIVAL, 0.25F, false),
            new Scenario(GameType.SURVIVAL, 2.5F, false),
            new Scenario(GameType.SURVIVAL, 0.0F, false),
            new Scenario(GameType.SURVIVAL, 0.0F, true),
            new Scenario(GameType.SURVIVAL, 0.25F, true),
            new Scenario(GameType.CREATIVE, 0.0F, false),
            new Scenario(GameType.CREATIVE, 0.25F, false),
            new Scenario(GameType.CREATIVE, 2.5F, false),
            new Scenario(GameType.SPECTATOR, 0.0F, false),
            new Scenario(GameType.SPECTATOR, 0.25F, false),
            new Scenario(GameType.SPECTATOR, 2.5F, false),
            new Scenario(GameType.SURVIVAL, 0.25F, false, true)
    );

    private TemporalFieldLease field;
    private UUID immunity;
    private CompletableFuture<Void> transition;
    private int scenarioIndex;
    private int clientTicks;
    private int warmup;
    private int baselineClientTick;
    private int baselinePlayerTick;
    private int lastClientTick;
    private int lastPlayerTick;
    private int slowClockCrossings;
    private int movingCameraFrames;
    private int handFrames;
    private int swingFrames;
    private float lastPhase;
    private double lastCameraZ;
    private float handPhase = Float.NaN;
    private float swingProgress;
    private int effectFrames;
    private int movingEffectFrames;
    private int stormBodyFrames;
    private float effectBaselineAge;
    private float darkmatterBaselineAge;
    private float ironSandBaselineAge;
    private double lastEffectZ;
    private final TemporalAuditedVfxSmoke audited = new TemporalAuditedVfxSmoke();

    void tick(Minecraft client, MinecraftServer server) {
        if (client.player == null || client.gameMode == null) return;
        clientTicks++;
        if (transition == null) {
            if (scenarioIndex < SCENARIOS.size()) {
                client.options.setCameraType(scenario().thirdPerson() ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
            }
            if (scenarioIndex == 0) {
                if (client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.enableVsync().set(false);
                client.options.framerateLimit().set(120);
                client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
            }
            var playerId = client.player.getUUID();
            transition = server.submit(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                if (player == null) throw new IllegalStateException("Player presentation smoke lost its test player");
                configure(player);
            });
        }
        if (warmup < WARMUP_TICKS && ready(client)) warmup++;
        if (warmup < WARMUP_TICKS || scenarioIndex == SCENARIOS.size()) return;
        if (scenario().checksEffects()) {
            audited.prepare(client.player, scenario().expectedScale());
            client.options.keyUp.setDown(scenarioIndex == 0 || scenario().thirdPerson());
            client.options.keyDown.setDown(scenarioIndex == 3);
        }
        if (clientTicks % 7 == 0 && scenario().animatesHands()) {
            client.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    void renderAuditedPreview(Minecraft client, LevelRenderEvent event) {
        if (transition != null && warmup >= WARMUP_TICKS && scenarioIndex < SCENARIOS.size()
                && scenario().checksEffects() && client.player != null && client.gui.screen() == null) {
            audited.renderPreview(client, event);
        }
    }

    private void configure(ServerPlayer player) {
        var runtime = (TemporalRuntime) TemporalApi.get(player);
        if (field != null) field.close();
        if (immunity != null) {
            runtime.removeDebugImmunity(immunity);
            immunity = null;
        }
        if (scenarioIndex == SCENARIOS.size()) {
            player.setGameMode(GameType.CREATIVE);
            return;
        }

        var scenario = scenario();
        if (scenarioIndex == 0) {
            var floor = player.blockPosition().above(12);
            var level = player.level();
            for (var pos : BlockPos.betweenClosed(floor.offset(-2, 0, -10), floor.offset(2, 0, 8))) {
                level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            }
            player.connection.teleport(floor.getX() + 0.5D, floor.getY() + 1.0D, floor.getZ() + 0.5D, 0.0F, 0.0F);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        }
        player.setGameMode(scenario.mode());
        field = runtime.acquireField(new TemporalField(
                TemporalScope.entities(Set.of(player.getUUID())),
                Set.of(TemporalChannel.ENTITY),
                scenario.fieldScale(),
                SOURCE
        ));
        if (scenario.tagged()) immunity = runtime.addDebugImmunity(List.of(player), Set.of(SOURCE));
        require(Math.abs(runtime.effectiveScale(player, TemporalChannel.ENTITY) - scenario.expectedScale()) < 1.0E-6D,
                "Server did not apply the expected player scale");
    }

    private boolean ready(Minecraft client) {
        if (!transition.isDone()) return false;
        transition.join();
        if (scenarioIndex == SCENARIOS.size()) return false;
        var scenario = scenario();
        return client.gameMode.getPlayerMode() == scenario.mode()
                && TemporalClientRuntime.effectivePlayerScale(client.player.getUUID()) == scenario.expectedScale()
                && TemporalClientRuntime.isImmune(client.player) == scenario.immune();
    }

    void renderHand(RenderHandEvent event) {
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getItemStack().is(Items.IRON_SWORD)) {
            handPhase = event.getPartialTick();
            swingProgress = event.getSwingProgress();
        }
    }

    void prepareAttachedEffects(Minecraft client) {
        if (client.player != null && scenarioIndex < SCENARIOS.size()) enableEffects(client.player);
    }

    boolean renderFrame(Minecraft client, DeltaTracker deltaTracker) {
        if (client.player != null) {
            // Exercise rendering without replacing the walking fixture's travel controls.
            client.player.setData(AttachmentTypes.ACTIVATED_STORM_WING.get(), false);
            client.player.setData(AttachmentTypes.ACTIVATED_BLACK_WING.get(), false);
        }
        float sampledHandPhase = handPhase;
        handPhase = Float.NaN;
        if (transition == null || client.player == null || client.gameMode == null) return false;
        if (scenarioIndex == SCENARIOS.size()) {
            if (!transition.isDone()) return false;
            transition.join();
            disableEffects(client.player);
            AcademyCraft.LOGGER.info("TEMPORAL_PLAYER_PRESENTATION_SMOKE_PASSED scenarios={}", SCENARIOS.size());
            return true;
        }
        var camera = client.gameRenderer.mainCamera();
        if (warmup < WARMUP_TICKS || camera.entity() != client.player || !ready(client)) return false;

        var scenario = scenario();
        float phase = camera.getCameraEntityPartialTicks(deltaTracker);
        int playerTick = client.player.tickCount;
        require(phase >= 0.0F && phase <= 1.0F, "Invalid camera phase " + phase);
        if (scenario.immune()) {
            require(Math.abs(phase - deltaTracker.getGameTimeDeltaPartialTick(true)) <= PHASE_EPSILON,
                    "Immune camera did not use vanilla interpolation");
        } else if (scenario.expectedScale() == 0.0F) {
            require(phase == 1.0F, "Frozen camera phase changed");
        }
        if (lastClientTick != 0 && scenario.expectedScale() == 0.25F && playerTick == lastPlayerTick && !scenario.thirdPerson()) {
            require(phase + PHASE_EPSILON >= lastPhase, "Camera phase rolled back in one logical tick: " + lastPhase + " -> " + phase);
            if (clientTicks != lastClientTick) slowClockCrossings++;
            double previousZ = client.player.zo;
            double currentZ = client.player.getZ();
            double cameraZ = camera.position().z;
            require(Math.abs(cameraZ - Mth.lerp(phase, previousZ, currentZ)) < 1.0E-5D,
                    "Camera position did not follow the player pose interpolation");
            if (currentZ - previousZ > 1.0E-4D && phase - lastPhase > PHASE_EPSILON) {
                require(cameraZ > lastCameraZ, "Camera did not move forward between frames");
                movingCameraFrames++;
            }
        }
        if (!Float.isNaN(sampledHandPhase)) {
            require(Math.abs(sampledHandPhase - phase) <= PHASE_EPSILON, "Camera and main hand used different phases");
            handFrames++;
            if (swingProgress > 0.0F && swingProgress < 1.0F) swingFrames++;
        }
        if (scenario.checksEffects()) {
            sampleAttachedEffects(client, deltaTracker);
            audited.sample(client, deltaTracker.getGameTimeDeltaPartialTick(false));
        }
        if (lastClientTick == 0) {
            baselineClientTick = clientTicks;
            baselinePlayerTick = playerTick;
        }
        lastClientTick = clientTicks;
        lastPlayerTick = playerTick;
        lastPhase = phase;
        lastCameraZ = camera.position().z;
        int elapsed = clientTicks - baselineClientTick;
        if (elapsed < SAMPLE_TICKS) return false;

        int ticks = playerTick - baselinePlayerTick;
        float scale = scenario.expectedScale();
        int tolerance = scale == 0.0F ? 0 : scale > 1.0F ? 5 : 2;
        require(Math.abs(ticks - elapsed * scale) <= tolerance,
                "Expected " + elapsed * scale + " logical ticks, observed " + ticks);
        require(scale != 0.25F || scenario.thirdPerson() || slowClockCrossings >= 3, "Too few slow-motion tick boundaries were rendered");
        require(scale != 0.25F || scenario.thirdPerson() || movingCameraFrames >= 3, "No interpolated camera movement was rendered");
        require(scenario.mode() == GameType.SPECTATOR || scenario.thirdPerson() || handFrames >= 3, "Main hand was not rendered");
        require(!scenario.animatesHands() || swingFrames >= 1, "No interpolated hand swing was rendered");
        if (scenario.checksEffects()) {
            audited.finish(client.player, scale, scenario.immune(), scenario.thirdPerson(),
                    scenarioIndex == 0 || scenarioIndex == 3 || scenario.thirdPerson());
            require(effectFrames >= 5, "Too few frames with all attached graphs");
            require(scenarioIndex != 0 && scenarioIndex != 3 && !scenario.thirdPerson() || movingEffectFrames >= 3,
                    "Attachments were not sampled during movement");
            require(!scenario.thirdPerson() || stormBodyFrames >= 5, "Storm Wing did not get a rendered avatar root");
            AcademyCraft.LOGGER.info("TEMPORAL_ATTACHED_VFX_CHECK rate={} immune={} thirdPerson={} frames={} moving={} storm={}",
                    scenario.expectedScale(), scenario.immune(), scenario.thirdPerson(), effectFrames, movingEffectFrames, stormBodyFrames);
        }
        AcademyCraft.LOGGER.info("TEMPORAL_PLAYER_PRESENTATION_CHECK mode={} fieldScale={} tagged={} ticks={} baseTicks={} handFrames={} swingFrames={} slowBoundaries={} movingCameraFrames={}",
                scenario.mode(), scenario.fieldScale(), scenario.tagged(), ticks, elapsed, handFrames, swingFrames,
                slowClockCrossings, movingCameraFrames);
        client.options.keyUp.setDown(false);
        client.options.keyDown.setDown(false);
        scenarioIndex++;
        transition = null;
        warmup = lastClientTick = slowClockCrossings = movingCameraFrames = handFrames = swingFrames = 0;
        effectFrames = movingEffectFrames = stormBodyFrames = 0;
        return false;
    }

    private void sampleAttachedEffects(Minecraft client, DeltaTracker deltaTracker) {
        var player = client.player;
        var effects = VfxGraphManager.INSTANCE.activeEffects();
        var black = find(effects, "black_wings");
        var white = find(effects, "white_wings");
        var darkmatter = find(effects, "darkmatter_six_wings");
        var ironSand = find(effects, "iron_sand_defense");
        if (black == null || white == null || darkmatter == null || ironSand == null) return;

        var avatar = client.getEntityRenderDispatcher().extractEntity(player, deltaTracker.getGameTimeDeltaPartialTick(false));
        require(Math.abs(ironSand.position().z - avatar.z) < .003 && Math.abs(darkmatter.position().z - avatar.z) < .003,
                "Iron Sand or Darkmatter wings detached from the rendered player");
        require(Math.abs(black.effect().floatParameter("vortex_time", -1f) - avatar.ageInTicks / 20f) < .002f,
                "Black Wing did not follow the rendered animation clock");
        if (!scenario().thirdPerson() && !WingAvatarRegistry.entries().containsKey(player.getId())) {
            float yaw = Mth.rotLerp(avatar.partialTick, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
            require(Math.abs(black.position().z - avatar.z + .1125 * Mth.cos(yaw)) < .003,
                    "Black Wing fallback anchor detached from the rendered player");
            require(Math.abs(white.position().z - avatar.z + .16 * Mth.cos(yaw)) < .003,
                    "White Wing fallback anchor detached from the rendered player");
        } else if (scenario().thirdPerson() && WingAvatarRegistry.entries().containsKey(player.getId())) {
            stormBodyFrames++;
        }
        if (effectFrames++ == 0) {
            effectBaselineAge = avatar.ageInTicks;
            darkmatterBaselineAge = darkmatter.gameAgeSeconds();
            ironSandBaselineAge = ironSand.gameAgeSeconds();
        } else {
            if (Math.abs(avatar.z - lastEffectZ) > 1.0E-5D) movingEffectFrames++;
            float seconds = (avatar.ageInTicks - effectBaselineAge) / 20f;
            require(Math.abs(darkmatter.gameAgeSeconds() - darkmatterBaselineAge - seconds) < .015
                            && Math.abs(ironSand.gameAgeSeconds() - ironSandBaselineAge - seconds) < .015,
                    "Attached graph time drifted from the player clock");
        }
        lastEffectZ = avatar.z;
    }

    private static ActiveEffect find(List<ActiveEffect> effects, String name) {
        var key = "academy:vfxgraph/" + name;
        return effects.stream().filter(effect -> !effect.isStopped() && key.equals(effect.assetKey()))
                .findFirst().orElse(null);
    }

    private static void enableEffects(LocalPlayer player) {
        player.setData(AttachmentTypes.ACTIVATED_STORM_WING.get(), true);
        player.setData(AttachmentTypes.ACTIVATED_BLACK_WING.get(), true);
        player.setData(AttachmentTypes.DARKMATTER_SIX_WINGS.get(), true);
        player.setData(AttachmentTypes.IRON_SAND_DATA.get(), new IronSandArsenal.Data(true, 0, true, 0, 12));
        if (!WhiteWingVfxClient.hasState(player.getId())) {
            WhiteWingVfxClient.receive(new WhiteWingStatePacket.State(player.getId(), player.getUUID(), 1, 1, 0,
                    true, -1, List.of(), Vec3.ZERO, Vec3.ZERO, -1, 0));
        }
        DarkmatterSixWingsVfxClient.attach(player);
        IronSandVfxClient.tick();
    }

    private static void disableEffects(LocalPlayer player) {
        player.setData(AttachmentTypes.DARKMATTER_SIX_WINGS.get(), false);
        player.setData(AttachmentTypes.IRON_SAND_DATA.get(), IronSandArsenal.Data.DEFAULT);
        WhiteWingVfxClient.clear();
        IronSandVfxClient.clear();
    }

    private Scenario scenario() {
        return SCENARIOS.get(scenarioIndex);
    }

    private void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(scenario() + " " + message);
    }

    private record Scenario(GameType mode, float fieldScale, boolean tagged, boolean thirdPerson) {
        Scenario(GameType mode, float fieldScale, boolean tagged) {
            this(mode, fieldScale, tagged, false);
        }

        boolean immune() {
            return tagged || mode == GameType.CREATIVE || mode == GameType.SPECTATOR;
        }

        float expectedScale() {
            return immune() ? 1.0F : fieldScale;
        }

        boolean animatesHands() {
            return mode != GameType.SPECTATOR && expectedScale() > 0.0F && !thirdPerson;
        }

        boolean checksEffects() {
            return mode == GameType.SURVIVAL;
        }
    }
}
