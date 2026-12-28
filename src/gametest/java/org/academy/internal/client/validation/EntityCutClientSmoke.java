package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.academy.AcademyCraft;
import org.academy.api.client.render.entitycut.EntityVisualSnapshots;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.effect.CutPlane;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.effect.EntityCutEffects;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.client.render.entitycut.VanillaEntitySnapshot;
import org.academy.internal.client.render.vfx.ZeroDimensionCutVfx;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterCut;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.academy.internal.common.ability.teleport.skills.lv2.SelfTeleport;
import org.academy.internal.common.ability.teleport.skills.lv5.SpacialExcision;
import org.academy.mixin.common.LivingEntityDamageInvoker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Opt-in real integrated-network/render probe. Only an isolated entity-cut-smoke* game directory
 * is admitted; the fixture never opens a world outside that directory.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class EntityCutClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.entityCutSmoke");
    private static final boolean SHORT = Boolean.getBoolean("academy.entityCutSmoke.short");
    private static final Vec3 TARGET_POSITION = new Vec3(2048.5, 202.5, 2048.5);
    private static final Vec3 FRONT_CAMERA = new Vec3(2052.2, 201.6, 2043.2);
    private static final Vec3 REAR_CAMERA = new Vec3(2044.5, 201.9, 2053);
    private static final Vec3 CAMERA_LOOK_AT = new Vec3(2048.5, 202, 2048.5);
    private static final int MOTION_FRAME_COUNT = 50;
    private static final int MOTION_FRAME_INTERVAL_TICKS = 2;
    private static final List<String> CASES = List.of("nonlethal", "totem", "cancelled_death", "lethal");
    private static final List<String> PASSED = new ArrayList<>();
    private static final List<String> SCREENSHOTS = new ArrayList<>();
    private static final List<MotionFrame> MOTION_FRAMES = new ArrayList<>();
    private static Phase phase = Phase.STARTUP;
    private static int totalTicks, phaseTicks, caseIndex;
    private static boolean opened, finished, screenshotPending;
    private static long preparedBefore, committedBefore, renderedBefore;
    private static int submittedMotionFrames, pendingMotionFrames;
    private static int peakActiveBodies, peakSleepingBodies;
    private static long peakCollisionContacts, motionStartedAt, lastMotionRenderedFrame = -1;
    private static double peakMaximumSpeed;
    private static EntityCutClient.PhysicsDiagnostics firstPhysics, lastLivePhysics, settledPhysics;
    private static Path directory;
    private static volatile String failure;
    private static String rendererClass;
    private static volatile boolean fixtureReady, screenshotSaved;
    private static volatile boolean respawnReady;
    private static Entity deadClientPlayer;
    private static LocalPlayer deadLocalPlayer;
    private static VitalSuppressionLease localPermanent, localTimed;
    private static volatile UUID targetId;
    private static volatile CaseOutcome outcome;
    // Only the integrated server thread accesses these objects.
    private static LivingEntity target;
    private static EntityCutEffects.PreparedCut prepared;

    private EntityCutClientSmoke() {
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!ENABLED || finished) return;
        var mc = Minecraft.getInstance();
        try {
            directory = mc.gameDirectory.toPath().toAbsolutePath().normalize();
            require(directory.getFileName().toString().startsWith("entity-cut-smoke"),
                    "Entity cut smoke requires an isolated entity-cut-smoke* game directory");
            require(++totalTicks <= 3000, "Entity cut smoke exceeded its finite deadline in " + phase);
            require(failure == null, "Server or screenshot failure: " + failure);
            if (mc.level == null || mc.player == null) {
                startup(mc);
                return;
            }
            require(mc.getSingleplayerServer() != null, "Entity cut smoke requires an integrated server");
            mc.options.pauseOnLostFocus = false;
            if (phase == Phase.STARTUP && mc.gui.screen() instanceof DeathScreen) {
                if (totalTicks % 20 == 0) mc.player.connection.send(new ServerboundClientCommandPacket(
                        ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                return;
            }
            if (mc.gui.screen() != null && !(phase == Phase.WAIT_LOCAL_CUT
                    && mc.gui.screen() instanceof DeathScreen)) return;
            phaseTicks++;
            observePhysics();
            switch (phase) {
                case STARTUP -> {
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    mc.getTutorial().setStep(TutorialSteps.NONE);
                    server(EntityCutClientSmoke::prepareArena);
                    next(Phase.ARENA);
                }
                case ARENA -> {
                    if (!fixtureReady || phaseTicks < 80) return;
                    server(EntityCutClientSmoke::spawnTarget);
                    next(Phase.WAIT_ENTITY);
                }
                case WAIT_ENTITY -> {
                    if (targetId == null || mc.level.getEntity(targetId) == null || phaseTicks < 15) return;
                    var entity = Objects.requireNonNull(mc.level.getEntity(targetId));
                    var dispatcher = mc.getEntityRenderDispatcher();
                    rendererClass = dispatcher.getRenderer(dispatcher.extractEntity(entity, 1)).getClass().getName();
                    if (entity instanceof AbstractClientPlayer player) {
                        require(player.getSkin().model().getSerializedName().equals(
                                        System.getProperty("academy.entityCutSmoke.playerModel", "wide")),
                                "Unexpected player model " + player.getSkin().model());
                    }
                    if (!armorProbe().isEmpty() && entity instanceof LivingEntity living) {
                        var snapshot = EntityVisualSnapshots.capture(living, 1)
                                .orElseThrow(() -> new IllegalStateException("HBM armor capture returned no geometry"));
                        String material = armorProbe().equals("dns") ? "hbm:textures/armor/dnt_"
                                : "hbm:textures/entity/equipment/humanoid/dnt.png";
                        require(snapshot.materials().values().stream()
                                        .map(Object::toString).anyMatch(type -> type.contains(material)),
                                "HBM armor material was not captured: " + snapshot.materials());
                        PASSED.add(armorProbe() + "_armor_material_captured");
                    }
                    if (!System.getProperty("academy.entityCutSmoke.entityType", "minecraft:cow").equals("minecraft:cow")) {
                        caseIndex = 3;
                    }
                    beginCase();
                }
                case WAIT_SNAPSHOT -> {
                    var diagnostics = EntityCutClient.diagnostics();
                    require(phaseTicks < 35, "No authenticated snapshot before preparation expiry: " + diagnostics);
                    if (diagnostics.prepared() <= preparedBefore || !EntityCutClient.hasSnapshot(targetId)
                            || phaseTicks < 3) return;
                    int scenario = caseIndex;
                    server(player -> applyHit(player, scenario));
                    next(scenario == CASES.size() - 1 ? Phase.WAIT_COMMIT : Phase.WAIT_CANCEL);
                }
                case WAIT_CANCEL -> {
                    // Let the vanilla totem particles finish before collecting cutting evidence.
                    if (outcome == null || phaseTicks < (caseIndex == 1 ? 70 : 12)) return;
                    var diagnostics = EntityCutClient.diagnostics();
                    require(outcome.acceptedDamage() && !outcome.queuedCommit(),
                            "Protected/surviving hit queued a cut: " + outcome);
                    require(diagnostics.committed() == committedBefore && diagnostics.activeEffects() == 0,
                            "Protected/surviving hit produced a client cut: " + diagnostics);
                    PASSED.add(CASES.get(caseIndex) + "_no_commit");
                    caseIndex++;
                    beginCase();
                }
                case WAIT_COMMIT -> {
                    if (outcome == null) return;
                    var diagnostics = EntityCutClient.diagnostics();
                    require(outcome.acceptedDamage() && outcome.queuedCommit(), "Lethal hit did not queue: " + outcome);
                    if (diagnostics.committed() != committedBefore + 1 || diagnostics.renderedFrames() <= renderedBefore
                            || diagnostics.activePieces() != 2 || diagnostics.lastCapTriangles() <= 0
                            || !EntityCutClient.hasRenderedReplacement(targetId)
                            || (SHORT && !EntityCutClient.hasSplitReplacement(targetId))) {
                        require(phaseTicks < 35, "Missing two rendered capped halves: " + diagnostics);
                        return;
                    }
                    require(diagnostics.lastInputTriangles() > 0 && diagnostics.lastOutputTriangles() > 0,
                            "No actual model triangles were captured and clipped: " + diagnostics);
                    if (isPlayerProbe()) require(diagnostics.lastInputTriangles() >= 144,
                            "Player body and outer skin layers were not fully captured");
                    require(EntityCutClient.physicsDiagnostics().activeBodies() >= 2,
                            "The two rendered halves have no physical proxy bodies");
                    if (System.getProperty("academy.entityCutSmoke.skill", "generic").equals("spatial")) {
                        mc.player.setDeltaMovement(Vec3.ZERO);
                        if (phaseTicks < 8 || mc.player.position().distanceTo(FRONT_CAMERA) > .1) {
                            server(player -> pointCamera(player, FRONT_CAMERA));
                            return;
                        }
                    }
                    PASSED.add("authenticated_commit_two_halves_with_caps");
                    if (SHORT) {
                        finished = true;
                        writeResult(true, "");
                        AcademyCraft.LOGGER.info("ENTITY_CUT_CLIENT_SMOKE_PASSED {}", diagnostics);
                        mc.stop();
                        return;
                    }
                    motionStartedAt = mc.level.getGameTime();
                    captureMotionFrame(mc);
                    next(Phase.MOTION_CAPTURE);
                }
                case MOTION_CAPTURE -> {
                    var diagnostics = EntityCutClient.diagnostics();
                    require(diagnostics.activePieces() == 2 && EntityCutClient.physicsDiagnostics().activeBodies() >= 2,
                            "Fragments expired during the fixed-camera motion recording");
                    require(mc.player.position().distanceTo(FRONT_CAMERA) < 0.2,
                            "Camera moved during continuous motion evidence");
                    long elapsed = mc.level.getGameTime() - motionStartedAt;
                    if (submittedMotionFrames < MOTION_FRAME_COUNT
                            && elapsed >= (long) submittedMotionFrames * MOTION_FRAME_INTERVAL_TICKS
                            && diagnostics.renderedFrames() > lastMotionRenderedFrame) {
                        require(pendingMotionFrames < 8, "Screenshot I/O cannot sustain the requested 10 fps");
                        captureMotionFrame(mc);
                    }
                    require(elapsed < 125, "Could not save 50 distinct rendered frames within the 8-second effect budget");
                    if (MOTION_FRAMES.size() < MOTION_FRAME_COUNT || pendingMotionFrames != 0) return;
                    PASSED.add("fixed_oblique_camera_50_frames_at_10fps");
                    next(Phase.WAIT_SETTLED);
                }
                case WAIT_SETTLED -> {
                    var physics = EntityCutClient.physicsDiagnostics();
                    require(physics.activeBodies() >= 2, "Fragments expired before collision and sleep verification");
                    if (physics.sleepingBodies() != 2 || physics.collisionContacts() <= 0) {
                        require(mc.level.getGameTime() - motionStartedAt < 130,
                                "Both fragments did not settle against real terrain within the 8-second effect budget: " + physics);
                        return;
                    }
                    require(peakMaximumSpeed > 0 && peakCollisionContacts > 0,
                            "Fragment bodies never moved into actual terrain contacts");
                    PASSED.add("two_physical_bodies_fall_collide_and_sleep");
                    capture(mc, "front_settled");
                    next(Phase.FRONT_SCREENSHOT);
                }
                case FRONT_SCREENSHOT -> {
                    if (!screenshotSaved) return;
                    server(player -> pointCamera(player, REAR_CAMERA));
                    next(Phase.REAR_CAMERA);
                }
                case REAR_CAMERA -> {
                    if (phaseTicks < 4 || mc.player.position().distanceTo(REAR_CAMERA) > 0.2) return;
                    var diagnostics = EntityCutClient.diagnostics();
                    require(diagnostics.activePieces() == 2 && diagnostics.lastCapTriangles() > 0,
                            "Cut expired before the rear-view evidence: " + diagnostics);
                    capture(mc, "rear_oblique");
                    next(Phase.REAR_SCREENSHOT);
                }
                case REAR_SCREENSHOT -> {
                    if (!screenshotSaved) return;
                    PASSED.add("front_and_rear_oblique_screenshots");
                    if (isPlayerProbe()) {
                        require(EntityCutClient.hasRenderedReplacement(targetId), "Player replacement was not rendered");
                        deadClientPlayer = mc.level.getEntity(targetId);
                        server(EntityCutClientSmoke::respawnTarget);
                        next(Phase.WAIT_RESPAWN);
                    } else next(Phase.WAIT_CLEANUP);
                }
                case WAIT_RESPAWN -> {
                    var player = mc.level.getEntity(targetId);
                    if (!respawnReady || player == null || player == deadClientPlayer || phaseTicks < 15) {
                        require(phaseTicks < 100, "Respawned player was not tracked by the observer");
                        return;
                    }
                    require(player.isAlive() && !EntityCutClient.hides(player)
                                    && !EntityCutClient.hasRenderedReplacement(targetId)
                                    && EntityCutClient.diagnostics().activePieces() == 0,
                            "Old player cut state affected the respawned player");
                    require(new VanillaEntitySnapshot()
                                    .capture((LivingEntity) player, 1).isPresent(),
                            "Respawned player model cannot submit visible geometry");
                    PASSED.add("player_respawn_health_restored_and_old_cut_released");
                    capture(mc, "player_respawn");
                    server(observer -> prepared = EntityCutEffects.prepare(target,
                            new CutPlane(target.getBoundingBox().getCenter(), new Vec3(1, .35, 0))));
                    next(Phase.RESPAWN_SCREENSHOT);
                }
                case RESPAWN_SCREENSHOT -> {
                    if (!screenshotSaved) return;
                    if (!EntityCutClient.hasSnapshot(targetId)) {
                        require(phaseTicks < 30, "Respawned player could not prepare a new cut");
                        return;
                    }
                    PASSED.add("respawned_player_can_prepare_new_cut");
                    deadLocalPlayer = mc.player;
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    server(player -> {
                        prepared.cancel();
                        player.setGameMode(GameType.SURVIVAL);
                        localPermanent = VitalSuppressionService.acquireCommitted(player,
                                AcademyCraft.academy("smoke_player_abyss"),
                                VitalSuppressionService.UNTIL_RELEASED, 10);
                        localTimed = VitalSuppressionService.acquireCommitted(player,
                                AcademyCraft.academy("smoke_player_zero"), 1200, 8);
                        prepared = EntityCutEffects.prepare(player,
                                new CutPlane(player.getBoundingBox().getCenter(), new Vec3(1, .35, 0)));
                    });
                    next(Phase.WAIT_LOCAL_SNAPSHOT);
                }
                case WAIT_LOCAL_SNAPSHOT -> {
                    if (!EntityCutClient.hasSnapshot(mc.player.getUUID())) {
                        require(phaseTicks < 30, "Local player model snapshot missing");
                        return;
                    }
                    server(player -> {
                        player.invulnerableTime = 0;
                        require(prepared.complete(player.hurtServer(player.level(), player.damageSources().generic(), 1000)),
                                "Local ordinary player death did not queue a cut");
                        prepared = null;
                    });
                    next(Phase.WAIT_LOCAL_CUT);
                }
                case WAIT_LOCAL_CUT -> {
                    if (!EntityCutClient.hasRenderedReplacement(mc.player.getUUID())) {
                        require(phaseTicks < 35, "Local player cut was not rendered");
                        return;
                    }
                    require(!mc.player.isAlive() && EntityCutClient.hides(mc.player), "Local corpse was not replaced");
                    PASSED.add("local_player_cut_rendered_before_respawn");
                    server(player -> {
                        var restored = respawnPlayer(player);
                        require(!localPermanent.isActive() && !localTimed.isActive(), "Local death leases survived respawn");
                        restored.setGameMode(GameType.CREATIVE);
                        restored.setNoGravity(true);
                        restored.getAbilities().flying = true;
                        restored.onUpdateAbilities();
                        pointCamera(restored, FRONT_CAMERA);
                    });
                    next(Phase.WAIT_LOCAL_RESPAWN);
                }
                case WAIT_LOCAL_RESPAWN -> {
                    if (mc.player == deadLocalPlayer || !mc.player.isAlive() || phaseTicks < 20) {
                        require(phaseTicks < 100, "Local player did not respawn normally");
                        return;
                    }
                    require(mc.player.getHealth() == mc.player.getMaxHealth() && !EntityCutClient.hides(mc.player)
                                    && !EntityCutClient.hasSnapshot(mc.player.getUUID())
                                    && !EntityCutClient.hasRenderedReplacement(mc.player.getUUID())
                                    && EntityCutClient.diagnostics().activePieces() == 0,
                            "Local respawn retained cut state or reduced health");
                    require(new VanillaEntitySnapshot().capture(mc.player, 1).isPresent(),
                            "Local respawned model cannot render");
                    PASSED.add("local_player_respawn_health_and_third_person_model_restored");
                    capture(mc, "local_player_respawn");
                    next(Phase.LOCAL_RESPAWN_SCREENSHOT);
                }
                case LOCAL_RESPAWN_SCREENSHOT -> {
                    if (!screenshotSaved) return;
                    server(player -> player.level().getServer().getPlayerList().remove((ServerPlayer) target));
                    next(Phase.WAIT_CLEANUP);
                }
                case WAIT_CLEANUP -> {
                    if (System.getProperty("academy.entityCutSmoke.skill", "generic").equals("zero")) {
                        require(ZeroDimensionCutVfx.sampledFrames() > 0,
                                "Zero dimension green beam VFX was never submitted");
                    }
                    var diagnostics = EntityCutClient.diagnostics();
                    if (diagnostics.activeEffects() != 0 || diagnostics.activePieces() != 0 || phaseTicks < 10) {
                        require(phaseTicks < 120, "Cut visuals did not expire: " + diagnostics);
                        return;
                    }
                    require(SCREENSHOTS.size() == (isPlayerProbe() ? 4 : 2), "Rendered viewpoints are incomplete");
                    require(MOTION_FRAMES.size() == MOTION_FRAME_COUNT && pendingMotionFrames == 0,
                            "Continuous motion frame evidence is incomplete");
                    require(diagnostics.committed() == committedBefore + (isPlayerProbe() ? 2 : 1), "Unexpected death commit count");
                    require(EntityCutClient.physicsDiagnostics().activeBodies() == 0,
                            "Expired visual retained its physics proxies");
                    PASSED.add("expired_effects_and_fragments_released");
                    writeResult(true, "");
                    AcademyCraft.LOGGER.info("ENTITY_CUT_CLIENT_SMOKE_PASSED cases={} diagnostics={} screenshots={}",
                            PASSED, diagnostics, SCREENSHOTS);
                    finished = true;
                    mc.stop();
                }
            }
        } catch (Throwable error) {
            failure = error.toString();
            finished = true;
            AcademyCraft.LOGGER.error("ENTITY_CUT_CLIENT_SMOKE_FAILED phase={}", phase, error);
            try {
                writeResult(false, failure);
            } catch (Throwable outputError) {
                AcademyCraft.LOGGER.error("Cannot write cut smoke result", outputError);
            }
            mc.stop();
        }
    }

    private static void startup(Minecraft mc) {
        if (mc.gui.screen() != null && ClientSmokeWarningConfirmer.confirm(mc.gui.screen())) return;
        if (opened || !mc.isGameLoadFinished() || mc.gui.overlay() != null
                || !(mc.gui.screen() instanceof TitleScreen)) return;
        var worldName = System.getProperty("academy.entityCutSmoke.world", "test");
        var saves = directory.resolve("saves").normalize();
        var world = saves.resolve(worldName).normalize();
        require(world.startsWith(saves) && !world.equals(saves) && Files.isRegularFile(world.resolve("level.dat")),
                "An isolated copied smoke world is required: " + world);
        opened = true;
        mc.options.pauseOnLostFocus = false;
        mc.createWorldOpenFlows().openWorld(worldName, mc::stop);
    }

    private static void prepareArena(ServerPlayer player) {
        var level = player.level();
        try {
            require(level.getServer().getWorldPath(LevelResource.ROOT).toRealPath()
                            .startsWith(directory.resolve("saves").toRealPath()),
                    "Smoke world resolves outside its isolated saves directory");
        } catch (IOException error) {
            throw new IllegalStateException("Cannot verify the isolated smoke world", error);
        }
        for (var leftover : level.getEntitiesOfClass(Entity.class,
                new AABB(2040, 200, 2040, 2057, 208, 2057),
                living -> !(living instanceof Player))) {
            leftover.discard();
        }
        for (var cell : BlockPos.betweenClosed(new BlockPos(2040, 200, 2040), new BlockPos(2056, 207, 2056))) {
            level.getChunkAt(cell);
            level.setBlock(cell, cell.getY() == 200 ? Blocks.SMOOTH_STONE.defaultBlockState()
                    : Blocks.AIR.defaultBlockState(), 3);
        }
        level.getServer().setWeatherParameters(6000, 0, false, false);
        if (!armorProbe().isEmpty()) level.getServer().setDifficulty(Difficulty.NORMAL, true);
        level.dimensionType().defaultClock().ifPresent(clock -> level.getServer().clockManager().setTotalTicks(clock, 6000));
        player.setGameMode(GameType.CREATIVE);
        player.setNoGravity(true);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        pointCamera(player, FRONT_CAMERA);
        fixtureReady = true;
    }

    private static void spawnTarget(ServerPlayer player) {
        var typeId = Identifier.parse(System.getProperty("academy.entityCutSmoke.entityType", "minecraft:cow"));
        if (isPlayerProbe()) {
            boolean slim = System.getProperty("academy.entityCutSmoke.playerModel", "wide").equals("slim");
            var profile = new GameProfile(new UUID(0, slim ? 0 : 15), "CutPlayer");
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var options = new ClientInformation("en_us", 2,
                    ChatVisiblity.FULL, true, 127,
                    HumanoidArm.RIGHT, false, false, ParticleStatus.ALL);
            var subject = new ServerPlayer(player.level().getServer(), player.level(), profile, options);
            var connection = new Connection(PacketFlow.SERVERBOUND) {
                @Override public boolean isMemoryConnection() { return true; }
            };
            new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            player.level().getServer().getPlayerList().placeNewPlayer(connection, subject, cookie);
            subject.connection.markClientLoaded();
            subject.setGameMode(GameType.SURVIVAL);
            target = subject;
        } else {
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(typeId);
            require(type != null, "Missing fixture entity " + typeId);
            var created = type.create(player.level(), EntitySpawnReason.COMMAND);
            require(created instanceof Mob, "Fixture must be a mob " + typeId);
            var mob = (Mob) created;
            mob.setNoAi(true);
            mob.setPersistenceRequired();
            target = mob;
        }
        Objects.requireNonNull(target.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(40);
        target.setHealth(40);
        target.snapTo(TARGET_POSITION.x, TARGET_POSITION.y, TARGET_POSITION.z, 180, 0);
        target.setNoGravity(true);
        if (!armorProbe().isEmpty()) {
            var armor = Map.of(EquipmentSlot.HEAD, "_helmet", EquipmentSlot.CHEST, "_plate",
                    EquipmentSlot.LEGS, "_legs", EquipmentSlot.FEET, "_boots");
            for (var entry : armor.entrySet()) {
                var id = Identifier.fromNamespaceAndPath("hbm", armorProbe() + entry.getValue());
                var item = BuiltInRegistries.ITEM.getValue(id);
                require(item != null && item != Items.AIR, "Missing armor fixture " + id);
                target.setItemSlot(entry.getKey(), new ItemStack(item));
            }
        }
        if (!(target instanceof ServerPlayer)) {
            require(player.level().addFreshEntity(target), "Fixture spawn was rejected " + typeId);
        }
        targetId = target.getUUID();
    }

    private static boolean isPlayerProbe() {
        return System.getProperty("academy.entityCutSmoke.entityType", "minecraft:cow").equals("minecraft:player");
    }

    private static String armorProbe() {
        return System.getProperty("academy.entityCutSmoke.armor", "");
    }

    private static void respawnTarget(ServerPlayer observer) {
        var restored = respawnPlayer((ServerPlayer) target);
        restored.setNoGravity(true);
        restored.teleportTo(observer.level(), TARGET_POSITION.x, 201, TARGET_POSITION.z, Set.of(), 180, 0, true);
        target = restored;
        pointCamera(observer, FRONT_CAMERA);
        respawnReady = true;
    }

    private static ServerPlayer respawnPlayer(ServerPlayer old) {
        require(!old.isAlive(), "Player fixture did not die before respawn");
        old.connection.handleClientCommand(new ServerboundClientCommandPacket(
                ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var restored = old.connection.player;
        restored.connection.markClientLoaded();
        require(restored != old && restored.getUUID().equals(old.getUUID()), "Respawn did not replace player instance");
        require(!VitalSuppressionService.isSuppressed(restored)
                        && !EntityExecutionService.isTerminal(restored),
                "Respawn inherited terminal or health suppression state");
        restored.setHealth(1);
        restored.heal(restored.getMaxHealth());
        require(restored.getHealth() == restored.getMaxHealth(), "Respawned player cannot heal to full health");
        return restored;
    }

    private static void beginCase() {
        var diagnostics = EntityCutClient.diagnostics();
        preparedBefore = diagnostics.prepared();
        committedBefore = diagnostics.committed();
        renderedBefore = diagnostics.renderedFrames();
        outcome = null;
        int scenario = caseIndex;
        server(player -> {
            require(target != null && target.isAlive(), "Fixture target is not alive before " + CASES.get(scenario));
            target.invulnerableTime = 0;
            target.removeAllEffects();
            target.setHealth(40);
            target.setItemSlot(EquipmentSlot.OFFHAND,
                    scenario == 1 ? new ItemStack(Items.TOTEM_OF_UNDYING) : ItemStack.EMPTY);
            // A diagonal world plane visibly separates upper-left and lower-right mesh halves.
            prepared = EntityCutEffects.prepare(target,
                    new CutPlane(target.getBoundingBox().getCenter(), new Vec3(1, 0.35, 0)));
        });
        next(Phase.WAIT_SNAPSHOT);
    }

    private static void applyHit(ServerPlayer player, int scenario) {
        require(prepared != null && target != null, "Missing prepared hit");
        var skillProbe = System.getProperty("academy.entityCutSmoke.skill", "generic");
        if (scenario == 3 && !skillProbe.equals("generic")) {
            prepared.cancel();
            prepared = null;
            target.setHealth(1);
            castSkillProbe(player, skillProbe);
            outcome = new CaseOutcome(true, true, target.getHealth());
            PASSED.add("real_skill_entry_" + skillProbe);
            return;
        }
        Consumer<LivingDeathEvent> cancel = event -> {
            if (event.getEntity() == target) event.setCanceled(true);
        };
        if (scenario == 2) NeoForge.EVENT_BUS.addListener(cancel);
        try (var receipt = prepared) {
            target.invulnerableTime = 0;
            boolean applied = target.hurtServer(player.level(), target.damageSources().generic(), scenario == 0 ? 1 : 1000);
            boolean queued = receipt.complete(applied);
            if (scenario == 0) require(target.getHealth() == 39 && target.isAlive(), "Nonlethal hit unexpectedly killed");
            if (scenario == 1) require(target.isAlive() && target.getHealth() > 0
                    && target.getItemBySlot(EquipmentSlot.OFFHAND).isEmpty(), "Totem did not rescue the cow");
            if (scenario == 2) {
                require(!((LivingEntityDamageInvoker) target).academy$isDead() && !queued,
                        "Canceled LivingDeathEvent was treated as accepted death");
                target.setHealth(40);
            }
            if (scenario == 3) require(((LivingEntityDamageInvoker) target).academy$isDead()
                    && target.getHealth() <= 0, "Actual damage did not complete normal death");
            outcome = new CaseOutcome(applied, queued, target.getHealth());
        } finally {
            prepared = null;
            if (scenario == 2) NeoForge.EVENT_BUS.unregister(cancel);
        }
    }

    private static void castSkillProbe(ServerPlayer player, String probe) {
        var system = AbilitySystemServer.getSystem(player);
        var category = switch (probe) {
            case "zero" -> AbilityCategories.MELTDOWNER.get();
            case "laminar" -> AbilityCategories.AEROMANIP.get();
            case "darkmatter" -> AbilityCategories.DARKMATTER.get();
            case "spatial" -> AbilityCategories.TELEPORT.get();
            default -> throw new IllegalArgumentException("Unknown skill probe " + probe);
        };
        system.setPlayerAbilityCategory(player.getUUID(), category);
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerBaseMaxCP(player.getUUID(), 100_000);
        system.setPlayerAvailableCP(player.getUUID(), 100_000);
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        var skill = switch (probe) {
            case "zero" -> Skills.ZERO_DIMENSION_POINT.get();
            case "laminar" -> Skills.LAMINAR_CUTTER.get();
            case "darkmatter" -> Skills.DARKMATTER_CUT.get();
            default -> Skills.SPACIAL_EXCISION.get();
        };
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        var direction = target.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize();
        boolean cast;
        switch (probe) {
            case "zero" -> {
                var before = system.getPlayerAvailableCP(player.getUUID());
                cast = ZeroDimensionPoint.Server.tryCast(player, direction);
                var after = system.getPlayerAvailableCP(player.getUUID());
                require(after < before, "Zero dimension did not pay CP");
                if (!SHORT) {
                    require(ZeroDimensionPoint.Server.tryCast(player, direction),
                            "Zero dimension retained a cast cooldown");
                    require(system.getPlayerAvailableCP(player.getUUID()) < after, "Second cast did not pay its own CP");
                    require(skill.getIterationTicks(player) == 50, "Zero dimension long iteration was capped");
                    require(system.getPlayerData(player.getUUID()).getCpOccupations().stream()
                            .filter(occupation -> !occupation.isPermanent() && occupation.getSkillId().equals(skill.getKeyString())
                                    && occupation.getIterationTicks() == 50 && occupation.getAmount() > 0).count() == 2,
                            "Zero dimension failed to reserve both long-term CP costs");
                }
            }
            case "laminar" -> {
                system.setPlayerCurrMP(player.getUUID(), 1000);
                cast = LaminarCutter.Server.tryProgramCast(
                        player, direction, 32, 1, -1);
            }
            case "darkmatter" -> {
                system.addPlayerSkill(player, Skills.DARKMATTER_GENERATION.get().getKeyString());
                require(system.getDarkmatterResourceManager().debugSetPools(player, 100, 0, 0, 0), "Matter fixture rejected");
                var close = target.position().add(0, -.6, -3);
                player.connection.teleport(close.x, close.y, close.z, 0, 0);
                // The cone is rooted at torso height, matching its graph origin.
                direction = target.getBoundingBox().getCenter().subtract(player.position().add(0, player.getBbHeight() * .5, 0));
                cast = DarkmatterCut.Server.tryCast(player, direction);
                pointCamera(player, FRONT_CAMERA);
            }
            default -> {
                cast = SpacialExcision.Server.tryActivate(player);
                var teleport = Skills.SELF_TELEPORT.get();
                system.addPlayerSkill(player, teleport.getKeyString());
                if (!teleport.isEnabled(player)) system.toggleSkill(player.getUUID(), teleport.getKeyString());
                var delta = target.getBoundingBox().getCenter().subtract(player.getBoundingBox().getCenter());
                player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
                var packet = new SelfTeleport.SelfTeleportPacket(delta.length() * 2);
                packet.setPacketListener(player.connection);
                var before = player.position();
                SelfTeleport.Server.handleTeleport(packet);
                require(player.position().distanceToSqr(before) > 1, "Teleport execution failed");
                pointCamera(player, FRONT_CAMERA);
            }
        }
        require(cast, "Actual skill entry rejected " + probe);
    }

    private static void pointCamera(ServerPlayer player, Vec3 position) {
        var delta = CAMERA_LOOK_AT.subtract(position.add(0, player.getEyeHeight(), 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        player.connection.teleport(position.x, position.y, position.z, yaw, pitch);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static void server(Consumer<ServerPlayer> action) {
        var mc = Minecraft.getInstance();
        var owner = Objects.requireNonNull(mc.getSingleplayerServer());
        var playerId = Objects.requireNonNull(mc.player).getUUID();
        owner.execute(() -> {
            try {
                action.accept(Objects.requireNonNull(owner.getPlayerList().getPlayer(playerId)));
            } catch (Throwable error) {
                failure = error.toString();
                AcademyCraft.LOGGER.error("Entity cut smoke server operation failed", error);
            }
        });
    }

    private static void capture(Minecraft mc, String view) {
        require(!screenshotPending, "Overlapping screenshot requests");
        screenshotSaved = false;
        screenshotPending = true;
        var name = "entity-cut-" + view + "-" + ProcessHandle.current().pid() + ".png";
        var path = directory.resolve("screenshots").resolve(name);
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, message -> {
            try {
                require(Files.isRegularFile(path) && Files.size(path) > 0, "Screenshot failed: " + message.getString());
                mc.execute(() -> {
                    SCREENSHOTS.add(path.toString());
                    screenshotPending = false;
                    screenshotSaved = true;
                    AcademyCraft.LOGGER.info("ENTITY_CUT_CLIENT_SCREENSHOT view={} path={}", view, path);
                });
            } catch (Throwable error) {
                failure = error.toString();
            }
        });
    }

    private static void captureMotionFrame(Minecraft mc) {
        int index = submittedMotionFrames++;
        long gameTime = Objects.requireNonNull(mc.level).getGameTime();
        long renderedFrame = EntityCutClient.diagnostics().renderedFrames();
        lastMotionRenderedFrame = renderedFrame;
        var name = String.format(Locale.ROOT, "entity-cut-motion-%03d.png", index);
        var path = directory.resolve("screenshots").resolve(name);
        pendingMotionFrames++;
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, message -> {
            try {
                require(Files.isRegularFile(path) && Files.size(path) > 0,
                        "Motion frame " + index + " failed: " + message.getString());
                mc.execute(() -> {
                    MOTION_FRAMES.add(new MotionFrame(index, path.toString(), gameTime, renderedFrame));
                    pendingMotionFrames--;
                });
            } catch (Throwable error) {
                failure = error.toString();
            }
        });
    }

    private static void observePhysics() {
        var physics = EntityCutClient.physicsDiagnostics();
        require(Double.isFinite(physics.maximumSpeed()) && physics.maximumSpeed() >= 0,
                "Fragment physics produced an invalid speed: " + physics);
        peakActiveBodies = Math.max(peakActiveBodies, physics.activeBodies());
        peakSleepingBodies = Math.max(peakSleepingBodies, physics.sleepingBodies());
        peakCollisionContacts = Math.max(peakCollisionContacts, physics.collisionContacts());
        peakMaximumSpeed = Math.max(peakMaximumSpeed, physics.maximumSpeed());
        if (physics.activeBodies() > 0) {
            if (firstPhysics == null) firstPhysics = physics;
            lastLivePhysics = physics;
        }
        if (physics.sleepingBodies() == 2 && physics.collisionContacts() > 0) settledPhysics = physics;
    }

    private static void writeResult(boolean success, String reason) throws IOException {
        if (directory == null || !directory.getFileName().toString().startsWith("entity-cut-smoke")) return;
        var result = new LinkedHashMap<String, Object>();
        result.put("success", success);
        result.put("failure", reason);
        result.put("entity_type", System.getProperty("academy.entityCutSmoke.entityType", "minecraft:cow"));
        result.put("renderer_class", rendererClass);
        if (isPlayerProbe()) result.put("player_model", System.getProperty("academy.entityCutSmoke.playerModel", "wide"));
        result.put("cases", List.copyOf(PASSED));
        result.put("diagnostics", EntityCutClient.diagnostics());
        result.put("screenshots", List.copyOf(SCREENSHOTS));
        result.put("motion_frames", MOTION_FRAMES.stream().sorted(Comparator.comparingInt(MotionFrame::index)).toList());
        result.put("motion_fps", 10);
        result.put("motion_sample_interval_ticks", MOTION_FRAME_INTERVAL_TICKS);
        result.put("motion_requested_frame_count", MOTION_FRAME_COUNT);
        result.put("motion_submitted_frame_count", submittedMotionFrames);
        var physics = new LinkedHashMap<String, Object>();
        physics.put("first", firstPhysics);
        physics.put("peak_active_bodies", peakActiveBodies);
        physics.put("peak_sleeping_bodies", peakSleepingBodies);
        physics.put("peak_collision_contacts", peakCollisionContacts);
        physics.put("peak_maximum_speed", peakMaximumSpeed);
        physics.put("settled", settledPhysics);
        physics.put("last_live", lastLivePhysics);
        physics.put("final", EntityCutClient.physicsDiagnostics());
        result.put("physics", physics);
        result.put("effects_passed_through_network", true);
        result.put("visuals_injected_directly", false);
        Files.writeString(directory.resolve("entity-cut-client-smoke.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(result) + System.lineSeparator());
    }

    private static void next(Phase value) {
        phase = value;
        phaseTicks = 0;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private enum Phase {
        STARTUP, ARENA, WAIT_ENTITY, WAIT_SNAPSHOT, WAIT_CANCEL, WAIT_COMMIT,
        MOTION_CAPTURE, WAIT_SETTLED, FRONT_SCREENSHOT, REAR_CAMERA, REAR_SCREENSHOT,
        WAIT_RESPAWN, RESPAWN_SCREENSHOT, WAIT_LOCAL_SNAPSHOT, WAIT_LOCAL_CUT,
        WAIT_LOCAL_RESPAWN, LOCAL_RESPAWN_SCREENSHOT, WAIT_CLEANUP
    }

    private record CaseOutcome(boolean acceptedDamage, boolean queuedCommit, float remainingHealth) {
    }

    private record MotionFrame(int index, String path, long gameTime, long renderedFrame) {
    }
}
