package org.academy.internal.client.validation;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.ClientAsset;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorAccel;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorBlast;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike;
import org.academy.internal.common.ability.accelerator.skills.lv3.KineticThrow;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.ability.aeromanip.skills.lv1.AirflowJet;
import org.academy.internal.common.ability.aeromanip.skills.lv1.LaminarBuffer;
import org.academy.internal.common.ability.aeromanip.skills.lv2.BreathingBubble;
import org.academy.internal.common.ability.aeromanip.skills.lv2.FlowSense;
import org.academy.internal.common.ability.aeromanip.skills.lv2.PneumaticGrasp;
import org.academy.internal.common.ability.aeromanip.skills.lv2.TurbulentCavitation;
import org.academy.internal.common.ability.aeromanip.skills.lv3.AtmosphereShield;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.academy.internal.common.ability.aeromanip.skills.lv3.RejectingWind;
import org.academy.internal.common.ability.aeromanip.skills.lv3.TailwindField;
import org.academy.internal.common.ability.aeromanip.skills.lv4.Flight;
import org.academy.internal.common.ability.aeromanip.skills.lv4.HighSpeedJet;
import org.academy.internal.common.ability.aeromanip.skills.lv4.VortexPull;
import org.academy.internal.common.ability.aeromanip.skills.lv5.AdiabaticCompression;
import org.academy.internal.common.ability.aeromanip.skills.lv5.VacuumDomain;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterDisassemble;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterGeneration;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterCut;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterPhaseTuning;
import org.academy.internal.common.ability.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.internal.common.ability.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.internal.common.ability.darkmatter.skills.lv4.DarkmatterRepair;
import org.academy.internal.common.ability.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.internal.common.ability.electromaster.skills.lv1.ArcGenerate;
import org.academy.internal.common.ability.electromaster.skills.lv1.ElectricalContact;
import org.academy.internal.common.ability.electromaster.skills.lv2.LightningNova;
import org.academy.internal.common.ability.electromaster.skills.lv2.ThunderLance;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.academy.internal.common.ability.electromaster.skills.lv3.MagnetManipulation;
import org.academy.internal.common.ability.electromaster.skills.lv3.MineDetect;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeapon;
import org.academy.internal.common.ability.electromaster.skills.lv4.BioelectricOperation;
import org.academy.internal.common.ability.electromaster.skills.lv4.ElectromagneticShield;
import org.academy.internal.common.ability.electromaster.skills.lv4.IronSandArsenal;
import org.academy.internal.common.ability.electromaster.skills.lv4.Railgun;
import org.academy.internal.common.ability.electromaster.skills.lv5.BallLightning;
import org.academy.internal.common.ability.electromaster.skills.lv5.LightningStorm;
import org.academy.internal.common.ability.electromaster.skills.lv5.Thunderclap;
import org.academy.internal.common.ability.meltdowner.skills.lv1.SingleHighSpeedElectronBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv2.MiningBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv2.ScatterBomb;
import org.academy.internal.common.ability.meltdowner.skills.lv3.Cloudroom;
import org.academy.internal.common.ability.meltdowner.skills.lv3.LightShield;
import org.academy.internal.common.ability.meltdowner.skills.lv4.JetStrike;
import org.academy.internal.common.ability.meltdowner.skills.lv4.ParticleWaveCannon;
import org.academy.internal.common.ability.meltdowner.skills.lv5.AutoCruiseBeamCannon;
import org.academy.internal.common.ability.meltdowner.skills.lv5.Disintegrate;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.academy.internal.common.ability.mentalout.control.MentalIntrusionManager;
import org.academy.internal.common.ability.mentalout.skills.lv1.MentalIntervention;
import org.academy.internal.common.ability.mentalout.skills.lv1.TargetMisidentification;
import org.academy.internal.common.ability.mentalout.skills.lv2.MentalStupor;
import org.academy.internal.common.ability.mentalout.skills.lv3.CommandPositioning;
import org.academy.internal.common.ability.mentalout.skills.lv3.ImpressionManipulation;
import org.academy.internal.common.ability.mentalout.skills.lv4.PainSuppression;
import org.academy.internal.common.ability.mentalout.skills.lv5.MindDestruction;
import org.academy.internal.common.ability.mentalout.skills.lv5.WideAreaInterference;
import org.academy.internal.common.ability.teleport.skills.lv1.ThreateningTeleport;
import org.academy.internal.common.ability.teleport.skills.lv2.Disarm;
import org.academy.internal.common.ability.teleport.skills.lv2.PiercingTeleportation;
import org.academy.internal.common.ability.teleport.skills.lv2.SelfTeleport;
import org.academy.internal.common.ability.teleport.skills.lv2.SpatialSynergy;
import org.academy.internal.common.ability.teleport.skills.lv3.FleshRipping;
import org.academy.internal.common.ability.teleport.skills.lv3.LocationTeleport;
import org.academy.internal.common.ability.teleport.skills.lv3.Shackle;
import org.academy.internal.common.ability.teleport.skills.lv4.QuickLocationTeleport;
import org.academy.internal.common.ability.teleport.skills.lv5.DefensiveTeleport;
import org.academy.internal.common.ability.teleport.skills.lv5.Flashing;
import org.academy.internal.common.ability.teleport.skills.lv5.SpacialExcision;
import org.academy.internal.common.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Strictly opt-in real in-game ALL-SKILLS showcase recorder for Beta promotional footage.
 * Lives only in {@code src/gametest/java} (excluded from the shipped JAR) and only activates
 * when {@code -Dacademy.promoShowcase=true} is passed in an isolated {@code promo-showcase*} directory.
 *
 * Covers ALL active & visual skills across all 7 ability categories (16 scenes total:
 * 14 third-person Hero-framing showcases + 2 first-person POV showcases).
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class PromoShowcaseClientDirector {
    private static final boolean ENABLED = Boolean.getBoolean("academy.promoShowcase");

    private static final Vec3 ACTOR_POS = new Vec3(2048.5, 201.0, 2045.5);
    private static final Vec3 TARGET_MAIN_POS = new Vec3(2048.5, 201.0, 2050.8);
    private static final Vec3 TARGET_LEFT_POS = new Vec3(2047.0, 201.0, 2051.6);
    private static final Vec3 TARGET_RIGHT_POS = new Vec3(2050.0, 201.0, 2051.6);

    private static final Vec3 CAM_STANDARD = new Vec3(2050.95, 202.05, 2048.20);
    private static final Vec3 LOOK_STANDARD = new Vec3(2048.5, 201.92, 2047.65);

    private static final Vec3 CAM_WIDE = new Vec3(2051.80, 202.35, 2048.75);
    private static final Vec3 LOOK_WIDE = new Vec3(2048.5, 202.05, 2047.85);

    private static final Vec3 CAM_KINETIC = new Vec3(2053.40, 203.10, 2048.75);
    private static final Vec3 LOOK_KINETIC = new Vec3(2048.4, 202.85, 2049.60);

    private static final UUID ACTOR_UUID = new UUID(0x41434144454D5900L, 0x0000000000002602L);
    private static final int MAX_TOTAL_TICKS = 9000;
    private static final int MAX_IN_FLIGHT_WRITES = 64;

    private static final List<SceneSpec> ALL_SCENES = List.of(
            new SceneSpec(0, "01A_electromaster_core", "misaka", false, true, 140),
            new SceneSpec(1, "01B_electromaster_ultimate", "misaka", false, true, 152),
            new SceneSpec(2, "02A_teleport_tactical", "kuroko", false, true, 136),
            new SceneSpec(3, "02B_teleport_master", "kuroko", false, true, 132),
            new SceneSpec(4, "03A_meltdowner_beams", "mugino", false, true, 136),
            new SceneSpec(5, "03B_meltdowner_ultimate", "mugino", false, true, 144),
            new SceneSpec(6, "04A_accelerator_vectors", "accelerator", false, true, 210),
            new SceneSpec(7, "04B_accelerator_wings_ultimate", "accelerator", false, true, 168),
            new SceneSpec(8, "05A_aeromanip_flow", "kongou", false, true, 148),
            new SceneSpec(9, "05B_aeromanip_ultimate", "kongou", false, true, 148),
            new SceneSpec(10, "06A_mentalout_remote", "shokuhou", false, false, 138),
            new SceneSpec(11, "06B_mentalout_queen", "shokuhou", false, false, 132),
            new SceneSpec(12, "07A_darkmatter_craft", "kakine", false, true, 152),
            new SceneSpec(13, "07B_darkmatter_wings_cut", "kakine", false, true, 112),
            new SceneSpec(14, "08_fp_misaka_railgun", "misaka", true, false, 56),
            new SceneSpec(15, "09_fp_kakine_darkmatter_cut", "kakine", true, false, 68)
    );
    private static final List<SceneSpec> SCENES = resolveActiveScenes();

    private static List<SceneSpec> resolveActiveScenes() {
        var filter = System.getProperty("academy.promoShowcase.only", "").trim();
        if (filter.isEmpty()) return ALL_SCENES;
        var wanted = new java.util.LinkedHashSet<String>();
        for (var part : filter.split(",")) {
            var token = part.trim();
            if (!token.isEmpty()) wanted.add(token);
        }
        var selected = ALL_SCENES.stream()
                .filter(s -> wanted.contains(s.folder()) || wanted.contains(String.valueOf(s.sceneId())))
                .toList();
        return selected.isEmpty() ? ALL_SCENES : selected;
    }

    private static final Map<String, PlayerSkin> LOADED_SKINS = new LinkedHashMap<>();
    private static final AtomicInteger IN_FLIGHT_WRITES = new AtomicInteger();
    private static @Nullable ExecutorService ioExecutor;
    private static @Nullable Field skinLookupField;

    private static Phase phase = Phase.STARTUP;
    private static int totalTicks;
    private static int phaseTicks;
    private static int sceneIndex;
    private static int capturedFramesInScene;
    private static int observerHurtTicksInScene;
    private static boolean opened;
    private static boolean finished;
    private static boolean skinsLoaded;
    private static @Nullable Path gameDirectory;
    private static @Nullable Path outputRoot;
    private static volatile @Nullable String failure;
    private static volatile boolean sceneServerReady;

    // Server-thread state only.
    private static @Nullable ServerPlayer actor;
    private static @Nullable Mob mainTarget;
    private static @Nullable Mob leftTarget;
    private static @Nullable Mob rightTarget;
    private static long mentalSequence = 1L;
    private static int ironSandSeq = 1;
    private static boolean mentalIntrusionActive;
    private static @Nullable Runnable activeAdiabaticStop;
    private static @Nullable Runnable activeRadiationStop;
    private static int kineticLiftReadyTick = -1;
    private static boolean kineticThrown;
    private static int kineticThrowTick = -1;
    private static final List<String> CURRENT_SCENE_CUES = new ArrayList<>();

    private PromoShowcaseClientDirector() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var mc = Minecraft.getInstance();
        try {
            gameDirectory = mc.gameDirectory.toPath().toAbsolutePath().normalize();
            require(gameDirectory.getFileName().toString().startsWith("promo-showcase"),
                    "Promo showcase requires an isolated promo-showcase* game directory: " + gameDirectory);
            require(++totalTicks <= MAX_TOTAL_TICKS, "Promo showcase exceeded deadline in phase " + phase);
            require(failure == null, "Showcase failure: " + failure);

            if (mc.level == null || mc.player == null) {
                require(totalTicks <= 800, "Stuck in STARTUP screen="
                        + (mc.gui.screen() == null ? "null" : mc.gui.screen().getClass().getName()));
                startup(mc);
                return;
            }
            require(mc.getSingleplayerServer() != null, "Promo showcase requires an integrated server");
            mc.options.pauseOnLostFocus = false;
            boolean wantHiddenHud = sceneIndex < SCENES.size() && !SCENES.get(sceneIndex).firstPerson();
            if (mc.gui.hud.isHidden() != wantHiddenHud) {
                mc.gui.hud.toggle();
            }
            mc.getTutorial().setStep(TutorialSteps.NONE);
            for (var part : PlayerModelPart.values()) {
                mc.options.setModelPart(part, true);
            }
            if (mc.gui.screen() != null) {
                if (mc.gui.screen() instanceof PauseScreen) {
                    mc.gui.setScreen(null);
                } else {
                    if (!ClientSmokeWarningConfirmer.confirm(mc.gui.screen())) {
                        confirmExtraButton(mc.gui.screen());
                    }
                    return;
                }
            }

            if (!skinsLoaded) {
                loadSkins(mc);
                skinsLoaded = true;
            }

            phaseTicks++;
            switch (phase) {
                case STARTUP -> {
                    outputRoot = Path.of(System.getProperty(
                            "academy.promoShowcase.output",
                            gameDirectory.resolve("promo-output").toString()
                    )).toAbsolutePath().normalize();
                    Files.createDirectories(outputRoot.resolve("frames"));
                    ioExecutor = Executors.newFixedThreadPool(4, r -> {
                        var t = new Thread(r, "promo-showcase-png-writer");
                        t.setDaemon(true);
                        return t;
                    });
                    sceneServerReady = false;
                    server(PromoShowcaseClientDirector::initializeStageAndActor);
                    next(Phase.INIT_STAGE);
                }
                case INIT_STAGE -> {
                    if (!sceneServerReady || phaseTicks < 24) return;
                    sceneIndex = 0;
                    beginScene(mc);
                }
                case SCENE_SETTLE -> {
                    var spec = SCENES.get(sceneIndex);
                    applySceneSkins(mc, spec);
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    if (spec.firstPerson()) {
                        mc.gui.hud.getChat().clearMessages(true);
                        mc.gui.toastManager().clear();
                    } else {
                        org.academy.internal.client.render.vfx.CameraShakeManager.clear();
                        if (sceneServerReady) {
                            final var activeSpec = spec;
                            server(observer -> {
                                if (actor != null && !actor.hasDisconnected()) actor.doTick();
                                pointCamera(observer, activeSpec.wideCamera() ? CAM_WIDE : CAM_STANDARD,
                                        activeSpec.wideCamera() ? LOOK_WIDE : LOOK_STANDARD);
                            });
                        }
                    }
                    if (!sceneServerReady || phaseTicks < 14) return;
                    capturedFramesInScene = 0;
                    observerHurtTicksInScene = 0;
                    next(Phase.SCENE_RECORD);
                }
                case SCENE_RECORD -> {
                    var spec = SCENES.get(sceneIndex);
                    applySceneSkins(mc, spec);
                    if (spec.firstPerson()) {
                        mc.gui.hud.getChat().clearMessages(true);
                        mc.gui.toastManager().clear();
                    } else {
                        // Keep fixed tripod promo camera rock-steady without sky-strike shake wobble
                        org.academy.internal.client.render.vfx.CameraShakeManager.clear();
                        if (mc.player != null && mc.player.hurtTime > 0) {
                            observerHurtTicksInScene++;
                        }
                    }
                    int tickInScene = phaseTicks;
                    if (tickInScene <= spec.durationTicks()) {
                        final var activeSpec = spec;
                        final int actionTick = tickInScene;
                        server(observer -> runSceneTick(observer, activeSpec, actionTick));
                        captureFrame(mc, spec.folder(), capturedFramesInScene++);
                    }
                    if (tickInScene >= spec.durationTicks()) {
                        next(Phase.SCENE_FLUSH);
                    }
                }
                case SCENE_FLUSH -> {
                    if (IN_FLIGHT_WRITES.get() > 0 && phaseTicks < 240) return;
                    var spec = SCENES.get(sceneIndex);
                    writeSceneTimeline(spec.folder());
                    AcademyCraft.LOGGER.info("PROMO_SHOWCASE_SCENE_DONE scene={} frames={} observerHurtTicks={}",
                            spec.folder(), capturedFramesInScene, observerHurtTicksInScene);
                    require(spec.firstPerson() || observerHurtTicksInScene == 0,
                            "Observer took hurt camera shake in scene " + spec.folder()
                                    + " hurtTicks=" + observerHurtTicksInScene);
                    require(spec.firstPerson() || (actor != null && !actor.hasDisconnected()),
                            "EsperActor disconnected during scene " + spec.folder());
                    if (spec.sceneId() == 6) {
                        require(kineticThrown, "KineticThrow never launched during 04A_accelerator_vectors!");
                    }
                    sceneIndex++;
                    if (sceneIndex < SCENES.size()) {
                        beginScene(mc);
                    } else {
                        next(Phase.FINISH);
                    }
                }
                case FINISH -> {
                    if (IN_FLIGHT_WRITES.get() > 0 && phaseTicks < 360) return;
                    shutdownExecutor();
                    AcademyCraft.LOGGER.info("PROMO_SHOWCASE_ALL_DONE scenes={} output={}", SCENES.size(), outputRoot);
                    finished = true;
                    mc.stop();
                }
            }
        } catch (Throwable error) {
            failure = error.toString();
            finished = true;
            AcademyCraft.LOGGER.error("PROMO_SHOWCASE_FAILED phase={} sceneIndex={}", phase, sceneIndex, error);
            shutdownExecutor();
            mc.stop();
        }
    }

    private static void writeSceneTimeline(String sceneFolder) {
        try {
            var dir = Objects.requireNonNull(outputRoot).resolve("frames").resolve(sceneFolder);
            Files.createDirectories(dir);
            List<String> snapshot;
            synchronized (CURRENT_SCENE_CUES) {
                snapshot = List.copyOf(CURRENT_SCENE_CUES);
            }
            Files.write(dir.resolve("timeline.txt"), snapshot, StandardCharsets.UTF_8);
        } catch (IOException e) {
            AcademyCraft.LOGGER.warn("Failed to write timeline for {}", sceneFolder, e);
        }
    }

    private static void cue(int tick, String labelCn, String labelEn) {
        synchronized (CURRENT_SCENE_CUES) {
            CURRENT_SCENE_CUES.add((tick - 1) + "|" + labelCn + "|" + labelEn);
        }
    }

    private static void startup(Minecraft mc) {
        if (mc.gui.screen() != null) {
            if (ClientSmokeWarningConfirmer.confirm(mc.gui.screen())
                    || confirmExtraButton(mc.gui.screen())) {
                return;
            }
        }
        if (opened || !mc.isGameLoadFinished() || mc.gui.overlay() != null
                || !(mc.gui.screen() instanceof TitleScreen)) return;
        var worldName = System.getProperty("academy.promoShowcase.world", "demo");
        var saves = Objects.requireNonNull(gameDirectory).resolve("saves").normalize();
        var world = saves.resolve(worldName).normalize();
        require(world.startsWith(saves) && !world.equals(saves) && Files.isRegularFile(world.resolve("level.dat")),
                "Isolated promo world is required: " + world);
        opened = true;
        mc.options.pauseOnLostFocus = false;
        mc.createWorldOpenFlows().openWorld(worldName, mc::stop);
    }

    private static boolean confirmExtraButton(Screen screen) {
        for (var child : screen.children()) {
            if (!(child instanceof net.minecraft.client.gui.components.Button button)) continue;
            var text = button.getMessage().getString().toLowerCase(Locale.ROOT);
            if (text.contains("know what") || text.contains("skip") || text.contains("load")
                    || text.contains("confirm") || text.contains("backup")) {
                button.onPress(new net.minecraft.client.input.InputWithModifiers() {
                    @Override public int input() { return 257; }
                    @Override public int modifiers() { return 0; }
                });
                return true;
            }
        }
        return false;
    }

    private static void loadSkins(Minecraft mc) throws IOException {
        var skinsDirProp = System.getProperty("academy.promoShowcase.skins");
        require(skinsDirProp != null && !skinsDirProp.isBlank(),
                "Missing -Dacademy.promoShowcase.skins directory");
        var skinsDir = Path.of(skinsDirProp).toAbsolutePath().normalize();
        Map<String, Boolean> manifest = new LinkedHashMap<>();
        manifest.put("misaka", true);
        manifest.put("kuroko", true);
        manifest.put("mugino", true);
        manifest.put("accelerator", false);
        manifest.put("kongou", true);
        manifest.put("shokuhou", true);
        manifest.put("kakine", false);

        for (var entry : manifest.entrySet()) {
            var key = entry.getKey();
            boolean slim = entry.getValue();
            var png = skinsDir.resolve(key + ".png");
            require(Files.isRegularFile(png), "Missing skin PNG: " + png);
            try (InputStream stream = Files.newInputStream(png)) {
                NativeImage image = NativeImage.read(stream);
                Identifier id = AcademyCraft.academy("promo_skin/" + key);
                DynamicTexture texture = new DynamicTexture(() -> "promo_skin_" + key, image);
                mc.getTextureManager().register(id, texture);
                var body = new ClientAsset.ResourceTexture(id, id);
                var skin = PlayerSkin.insecure(body, null, null,
                        slim ? PlayerModelType.SLIM : PlayerModelType.WIDE);
                LOADED_SKINS.put(key, skin);
            }
        }
        AcademyCraft.LOGGER.info("PROMO_SHOWCASE_LOADED_SKINS count={}", LOADED_SKINS.size());
    }

    private static void applySceneSkins(Minecraft mc, SceneSpec spec) {
        var conn = mc.getConnection();
        if (conn == null) return;
        var targetSkin = Objects.requireNonNull(LOADED_SKINS.get(spec.skinKey()),
                "Unloaded skin: " + spec.skinKey());
        if (spec.firstPerson()) {
            if (mc.player != null) {
                setPlayerInfoSkin(conn.getPlayerInfo(mc.player.getUUID()), targetSkin);
            }
        } else {
            setPlayerInfoSkin(conn.getPlayerInfo(ACTOR_UUID), targetSkin);
        }
    }

    private static void setPlayerInfoSkin(@Nullable PlayerInfo info, PlayerSkin skin) {
        if (info == null || info.getSkin() == skin) return;
        try {
            if (skinLookupField == null) {
                Field found = null;
                try {
                    found = PlayerInfo.class.getDeclaredField("skinLookup");
                } catch (NoSuchFieldException ignored) {
                    for (var f : PlayerInfo.class.getDeclaredFields()) {
                        if (Supplier.class.isAssignableFrom(f.getType())) {
                            found = f;
                            break;
                        }
                    }
                }
                require(found != null, "Cannot locate PlayerInfo.skinLookup field");
                found.setAccessible(true);
                skinLookupField = found;
            }
            Supplier<PlayerSkin> supplier = () -> skin;
            skinLookupField.set(info, supplier);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to inject promo PlayerSkin", e);
        }
    }

    private static void beginScene(Minecraft mc) {
        sceneServerReady = false;
        clearClientCutRemnants();
        org.academy.internal.client.render.vfx.CameraShakeManager.clear();
        synchronized (CURRENT_SCENE_CUES) {
            CURRENT_SCENE_CUES.clear();
        }
        var spec = SCENES.get(sceneIndex);
        clearSceneFrameDirectory(spec.folder());
        server(observer -> prepareSceneOnServer(observer, spec));
        next(Phase.SCENE_SETTLE);
    }

    private static void clearClientCutRemnants() {
        try {
            Class<?> cls = org.academy.internal.client.render.entitycut.EntityCutClient.class;
            for (String fieldName : List.of("PENDING", "ACTIVE", "RETAINED")) {
                Field f = cls.getDeclaredField(fieldName);
                f.setAccessible(true);
                if (f.get(null) instanceof Map<?, ?> map) {
                    map.clear();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void clearSceneFrameDirectory(String sceneFolder) {
        if (outputRoot == null) return;
        var dir = outputRoot.resolve("frames").resolve(sceneFolder);
        if (!Files.isDirectory(dir)) return;
        try (var stream = Files.list(dir)) {
            for (var file : stream.toList()) {
                if (Files.isRegularFile(file) && file.getFileName().toString().endsWith(".png")) {
                    Files.deleteIfExists(file);
                }
            }
        } catch (IOException e) {
            AcademyCraft.LOGGER.warn("Failed to clean stale frames in {}", dir, e);
        }
    }

    private static void initializeStageAndActor(ServerPlayer observer) {
        var level = observer.level();
        try {
            require(level.getServer().getWorldPath(LevelResource.ROOT).toRealPath()
                            .startsWith(Objects.requireNonNull(gameDirectory).resolve("saves").toRealPath()),
                    "Promo world resolves outside isolated saves directory");
        } catch (IOException e) {
            throw new IllegalStateException("Cannot verify isolated promo world", e);
        }
        level.getServer().setDifficulty(Difficulty.NORMAL, true);
        lockWeatherAndSun(level);
        rebuildArena(level);

        observer.setGameMode(GameType.SPECTATOR);
        observer.setInvulnerable(true);
        observer.setNoGravity(true);
        observer.getAbilities().flying = true;
        observer.onUpdateAbilities();
        org.academy.api.client.util.QuantumUtil.disableQuantum(observer);
        observer.setHealth(observer.getMaxHealth());
        observer.hurtTime = 0;
        pointCamera(observer, CAM_WIDE, LOOK_WIDE);

        spawnOrResetActor(observer);
        sceneServerReady = true;
    }

    private static void spawnOrResetActor(ServerPlayer observer) {
        var server = observer.level().getServer();
        var existing = server.getPlayerList().getPlayer(ACTOR_UUID);
        if (existing != null) {
            actor = existing;
            return;
        }
        var profile = new GameProfile(ACTOR_UUID, "EsperActor");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var info = new ClientInformation("en_us", 8, ChatVisiblity.FULL, true, 127,
                HumanoidArm.RIGHT, false, false, net.minecraft.server.level.ParticleStatus.ALL);
        var subject = new ServerPlayer(server, observer.level(), profile, info);
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public boolean isMemoryConnection() {
                return true;
            }
        };
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, subject, cookie);
        subject.connection.markClientLoaded();
        subject.setGameMode(GameType.SURVIVAL);
        subject.setInvulnerable(true);
        actor = subject;
    }

    private static void lockWeatherAndSun(ServerLevel level) {
        level.getServer().setWeatherParameters(12000, 0, false, false);
        level.dimensionType().defaultClock().ifPresent(clock ->
                level.getServer().clockManager().setTotalTicks(clock, 11400));
    }

    private static void rebuildArena(ServerLevel level) {
        safeRun(() -> {
            for (var rt : org.academy.internal.common.sublevel.SubLevelServer.runtimes(level.getServer())) {
                for (var sub : List.copyOf(rt.subLevels())) {
                    rt.remove(sub.id());
                }
                rt.persist();
            }
        });
        for (var entity : level.getEntitiesOfClass(Entity.class,
                new AABB(2018, 194, 2018, 2078, 232, 2078),
                e -> !(e instanceof Player))) {
            entity.discard();
        }
        BlockState slate = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState tiles = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState darkGray = Blocks.CONCRETE.gray().defaultBlockState();
        BlockState whiteConcrete = Blocks.CONCRETE.white().defaultBlockState();
        BlockState cyan = Blocks.CONCRETE.cyan().defaultBlockState();
        BlockState lantern = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState glass = Blocks.STAINED_GLASS.lightBlue().defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        for (int x = 2028; x <= 2068; x++) {
            for (int z = 2028; z <= 2068; z++) {
                level.getChunkAt(new BlockPos(x, 200, z));
                BlockState floor;
                if (x == 2048 && z >= 2044 && z <= 2057) {
                    floor = (z % 2 == 0) ? lantern : cyan;
                } else if ((Math.abs(x - 2048) == 3 || Math.abs(x - 2048) == 7) && z >= 2040 && z <= 2060) {
                    floor = whiteConcrete;
                } else if ((x + z) % 4 == 0) {
                    floor = darkGray;
                } else if ((x & 1) == 0 && (z & 1) == 0) {
                    floor = tiles;
                } else {
                    floor = slate;
                }
                level.setBlock(new BlockPos(x, 200, z), floor, 3);
                level.setBlock(new BlockPos(x, 199, z), Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(new BlockPos(x, 198, z), Blocks.BEDROCK.defaultBlockState(), 3);
                for (int y = 201; y <= 214; y++) {
                    level.setBlock(new BlockPos(x, y, z), air, 3);
                }
            }
        }
        for (int x = 2043; x <= 2053; x++) {
            for (int y = 201; y <= 206; y++) {
                BlockState block;
                if (y == 206 || x == 2043 || x == 2053) {
                    block = whiteConcrete;
                } else if (x == 2048 && y >= 202 && y <= 204) {
                    block = glass;
                } else if (y == 201) {
                    block = tiles;
                } else {
                    block = darkGray;
                }
                level.setBlock(new BlockPos(x, y, 2056), block, 3);
            }
        }
        for (int px : new int[]{2042, 2054}) {
            for (int pz : new int[]{2045, 2052}) {
                for (int y = 201; y <= 205; y++) {
                    level.setBlock(new BlockPos(px, y, pz), y == 205 ? lantern : darkGray, 3);
                }
            }
        }
    }

    private static void safeRun(Runnable r) {
        try {
            r.run();
        } catch (Throwable ignored) {
        }
    }

    private static void cleanupActiveEffects(ServerPlayer player) {
        safeRun(() -> StormWing.Server.forceDeactivate(player));
        safeRun(() -> BlackWing.Server.forceDeactivate(player));
        safeRun(() -> WhiteWing.Server.forceDeactivate(player));
        safeRun(() -> PlatinumWing.Server.forceDeactivate(player));
        safeRun(() -> CrossingTheAbyss.Server.forceDeactivate(player));
        safeRun(() -> VectorReflection.Server.forceDeactivate(player));
        safeRun(() -> KineticThrow.Server.stopHeld(player));
        safeRun(() -> DarkmatterSixWings.Server.debugSetActive(player, false));
        safeRun(() -> DarkmatterGeneration.Server.endGeneration(player, DarkmatterGeneration.Mode.CREATE));
        safeRun(() -> DarkmatterPhaseTuning.Server.endTuning(player, DarkmatterPhaseTuning.Direction.ALPHA));
        safeRun(() -> DarkmatterRadiation.Server.endChannel(player));
        safeRun(() -> MagneticWeapon.Server.forceDisable(player));
        safeRun(() -> IronSandArsenal.Server.forceDisable(player));
        safeRun(() -> MagnetManipulation.Server.stopTargetPull(player));
        safeRun(() -> PneumaticGrasp.Server.stop(player));
        safeRun(() -> BreathingBubble.Server.stop(player));
        safeRun(() -> VacuumDomain.Server.stop(player));
        safeRun(() -> {
            LightShield.StopPacket.INSTANCE.setPacketListener(player.connection);
            LightShield.Server.handleStop(LightShield.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            MiningBeam.StopPacket.INSTANCE.setPacketListener(player.connection);
            MiningBeam.Server.handleStop(MiningBeam.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            ParticleWaveCannon.StopPacket.INSTANCE.setPacketListener(player.connection);
            ParticleWaveCannon.Server.handleStop(ParticleWaveCannon.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            CurrentRecharge.StopPacket.INSTANCE.setPacketListener(player.connection);
            CurrentRecharge.Server.handle(CurrentRecharge.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            AirflowJet.StopPacket.INSTANCE.setPacketListener(player.connection);
            AirflowJet.Server.handleStop(AirflowJet.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            LaminarBuffer.StopPacket.INSTANCE.setPacketListener(player.connection);
            LaminarBuffer.Server.handleStop(LaminarBuffer.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            RejectingWind.StopPacket.INSTANCE.setPacketListener(player.connection);
            RejectingWind.Server.handleStop(RejectingWind.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            TailwindField.StopPacket.INSTANCE.setPacketListener(player.connection);
            TailwindField.Server.handleStop(TailwindField.StopPacket.INSTANCE);
        });
        safeRun(() -> {
            VortexPull.StopPacket.INSTANCE.setPacketListener(player.connection);
            VortexPull.Server.handleStop(VortexPull.StopPacket.INSTANCE);
        });
        if (mentalIntrusionActive) {
            safeRun(() -> MentalIntrusionManager.toggle(player));
            mentalIntrusionActive = false;
        }
        if (activeAdiabaticStop != null) {
            safeRun(activeAdiabaticStop);
            activeAdiabaticStop = null;
        }
        if (activeRadiationStop != null) {
            safeRun(activeRadiationStop);
            activeRadiationStop = null;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
    }

    private static void prepareSceneOnServer(ServerPlayer observer, SceneSpec spec) {
        var level = observer.level();
        int idx = spec.sceneId();
        kineticLiftReadyTick = -1;
        kineticThrown = false;
        kineticThrowTick = -1;
        lockWeatherAndSun(level);
        if (actor != null) cleanupActiveEffects(actor);
        cleanupActiveEffects(observer);
        org.academy.api.client.util.QuantumUtil.disableQuantum(observer);
        observer.setHealth(observer.getMaxHealth());
        observer.hurtTime = 0;
        rebuildArena(level);

        mainTarget = spawnTargetMob(level, TARGET_MAIN_POS, 600.0);
        leftTarget = spawnTargetMob(level, TARGET_LEFT_POS, 600.0);
        rightTarget = spawnTargetMob(level, TARGET_RIGHT_POS, 600.0);

        // Give targets iron axes in Teleport scene 02A so Disarm visibly strips a real weapon!
        if (idx == 2) {
            mainTarget.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_AXE));
            leftTarget.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
        }
        // Place redstone block + iron block props on the side for Electromaster Core (CurrentRecharge / MagnetManipulation)
        if (idx == 0) {
            level.setBlock(new BlockPos(2048, 201, 2048), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            level.setBlock(new BlockPos(2047, 201, 2049), Blocks.IRON_BLOCK.defaultBlockState(), 3);
        }

        if (spec.firstPerson()) {
            if (actor != null) {
                actor.teleportTo(level, 2048.5, 201.0, 2020.0, Set.of(), 180.0f, 0.0f, true);
            }
            observer.setGameMode(GameType.CREATIVE);
            observer.setInvulnerable(true);
            observer.setNoGravity(false);
            observer.getAbilities().flying = false;
            observer.onUpdateAbilities();
            observer.connection.teleport(ACTOR_POS.x, ACTOR_POS.y, ACTOR_POS.z + 0.5, 0.0f, 1.5f);
            observer.setDeltaMovement(Vec3.ZERO);
            configureCasterForScene(observer, idx);
        } else {
            spawnOrResetActor(observer);
            var a = Objects.requireNonNull(actor);
            a.setGameMode(GameType.SURVIVAL);
            a.setInvulnerable(true);
            a.setNoGravity(false);
            a.setDeltaMovement(Vec3.ZERO);
            a.teleportTo(level, ACTOR_POS.x, ACTOR_POS.y, ACTOR_POS.z, Set.of(), 0.0f, 0.0f, true);
            a.setYHeadRot(0.0f);
            a.setYBodyRot(0.0f);
            a.setOnGround(true);
            configureCasterForScene(a, idx);

            observer.setGameMode(GameType.SPECTATOR);
            observer.setInvulnerable(true);
            observer.setNoGravity(true);
            observer.getAbilities().flying = true;
            observer.onUpdateAbilities();
            pointCamera(observer, spec.wideCamera() ? CAM_WIDE : CAM_STANDARD,
                    spec.wideCamera() ? LOOK_WIDE : LOOK_STANDARD);
        }
        sceneServerReady = true;
    }

    private static Mob spawnTargetMob(ServerLevel level, Vec3 pos, double maxHp) {
        var type = Objects.requireNonNull(
                BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse("minecraft:vindicator")),
                "Missing minecraft:vindicator entity type");
        var mob = (Mob) Objects.requireNonNull(type.create(level, EntitySpawnReason.COMMAND));
        mob.setNoAi(true);
        mob.setPersistenceRequired();
        mob.setSilent(true);
        Objects.requireNonNull(mob.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(maxHp);
        mob.setHealth((float) maxHp);
        mob.snapTo(pos.x, pos.y, pos.z, 180.0f, 0.0f);
        mob.setYHeadRot(180.0f);
        mob.setYBodyRot(180.0f);
        level.addFreshEntity(mob);
        return mob;
    }

    private static void grantAbility(ServerPlayer player, AbilityCategory category,
                                     List<Skill> enableSkills, List<Skill> learnOnlySkills) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, category);
        system.setPlayerLevel(id, 5);
        system.setPlayerBaseMaxCP(id, 500_000);
        system.setPlayerAvailableCP(id, 500_000);
        system.setPlayerCurrMP(id, 4000);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        for (var skill : enableSkills) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) {
                system.toggleSkill(id, skill.getKeyString());
            }
        }
        for (var skill : learnOnlySkills) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (skill.isEnabled(player)) {
                system.toggleSkill(id, skill.getKeyString());
            }
        }
    }

    private static void configureCasterForScene(ServerPlayer caster, int idx) {
        switch (idx) {
            case 0 -> grantAbility(caster, AbilityCategories.ELECTROMASTER.get(),
                    List.of(Skills.ARC_GENERATE.get(), Skills.LIGHTNING_NOVA.get(),
                            Skills.THUNDER_LANCE.get(), Skills.CURRENT_RECHARGE.get(),
                            Skills.MAGNET_MANIPULATION.get()),
                    List.of(Skills.ELECTRICAL_CONTACT.get(), Skills.MINE_DETECT.get(),
                            Skills.MAGNETIC_WEAPON.get()));
            case 1 -> {
                grantAbility(caster, AbilityCategories.ELECTROMASTER.get(),
                        List.of(Skills.IRON_SAND_ARSENAL.get(), Skills.RAILGUN.get(),
                                Skills.BALL_LIGHTNING.get(), Skills.LIGHTNING_STORM.get(),
                                Skills.THUNDERCLAP.get()),
                        List.of(Skills.BIOELECTRIC_OPERATION.get(), Skills.ELECTROMAGNETIC_SHIELD.get()));
                AbilitySystemServer.getSystem(caster).getIronSandResourceManager().reconcileCapacity(caster);
                AbilitySystemServer.getSystem(caster).setPlayerCurrMP(caster.getUUID(), 4000);
            }
            case 2 -> {
                grantAbility(caster, AbilityCategories.TELEPORT.get(),
                        List.of(Skills.THREATENING_TELEPORT.get(), Skills.DISARM.get(),
                                Skills.FLESH_RIPPING.get(), Skills.SHACKLE.get(),
                                Skills.PIERCING_TELEPORTATION.get(), Skills.SELF_TELEPORT.get()),
                        List.of(Skills.SPATIAL_SYNERGY.get()));
                caster.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.ARROW, 64));
            }
            case 3 -> grantAbility(caster, AbilityCategories.TELEPORT.get(),
                    List.of(Skills.LOCATION_TELEPORT.get(), Skills.QUICK_LOCATION_TELEPORT.get(),
                            Skills.SPACIAL_EXCISION.get(), Skills.SELF_TELEPORT.get()),
                    List.of(Skills.DEFENSIVE_TELEPORT.get(), Skills.FLASHING.get()));
            case 4 -> grantAbility(caster, AbilityCategories.MELTDOWNER.get(),
                    List.of(Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get(), Skills.RADIATION_INTENSIFY.get(),
                            Skills.MINING_BEAM.get(), Skills.SCATTER_BOMB.get(),
                            Skills.LIGHT_SHIELD.get(), Skills.JET_STRIKE.get()),
                    List.of(Skills.CLOUDROOM.get()));
            case 5 -> grantAbility(caster, AbilityCategories.MELTDOWNER.get(),
                    List.of(Skills.PARTICLE_WAVE_CANNON.get(), Skills.DISINTEGRATE.get(),
                            Skills.ZERO_DIMENSION_POINT.get()),
                    List.of(Skills.AUTO_CRUISE_BEAM_CANNON.get()));
            case 6 -> grantAbility(caster, AbilityCategories.ACCELERATOR.get(),
                    List.of(Skills.VECTOR_BLAST.get(), Skills.VECTOR_ACCEL.get(),
                            Skills.DIR_STRIKE.get(), Skills.KINETIC_THROW.get(),
                            Skills.BLOODFLOW_REVERSE.get()),
                    List.of(Skills.VECTOR_REFLECTION.get(), Skills.VECTOR_DEVIATION.get(),
                            Skills.KINETIC_ENERGY_APPLIED.get()));
            case 7 -> grantAbility(caster, AbilityCategories.ACCELERATOR.get(),
                    List.of(Skills.PLASMA_GENERATION.get()),
                    List.of(Skills.STORM_WING.get(), Skills.BLACK_WING.get(),
                            Skills.WHITE_WING.get(), Skills.PLATINUM_WING.get(),
                            Skills.CROSSING_THE_ABYSS.get()));
            case 8 -> grantAbility(caster, AbilityCategories.AEROMANIP.get(),
                    List.of(Skills.AIRFLOW_JET.get(), Skills.LAMINAR_BUFFER.get(),
                            Skills.BREATHING_BUBBLE.get(), Skills.PNEUMATIC_GRASP.get(),
                            Skills.LAMINAR_CUTTER.get(), Skills.REJECTING_WIND.get(),
                            Skills.TAILWIND_FIELD.get()),
                    List.of(Skills.FLOW_SENSE.get(), Skills.ATMOSPHERE_SHIELD.get(),
                            Skills.TURBULENT_CAVITATION.get()));
            case 9 -> grantAbility(caster, AbilityCategories.AEROMANIP.get(),
                    List.of(Skills.HIGH_SPEED_JET.get(), Skills.VORTEX_PULL.get(),
                            Skills.ADIABATIC_COMPRESSION.get()),
                    List.of(Skills.FLIGHT.get(), Skills.VACUUM_DOMAIN.get()));
            case 10 -> {
                grantAbility(caster, AbilityCategories.MENTALOUT.get(),
                        List.of(Skills.MENTAL_INTERVENTION.get(), Skills.TARGET_MISIDENTIFICATION.get(),
                                Skills.MENTAL_STUPOR.get(), Skills.COMMAND_POSITIONING.get(),
                                Skills.IMPRESSION_MANIPULATION.get()),
                        List.of(Skills.PAIN_SUPPRESSION.get()));
                caster.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ABILITY_CONTROL_TABLET.get(), 1));
            }
            case 11 -> {
                grantAbility(caster, AbilityCategories.MENTALOUT.get(),
                        List.of(Skills.MENTAL_INTERVENTION.get(), Skills.MENTAL_INTRUSION.get(),
                                Skills.WIDE_AREA_INTERFERENCE.get(), Skills.MIND_DESTRUCTION.get()),
                        List.of());
                caster.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ABILITY_CONTROL_TABLET.get(), 1));
            }
            case 12 -> {
                grantAbility(caster, AbilityCategories.DARKMATTER.get(),
                        List.of(Skills.DARKMATTER_GENERATION.get(), Skills.DARKMATTER_SHAPING.get(),
                                Skills.DARKMATTER_DISASSEMBLE.get(), Skills.DARKMATTER_PHASE_TUNING.get(),
                                Skills.DARKMATTER_RADIATION.get(), Skills.DARKMATTER_CREATION.get()),
                        List.of(Skills.DARKMATTER_REPAIR.get()));
                AbilitySystemServer.getSystem(caster).getDarkmatterResourceManager()
                        .debugSetPools(caster, 100, 100, 100, 100);
            }
            case 13, 15 -> {
                grantAbility(caster, AbilityCategories.DARKMATTER.get(),
                        List.of(Skills.DARKMATTER_GENERATION.get(), Skills.DARKMATTER_CUT.get()),
                        List.of(Skills.DARKMATTER_SIX_WINGS.get()));
                AbilitySystemServer.getSystem(caster).getDarkmatterResourceManager()
                        .debugSetPools(caster, 100, 100, 100, 100);
            }
            case 14 -> {
                grantAbility(caster, AbilityCategories.ELECTROMASTER.get(),
                        List.of(Skills.RAILGUN.get()), List.of());
                caster.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COIN.get(), 64));
            }
        }
    }

    private static void keepAimedAtTarget(ServerPlayer caster, @Nullable Mob target) {
        if (target == null || !target.isAlive()) return;
        keepAimedAtPoint(caster, target.getBoundingBox().getCenter());
    }

    private static void keepAimedAtPoint(ServerPlayer caster, Vec3 targetPoint) {
        var delta = targetPoint.subtract(caster.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        caster.setYRot(yaw);
        caster.setXRot(pitch);
        caster.setYHeadRot(yaw);
        caster.setYBodyRot(yaw);
    }

    private static void resetActorOnMark(ServerPlayer caster) {
        caster.setDeltaMovement(Vec3.ZERO);
        caster.teleportTo(caster.level(), ACTOR_POS.x, ACTOR_POS.y, ACTOR_POS.z, Set.of(), 0.0f, 0.0f, true);
        caster.setYHeadRot(0.0f);
        caster.setYBodyRot(0.0f);
        caster.setOnGround(true);
    }

    private static Vec3 aimDir(ServerPlayer caster, @Nullable Mob target) {
        if (target != null && target.isAlive()) {
            return target.getBoundingBox().getCenter().subtract(caster.getEyePosition()).normalize();
        }
        return new Vec3(0, 0, 1);
    }

    private static void shootIncomingArrow(ServerLevel level, ServerPlayer caster) {
        var arrow = new Arrow(level, caster.getX(), caster.getY() + 1.3, caster.getZ() + 4.8,
                new ItemStack(net.minecraft.world.item.Items.ARROW), null);
        arrow.setDeltaMovement(0, 0.04, -1.65);
        level.addFreshEntity(arrow);
    }

    private static void runSceneTick(ServerPlayer observer, SceneSpec spec, int t) {
        int idx = spec.sceneId();
        ServerPlayer caster = spec.firstPerson() ? observer : Objects.requireNonNull(actor);
        var level = caster.level();
        var sys = AbilitySystemServer.getSystem(caster);
        sys.setPlayerAvailableCP(caster.getUUID(), 500_000);
        sys.setPlayerCurrMP(caster.getUUID(), 4000);

        if (!spec.firstPerson()) {
            if (!caster.hasDisconnected()) {
                caster.doTick();
            }
            boolean kineticCamera = idx == 6 && t >= 114 && t <= 190;
            Vec3 camPos = kineticCamera ? CAM_KINETIC : (spec.wideCamera() ? CAM_WIDE : CAM_STANDARD);
            Vec3 camLook = kineticCamera ? LOOK_KINETIC : (spec.wideCamera() ? LOOK_WIDE : LOOK_STANDARD);
            pointCamera(observer, camPos, camLook);
            // Keep third-person actor above ground level (never sunken below y=201)
            if (caster.getY() < 200.85) {
                caster.setDeltaMovement(Vec3.ZERO);
                caster.teleportTo(level, caster.getX(), 201.02, caster.getZ(), Set.of(), caster.getYRot(), caster.getXRot(), true);
                caster.setOnGround(true);
            }
        }

        try {
            switch (idx) {
                case 0 -> runElectromasterCore(caster, t);
                case 1 -> runElectromasterUltimate(caster, t);
                case 2 -> runTeleportTactical(caster, t);
                case 3 -> runTeleportMaster(caster, t);
                case 4 -> runMeltdownerBeams(caster, t);
                case 5 -> runMeltdownerUltimate(caster, t);
                case 6 -> runAcceleratorVectors(caster, t);
                case 7 -> runAcceleratorWingsUltimate(caster, t);
                case 8 -> runAeromanipFlow(caster, t);
                case 9 -> runAeromanipUltimate(caster, t);
                case 10 -> runMentalOutRemote(caster, t);
                case 11 -> runMentalOutQueen(caster, t);
                case 12 -> runDarkmatterCraft(caster, t);
                case 13 -> runDarkmatterWingsCut(caster, t);
                case 14 -> runFpMisakaRailgun(caster, t);
                case 15 -> runFpKakineCut(caster, t);
            }
        } catch (Throwable skillErr) {
            AcademyCraft.LOGGER.warn("PROMO_SHOWCASE_SKILL_WARN scene={} tick={} err={}", spec.folder(), t, skillErr.toString());
        }
    }

    // ==================== 01A: ELECTROMASTER CORE ====================
    private static void runElectromasterCore(ServerPlayer caster, int t) {
        if (t < 78 || t >= 118) keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "电弧生成", "Arc Generate");
            ArcGenerate.Server.tryAutomatedAttack(caster);
        } else if (t == 14) {
            ArcGenerate.Server.tryAutomatedAttack(caster);
        } else if (t == 22) {
            cue(t, "电击接触", "Electrical Contact");
            ElectricalContact.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            ElectricalContact.Server.handleToggle(ElectricalContact.TogglePacket.INSTANCE);
        } else if (t == 38) {
            cue(t, "雷电新星", "Lightning Nova");
            ElectricalContact.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            ElectricalContact.Server.handleToggle(ElectricalContact.TogglePacket.INSTANCE);
            LightningNova.Server.tryActivate(caster);
        } else if (t == 58) {
            cue(t, "雷枪", "Thunder Lance");
            ThunderLance.QuickPacket.INSTANCE.setPacketListener(caster.connection);
            ThunderLance.Server.handle(ThunderLance.QuickPacket.INSTANCE);
        } else if (t == 68) {
            ThunderLance.QuickPacket.INSTANCE.setPacketListener(caster.connection);
            ThunderLance.Server.handle(ThunderLance.QuickPacket.INSTANCE);
        } else if (t == 78) {
            cue(t, "电流充能", "Current Recharge");
            keepAimedAtPoint(caster, new Vec3(2048.5, 201.5, 2048.5));
            CurrentRecharge.Server.startRedstoneCharge(caster, List.of(new BlockPos(2048, 201, 2048)), 16);
        } else if (t == 96) {
            cue(t, "磁力操纵 · 矿脉探测", "Magnet Manipulation & Mine Detect");
            keepAimedAtPoint(caster, new Vec3(2047.5, 201.5, 2049.5));
            MagnetManipulation.Server.startTargetPull(caster);
            MineDetect.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            MineDetect.Server.handle(MineDetect.TogglePacket.INSTANCE);
        } else if (t == 116) {
            MagnetManipulation.Server.stopTargetPull(caster);
            MineDetect.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            MineDetect.Server.handle(MineDetect.TogglePacket.INSTANCE);
        } else if (t == 118) {
            cue(t, "电磁武器", "Magnetic Weapon");
            caster.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
            MagneticWeapon.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            MagneticWeapon.Server.handleToggle(MagneticWeapon.TogglePacket.INSTANCE);
        }
    }

    // ==================== 01B: ELECTROMASTER ULTIMATE ====================
    private static void runElectromasterUltimate(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "生物电操作 · 电磁护盾", "Bioelectric Operation & EM Shield");
            BioelectricOperation.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            BioelectricOperation.Server.handle(BioelectricOperation.TogglePacket.INSTANCE);
            ElectromagneticShield.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            ElectromagneticShield.Server.handle(ElectromagneticShield.TogglePacket.INSTANCE);
        } else if (t == 22) {
            BioelectricOperation.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            BioelectricOperation.Server.handle(BioelectricOperation.TogglePacket.INSTANCE);
            ElectromagneticShield.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            ElectromagneticShield.Server.handle(ElectromagneticShield.TogglePacket.INSTANCE);
        } else if (t == 24) {
            cue(t, "砂铁兵装", "Iron Sand Arsenal");
            IronSandArsenal.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            IronSandArsenal.Server.handleToggle(IronSandArsenal.TogglePacket.INSTANCE);
            var start = new IronSandArsenal.ActionPacket(++ironSandSeq, 0);
            start.setPacketListener(caster.connection);
            IronSandArsenal.Server.handleAction(start);
        } else if (t == 26) {
            var releaseWhip = new IronSandArsenal.ActionPacket(ironSandSeq, 1);
            releaseWhip.setPacketListener(caster.connection);
            IronSandArsenal.Server.handleAction(releaseWhip);
        } else if (t == 34) {
            // Hold into Iron Sand Cloud pulse
            var holdStart = new IronSandArsenal.ActionPacket(++ironSandSeq, 0);
            holdStart.setPacketListener(caster.connection);
            IronSandArsenal.Server.handleAction(holdStart);
        } else if (t == 40 || t == 46) {
            var hb = new IronSandArsenal.ActionPacket(ironSandSeq, 3);
            hb.setPacketListener(caster.connection);
            IronSandArsenal.Server.handleAction(hb);
        } else if (t == 52) {
            var stopCloud = new IronSandArsenal.ActionPacket(ironSandSeq, 2);
            stopCloud.setPacketListener(caster.connection);
            IronSandArsenal.Server.handleAction(stopCloud);
            IronSandArsenal.Server.forceDisable(caster);
        } else if (t == 54) {
            cue(t, "超电磁炮", "Railgun");
            caster.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COIN.get(), 64));
            Railgun.StartPacket.INSTANCE.setPacketListener(caster.connection);
            Railgun.Server.onStartCharge(Railgun.StartPacket.INSTANCE);
        } else if (t == 74) {
            Railgun.EndPacket.INSTANCE.setPacketListener(caster.connection);
            Railgun.Server.onEndCharge(Railgun.EndPacket.INSTANCE);
        } else if (t == 88) {
            // Repair Railgun crater & refresh targets cleanly so BallLightning / LightningStorm / Thunderclap strike live targets on a spotless stage
            var level = caster.level();
            for (int fx = 2045; fx <= 2051; fx++) {
                for (int fz = 2046; fz <= 2054; fz++) {
                    BlockState floor = (fx == 2048)
                            ? ((fz % 2 == 0) ? Blocks.SEA_LANTERN.defaultBlockState() : Blocks.CONCRETE.cyan().defaultBlockState())
                            : ((Math.abs(fx - 2048) == 3) ? Blocks.CONCRETE.white().defaultBlockState() : Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                    level.setBlock(new BlockPos(fx, 200, fz), floor, 3);
                }
            }
            if (mainTarget == null || !mainTarget.isAlive()) {
                mainTarget = spawnTargetMob(level, TARGET_MAIN_POS, 600.0);
            }
            if (leftTarget == null || !leftTarget.isAlive()) {
                leftTarget = spawnTargetMob(level, TARGET_LEFT_POS, 600.0);
            }
            if (rightTarget == null || !rightTarget.isAlive()) {
                rightTarget = spawnTargetMob(level, TARGET_RIGHT_POS, 600.0);
            }
        } else if (t == 90) {
            cue(t, "球状闪电", "Ball Lightning");
            caster.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            BallLightning.ActivatePacket.INSTANCE.setPacketListener(caster.connection);
            BallLightning.Server.handle(BallLightning.ActivatePacket.INSTANCE);
        } else if (t == 112) {
            cue(t, "雷暴", "Lightning Storm");
            LightningStorm.ActivatePacket.INSTANCE.setPacketListener(caster.connection);
            LightningStorm.Server.handle(LightningStorm.ActivatePacket.INSTANCE);
        } else if (t == 132) {
            cue(t, "雷霆万钧", "Thunderclap");
            Thunderclap.UsePacket.INSTANCE.setPacketListener(caster.connection);
            Thunderclap.Server.handle(Thunderclap.UsePacket.INSTANCE);
        }
    }

    // ==================== 02A: TELEPORT TACTICAL ====================
    private static void runTeleportTactical(ServerPlayer caster, int t) {
        if (t < 104) keepAimedAtTarget(caster, mainTarget);
        if (t == 4 && mainTarget != null) {
            cue(t, "威吓传送", "Threatening Teleport");
            var pkt = new ThreateningTeleport.CastPacket(mainTarget.getId());
            pkt.setPacketListener(caster.connection);
            ThreateningTeleport.Server.handle(pkt);
        } else if (t == 14 && rightTarget != null) {
            keepAimedAtTarget(caster, rightTarget);
            var pkt = new ThreateningTeleport.CastPacket(rightTarget.getId());
            pkt.setPacketListener(caster.connection);
            ThreateningTeleport.Server.handle(pkt);
        } else if (t == 24 && mainTarget != null) {
            cue(t, "缴械传送", "Disarm");
            caster.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var pkt = new Disarm.UsePacket(mainTarget.getId());
            pkt.setPacketListener(caster.connection);
            Disarm.Server.handle(pkt);
        } else if (t == 44 && mainTarget != null) {
            cue(t, "血肉撕裂", "Flesh Ripping");
            var pkt = new FleshRipping.CastPacket(mainTarget.getId());
            pkt.setPacketListener(caster.connection);
            FleshRipping.Server.handle(pkt);
        } else if (t == 64 && mainTarget != null) {
            cue(t, "空间枷锁", "Shackle");
            var pkt = new Shackle.UsePacket(mainTarget.getId());
            pkt.setPacketListener(caster.connection);
            Shackle.Server.handle(pkt);
        } else if (t == 84) {
            cue(t, "空间协同", "Spatial Synergy");
            SpatialSynergy.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            SpatialSynergy.Server.handleToggle(SpatialSynergy.TogglePacket.INSTANCE);
        } else if (t == 102) {
            SpatialSynergy.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            SpatialSynergy.Server.handleToggle(SpatialSynergy.TogglePacket.INSTANCE);
        } else if (t == 104) {
            cue(t, "穿透传送", "Piercing Teleportation");
            keepAimedAtTarget(caster, mainTarget);
            var pkt = new PiercingTeleportation.TeleportPacket(3.2, false);
            pkt.setPacketListener(caster.connection);
            PiercingTeleportation.Server.handle(pkt);
        } else if (t == 120) {
            cue(t, "自身传送", "Self Teleport");
            keepAimedAtPoint(caster, ACTOR_POS.add(0, 1.0, 0));
            var tp = new SelfTeleport.SelfTeleportPacket(3.2);
            tp.setPacketListener(caster.connection);
            SelfTeleport.Server.handleTeleport(tp);
        }
    }

    // ==================== 02B: TELEPORT MASTER ====================
    private static void runTeleportMaster(ServerPlayer caster, int t) {
        if (t == 4) {
            cue(t, "坐标传送 · 快速坐标传送", "Location & Quick Location Teleport");
            var save1 = new LocationTeleport.SaveMarkPacket(false, "mark_a", 2048, 201, 2048);
            save1.setPacketListener(caster.connection);
            LocationTeleport.Server.handleSave(save1);
            var save2 = new LocationTeleport.SaveMarkPacket(false, "mark_b", 2048, 201, 2045);
            save2.setPacketListener(caster.connection);
            LocationTeleport.Server.handleSave(save2);
            var selDef = new LocationTeleport.SelectMarkPacket(1, true);
            selDef.setPacketListener(caster.connection);
            LocationTeleport.Server.handleSelect(selDef);
        } else if (t == 10) {
            var tpMark = new LocationTeleport.TeleportToMarkPacket(0);
            tpMark.setPacketListener(caster.connection);
            LocationTeleport.Server.handleTeleport(tpMark);
        } else if (t == 20) {
            var sel = new LocationTeleport.SelectMarkPacket(1, false);
            sel.setPacketListener(caster.connection);
            LocationTeleport.Server.handleSelect(sel);
            QuickLocationTeleport.RunPacket.INSTANCE.setPacketListener(caster.connection);
            QuickLocationTeleport.Server.handle(QuickLocationTeleport.RunPacket.INSTANCE);
        } else if (t == 28) {
            cue(t, "防御传送", "Defensive Teleport");
            resetActorOnMark(caster);
            keepAimedAtTarget(caster, mainTarget);
            var def = new DefensiveTeleport.TogglePacket(caster.position().add(0, 1.0, 1.0));
            def.setPacketListener(caster.connection);
            DefensiveTeleport.Server.handleToggle(def);
            shootIncomingArrow(caster.level(), caster);
        } else if (t == 40) {
            shootIncomingArrow(caster.level(), caster);
        } else if (t == 50) {
            var defOff = new DefensiveTeleport.TogglePacket(caster.position().add(0, 1.0, 1.0));
            defOff.setPacketListener(caster.connection);
            DefensiveTeleport.Server.handleToggle(defOff);
        } else if (t == 52) {
            cue(t, "闪现突袭", "Flashing");
            resetActorOnMark(caster);
            keepAimedAtTarget(caster, mainTarget);
            Flashing.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            Flashing.Server.handleToggle(Flashing.TogglePacket.INSTANCE);
        } else if (t == 58) {
            var d = new Flashing.DashPacket(Flashing.Direction.LEFT);
            d.setPacketListener(caster.connection);
            Flashing.Server.handleDash(d);
        } else if (t == 66) {
            var d = new Flashing.DashPacket(Flashing.Direction.RIGHT);
            d.setPacketListener(caster.connection);
            Flashing.Server.handleDash(d);
        } else if (t == 74) {
            var d = new Flashing.DashPacket(Flashing.Direction.FORWARD);
            d.setPacketListener(caster.connection);
            Flashing.Server.handleDash(d);
        } else if (t == 80) {
            Flashing.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            Flashing.Server.handleToggle(Flashing.TogglePacket.INSTANCE);
            resetActorOnMark(caster);
        } else if (t == 84) {
            cue(t, "空间斩切", "Spacial Excision");
            if (mainTarget != null && mainTarget.isAlive()) {
                mainTarget.setHealth(1.0f);
            }
            keepAimedAtTarget(caster, mainTarget);
            SpacialExcision.Server.tryActivate(caster);
        } else if (t == 90) {
            keepAimedAtTarget(caster, mainTarget);
            var tp = new SelfTeleport.SelfTeleportPacket(6.8);
            tp.setPacketListener(caster.connection);
            SelfTeleport.Server.handleTeleport(tp);
        } else if (t == 108) {
            caster.setYRot(162.0f);
            caster.setXRot(0.0f);
            caster.setYHeadRot(162.0f);
            caster.setYBodyRot(162.0f);
            var tp2 = new SelfTeleport.SelfTeleportPacket(5.8);
            tp2.setPacketListener(caster.connection);
            SelfTeleport.Server.handleTeleport(tp2);
        }
    }

    // ==================== 03A: MELTDOWNER BEAMS ====================
    private static void runMeltdownerBeams(ServerPlayer caster, int t) {
        if (t < 112) keepAimedAtTarget(caster, mainTarget);
        if (t == 4 || t == 12) {
            if (t == 4) cue(t, "单发高速电子束 · 辐射强化", "Single High-Speed Electron Beam");
            SingleHighSpeedElectronBeam.Server.tryAutomatedAttack(caster);
        } else if (t == 22) {
            cue(t, "采矿光束", "Mining Beam");
            MiningBeam.StartPacket.INSTANCE.setPacketListener(caster.connection);
            MiningBeam.Server.handleStart(MiningBeam.StartPacket.INSTANCE);
        } else if (t == 50) {
            MiningBeam.StopPacket.INSTANCE.setPacketListener(caster.connection);
            MiningBeam.Server.handleStop(MiningBeam.StopPacket.INSTANCE);
        } else if (t == 54) {
            cue(t, "扩散光弹", "Scatter Bomb");
            var sb = new ScatterBomb.ShootPacket(24);
            sb.setPacketListener(caster.connection);
            ScatterBomb.Server.handle(sb);
        } else if (t == 68) {
            var sb2 = new ScatterBomb.ShootPacket(32);
            sb2.setPacketListener(caster.connection);
            ScatterBomb.Server.handle(sb2);
        } else if (t == 82) {
            cue(t, "光盾", "Light Shield");
            LightShield.StartPacket.INSTANCE.setPacketListener(caster.connection);
            LightShield.Server.handleStart(LightShield.StartPacket.INSTANCE);
        } else if (t == 110) {
            LightShield.StopPacket.INSTANCE.setPacketListener(caster.connection);
            LightShield.Server.handleStop(LightShield.StopPacket.INSTANCE);
        } else if (t == 112) {
            cue(t, "云室 · 喷射突击", "Cloudroom & Jet Strike");
            Cloudroom.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            Cloudroom.Server.handleToggle(Cloudroom.TogglePacket.INSTANCE);
            keepAimedAtTarget(caster, mainTarget);
            JetStrike.DashPacket.INSTANCE.setPacketListener(caster.connection);
            JetStrike.Server.handle(JetStrike.DashPacket.INSTANCE);
        } else if (t == 126) {
            Cloudroom.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            Cloudroom.Server.handleToggle(Cloudroom.TogglePacket.INSTANCE);
        }
    }

    // ==================== 03B: MELTDOWNER ULTIMATE ====================
    private static void runMeltdownerUltimate(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "粒子波光炮", "Particle Wave Cannon");
            ParticleWaveCannon.StartPacket.INSTANCE.setPacketListener(caster.connection);
            ParticleWaveCannon.Server.handleStart(ParticleWaveCannon.StartPacket.INSTANCE);
        } else if (t == 40) {
            ParticleWaveCannon.StopPacket.INSTANCE.setPacketListener(caster.connection);
            ParticleWaveCannon.Server.handleStop(ParticleWaveCannon.StopPacket.INSTANCE);
        } else if (t == 44) {
            cue(t, "自动巡航光束炮", "Auto-Cruise Beam Cannon");
            AutoCruiseBeamCannon.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            AutoCruiseBeamCannon.Server.handleToggle(AutoCruiseBeamCannon.TogglePacket.INSTANCE);
        } else if (t == 78) {
            AutoCruiseBeamCannon.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            AutoCruiseBeamCannon.Server.handleToggle(AutoCruiseBeamCannon.TogglePacket.INSTANCE);
        } else if (t == 82) {
            cue(t, "瓦解射线", "Disintegrate");
            Disintegrate.UsePacket.INSTANCE.setPacketListener(caster.connection);
            Disintegrate.Server.handle(Disintegrate.UsePacket.INSTANCE);
        } else if (t == 106) {
            cue(t, "零次元的极点", "Zero Dimension Point");
            ZeroDimensionPoint.Server.tryCast(caster, aimDir(caster, mainTarget));
        } else if (t == 122) {
            ZeroDimensionPoint.Server.tryCast(caster, aimDir(caster, rightTarget));
        }
    }

    // ==================== 04A: ACCELERATOR VECTORS ====================
    private static void runAcceleratorVectors(ServerPlayer caster, int t) {
        if (t < 44 || (t >= 72 && t < 116) || t >= 192) {
            keepAimedAtTarget(caster, mainTarget);
        }
        if (t == 4) {
            cue(t, "矢量反射 · 矢量偏折", "Vector Reflection & Deviation");
            VectorReflection.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            VectorReflection.Server.toggleReflection(VectorReflection.TogglePacket.INSTANCE);
            shootIncomingArrow(caster.level(), caster);
        } else if (t == 12) {
            shootIncomingArrow(caster.level(), caster);
        } else if (t == 16) {
            VectorReflection.Server.forceDeactivate(caster);
            VectorDeviation.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            VectorDeviation.Server.handleToggle(VectorDeviation.TogglePacket.INSTANCE);
            shootIncomingArrow(caster.level(), caster);
        } else if (t == 24) {
            VectorDeviation.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            VectorDeviation.Server.handleToggle(VectorDeviation.TogglePacket.INSTANCE);
            cue(t, "矢量冲波", "Vector Blast");
            VectorBlast.Server.tryAutomatedAttack(caster);
        } else if (t == 34) {
            VectorBlast.Server.tryAutomatedAttack(caster);
        } else if (t == 44) {
            cue(t, "矢量加速 (中空音爆环)", "Vector Accel (Sonic Boom Rings)");
            keepAimedAtPoint(caster, new Vec3(2048.5, 202.2, 2055.0));
            VectorAccel.StartPacket.INSTANCE.setPacketListener(caster.connection);
            VectorAccel.Server.handleStart(VectorAccel.StartPacket.INSTANCE);
        } else if (t == 56) {
            VectorAccel.DashPacket.INSTANCE.setPacketListener(caster.connection);
            VectorAccel.Server.handleDash(VectorAccel.DashPacket.INSTANCE);
        } else if (t == 72) {
            cue(t, "导向踏击", "Dir Strike");
            resetActorOnMark(caster);
            keepAimedAtTarget(caster, mainTarget);
            var stomp = new DirStrike.ActionPacket(true);
            stomp.setPacketListener(caster.connection);
            DirStrike.Server.onAction(stomp);
        } else if (t == 98) {
            cue(t, "动能赋予", "Kinetic Energy Applied");
            KineticEnergyApplied.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            KineticEnergyApplied.Server.handleToggle(KineticEnergyApplied.TogglePacket.INSTANCE);
            KineticEnergyApplied.AttackWavePacket.INSTANCE.setPacketListener(caster.connection);
            KineticEnergyApplied.Server.handleAttackWave(KineticEnergyApplied.AttackWavePacket.INSTANCE);
        } else if (t == 112) {
            KineticEnergyApplied.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            KineticEnergyApplied.Server.handleToggle(KineticEnergyApplied.TogglePacket.INSTANCE);
        } else if (t == 116) {
            cue(t, "动能投掷 (拔起→悬停→高速抛射)", "Kinetic Throw (Lift -> Hover -> Launch)");
            var level = caster.level();
            // Repair DirStrike floor damage and isolate the 2x2x2 architectural monolith with immovable bedrock socket so the floor is never ripped into the camera
            for (int fx = 2044; fx <= 2052; fx++) {
                for (int fz = 2044; fz <= 2054; fz++) {
                    BlockState floor = (fx == 2048 && fz <= 2053)
                            ? ((fz % 2 == 0) ? Blocks.SEA_LANTERN.defaultBlockState() : Blocks.CONCRETE.cyan().defaultBlockState())
                            : ((Math.abs(fx - 2048) == 3) ? Blocks.CONCRETE.white().defaultBlockState() : Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                    level.setBlock(new BlockPos(fx, 200, fz), floor, 3);
                    for (int fy = 201; fy <= 205; fy++) {
                        level.setBlock(new BlockPos(fx, fy, fz), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            // Single immovable cell directly under the seed (y=200 at dy=-2) guarantees zero floor capture while visually blending into deepslate
            level.setBlock(new BlockPos(2048, 200, 2048), Blocks.BEDROCK.defaultBlockState(), 3);
            // Crisp 2x2x2 Academy City concrete/quartz/sea-lantern architectural block mass (8 movable blocks)
            for (int bx = 2047; bx <= 2048; bx++) {
                for (int by = 201; by <= 202; by++) {
                    for (int bz = 2048; bz <= 2049; bz++) {
                        BlockState cell;
                        if (by == 202 && bx == 2048 && bz == 2048) {
                            cell = Blocks.SMOOTH_QUARTZ.defaultBlockState();
                        } else if (by == 202) {
                            cell = Blocks.CONCRETE.white().defaultBlockState();
                        } else if (bx == 2048 && bz == 2049) {
                            cell = Blocks.SEA_LANTERN.defaultBlockState();
                        } else {
                            cell = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
                        }
                        level.setBlock(new BlockPos(bx, by, bz), cell, 3);
                    }
                }
            }
            // Clear stray reflection arrows from the stage floor before Kinetic Throw
            for (var stray : level.getEntitiesOfClass(Arrow.class, new AABB(2040, 199, 2040, 2058, 210, 2058))) {
                stray.discard();
            }
            // Place fresh target squad further downrange (z=2053) for a long dramatic throw flight corridor into the back wall
            if (mainTarget != null) mainTarget.discard();
            if (leftTarget != null) leftTarget.discard();
            if (rightTarget != null) rightTarget.discard();
            mainTarget = spawnTargetMob(level, new Vec3(2048.5, 201.0, 2053.0), 600.0);
            leftTarget = spawnTargetMob(level, new Vec3(2047.2, 201.0, 2053.4), 600.0);
            rightTarget = spawnTargetMob(level, new Vec3(2049.8, 201.0, 2053.4), 600.0);

            resetActorOnMark(caster);
            keepAimedAtPoint(caster, new Vec3(2048.5, 202.5, 2048.05));
            boolean started = KineticThrow.Server.startCharge(caster);
            AcademyCraft.LOGGER.info("PROMO_KINETIC_THROW_START tick={} started={}", t, started);
        } else if (t == 124) {
            keepAimedAtPoint(caster, new Vec3(2048.5, 202.5, 2048.05));
            boolean released = KineticThrow.Server.releaseCharge(caster);
            AcademyCraft.LOGGER.info("PROMO_KINETIC_THROW_RELEASE tick={} released={}", t, released);
        } else if (t >= 125 && t < 190 && !kineticThrown) {
            if (t == 125) {
                // Restore the single hidden socket cell back to the matching sea-lantern centerline immediately after capture
                caster.level().setBlock(new BlockPos(2048, 200, 2048), Blocks.SEA_LANTERN.defaultBlockState(), 3);
            }
            var diagOpt = KineticThrow.Server.diagnostic(caster);
            if (diagOpt.isPresent()) {
                var diag = diagOpt.get();
                if (diag.lifted() && !diag.flying()) {
                    if (kineticLiftReadyTick < 0) {
                        kineticLiftReadyTick = t;
                        AcademyCraft.LOGGER.info("PROMO_KINETIC_THROW_LIFTED tick={} blocks={} stage={}",
                                t, diag.blockCount(), diag.stage());
                    }
                    // Aim cleanly toward the target squad & back wall while holding the suspended block mass
                    keepAimedAtPoint(caster, new Vec3(2048.3, 201.0, 2052.5));
                    if (t >= kineticLiftReadyTick + 10) {
                        boolean launched = KineticThrow.Server.throwHeld(caster);
                        AcademyCraft.LOGGER.info("PROMO_KINETIC_THROW_LAUNCH tick={} liftedAt={} blocks={} launched={}",
                                t, kineticLiftReadyTick, diag.blockCount(), launched);
                        if (launched) {
                            cue(t, "动能投掷 · 高速抛射", "Kinetic Throw — Launch");
                            kineticThrown = true;
                            kineticThrowTick = t;
                        }
                    }
                } else {
                    keepAimedAtPoint(caster, new Vec3(2048.3, 203.2, 2049.0));
                }
            }
        } else if (t >= 125 && t < 190 && kineticThrown) {
            keepAimedAtPoint(caster, new Vec3(2048.3, 201.0, 2052.5));
        } else if (t == 192) {
            cue(t, "血流逆流", "Bloodflow Reverse");
            var level = caster.level();
            for (int fx = 2046; fx <= 2051; fx++) {
                for (int fz = 2044; fz <= 2053; fz++) {
                    level.setBlock(new BlockPos(fx, 200, fz), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), 3);
                }
            }
            if (mainTarget == null || !mainTarget.isAlive()) {
                mainTarget = spawnTargetMob(level, TARGET_MAIN_POS, 600.0);
            } else {
                mainTarget.snapTo(TARGET_MAIN_POS.x, TARGET_MAIN_POS.y, TARGET_MAIN_POS.z, 180.0f, 0.0f);
            }
            caster.setDeltaMovement(Vec3.ZERO);
            caster.teleportTo(level, 2048.5, 201.02, 2049.2, Set.of(), 0.0f, 0.0f, true);
            caster.setOnGround(true);
            keepAimedAtTarget(caster, mainTarget);
            BloodflowReverse.ReverseBloodflowPacket.INSTANCE.setPacketListener(caster.connection);
            BloodflowReverse.Server.onAction(BloodflowReverse.ReverseBloodflowPacket.INSTANCE);
        }
    }

    // ==================== 04B: ACCELERATOR WINGS & ULTIMATE ====================
    private static void runAcceleratorWingsUltimate(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "等离子体生成", "Plasma Generation");
            PlasmaGeneration.Server.startCharge(caster);
        } else if (t == 28) {
            PlasmaGeneration.ReleasePacket.INSTANCE.setPacketListener(caster.connection);
            PlasmaGeneration.Server.handleRelease(PlasmaGeneration.ReleasePacket.INSTANCE);
        } else if (t == 44) {
            cue(t, "暴风之翼", "Storm Wing");
            StormWing.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            StormWing.Server.handleToggle(StormWing.TogglePacket.INSTANCE);
        } else if (t == 68) {
            StormWing.Server.forceDeactivate(caster);
            cue(t, "黑翼", "Black Wing");
            BlackWing.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            BlackWing.Server.handleToggle(BlackWing.TogglePacket.INSTANCE);
        } else if (t == 80) {
            BlackWing.Server.onLeftClickSwing(caster);
        } else if (t == 96) {
            BlackWing.Server.forceDeactivate(caster);
            cue(t, "白翼", "White Wing");
            WhiteWing.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            WhiteWing.Server.handleToggle(WhiteWing.TogglePacket.INSTANCE);
        } else if (t == 108) {
            WhiteWing.Server.onLeftClickSwing(caster);
        } else if (t == 124) {
            WhiteWing.Server.forceDeactivate(caster);
            cue(t, "铂金之翼", "Platinum Wing");
            PlatinumWing.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            PlatinumWing.Server.handleToggle(PlatinumWing.TogglePacket.INSTANCE);
        } else if (t == 134) {
            PlatinumWing.Server.onLeftClickSwing(caster);
        } else if (t == 146) {
            cue(t, "跨越深渊", "Crossing The Abyss");
            CrossingTheAbyss.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            CrossingTheAbyss.Server.handleToggle(CrossingTheAbyss.TogglePacket.INSTANCE);
            if (mainTarget != null && mainTarget.isAlive()) {
                CrossingTheAbyss.Server.trySeparate(caster, mainTarget, 1.0f);
            }
        }
    }

    // ==================== 05A: AEROMANIP FLOW ====================
    private static void runAeromanipFlow(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "气流喷射", "Airflow Jet");
            AirflowJet.StartPacket.INSTANCE.setPacketListener(caster.connection);
            AirflowJet.Server.handleStart(AirflowJet.StartPacket.INSTANCE);
        } else if (t == 22) {
            AirflowJet.StopPacket.INSTANCE.setPacketListener(caster.connection);
            AirflowJet.Server.handleStop(AirflowJet.StopPacket.INSTANCE);
            cue(t, "层流缓冲", "Laminar Buffer");
            LaminarBuffer.StartPacket.INSTANCE.setPacketListener(caster.connection);
            LaminarBuffer.Server.handleStart(LaminarBuffer.StartPacket.INSTANCE);
            LaminarBuffer.Server.tryPlacePlatform(caster, new BlockPos(2048, 202, 2048));
        } else if (t == 42) {
            LaminarBuffer.StopPacket.INSTANCE.setPacketListener(caster.connection);
            LaminarBuffer.Server.handleStop(LaminarBuffer.StopPacket.INSTANCE);
            cue(t, "呼吸气膜 · 气流感知", "Breathing Bubble & Flow Sense");
            BreathingBubble.CastPacket.INSTANCE.setPacketListener(caster.connection);
            BreathingBubble.Server.handle(BreathingBubble.CastPacket.INSTANCE);
            FlowSense.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            FlowSense.Server.handle(FlowSense.TogglePacket.INSTANCE);
        } else if (t == 60) {
            BreathingBubble.Server.stop(caster);
            FlowSense.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            FlowSense.Server.handle(FlowSense.TogglePacket.INSTANCE);
            cue(t, "气动抓取", "Pneumatic Grasp");
            PneumaticGrasp.Server.start(caster);
        } else if (t == 72) {
            var adj = new PneumaticGrasp.AdjustDistancePacket(2);
            adj.setPacketListener(caster.connection);
            PneumaticGrasp.Server.handle(adj);
        } else if (t == 82) {
            PneumaticGrasp.Server.stop(caster);
            cue(t, "大气护盾 · 湍流空化", "Atmosphere Shield & Turbulent Cavitation");
            AtmosphereShield.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            AtmosphereShield.Server.handle(AtmosphereShield.TogglePacket.INSTANCE);
            TurbulentCavitation.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            TurbulentCavitation.Server.handle(TurbulentCavitation.TogglePacket.INSTANCE);
        } else if (t == 100) {
            AtmosphereShield.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            AtmosphereShield.Server.handle(AtmosphereShield.TogglePacket.INSTANCE);
            TurbulentCavitation.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            TurbulentCavitation.Server.handle(TurbulentCavitation.TogglePacket.INSTANCE);
            cue(t, "层流风刃", "Laminar Cutter");
            LaminarCutter.Server.tryProgramCast(caster, aimDir(caster, mainTarget), 32, 1, -1);
        } else if (t == 112) {
            LaminarCutter.Server.tryProgramCast(caster, aimDir(caster, leftTarget), 32, 1, -1);
        } else if (t == 124) {
            cue(t, "排斥之风 · 顺风领域", "Rejecting Wind & Tailwind Field");
            RejectingWind.Server.tryAutomatedAttack(caster);
            TailwindField.StartPacket.INSTANCE.setPacketListener(caster.connection);
            TailwindField.Server.handleStart(TailwindField.StartPacket.INSTANCE);
        } else if (t == 144) {
            TailwindField.StopPacket.INSTANCE.setPacketListener(caster.connection);
            TailwindField.Server.handleStop(TailwindField.StopPacket.INSTANCE);
        }
    }

    // ==================== 05B: AEROMANIP ULTIMATE ====================
    private static void runAeromanipUltimate(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "高速喷口", "High-Speed Jet");
            HighSpeedJet.PlacePacket.INSTANCE.setPacketListener(caster.connection);
            HighSpeedJet.Server.handlePlace(HighSpeedJet.PlacePacket.INSTANCE);
        } else if (t == 10) {
            keepAimedAtTarget(caster, leftTarget);
            HighSpeedJet.PlacePacket.INSTANCE.setPacketListener(caster.connection);
            HighSpeedJet.Server.handlePlace(HighSpeedJet.PlacePacket.INSTANCE);
        } else if (t == 16) {
            keepAimedAtTarget(caster, mainTarget);
            var act = new HighSpeedJet.ActivatePacket(false);
            act.setPacketListener(caster.connection);
            HighSpeedJet.Server.handleActivate(act);
        } else if (t == 32) {
            cue(t, "旋涡牵引", "Vortex Pull");
            // Respawn fresh targets near center if jet pushed them far
            if (mainTarget != null) mainTarget.snapTo(TARGET_MAIN_POS.x, TARGET_MAIN_POS.y, TARGET_MAIN_POS.z, 180, 0);
            if (leftTarget != null) leftTarget.snapTo(TARGET_LEFT_POS.x, TARGET_LEFT_POS.y, TARGET_LEFT_POS.z, 180, 0);
            VortexPull.Server.pullAt(caster, TARGET_MAIN_POS.add(0, 1.0, 0), 1.0f, 32.0);
        } else if (t == 44) {
            VortexPull.Server.pullAt(caster, TARGET_MAIN_POS.add(0, 1.0, 0), 1.0f, 32.0);
        } else if (t == 56) {
            cue(t, "气流飞行", "Flight");
            Flight.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            Flight.Server.handle(Flight.TogglePacket.INSTANCE);
            caster.setNoGravity(true);
            caster.teleportTo(caster.level(), ACTOR_POS.x, ACTOR_POS.y + 0.85, ACTOR_POS.z, Set.of(), 0.0f, 5.0f, true);
        } else if (t == 72) {
            Flight.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            Flight.Server.handle(Flight.TogglePacket.INSTANCE);
            caster.setNoGravity(false);
            resetActorOnMark(caster);
            cue(t, "绝热压缩", "Adiabatic Compression");
            var center = TARGET_MAIN_POS.add(0, 1.0, 0);
            activeAdiabaticStop = AdiabaticCompression.Server.startAt(caster, center, 38, 32.0);
        } else if (t == 112) {
            if (activeAdiabaticStop != null) {
                safeRun(activeAdiabaticStop);
                activeAdiabaticStop = null;
            }
            cue(t, "真空领域", "Vacuum Domain");
            VacuumDomain.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            VacuumDomain.Server.handle(VacuumDomain.TogglePacket.INSTANCE);
        }
    }

    // ==================== 06A: MENTAL OUT REMOTE ====================
    private static void runMentalOutRemote(ServerPlayer caster, int t) {
        if (t < 70 || t >= 96) keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "心理介入", "Mental Intervention");
            var pkt = new MentalIntervention.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            MentalIntervention.Server.handle(pkt);
        } else if (t == 14) {
            keepAimedAtTarget(caster, leftTarget);
            var pkt = new MentalIntervention.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            MentalIntervention.Server.handle(pkt);
        } else if (t == 26) {
            cue(t, "目标误认", "Target Misidentification");
            keepAimedAtTarget(caster, mainTarget);
            var pkt = new TargetMisidentification.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            TargetMisidentification.Server.handle(pkt);
        } else if (t == 48) {
            cue(t, "精神呆滞", "Mental Stupor");
            var pkt = new MentalStupor.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            MentalStupor.Server.handle(pkt);
        } else if (t == 70) {
            cue(t, "指令定位", "Command Positioning");
            keepAimedAtPoint(caster, new Vec3(2048.5, 201.0, 2049.0));
            var pkt = new CommandPositioning.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            CommandPositioning.Server.handle(pkt);
        } else if (t == 96) {
            cue(t, "印象操作", "Impression Manipulation");
            keepAimedAtTarget(caster, mainTarget);
            var pkt = new ImpressionManipulation.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            ImpressionManipulation.Server.handle(pkt);
        } else if (t == 116) {
            cue(t, "痛觉遮断", "Pain Suppression");
            PainSuppression.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            PainSuppression.Server.handle(PainSuppression.TogglePacket.INSTANCE);
        }
    }

    // ==================== 06B: MENTAL OUT QUEEN ====================
    private static void runMentalOutQueen(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        if (t == 4) {
            cue(t, "精神入侵 (太阳穴聚焦)", "Mental Intrusion (Temple Focus)");
            MentalIntrusionManager.toggle(caster);
            mentalIntrusionActive = true;
        } else if (t == 42) {
            if (mentalIntrusionActive) {
                MentalIntrusionManager.toggle(caster);
                mentalIntrusionActive = false;
            }
            cue(t, "广域干涉", "Wide-Area Interference");
            List<UUID> targets = new ArrayList<>();
            if (mainTarget != null) targets.add(mainTarget.getUUID());
            if (leftTarget != null) targets.add(leftTarget.getUUID());
            if (rightTarget != null) targets.add(rightTarget.getUUID());
            var enroll = new WideAreaInterference.EnrollPacket(++mentalSequence, targets);
            enroll.setPacketListener(caster.connection);
            WideAreaInterference.Server.enroll(enroll);
        } else if (t == 54) {
            var pkt = new MentalIntervention.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            MentalIntervention.Server.handle(pkt);
        } else if (t == 72) {
            cue(t, "精神破坏 (女王星碎)", "Mind Destruction");
            var pkt = new MindDestruction.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            MindDestruction.Server.use(pkt);
        } else if (t == 104) {
            keepAimedAtTarget(caster, rightTarget);
            var pkt = new MindDestruction.UsePacket(++mentalSequence);
            pkt.setPacketListener(caster.connection);
            MindDestruction.Server.use(pkt);
        }
    }

    // ==================== 07A: DARK MATTER CRAFT ====================
    private static void runDarkmatterCraft(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        var sys = AbilitySystemServer.getSystem(caster);
        sys.getDarkmatterResourceManager().debugSetPools(caster, 100, 100, 100, 100);
        if (t == 4) {
            cue(t, "未元物质生成", "Dark Matter Generation");
            DarkmatterGeneration.Server.beginGeneration(caster, DarkmatterGeneration.Mode.CREATE);
        } else if (t == 24) {
            DarkmatterGeneration.Server.endGeneration(caster, DarkmatterGeneration.Mode.CREATE);
            cue(t, "未元物质塑形 · 相位调谐", "Shaping & Phase Tuning");
            var shapePkt = DarkmatterShaping.CastPacket.shape(DarkmatterShape.SWORD, 60, Map.of());
            shapePkt.setPacketListener(caster.connection);
            DarkmatterShaping.Server.handle(shapePkt);
            DarkmatterPhaseTuning.Server.beginTuning(caster, DarkmatterPhaseTuning.Direction.ALPHA);
        } else if (t == 44) {
            DarkmatterPhaseTuning.Server.endTuning(caster, DarkmatterPhaseTuning.Direction.ALPHA);
            cue(t, "未元物质拆解", "Dark Matter Disassemble");
            if (mainTarget != null) {
                DarkmatterDisassemble.Server.tryAutomatedAttack(caster, mainTarget);
            }
        } else if (t == 56) {
            if (rightTarget != null) {
                DarkmatterDisassemble.Server.tryAutomatedAttack(caster, rightTarget);
            }
        } else if (t == 70) {
            cue(t, "未元辐射", "Dark Matter Radiation");
            activeRadiationStop = DarkmatterRadiation.Server.startDirected(caster, aimDir(caster, mainTarget), 32);
        } else if (t == 104) {
            if (activeRadiationStop != null) {
                safeRun(activeRadiationStop);
                activeRadiationStop = null;
            }
            cue(t, "未元造物", "Dark Matter Creation");
            DarkmatterCreation.Server.tryProgramCreate(caster, ACTOR_POS.add(0, 0.5, 2.2), 16.0, 0.0f);
        } else if (t == 130) {
            cue(t, "未元修复", "Dark Matter Repair");
            DarkmatterRepair.Server.toggle(caster);
            DarkmatterRepair.Server.tryPulse(caster);
        }
    }

    // ==================== 07B: DARK MATTER WINGS & CUT ====================
    private static void runDarkmatterWingsCut(ServerPlayer caster, int t) {
        keepAimedAtTarget(caster, mainTarget);
        AbilitySystemServer.getSystem(caster).getDarkmatterResourceManager()
                .debugSetPools(caster, 100, 100, 100, 100);
        if (t == 4) {
            cue(t, "未元物质六翼", "Dark Matter Six Wings");
            DarkmatterSixWings.TogglePacket.INSTANCE.setPacketListener(caster.connection);
            DarkmatterSixWings.Server.handle(DarkmatterSixWings.TogglePacket.INSTANCE);
        } else if (t == 26 || t == 52 || t == 78) {
            if (t == 26) cue(t, "未元物质切割 (单手随机平面+六翼同手回斩)", "Dark Matter Cut (Single-Hand Sync)");
            var origin = caster.position().add(0, caster.getBbHeight() * 0.5, 0);
            var dir = (mainTarget != null && mainTarget.isAlive()
                    ? mainTarget.getBoundingBox().getCenter().subtract(origin)
                    : new Vec3(0, 0, 1)).normalize();
            DarkmatterCut.Server.tryCast(caster, dir);
        }
    }

    // ==================== 08: FIRST-PERSON MISAKA RAILGUN ====================
    private static void runFpMisakaRailgun(ServerPlayer caster, int t) {
        if (t == 6) {
            cue(t, "第一人称超电磁炮 (蓄力)", "FP Railgun Charge");
            Railgun.StartPacket.INSTANCE.setPacketListener(caster.connection);
            Railgun.Server.onStartCharge(Railgun.StartPacket.INSTANCE);
        } else if (t == 26) {
            cue(t, "第一人称超电磁炮 (发射)", "FP Railgun Release");
            Railgun.EndPacket.INSTANCE.setPacketListener(caster.connection);
            Railgun.Server.onEndCharge(Railgun.EndPacket.INSTANCE);
        }
    }

    // ==================== 09: FIRST-PERSON KAKINE DARKMATTER CUT ====================
    private static void runFpKakineCut(ServerPlayer caster, int t) {
        AbilitySystemServer.getSystem(caster).getDarkmatterResourceManager()
                .debugSetPools(caster, 100, 100, 100, 100);
        if (t == 10) {
            cue(t, "第一人称单手平面切割 #1", "FP Plane-Synced Slash #1");
            DarkmatterCut.Server.tryCast(caster, caster.getLookAngle().normalize());
        } else if (t == 28) {
            cue(t, "第一人称单手平面切割 #2", "FP Plane-Synced Slash #2");
            DarkmatterCut.Server.tryCast(caster, caster.getLookAngle().normalize());
        } else if (t == 46) {
            cue(t, "第一人称单手平面切割 #3", "FP Plane-Synced Slash #3");
            DarkmatterCut.Server.tryCast(caster, caster.getLookAngle().normalize());
        }
    }

    private static void pointCamera(ServerPlayer player, Vec3 position, Vec3 lookAt) {
        var delta = lookAt.subtract(position.add(0, player.getEyeHeight(), 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        player.connection.teleport(position.x, position.y, position.z, yaw, pitch);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static void captureFrame(Minecraft mc, String sceneFolder, int frameIndex) throws IOException {
        if (IN_FLIGHT_WRITES.get() >= MAX_IN_FLIGHT_WRITES) {
            return;
        }
        var dir = Objects.requireNonNull(outputRoot).resolve("frames").resolve(sceneFolder);
        Files.createDirectories(dir);
        var path = dir.resolve(String.format(Locale.ROOT, "frame_%04d.png", frameIndex));
        IN_FLIGHT_WRITES.incrementAndGet();
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
            var exec = ioExecutor;
            if (exec == null || exec.isShutdown()) {
                image.close();
                IN_FLIGHT_WRITES.decrementAndGet();
                return;
            }
            exec.submit(() -> {
                try (image) {
                    image.writeToFile(path);
                } catch (Throwable e) {
                    failure = "Frame write failed for " + path + ": " + e;
                    AcademyCraft.LOGGER.error("Promo frame write error", e);
                } finally {
                    IN_FLIGHT_WRITES.decrementAndGet();
                }
            });
        });
    }

    private static void server(Consumer<ServerPlayer> action) {
        var mc = Minecraft.getInstance();
        var server = Objects.requireNonNull(mc.getSingleplayerServer());
        var playerId = Objects.requireNonNull(mc.player).getUUID();
        server.execute(() -> {
            try {
                action.accept(Objects.requireNonNull(server.getPlayerList().getPlayer(playerId)));
            } catch (Throwable e) {
                failure = e.toString();
                AcademyCraft.LOGGER.error("Promo showcase server task failed", e);
            }
        });
    }

    private static void shutdownExecutor() {
        var exec = ioExecutor;
        if (exec != null) {
            exec.shutdown();
            try {
                exec.awaitTermination(45, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ioExecutor = null;
        }
    }

    private static void next(Phase nextPhase) {
        phase = nextPhase;
        phaseTicks = 0;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private enum Phase {
        STARTUP,
        INIT_STAGE,
        SCENE_SETTLE,
        SCENE_RECORD,
        SCENE_FLUSH,
        FINISH
    }

    private record SceneSpec(
            int sceneId,
            String folder,
            String skinKey,
            boolean firstPerson,
            boolean wideCamera,
            int durationTicks
    ) {
    }
}
