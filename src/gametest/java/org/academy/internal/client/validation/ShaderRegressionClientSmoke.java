package org.academy.internal.client.validation;

import org.misaka.api.server.network.ServerReceiveContext;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.client.render.vfx.SpacialExcisionVfxClient;
import org.academy.internal.client.renderer.entity.layers.CloudroomLayer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.internal.common.ability.meltdowner.skills.lv3.Cloudroom;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Paired, fixed-camera captures for visual comparison across graphics backends and shader packs. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ShaderRegressionClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.shaderRegressionSmoke");
    private static final String RUN = System.getProperty("academy.shaderRegressionRunId");
    private static final UUID CUT = UUID.randomUUID();
    private static final DyeColor[] STRIPES = {DyeColor.WHITE, DyeColor.GRAY, DyeColor.LIGHT_BLUE, DyeColor.BLUE,
            DyeColor.WHITE, DyeColor.ORANGE, DyeColor.BLACK, DyeColor.LIGHT_GRAY, DyeColor.YELLOW, DyeColor.CYAN,
            DyeColor.LIGHT_GRAY};

    private enum Phase { TITLE, JOIN, PREPARING, SETTLING, CAPTURE, SAVING, DONE }
    private enum Wall {
        SOLID, HALF, NARROW, NONE;

        boolean covers(int x) {
            return switch (this) {
                case SOLID -> true;
                case HALF -> x >= 8;
                case NARROW -> x == 7 || x == 8;
                case NONE -> false;
            };
        }
    }

    private enum Scene {
        CLOUD_OFF_SOLID(Wall.SOLID), CLOUD_ON_SOLID(Wall.SOLID),
        CLOUD_ON_HALF(Wall.HALF), CLOUD_OFF_HALF(Wall.HALF),
        STRIPES_ONLY(Wall.NONE), SPATIAL_CUT(Wall.NONE), VFX_GRAPH(Wall.NONE),
        WINGS_CLEAR(Wall.NONE), WINGS_NARROW(Wall.NARROW), WINGS_SOLID(Wall.SOLID), WINGS_OFF_SOLID(Wall.SOLID);

        final Wall wall;

        Scene(Wall wall) { this.wall = wall; }

        boolean cloudOn() { return this == CLOUD_ON_SOLID || this == CLOUD_ON_HALF; }

        boolean stripes() { return this == STRIPES_ONLY || this == SPATIAL_CUT || this == VFX_GRAPH; }

        boolean wings() {
            return this == WINGS_CLEAR || this == WINGS_NARROW || this == WINGS_SOLID || this == WINGS_OFF_SOLID;
        }

        String filename() {
            return String.format(Locale.ROOT, "%02d-%s.png", ordinal() + 1, name().toLowerCase(Locale.ROOT).replace('_', '-'));
        }
    }

    private static Phase phase = Phase.TITLE;
    private static Scene scene = Scene.CLOUD_OFF_SOLID;
    private static int ticks, stableTicks, frames, golemId;
    private static CompletableFuture<Void> pending;
    private static ActiveEffect control;
    private static int[] reference;

    private ShaderRegressionClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!ENABLED || phase == Phase.DONE) return;
        var client = Minecraft.getInstance();
        try {
            if (++ticks > 3600) throw new IllegalStateException("Timeout in " + phase + " screen=" + client.gui.screen());
            if (phase == Phase.TITLE) {
                if (!client.isGameLoadFinished() || client.gui.overlay() != null
                        || !(client.gui.screen() instanceof TitleScreen title)) return;
                var directory = client.gameDirectory.toPath().toRealPath();
                var world = "shader-" + UUID.fromString(RUN);
                if (!directory.getFileName().toString().startsWith("shader-regression-")
                        || Files.exists(directory.resolve("saves").resolve(world))) {
                    throw new IllegalStateException("Expected an isolated shader regression directory and a new world");
                }
                AcademyCraft.LOGGER.info("SHADER_REGRESSION_START backend={} directory={}",
                        RenderSystem.getDevice().getDeviceInfo().backendName(), directory);
                phase = Phase.JOIN;
                client.options.pauseOnLostFocus = false;
                client.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings("Shader regression", GameType.CREATIVE,
                                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
                                true, WorldDataConfiguration.DEFAULT),
                        new WorldOptions(42L, false, false), WorldPresets::createTestWorldDimensions, title);
                return;
            }
            if (pending != null) {
                if (!pending.isDone()) return;
                pending.join();
                pending = null;
            }
            var server = client.getSingleplayerServer();
            if (client.player == null || client.level == null || server == null || client.gui.overlay() != null) return;
            client.gui.toastManager().clear();
            if (phase == Phase.JOIN) {
                if (client.gui.screen() instanceof LevelLoadingScreen || ++stableTicks < 40) return;
                client.gui.setScreen(null);
                client.getTutorial().setStep(TutorialSteps.NONE);
                client.options.setCameraType(CameraType.FIRST_PERSON);
                client.options.fov().set(70);
                client.options.bobView().set(false);
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.mouseHandler.releaseMouse();
            } else if (phase == Phase.SAVING) {
                if (scene == Scene.WINGS_OFF_SOLID) {
                    client.setCameraEntity(client.player);
                    finish(client, null);
                    return;
                }
                scene = Scene.values()[scene.ordinal() + 1];
            } else if (phase == Phase.PREPARING) {
                startClientEffects(client);
                phase = Phase.SETTLING;
                return;
            } else {
                client.player.setYRot(0);
                client.player.setXRot(scene.stripes() ? -10 : 0);
                if (phase == Phase.SETTLING && synchronizedScene(client)
                        && ++stableTicks >= (scene == Scene.CLOUD_OFF_SOLID || scene == Scene.WINGS_CLEAR ? 60 : 30)) {
                    phase = Phase.CAPTURE;
                }
                return;
            }
            phase = Phase.PREPARING;
            frames = stableTicks = ticks = 0;
            var id = client.player.getUUID();
            var next = scene;
            pending = server.submit(() -> prepare(Objects.requireNonNull(server.getPlayerList().getPlayer(id)), next));
        } catch (Throwable failure) {
            finish(client, failure);
        }
    }

    private static void prepare(ServerPlayer player, Scene next) {
        var level = player.level();
        if (next == Scene.CLOUD_OFF_SOLID) {
            level.getServer().setWeatherParameters(6000, 0, false, false);
            level.dimensionType().defaultClock().ifPresent(clock -> level.getServer().clockManager().setTotalTicks(clock, 6000));
            for (var pos : BlockPos.betweenClosed(-14, 99, -2, 30, 99, 18)) {
                level.setBlockAndUpdate(pos, Blocks.POLISHED_ANDESITE.defaultBlockState());
            }
            player.connection.teleport(8, 100, 1.5, 0, 0);
            learn(player, false);
            var golem = Objects.requireNonNull(EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND));
            golem.snapTo(8, 100, 11.5, 180, 0);
            golem.setYHeadRot(180);
            golem.setYBodyRot(180);
            golem.setNoAi(true);
            golem.setPersistenceRequired();
            if (!level.addFreshEntity(golem)) throw new IllegalStateException("Failed to spawn cloudroom target");
            golemId = golem.getId();
        } else if (next == Scene.CLOUD_ON_SOLID || next == Scene.CLOUD_OFF_HALF) {
            Cloudroom.Server.handleToggle(Cloudroom.TogglePacket.INSTANCE, new ServerReceiveContext(player.connection));
            if (Skills.CLOUDROOM.get().isEnabled(player) != next.cloudOn()) {
                throw new IllegalStateException("Cloudroom toggle failed");
            }
        } else if (next == Scene.STRIPES_ONLY) {
            Objects.requireNonNull(level.getEntity(golemId)).discard();
        } else if (next == Scene.WINGS_CLEAR) {
            learn(player, true);
            player.setGameMode(GameType.SURVIVAL);
            player.setInvulnerable(true);
            player.connection.teleport(8, 100, 11.5, 0, 0);
            player.setDeltaMovement(Vec3.ZERO);
            if (!DarkmatterSixWings.Server.debugSetActive(player, true)) throw new IllegalStateException("Wings activation failed");
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        } else if (next == Scene.WINGS_OFF_SOLID && !DarkmatterSixWings.Server.debugSetActive(player, false)) {
            throw new IllegalStateException("Wings deactivation failed");
        }
        // Camera z=1.5, wall z=[7,8], target z=11.5. Neither actor touches the occluder.
        for (var pos : BlockPos.betweenClosed(0, 100, 7, 15, 106, 7)) {
            var block = next.wall.covers(pos.getX()) ? Blocks.CONCRETE.pick(DyeColor.GRAY) : Blocks.AIR;
            level.setBlockAndUpdate(pos, block.defaultBlockState());
        }
        if (next == Scene.CLOUD_OFF_SOLID || next == Scene.STRIPES_ONLY || next == Scene.WINGS_CLEAR) {
            for (var pos : BlockPos.betweenClosed(-14, 100, 17, 30, 114, 17)) {
                var color = next.stripes() ? STRIPES[Math.floorMod(pos.getX(), STRIPES.length)] : DyeColor.LIGHT_GRAY;
                level.setBlockAndUpdate(pos, Blocks.CONCRETE.pick(color).defaultBlockState());
            }
        }
    }

    private static void learn(ServerPlayer player, boolean wings) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerAbilityCategory(id, wings ? AbilityCategories.DARKMATTER.get() : AbilityCategories.MELTDOWNER.get());
        system.setPlayerLevel(id, 5);
        system.setPlayerBaseMaxCP(id, 10000);
        system.setPlayerAvailableCP(id, 10000);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        var skill = wings ? Skills.DARKMATTER_SIX_WINGS.get() : Skills.CLOUDROOM.get();
        system.addPlayerSkill(player, skill.getKeyString());
    }

    private static void startClientEffects(Minecraft client) {
        if (scene == Scene.SPATIAL_CUT) {
            var level = Objects.requireNonNull(client.level);
            long now = level.getGameTime();
            SpacialExcisionVfxClient.addSegment(CUT, now, now, now + 400, level.dimension().identifier(),
                    new Vec3(0, 103.4, 11.5), new Vec3(16, 103.4, 11.5), 0, 42L);
        } else if (scene == Scene.VFX_GRAPH) {
            SpacialExcisionVfxClient.endSession(CUT);
            control = VfxGraphManager.INSTANCE.spawn(AcademyCraft.academy("vfxgraph/plasma_cannon_focus"),
                    new Vector3f(8, 103.4f, 11.5f));
        } else if (scene == Scene.WINGS_CLEAR) {
            VfxGraphManager.INSTANCE.stop(control);
            // An unregistered observer sees the real player without the third-person camera sliding past the wall.
            var observer = new Husk(EntityTypes.HUSK, Objects.requireNonNull(client.level));
            observer.snapTo(8, 100, 1.5, 0, 0);
            // LivingEntity.getViewYRot interpolates the random head yaw, not the yaw set by snapTo.
            observer.setYHeadRot(0);
            observer.yHeadRotO = 0;
            client.setCameraEntity(observer);
        }
    }

    private static boolean synchronizedScene(Minecraft client) {
        var level = Objects.requireNonNull(client.level);
        for (int x = 0; x < 16; x++) {
            var expected = scene.wall.covers(x) ? Blocks.CONCRETE.pick(DyeColor.GRAY) : Blocks.AIR;
            if (!level.getBlockState(new BlockPos(x, 101, 7)).is(expected)) return false;
        }
        if (scene.wings()) {
            var player = Objects.requireNonNull(client.player);
            return player.position().distanceToSqr(8, 100, 11.5) < .01
                    && player.getData(AttachmentTypes.DARKMATTER_SIX_WINGS.get()) == (scene != Scene.WINGS_OFF_SOLID);
        }
        if (scene.stripes()) {
            return level.getEntity(golemId) == null
                    && level.getBlockState(new BlockPos(8, 103, 17)).is(Blocks.CONCRETE.pick(STRIPES[8]));
        }
        return level.getEntity(golemId) instanceof LivingEntity target
                && target.position().distanceToSqr(8, 100, 11.5) < .01
                && AbilitySystemClient.getSkillData(Skills.CLOUDROOM.get()).isPresent()
                && CloudroomLayer.shouldReveal(target) == scene.cloudOn();
    }

    @SubscribeEvent
    public static void capture(RenderFrameEvent.Post ignored) {
        if (!ENABLED || phase != Phase.CAPTURE) return;
        var client = Minecraft.getInstance();
        if (client.gui.overlay() != null || client.gui.screen() != null || ++frames < 5) return;
        try {
            var camera = client.gameRenderer.mainCamera();
            var center = new Vec3(8, scene.stripes() ? 103.4 : 101.6, 11.5);
            var forward = new Vec3(camera.forwardVector());
            var alignment = forward.dot(center.subtract(camera.position()).normalize());
            var synced = synchronizedScene(client);
            if (camera.position().distanceToSqr(8, 101.6, 1.5) > .25 || alignment < .999 || !synced) {
                var player = Objects.requireNonNull(client.player, "Missing capture player");
                throw new IllegalStateException("Camera or scene mismatch: position=" + camera.position()
                        + " forwardVector=" + forward + " alignment=" + alignment + " target=" + center
                        + " player=" + player.position() + " synced=" + synced);
            }
            if (scene == Scene.WINGS_CLEAR
                    && HumanoidSurfacePose.get(Objects.requireNonNull(client.player).getId()) == null) {
                throw new IllegalStateException("Missing rendered player pose");
            }
            if (scene == Scene.VFX_GRAPH) {
                AcademyCraft.LOGGER.info("SHADER_REGRESSION_GRAPH visible={} stats={}",
                        control.renderVisible(), VfxGraphManager.INSTANCE.frameStatistics());
            }
            phase = Phase.SAVING;
            var saved = new CompletableFuture<Void>();
            pending = saved;
            var name = scene.filename();
            Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
                try (image) {
                    var output = Files.createDirectories(client.gameDirectory.toPath().resolve("screenshots")).resolve(name);
                    image.writeToFile(output);
                    AcademyCraft.LOGGER.info("SHADER_REGRESSION_CAPTURE {}x{} path={}", image.getWidth(), image.getHeight(), output);
                    checkPixels(image);
                    saved.complete(null);
                } catch (Throwable failure) {
                    saved.completeExceptionally(failure);
                }
            });
        } catch (Throwable failure) {
            finish(client, failure);
        }
    }

    private static void checkPixels(NativeImage image) {
        if (scene == Scene.SPATIAL_CUT && Boolean.getBoolean("academy.spatialCut.debugClassification")) return;
        // Sample the central 640x200 region on a 1280x720 grid, away from the skill notifications.
        var samples = new int[320 * 100];
        int index = 0, green = 0, bright = 0, feathers = 0, changed = 0, above = 0, below = 0;
        for (int y = 260; y < 460; y += 2) {
            for (int x = 320; x < 960; x += 2) {
                int pixel = image.getPixel(x * image.getWidth() / 1280, y * image.getHeight() / 720);
                int r = ARGB.red(pixel), g = ARGB.green(pixel), b = ARGB.blue(pixel);
                if (g > r + 22 && g > b + 6) green++;
                if (Math.abs(x - 640) > 95 && b > 115 && b > r + 15 && b > g + 4) feathers++;
                if (reference != null) {
                    int base = reference[index];
                    int delta = Math.abs(r - ARGB.red(base)) + Math.abs(g - ARGB.green(base)) + Math.abs(b - ARGB.blue(base));
                    if (delta > 90) {
                        changed++;
                        if (r > 220 && g > 220 && b > 220) bright++;
                        // Neither band intersects the cut itself: the fissure alone cannot pass.
                        if (y < 300) above++;
                        if (y >= 405 && y < 450) below++;
                    }
                }
                samples[index++] = pixel;
            }
        }
        var passed = switch (scene) {
            case CLOUD_OFF_SOLID -> green < 150;
            case CLOUD_ON_SOLID -> green > 500;
            case STRIPES_ONLY, WINGS_SOLID -> {
                reference = samples;
                yield true;
            }
            case SPATIAL_CUT -> above > 1200 && below > 1200;
            case VFX_GRAPH -> bright > 3000;
            case WINGS_CLEAR, WINGS_NARROW -> feathers > 250;
            case WINGS_OFF_SOLID -> changed < 500;
            default -> true;
        };
        if (scene == Scene.VFX_GRAPH || scene == Scene.WINGS_OFF_SOLID) reference = null;
        AcademyCraft.LOGGER.info("SHADER_REGRESSION_PIXELS scene={} green={} bright={} feathers={} changed={} above={} below={}",
                scene, green, bright, feathers, changed, above, below);
        if (!passed) throw new AssertionError("Unexpected rendered pixels in " + scene);
    }

    private static void finish(Minecraft client, @Nullable Throwable failure) {
        if (failure == null) AcademyCraft.LOGGER.info("SHADER_REGRESSION_SMOKE_PASSED run={} scenes={}", RUN, Scene.values().length);
        else AcademyCraft.LOGGER.error("SHADER_REGRESSION_SMOKE_FAILED scene={} phase={}", scene, phase, failure);
        phase = Phase.DONE;
        client.stop();
    }
}
