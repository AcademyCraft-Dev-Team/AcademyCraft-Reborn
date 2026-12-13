package org.academy.validation;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;

import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class DiningClientSmoke {
    private enum Step {
        TITLE, JOIN, PREPARE, VIEW, NEXT_VIEW, TABLE, TAKE, VERIFY_EMPTY, EMPTY_MENU, CLOSE_EMPTY,
        EMPTY_PLATE, REOPEN, REFILL, VERIFY_FULL, CLOSE_FULL, FULL_PLATE, FILL, OPEN_CAPACITY, CAPACITY,
        CREATIVE, SHOW_RECIPE, RECIPE, RETURN, DONE
    }

    private static final String RUN = System.getenv("ACADEMY_DINING_RUN");
    private static final String LANGUAGE = System.getProperty("academy.diningLanguage", "zh_cn");
    private record Recipe(String item, String screenshot) {}
    private static final List<Recipe> RECIPES = List.of(
            new Recipe(DiningScene.KEY, "09-phase-key-recipe"),
            new Recipe(DiningScene.PRISM, "10-prism-recipe"),
            new Recipe(DiningScene.TABLE, "11-dining-table-recipe"));
    private static Step step = Step.TITLE;
    private static int ticks, viewIndex, recipeIndex, settleFrames;
    private static BlockPos origin;
    private static CompletableFuture<?> pending;
    private static CompletableFuture<BlockPos> setup;
    private static String screenshot;
    private static CompletableFuture<Void> capture;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (RUN == null || !Boolean.getBoolean("academy.diningSmoke") || step == Step.DONE) return;
        var mc = Minecraft.getInstance();
        try {
            if (!mc.gameDirectory.toPath().toAbsolutePath().normalize().endsWith("dining-smoke")) {
                throw new IllegalStateException("Refusing to run outside the dining validation directory");
            }
            if (++ticks > (step == Step.TITLE || step == Step.JOIN ? 2400 : 400)) {
                throw new IllegalStateException("Timed out at " + step + " screen=" + mc.gui.screen());
            }
            if (pending != null) {
                if (!pending.isDone()) return;
                pending.join();
                pending = null;
            }
            if (step == Step.TITLE) {
                start(mc);
                return;
            }
            if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null
                    || mc.gui.overlay() != null || mc.gui.screen() instanceof LevelLoadingScreen) return;
            mc.gui.toastManager().clear();
            if (step == Step.VIEW || step == Step.NEXT_VIEW) currentView().aim(mc);
            advance(mc);
        } catch (Throwable failure) {
            fail(mc, failure);
        }
    }

    private static void start(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        if (mc.gui.screen() instanceof AccessibilityOnboardingScreen onboarding) onboarding.onClose();
        if (!mc.isGameLoadFinished() || mc.gui.overlay() != null || !(mc.gui.screen() instanceof TitleScreen title)) return;
        if (!mc.getLanguageManager().getSelected().equals(LANGUAGE)) {
            mc.getLanguageManager().setSelected(LANGUAGE);
            mc.options.languageCode = LANGUAGE;
            pending = mc.reloadResourcePacks();
            return;
        }
        mc.options.renderDistance().set(6);
        mc.options.guiScale().set(Integer.getInteger("academy.diningScale", 3));
        mc.resizeGui();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.options.bobView().set(false);
        mc.options.fov().set(44);
        mc.getTutorial().setStep(TutorialSteps.NONE);
        next(Step.JOIN);
        mc.createWorldOpenFlows().createFreshLevel("dining-" + RUN,
                new LevelSettings("Dining validation " + RUN, GameType.CREATIVE,
                        new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
                        true, WorldDataConfiguration.DEFAULT),
                new WorldOptions(20261213L, false, false), WorldPresets::createNormalWorldDimensions, title);
    }

    private static void advance(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        switch (step) {
            case JOIN -> {
                if (!mc.player.isCreative() || mc.player.tickCount < 15) return;
                mc.gui.setScreen(null);
                mc.mouseHandler.releaseMouse();
                mc.gui.hud.getChat().clearMessages(true);
                setup = server.submit(() -> DiningScene.prepare(server.getPlayerList().getPlayer(id)));
                pending = setup;
                next(Step.PREPARE);
            }
            case PREPARE -> {
                origin = setup.join();
                next(Step.VIEW);
            }
            case VIEW -> {
                if (ticks < (viewIndex == 0 ? 55 : 14) || mc.player.getBlockY() != origin.getY()) return;
                if (viewIndex == 0) {
                    DiningScene.checkSync(mc, origin);
                    AcademyCraft.LOGGER.info("DINING_WORLD origin={} hotbar=ok empty=false stocked=true", origin);
                }
                photograph(currentView().name, Step.NEXT_VIEW);
            }
            case NEXT_VIEW -> {
                if (currentView() == DiningScene.View.FOOD) {
                    DiningScene.useTable(mc, origin);
                    next(Step.TABLE);
                } else {
                    ++viewIndex;
                    var view = currentView();
                    pending = server.submit(() -> view.move(server.getPlayerList().getPlayer(id), origin));
                    next(Step.VIEW);
                }
            }
            case TABLE -> {
                if (ticks < 25 || mc.gui.screen() == null) return;
                var menu = mc.player.containerMenu;
                if (!mc.gui.screen().getClass().getSimpleName().equals("MisakaDiningTableScreen") || menu.slots.size() != 45) {
                    throw new IllegalStateException("Expected dining UI, got " + mc.gui.screen() + " with " + menu.slots.size() + " slots");
                }
                var stack = menu.getSlot(0).getItem();
                if (!stack.is(DiningScene.stack(DiningScene.TOWER).getItem()) || stack.getCount() != 4) {
                    throw new IllegalStateException("Dining slot not synchronized: " + stack);
                }
                AcademyCraft.LOGGER.info("DINING_MENU screen={} slot0={}", mc.gui.screen().getClass().getName(), stack);
                photograph("07-dining-menu", Step.TAKE);
            }
            case TAKE, VERIFY_EMPTY, EMPTY_MENU, CLOSE_EMPTY, EMPTY_PLATE, REOPEN,
                    REFILL, VERIFY_FULL, CLOSE_FULL, FULL_PLATE -> transfer(mc);
            case FILL -> {
                var pos = origin.east();
                pending = server.submit(() -> {
                    var level = server.getPlayerList().getPlayer(id).level();
                    var table = (Container) level.getBlockEntity(pos);
                    for (int i = 0; i < table.getContainerSize(); ++i) {
                        var tower = DiningScene.stack(DiningScene.TOWER);
                        table.setItem(i, tower.copyWithCount(tower.getMaxStackSize()));
                    }
                    table.setChanged();
                });
                next(Step.OPEN_CAPACITY);
            }
            case OPEN_CAPACITY -> {
                DiningScene.useTable(mc, origin);
                next(Step.CAPACITY);
            }
            case CAPACITY -> {
                if (ticks < 20 || mc.gui.screen() == null) return;
                var slots = mc.player.containerMenu.slots;
                if (slots.size() != 45 || slots.subList(0, 9).stream().anyMatch(slot -> !slot.hasItem()
                        || slot.getItem().getCount() != slot.getItem().getMaxStackSize())) {
                    throw new IllegalStateException("Expected nine full meal slots");
                }
                photograph("07d-capacity", Step.CREATIVE);
            }
            case CREATIVE -> {
                mc.gui.screen().onClose();
                if (mc.gui.hud.isHidden()) mc.gui.hud.toggle();
                DiningCreativeTab.open(mc);
                photograph("08-creative", Step.SHOW_RECIPE);
            }
            case SHOW_RECIPE -> {
                if (!DiningJeiProbe.ready()) return;
                DiningJeiProbe.show(DiningScene.stack(RECIPES.get(recipeIndex).item()));
                next(Step.RECIPE);
            }
            case RECIPE -> {
                if (ticks < 15) return;
                if (mc.gui.screen() == null || !mc.gui.screen().getClass().getName().startsWith("mezz.jei.")) {
                    throw new IllegalStateException("JEI did not open, screen=" + mc.gui.screen());
                }
                photograph(RECIPES.get(recipeIndex).screenshot(), Step.RETURN);
            }
            case RETURN -> {
                mc.gui.screen().onClose();
                if (++recipeIndex < RECIPES.size()) next(Step.SHOW_RECIPE);
                else {
                    next(Step.DONE);
                    AcademyCraft.LOGGER.info("DINING_SMOKE_PASS {}", RUN);
                    mc.stop();
                }
            }
            default -> throw new IllegalStateException("Unexpected dining step " + step);
        }
    }

    private static void transfer(Minecraft mc) {
        var pos = origin.east();
        switch (step) {
            case TAKE, REFILL -> {
                boolean refill = step == Step.REFILL;
                if (refill && (ticks < 8 || !DiningQuickMove.synchronizedOnClient(mc, pos, false))) return;
                DiningQuickMove.click(mc, refill);
                next(refill ? Step.VERIFY_FULL : Step.VERIFY_EMPTY);
            }
            case VERIFY_EMPTY, VERIFY_FULL -> {
                boolean full = step == Step.VERIFY_FULL;
                if (!DiningQuickMove.synchronizedOnClient(mc, pos, full)) return;
                pending = DiningQuickMove.verifyServer(mc, pos, full);
                next(full ? Step.CLOSE_FULL : Step.EMPTY_MENU);
            }
            case EMPTY_MENU -> {
                if (ticks >= 8) photograph("07a-empty-menu", Step.CLOSE_EMPTY);
            }
            case CLOSE_EMPTY, CLOSE_FULL -> {
                mc.gui.screen().onClose();
                mc.mouseHandler.releaseMouse();
                next(step == Step.CLOSE_EMPTY ? Step.EMPTY_PLATE : Step.FULL_PLATE);
            }
            case EMPTY_PLATE, FULL_PLATE -> {
                currentView().aim(mc);
                if (ticks < 15) return;
                if (step == Step.EMPTY_PLATE) photograph("07b-empty-plate", Step.REOPEN);
                else photograph("07c-restocked", Step.FILL);
            }
            case REOPEN -> {
                DiningScene.useTable(mc, origin);
                next(Step.REFILL);
            }
            default -> throw new IllegalStateException("Unexpected transfer step " + step);
        }
    }

    private static DiningScene.View currentView() {
        return DiningScene.View.values()[viewIndex];
    }

    private static void next(Step target) {
        step = target;
        ticks = 0;
    }

    private static void photograph(String name, Step target) {
        screenshot = name + ".png";
        settleFrames = 5;
        capture = new CompletableFuture<>();
        pending = capture;
        next(target);
    }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (screenshot == null || --settleFrames > 0) return;
        var mc = Minecraft.getInstance();
        var file = screenshot;
        var result = capture;
        screenshot = null;
        try {
            Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
                if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")
                        && Files.isRegularFile(mc.gameDirectory.toPath().resolve("screenshots").resolve(file))) {
                    AcademyCraft.LOGGER.info("DINING_CAPTURE {}", file);
                    result.complete(null);
                } else result.completeExceptionally(new IllegalStateException("Cannot save " + file + ": " + message));
            });
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
        }
    }

    private static void fail(Minecraft mc, Throwable failure) {
        AcademyCraft.LOGGER.error("DINING_SMOKE_FAILED step={} view={} recipe={}", step, viewIndex, recipeIndex, failure);
        step = Step.DONE;
        screenshot = null;
        mc.stop();
    }
}
