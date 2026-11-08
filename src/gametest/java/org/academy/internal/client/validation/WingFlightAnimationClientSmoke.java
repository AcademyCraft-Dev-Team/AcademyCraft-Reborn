package org.academy.internal.client.validation;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.common.ability.Skill;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Files;

import static org.lwjgl.glfw.GLFW.*;

/** Opt-in real player + armor rendering; only runs against a copied isolated world. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class WingFlightAnimationClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.wingAnimationSmoke");
    private static final String[] WINGS = {"black", "white", "platinum"};
    private static final String RUN = Long.toString(ProcessHandle.current().pid());
    private static boolean opened, configured, captureRequested, finished;
    private static volatile boolean saved, serverReady;
    private static volatile Throwable failure;
    private static int startupTicks, ticks, scene, sceneTicks, visibleFrames;
    private static boolean sideView;
    private static Husk cameraObserver;

    private WingFlightAnimationClientSmoke() {}

    private static Skill skill() {
        return switch (scene / 2) {
            case 0 -> Skills.BLACK_WING.get();
            case 1 -> Skills.WHITE_WING.get();
            default -> Skills.PLATINUM_WING.get();
        };
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        try {
            require(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .startsWith("wing-animation-client-smoke"), "Isolated wing-animation-client-smoke directory required");
            if (failure != null) throw new IllegalStateException("Wing-animation worker failed", failure);
            if (client.level == null) { openWorld(client); return; }
            if (client.player == null || client.getSingleplayerServer() == null || client.gui.overlay() != null) return;
            require(++ticks < 1800, "Wing-animation smoke timed out at scene " + scene);
            if (!configured) {
                configured = true;
                client.options.pauseOnLostFocus = false;
                client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                client.options.fov().set(70);
                client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                if (client.gui.screen() != null) client.gui.setScreen(null);
                prepare(client);
            }
            if (saved) {
                saved = false;
                captureRequested = false;
                visibleFrames = 0;
                if (!sideView) {
                    sideView = true;
                    cameraObserver = new Husk(EntityTypes.HUSK, client.level);
                    updateObserver(client);
                    client.options.setCameraType(CameraType.FIRST_PERSON);
                    client.setCameraEntity(cameraObserver);
                    return;
                }
                sideView = false;
                cameraObserver = null;
                client.setCameraEntity(client.player);
                client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                sceneTicks = 0;
                key(GLFW_KEY_W, false);
                key(GLFW_KEY_SPACE, false);
                if (++scene == 6) {
                    AcademyCraft.LOGGER.info("WING_ANIMATION_CLIENT_SMOKE_PASSED scenes=6 views=12 armor=netherite screenshots=wing-animation-{}-*.png", RUN);
                    finished = true;
                    client.stop();
                    return;
                }
                if (scene % 2 == 0) prepare(client);
            }
            if (!serverReady || !active(client)) return;
            key(GLFW_KEY_W, scene % 2 == 0);
            key(GLFW_KEY_SPACE, scene % 2 == 1);
            sceneTicks++;
        } catch (Throwable error) { fail(client, error); }
    }

    @SubscribeEvent
    public static void beforeRender(RenderFrameEvent.Pre event) {
        if (ENABLED && !finished && sideView && cameraObserver != null) updateObserver(Minecraft.getInstance());
    }

    private static void updateObserver(Minecraft client) {
        if (client.player == null || cameraObserver == null) return;
        // A camera-only client entity is never added to the world or sent to the server.
        var position = client.player.position().add(9, 2, -4);
        cameraObserver.setPos(position);
        // EntityRenderer uses xOld/yOld/zOld while Camera uses xo/yo/zo. Keep the
        // observer on the player's same interpolated frame, even at boost speed.
        cameraObserver.xo = cameraObserver.xOld = client.player.xOld + 9;
        cameraObserver.yo = cameraObserver.yOld = client.player.yOld + 2;
        cameraObserver.zo = cameraObserver.zOld = client.player.zOld - 4;
        var look = client.player.position().add(0, 1.0, 0).subtract(cameraObserver.getEyePosition());
        float yaw = (float) -Math.toDegrees(Math.atan2(look.x, look.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
        cameraObserver.setYRot(yaw);
        cameraObserver.setYHeadRot(yaw);
        cameraObserver.yHeadRotO = yaw;
        cameraObserver.setXRot(pitch);
        cameraObserver.yRotO = yaw;
        cameraObserver.xRotO = pitch;
    }

    private static boolean active(Minecraft client) {
        return switch (scene / 2) {
            case 0 -> client.player.getData(AttachmentTypes.ACTIVATED_BLACK_WING.get());
            case 1 -> client.player.getData(AttachmentTypes.ACTIVATED_WHITE_WING.get());
            default -> client.player.getData(AttachmentTypes.ACTIVATED_PLATINUM_WING.get());
        };
    }

    private static void prepare(Minecraft client) {
        serverReady = false;
        var id = client.player.getUUID();
        var selected = skill();
        // The hidden platinum skill is enabled only inside this isolated test JVM.
        try {
            var hidden = Skill.class.getDeclaredField("hidden");
            hidden.setAccessible(true);
            hidden.setBoolean(selected, false);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        client.getSingleplayerServer().execute(() -> {
            try {
                var player = client.getSingleplayerServer().getPlayerList().getPlayer(id);
                require(player != null, "Missing server player");
                StormWing.Server.forceDeactivate(player);
                BlackWing.Server.forceDeactivate(player);
                WhiteWing.Server.forceDeactivate(player);
                PlatinumWing.Server.forceDeactivate(player);
                CrossingTheAbyss.Server.forceDeactivate(player);
                var system = AbilitySystemServer.getSystem(player);
                system.setPlayerAbilityCategory(id, AbilityCategories.ACCELERATOR.get());
                system.setPlayerLevel(id, 5);
                system.addPlayerSkill(player, selected.getKeyString());
                var data = system.getPlayerData(id);
                data.setAcademyMaxCp(1_000_000);
                data.getCpData().setMaxCP(1_000_000);
                data.getCpData().setAvailableCP(1_000_000);
                player.setGameMode(GameType.SURVIVAL);
                player.setInvulnerable(true);
                player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
                player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
                player.connection.teleport(0, 180, 175, 0, 0);
                player.setDeltaMovement(Vec3.ZERO);
                selected.toggle(player);
                require(selected.isEnabled(player), "Wing activation rejected: " + selected.getKeyString());
                player.level().getServer().setWeatherParameters(6000, 0, false, false);
                player.level().dimensionType().defaultClock().ifPresent(clock ->
                        player.level().getServer().clockManager().setTotalTicks(clock, 6000));
                serverReady = true;
            } catch (Throwable error) { failure = error; }
        });
    }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || finished || captureRequested || !serverReady || sceneTicks < 65) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.gui.screen() != null || client.gui.overlay() != null) return;
        try {
            if (sideView) {
                var partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
                var player = client.player;
                var renderedPlayer = new Vec3(
                        net.minecraft.util.Mth.lerp(partial, player.xOld, player.getX()),
                        net.minecraft.util.Mth.lerp(partial, player.yOld, player.getY()) + 1.0,
                        net.minecraft.util.Mth.lerp(partial, player.zOld, player.getZ()));
                var camera = client.gameRenderer.mainCamera();
                var towardPlayer = renderedPlayer.subtract(camera.position()).normalize();
                require(new Vec3(camera.forwardVector()).dot(towardPlayer) > .985,
                        "Rendered side camera is not centered on the animated player");
            }
            var pose = HumanoidSurfacePose.get(client.player.getId());
            if (pose == null) return;
            var bodyRotation = pose[HumanoidSurfacePose.BODY]
                    .getUnnormalizedRotation(new Quaternionf()).getEulerAnglesZYX(new Vector3f());
            var expected = Math.toRadians(scene % 2 == 0 ? 20.0 : 72.5);
            require(Math.abs(bodyRotation.x - expected) < 0.01,
                    "Actual rendered torso differs from Gecko clip: " + bodyRotation + " expected=" + expected);
            require(!client.player.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                    && !client.player.getItemBySlot(EquipmentSlot.LEGS).isEmpty(), "Armor was not synchronized");
            if (++visibleFrames < 4) return;
            captureRequested = true;
            var name = "wing-animation-" + RUN + "-" + WINGS[scene / 2]
                    + (scene % 2 == 0 ? "-slow" : "-fast") + (sideView ? "-side.png" : ".png");
            var path = client.gameDirectory.toPath().resolve("screenshots").resolve(name);
            Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, message -> {
                try {
                    require(Files.isRegularFile(path) && Files.size(path) > 0, "Screenshot failed " + message.getString());
                    AcademyCraft.LOGGER.info("WING_ANIMATION_CLIENT_CAPTURE scene={} side={} body_rotation={} path={}",
                            scene, sideView, bodyRotation, path.toAbsolutePath());
                    saved = true;
                } catch (Throwable error) { failure = error; }
            });
        } catch (Throwable error) { fail(client, error); }
    }

    private static void openWorld(Minecraft client) {
        require(++startupTicks < 1600, "Wing-animation smoke never entered its copied world");
        if (client.gui.screen() instanceof net.minecraft.client.gui.screens.BackupConfirmScreen screen) {
            var label = net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString();
            for (var child : screen.children()) if (child instanceof net.minecraft.client.gui.components.Button button
                    && button.getMessage().getString().equals(label)) {
                button.onPress(new net.minecraft.client.input.InputWithModifiers() {
                    @Override public int input() { return 257; }
                    @Override public int modifiers() { return 0; }
                });
                return;
            }
        }
        if (!opened && client.isGameLoadFinished() && client.gui.overlay() == null
                && client.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen) {
            require(Files.isRegularFile(client.gameDirectory.toPath().resolve("saves/New World/level.dat")),
                    "Copied New World is required");
            opened = true;
            client.createWorldOpenFlows().openWorld("New World", client::stop);
        }
    }

    private static void key(int key, boolean pressed) {
        InputSystem.handleKey(pressed ? GLFW_PRESS : GLFW_RELEASE,
                new KeyEvent(key, 0, 0), new CallbackInfo("wingAnimationSmoke", true));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void fail(Minecraft client, Throwable error) {
        AcademyCraft.LOGGER.error("WING_ANIMATION_CLIENT_SMOKE_FAILED", error);
        finished = true;
        client.stop();
    }
}
