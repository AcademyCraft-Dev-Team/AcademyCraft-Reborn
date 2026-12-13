package org.academy.internal.client.validation;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.input.InputSystem;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.PrecisionMentalSettlementSmoke;
import org.academy.internal.common.ability.teleport.TeleportRegressionSmoke;
import org.academy.internal.common.ability.teleport.area.AreaTeleportState;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportSelect;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportStart;
import org.academy.internal.common.world.level.block.MultiBlock;
import org.academy.internal.common.world.level.block.entity.AbilityDeveloperBlockEntity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Files;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Integrated-server regressions with the real area selection sync and world overlay. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TeleportRegressionClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.teleportRegressionSmoke");
    private static final BlockPos WALL = new BlockPos(1, 100, 5);
    private static final BlockPos FIRST = new BlockPos(5, 100, -10);
    private static final BlockPos SECOND = FIRST.east(5);
    private static final CompletableFuture<Void> SCREENSHOT = new CompletableFuture<>();
    private enum Phase { TITLE, JOIN, PREVIEW, CAPTURE, CHECKS, WAITING, DONE }
    private static Phase phase = Phase.TITLE;
    private static CompletableFuture<Void> pending;
    private static int ticks, stableTicks;

    private TeleportRegressionClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || phase == Phase.DONE) return;
        var client = Minecraft.getInstance();
        try {
            if (++ticks > (phase == Phase.WAITING ? 1200 : 3600)) {
                throw new IllegalStateException("Timeout in " + phase + " screen=" + client.gui.screen());
            }
            if (phase == Phase.TITLE) {
                if (!client.isGameLoadFinished() || client.gui.overlay() != null
                        || !(client.gui.screen() instanceof TitleScreen title)) return;
                var directory = client.gameDirectory.toPath().toRealPath();
                if (!directory.getFileName().toString().startsWith("teleport-regression-")
                        || Files.exists(directory.resolve("saves/selection"))) {
                    throw new IllegalStateException("Expected an isolated game directory without a saved selection world");
                }
                phase = Phase.JOIN;
                client.options.pauseOnLostFocus = false;
                client.createWorldOpenFlows().createFreshLevel("selection",
                        new LevelSettings("Teleport regression", GameType.CREATIVE,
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
            if (phase == Phase.WAITING) {
                checkClientRoots(client, true);
                AcademyCraft.LOGGER.info("TELEPORT_REGRESSION_CLIENT_SYNC_PASSED");
                finish(client, null);
                return;
            }
            var server = client.getSingleplayerServer();
            if (client.player == null || client.level == null || server == null) return;
            var id = client.player.getUUID();
            if (phase == Phase.JOIN) {
                if (client.gui.screen() instanceof LevelLoadingScreen || ++stableTicks < 40) return;
                client.gui.setScreen(null);
                checkChunkLeapNode();
                client.getTutorial().setStep(TutorialSteps.NONE);
                client.options.setCameraType(CameraType.FIRST_PERSON);
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                pending = server.submit(() -> prepare(Objects.requireNonNull(server.getPlayerList().getPlayer(id))));
                stableTicks = 0;
                phase = Phase.PREVIEW;
            } else if (phase == Phase.PREVIEW) {
                client.gui.toastManager().clear();
                client.player.setYRot(0);
                client.player.setXRot(0);
                if (!client.level.getBlockState(WALL).is(Blocks.CONCRETE.pick(DyeColor.LIGHT_GRAY)) || ++stableTicks < 60) return;
                checkClientRoots(client, false);
                phase = Phase.CAPTURE;
            } else if (phase == Phase.CHECKS) {
                pending = server.submit(() -> {
                    var player = Objects.requireNonNull(server.getPlayerList().getPlayer(id));
                    AreaTeleportState.clear(id);
                    AreaTeleportSelect.Server.sync(player);
                    var dimension = player.level().dimension();
                    if (!AreaTeleportStart.Server.move(player.level(), player,
                            new AreaTeleportState.Region(dimension, FIRST, FIRST.offset(0, 2, 3)),
                            new AreaTeleportState.Region(dimension, SECOND, SECOND.offset(0, 2, 3)),
                            AreaTeleportState.Transform.IDENTITY, true, false)) {
                        throw new AssertionError("Identical-state developer swap failed");
                    }
                    return TeleportRegressionSmoke.verify(player);
                }).thenCompose(future -> future);
                ticks = 0;
                phase = Phase.WAITING;
            }
        } catch (Throwable failure) {
            finish(client, failure);
        }
    }

    private static void checkChunkLeapNode() {
        var category = AbilityCategories.TELEPORT.get();
        var before = AbilitySystemClient.getCategorySkillInfos(category);
        var key = new KeyEvent(InputConstants.KEY_C, 0, InputConstants.MOD_ALT);
        InputSystem.handleKey(InputConstants.PRESS, key, new CallbackInfo("chunkLeapPress", true));
        InputSystem.handleKey(InputConstants.RELEASE, key, new CallbackInfo("chunkLeapRelease", true));
        var after = AbilitySystemClient.getCategorySkillInfos(category);
        if (before.stream().filter(info -> info.skill() == Skills.CHUNK_LEAP.get()).count() != 1
                || !after.equals(before)) {
            throw new AssertionError("First map shortcut changed the developer skill tree");
        }
    }

    private static void prepare(ServerPlayer player) {
        PrecisionMentalSettlementSmoke.verify(player);
        AcademyCraft.LOGGER.info("TELEPORT_REGRESSION_MENTAL_PASSED");
        var level = player.level();
        var id = player.getUUID();
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(id, AbilityCategories.TELEPORT.get());
        system.setPlayerLevel(id, 5);
        for (var pos : BlockPos.betweenClosed(-12, 99, -1, 12, 99, 13)) {
            level.setBlockAndUpdate(pos, Blocks.POLISHED_ANDESITE.defaultBlockState());
        }
        for (var pos : BlockPos.betweenClosed(-15, 100, 13, 15, 107, 13)) {
            level.setBlockAndUpdate(pos, Blocks.SMOOTH_STONE.defaultBlockState());
        }
        for (var pos : BlockPos.betweenClosed(WALL, WALL.offset(4, 4, 0))) {
            level.setBlockAndUpdate(pos, Blocks.CONCRETE.pick(DyeColor.LIGHT_GRAY).defaultBlockState());
        }
        var developer = org.academy.internal.common.world.level.block.Blocks.ABILITY_DEVELOPER.get();
        var state = developer.defaultBlockState().setValue(MultiBlock.TYPE, MultiBlock.MultiBlockType.MAIN)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        for (var pos : List.of(FIRST, SECOND.south())) {
            level.setBlockAndUpdate(pos, state);
            developer.setPlacedBy(level, pos, state, player, ItemStack.EMPTY);
        }
        player.connection.teleport(0.5, 100, 0.5, 0, 0);
        AreaTeleportState.setFirstCorner(id, level.dimension(), new BlockPos(-3, 100, 7));
        AreaTeleportState.complete(id, level.dimension(), new BlockPos(3, 103, 10));
        AreaTeleportSelect.Server.sync(player);
    }

    private static void checkClientRoots(Minecraft client, boolean swapped) {
        // Both of these cells stay SUBJECT and facing north. Only the block entity changes.
        for (var corner : List.of(FIRST, SECOND)) {
            var main = corner.equals(FIRST) == swapped ? corner.south() : corner;
            var pos = corner.south(2);
            if (!(client.level.getBlockEntity(pos) instanceof AbilityDeveloperBlockEntity part)
                    || !main.equals(part.mainPos) || part.getMain() == null) {
                throw new AssertionError("Client main position mismatch at " + pos + ", expected " + main);
            }
        }
    }

    @SubscribeEvent
    public static void capture(RenderFrameEvent.Post event) {
        if (!ENABLED || phase != Phase.CAPTURE) return;
        var client = Minecraft.getInstance();
        if (client.gui.overlay() != null) return;
        phase = Phase.CHECKS;
        pending = SCREENSHOT;
        Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                var output = Files.createDirectories(client.gameDirectory.toPath().resolve("screenshots"));
                image.writeToFile(output.resolve("area-teleport.png"));
                checkCorners(image);
                SCREENSHOT.complete(null);
            } catch (Throwable failure) {
                SCREENSHOT.completeExceptionally(failure);
            }
        });
    }

    private static void checkCorners(NativeImage image) {
        // Facing south: the near wall covers the left corners only. Violet over gray
        // has a blue-green difference of about 40 behind terrain and 90 in front.
        int hidden = 0, visible = 0, tooBright = 0;
        for (int y = image.getHeight() / 6; y < image.getHeight() * 5 / 6; y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int color = image.getPixel(x, y);
                int tint = ARGB.blue(color) - ARGB.green(color);
                if (ARGB.red(color) - ARGB.green(color) < 8 || tint < 23) continue;
                if (x < image.getWidth() / 2) {
                    if (tint < 65) hidden++;
                    else tooBright++;
                } else if (tint >= 65) visible++;
            }
        }
        AcademyCraft.LOGGER.info("TELEPORT_SELECTION_PIXELS hidden={} visible={} brightBehindWall={}",
                hidden, visible, tooBright);
        if (hidden < 40 || visible < 40 || tooBright >= hidden) {
            throw new AssertionError("Missing area corners or wrong terrain attenuation");
        }
    }

    private static void finish(Minecraft client, Throwable failure) {
        if (failure == null) AcademyCraft.LOGGER.info("TELEPORT_REGRESSION_SMOKE_PASSED");
        else AcademyCraft.LOGGER.error("TELEPORT_REGRESSION_SMOKE_FAILED phase=" + phase, failure);
        phase = Phase.DONE;
        client.stop();
    }
}
