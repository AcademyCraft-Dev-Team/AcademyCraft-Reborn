package org.academy.validation;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.Difficulty;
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
import net.neoforged.neoforge.common.NeoForge;
import org.academy.AcademyCraft;
import org.academy.api.client.gui.text.font.FontRepository;
import org.academy.api.client.gui.widget.TextInputWidget;
import org.academy.api.client.input.MouseScrollEvent;
import org.academy.internal.client.ability.program.AbilityProgramEditorClient;
import org.academy.internal.client.ability.program.ProgramPaletteCatalog;
import org.academy.internal.client.gui.AcademyGuiFont;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.academy.validation.VectorStudyScene.require;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class VectorStudySmoke {
    private enum Step {
        TITLE, JOIN, OPEN, CREATURES, PHENOMENA, DRAFT, EFFECTS, REOPEN, BACK_TO_EFFECTS,
        LIBRARY, TOPICS, FOCUS, CLUE, SELECT, ARMED, FIRST, PARTIAL, SECOND, QUIZ,
        WRONG, SUBMIT_WRONG, RETRY, CORRECT, SUBMIT, CHARGING, EARNED, RATE, RATE_CLUE, RATE_SELECT,
        THROW, RATE_QUIZ, PEARL_FOCUS, PEARL_CLUE, PEARL_SELECT, PEARL_ARM, PEARL_THROW, PEARL_QUIZ,
        JOINT_SETUP, JOINT_REFRESH, JOINT_TOPICS, JOINT_FOCUS, JOINT_CLUE, JOINT_SELECT,
        JOINT_ARMED, JOINT_AUTO, JOINT_CONFIRM, JOINT_FIRE, JOINT_QUIZ, JOINT_MARK, JOINT_SUBMIT,
        JOINT_EARNED, TRANSLATION_FOCUS, TRANSLATION_PRESET, PROGRAM_START, PROGRAM_FINISH, RETURN_LIBRARY,
        LIBRARY_ENTITIES, ENTITY_LIBRARY, EDITOR, ACTIONS, OBSERVATIONS, INSPECTOR_ADD, INSPECTOR_EDIT,
        INSPECTOR_CHECK, KEY_SETUP, KEY_PRESS, KEY_RELEASE, KEY_VERIFY, FINISH, DONE
    }

    private static final String RUN = System.getenv("ACADEMY_VECTOR_STUDY_RUN");
    private static final String LANGUAGE = System.getProperty("academy.vectorStudyLanguage", "zh_cn");
    private static final String ADDON = "org.academy.inverse.neoforge.";
    private static final List<String> OPEN = List.of("S1", "S2", "T1");
    private static Step step = Step.TITLE;
    private static int ticks, frames;
    private static CompletableFuture<?> pending;
    private static String screenshot;
    private static CompletableFuture<Void> capture;
    private static Object view;
    private static Screen creatures, phenomena, effects;
    private static BlockPos keyTarget;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (RUN == null || !Boolean.getBoolean("academy.vectorStudySmoke") || step == Step.DONE) return;
        var mc = Minecraft.getInstance();
        try {
            require(mc.gameDirectory.toPath().toAbsolutePath().normalize().endsWith("vector-study-smoke"),
                    "Refusing to run outside the vector study validation directory");
            if (++ticks > (step == Step.TITLE || step == Step.JOIN ? 2400 : step == Step.PROGRAM_FINISH ? 800 : 400))
                throw new IllegalStateException("Timeout: screen=" + mc.gui.screen() + " view=" + view);
            if (VectorStudyScene.learned.isCompletedExceptionally()) VectorStudyScene.learned.join();
            if (VectorStudyScene.clocked.isCompletedExceptionally()) VectorStudyScene.clocked.join();
            if (VectorStudyJoint.resumed.isCompletedExceptionally()) VectorStudyJoint.resumed.join();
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
            advance(mc);
        } catch (Throwable failure) {
            AcademyCraft.LOGGER.error("VECTOR_STUDY_SMOKE_FAILED step={} view={}", step, view, failure);
            step = Step.DONE;
            screenshot = null;
            mc.stop();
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
        mc.options.guiScale().set(Integer.getInteger("academy.vectorStudyScale", 3));
        mc.resizeGui();
        mc.getTutorial().setStep(TutorialSteps.NONE);
        next(Step.JOIN);
        mc.createWorldOpenFlows().createFreshLevel("vector-study-" + RUN,
                new LevelSettings("Vector study " + RUN, GameType.CREATIVE,
                        new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
                        true, WorldDataConfiguration.DEFAULT),
                new WorldOptions(20261214L, false, false), WorldPresets::createNormalWorldDimensions, title);
    }

    private static void advance(Minecraft mc) throws ReflectiveOperationException {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (step == Step.JOIN) {
            if (mc.player.tickCount < 20 || !mc.player.isCreative()) return;
            mc.gui.setScreen(null);
            mc.mouseHandler.releaseMouse();
            pending = server.submit(() -> VectorStudyScene.prepare(server.getPlayerList().getPlayer(id)));
            next(Step.OPEN);
            return;
        }
        if (step == Step.OPEN) {
            if (ticks < 30 || mc.player.getBlockY() != 280 || !FontRepository.INSTANCE.isFontsReady()) return;
            mc.gui.hud.getChat().clearMessages(true);
            openCreatures(mc);
            photograph("00-creatures-" + LANGUAGE, Step.CREATURES);
            return;
        }
        if (step == Step.FINISH) {
            next(Step.DONE);
            AcademyCraft.LOGGER.info("VECTOR_STUDY_SMOKE_PASS {}", RUN);
            mc.stop();
            return;
        }
        switch (step) {
            case KEY_SETUP, KEY_PRESS, KEY_RELEASE, KEY_VERIFY -> {
                keypad(mc);
                return;
            }
        }
        var screen = mc.gui.screen();
        require(screen != null, "Unexpectedly closed UI");
        require(screen.getFont() == AcademyGuiFont.get(), "Wrong font on " + screen.getClass().getName());
        int w = Math.min(620, screen.width - 16), h = Math.min(368, screen.height - 16);
        int x = (screen.width - w) / 2, y = (screen.height - h) / 2;
        switch (step) {
            case CREATURES, PHENOMENA, DRAFT, EFFECTS, REOPEN, BACK_TO_EFFECTS -> {
                if (frames >= 5) navigate(screen);
                return;
            }
        }
        if (step == Step.LIBRARY || step == Step.LIBRARY_ENTITIES) {
            require(screen.getClass().getName().equals(ADDON + "InverseMethodLibraryScreen"), "Unexpected screen " + screen);
            require(screen == effects, "Lost the original effect library");
            if (frames < 5) return;
            boolean entities = step == Step.LIBRARY_ENTITIES;
            click(screen, x + w - (entities ? 90 : 190), y + 14);
            next(entities ? Step.ENTITY_LIBRARY : Step.TOPICS);
            return;
        }
        if (step == Step.ENTITY_LIBRARY) {
            require(screen.getClass().getName().equals(ADDON + "EntityBehaviorScreen"), "Unexpected screen " + screen);
            if (ticks < 12) return;
            AcademyCraft.LOGGER.info("VECTOR_STUDY_FONT library=academy phenomena=academy entities=academy");
            photograph("19-entity-library", VectorStudyPrecision.ENABLED ? Step.EDITOR : Step.FINISH);
            return;
        }
        if (step == Step.EDITOR) {
            mc.gui.setScreen(null);
            AbilityProgramEditorClient.openEditor();
            next(Step.ACTIONS);
            return;
        }
        if (step == Step.ACTIONS || step == Step.OBSERVATIONS) {
            if (frames < 8) return;
            boolean query = step == Step.OBSERVATIONS;
            openFamily(screen, query);
            photograph(query ? "21-precision-observations" : "20-precision-actions",
                    query ? Step.INSPECTOR_ADD : Step.OBSERVATIONS);
            return;
        }
        if (step == Step.INSPECTOR_ADD || step == Step.INSPECTOR_EDIT || step == Step.INSPECTOR_CHECK) {
            if (frames >= 5) inspector(screen);
            return;
        }
        require(screen.getClass().getName().equals(ADDON + "PhenomenonScreen"), "Unexpected screen " + screen);
        var field = Class.forName(ADDON + "VectorClient").getDeclaredField("view");
        field.setAccessible(true);
        view = field.get(null);
        if (view == null) return;
        var rows = (List<?>) read(view, "rows");
        var topics = new ArrayList<String>();
        for (var row : rows) topics.add(read(row, "topic").toString());
        var focus = String.valueOf(read(view, "focus"));
        var notice = String.valueOf(read(view, "notice"));
        int split = Math.clamp(w / 3, 89, 174), right = x + split + 15, span = w - split - 27;
        int center = right + span / 2, submit = y + h - 36, options = y + h - 60;
        switch (step) {
            case TOPICS -> {
                require(screen == phenomena, "Lost the original phenomena screen");
                require(topics.equals(OPEN) && focus.equals("S1"), "Incorrect starting topics: " + view);
                AcademyCraft.LOGGER.info("VECTOR_STUDY_NAVIGATION alt+u routes=6 draft=preserved");
                photograph("02-topics", Step.FOCUS);
            }
            case FOCUS -> {
                int rowHeight = Math.min(35, (h - 60) / 8);
                click(screen, x + 30, y + 32 + 2 * rowHeight + rowHeight / 2);
                next(Step.CLUE);
            }
            case CLUE -> {
                if (focus.equals("T1")) photograph("03-time-clue", Step.SELECT);
            }
            case SELECT -> {
                click(screen, center, submit);
                next(Step.ARMED);
            }
            case ARMED -> {
                if ("T1".equals(String.valueOf(read(view, "selected")))) photograph("04-selected", Step.FIRST);
            }
            case FIRST, SECOND -> {
                int delay = step == Step.FIRST ? 1 : 4;
                pending = server.submit(() -> VectorStudyScene.pulse(delay));
                next(delay == 1 ? Step.PARTIAL : Step.QUIZ);
            }
            case PARTIAL -> {
                if (read(read(view, "evidence"), "parts").equals(1)) photograph("05-first-pulse", Step.SECOND);
            }
            case QUIZ -> {
                var sample = read(view, "evidence");
                if (!read(sample, "parts").equals(7)) return;
                require(read(sample, "a").equals(2) && read(sample, "b").equals(8), "Unexpected waveform " + sample);
                photograph("06-quiz", Step.WRONG);
            }
            case WRONG -> {
                click(screen, right + span / 6, options);
                next(Step.SUBMIT_WRONG);
            }
            case SUBMIT_WRONG -> {
                if (frames < 3) return;
                click(screen, center, submit);
                next(Step.RETRY);
            }
            case RETRY -> {
                if (!notice.equals("wrong")) return;
                require(read(read(view, "focused"), "remaining").equals(-1), "Wrong answer started a charge");
                photograph("07-retry", Step.CORRECT);
            }
            case CORRECT -> {
                click(screen, center, options);
                photograph("08-answer", Step.SUBMIT);
            }
            case SUBMIT -> {
                // Same rendered revision, two requests. Only the first may start a payment.
                click(screen, center, submit);
                click(screen, center, submit);
                next(Step.CHARGING);
            }
            case CHARGING -> {
                if (notice.equals("charging")) photograph("09-charging", Step.EARNED);
            }
            case EARNED -> {
                if (!VectorStudyScene.learned.isDone() || !notice.equals("learned")) return;
                require(topics.equals(List.of("S1", "S2", "T1", "T2")) && focus.equals("T1")
                        && read(read(view, "focused"), "remaining").equals(0), "Incorrect unlock " + view);
                photograph("10-learned", Step.RATE);
            }
            case RATE -> {
                int rowHeight = Math.min(35, (h - 60) / 8);
                click(screen, x + 30, y + 32 + 3 * rowHeight + rowHeight / 2);
                next(Step.RATE_CLUE);
            }
            case RATE_CLUE -> {
                if (focus.equals("T2")) photograph("11-rate-clue", Step.RATE_SELECT);
            }
            case RATE_SELECT -> {
                click(screen, center, submit);
                next(Step.THROW);
            }
            case THROW -> {
                if (!"T2".equals(String.valueOf(read(view, "selected")))) return;
                pending = server.submit(VectorStudyScene::throwSnowball);
                next(Step.RATE_QUIZ);
            }
            case RATE_QUIZ -> {
                var sample = read(view, "evidence");
                if (!VectorStudyScene.clocked.isDone() || !read(sample, "parts").equals(7)) return;
                require(focus.equals("T2") && read(sample, "a").equals(10) && read(sample, "b").equals(20)
                        && read(sample, "c").equals(0) && ((List<?>) read(sample, "first")).size() == 21
                        && ((List<?>) read(sample, "second")).size() == 21
                        && read(read(view, "focused"), "remaining").equals(-1), "Incorrect T2 sample " + view);
                photograph("12-rate-quiz", VectorStudyJoint.ENABLED ? Step.PEARL_FOCUS : Step.FINISH);
            }
            case PEARL_FOCUS -> {
                click(screen, x + 30, y + 42);
                pending = server.submit(VectorStudyScene::equipPearl);
                next(Step.PEARL_CLUE);
            }
            case PEARL_CLUE -> {
                if (focus.equals("S1")) photograph("12a-pearl-clue", Step.PEARL_SELECT);
            }
            case PEARL_SELECT -> {
                click(screen, center, submit);
                next(Step.PEARL_ARM);
            }
            case PEARL_ARM -> {
                var selected = read(view, "selected");
                if (!"S1".equals(String.valueOf(selected))) return;
                var command = Class.forName(ADDON + "VectorPackets$Command");
                var send = field.getDeclaringClass().getDeclaredMethod("send", command, selected.getClass(), int.class);
                send.setAccessible(true);
                for (var name : List.of("ARM", "READ")) {
                    var action = command.getDeclaredField(name);
                    action.setAccessible(true);
                    send.invoke(null, action.get(null), selected, 0);
                }
                next(Step.PEARL_THROW);
            }
            case PEARL_THROW -> {
                if (!notice.equals("sample_armed")) return;
                pending = server.submit(VectorStudyScene::throwPearl);
                next(Step.PEARL_QUIZ);
            }
            case PEARL_QUIZ -> {
                if (!notice.equals("sample_ready")) return;
                require(focus.equals("S1") && read(read(view, "focused"), "remaining").equals(-1)
                        && read(read(view, "evidence"), "parts").equals(7), "Expected unanswered S1 " + view);
                photograph("12b-pearl-quiz", Step.JOINT_SETUP);
            }
            case JOINT_SETUP -> {
                var sample = read(view, "evidence");
                pending = server.submit(() -> VectorStudyJoint.prepare(server.getPlayerList().getPlayer(id), RUN, sample));
                next(Step.JOINT_REFRESH);
            }
            case JOINT_REFRESH -> {
                click(screen, x + 30, y + h - 16);
                next(Step.JOINT_TOPICS);
            }
            case JOINT_TOPICS -> {
                if (topics.size() < 8) return;
                require(topics.getLast().equals("JOINT"), "Missing final study " + topics);
                photograph("13-joint-topics", Step.JOINT_FOCUS);
            }
            case JOINT_FOCUS -> {
                int rowHeight = Math.min(35, (h - 60) / 8);
                click(screen, x + 30, y + 32 + 7 * rowHeight + rowHeight / 2);
                next(Step.JOINT_CLUE);
            }
            case JOINT_CLUE -> {
                if (!focus.equals("JOINT")) return;
                require(read(read(view, "evidence"), "parts").equals(0), "JOINT must start empty");
                photograph("14-joint-clue", Step.JOINT_SELECT);
            }
            case JOINT_SELECT -> {
                click(screen, center, submit);
                next(Step.JOINT_ARMED);
            }
            case JOINT_ARMED -> {
                if ("JOINT".equals(String.valueOf(read(view, "selected")))) photograph("15-joint-selected", Step.JOINT_AUTO);
            }
            case JOINT_AUTO -> {
                click(screen, right + 3 * span / 4, submit);
                next(Step.JOINT_CONFIRM);
            }
            case JOINT_CONFIRM -> {
                if (read(view, "automatic").equals(true)) photograph("16-joint-auto", Step.JOINT_FIRE);
            }
            case JOINT_FIRE -> {
                pending = server.submit(VectorStudyJoint::fire);
                next(Step.JOINT_QUIZ);
            }
            case JOINT_QUIZ -> {
                var sample = read(view, "evidence");
                if (!VectorStudyJoint.resumed.isDone() || !read(sample, "parts").equals(5)) return;
                require(focus.equals("JOINT") && read(read(view, "focused"), "remaining").equals(-1),
                        "Expected an unanswered joint study");
                VectorStudyJoint.verify(sample);
                photograph("17-joint-quiz", Step.JOINT_MARK);
            }
            case JOINT_MARK -> {
                var sample = read(view, "evidence");
                int last = ((List<?>) read(sample, "first")).size() - 1;
                int n = 0;
                for (var key : List.of("a", "b", "c")) {
                    int frame = (int) read(sample, key);
                    click(screen, right + Math.round((span - 62) * frame / (float) last), y + h - 81);
                    click(screen, right + (span + 4) / 3 * n++ + span / 6, options);
                }
                photograph("18-joint-markers", VectorStudyPrecision.ENABLED ? Step.JOINT_SUBMIT : Step.RETURN_LIBRARY);
            }
            case JOINT_SUBMIT -> {
                click(screen, center, submit);
                next(Step.JOINT_EARNED);
            }
            case JOINT_EARNED -> {
                if (!notice.equals("learned")) return;
                require(focus.equals("JOINT") && read(read(view, "focused"), "remaining").equals(0),
                        "Joint study not awarded " + view);
                photograph("18a-joint-earned", Step.TRANSLATION_FOCUS);
            }
            case TRANSLATION_FOCUS -> {
                click(screen, x + 30, y + 32 + Math.min(35, (h - 60) / 8) / 2);
                next(Step.TRANSLATION_PRESET);
            }
            case TRANSLATION_PRESET -> {
                if (!focus.equals("S1")) return;
                require(read(read(view, "focused"), "remaining").equals(0), "Lost S1 grant");
                photograph("18b-translation-preset-" + LANGUAGE, Step.PROGRAM_START);
            }
            case PROGRAM_START -> {
                if (!VectorStudyPrecision.checkPalette()) return;
                pending = server.submit(() -> VectorStudyPrecision.start(server.getPlayerList().getPlayer(id)));
                next(Step.PROGRAM_FINISH);
            }
            case PROGRAM_FINISH -> {
                if (!VectorStudyPrecision.done.isDone()) return;
                VectorStudyPrecision.done.join();
                next(Step.RETURN_LIBRARY);
            }
            case RETURN_LIBRARY -> {
                click(screen, x + w - 81, y + 13);
                next(Step.LIBRARY_ENTITIES);
            }
            default -> throw new IllegalStateException("Invalid step " + step);
        }
    }

    private static void openCreatures(Minecraft mc) throws ReflectiveOperationException {
        var key = mc.keyboardHandler.getClass().getDeclaredMethod("keyPress", long.class, int.class, KeyEvent.class);
        key.setAccessible(true);
        var window = mc.getWindow().handle();
        var alt = new KeyEvent(GLFW.GLFW_KEY_LEFT_ALT, 0, GLFW.GLFW_MOD_ALT);
        var u = new KeyEvent(GLFW.GLFW_KEY_U, 0, GLFW.GLFW_MOD_ALT);
        key.invoke(mc.keyboardHandler, window, InputConstants.PRESS, alt);
        key.invoke(mc.keyboardHandler, window, InputConstants.PRESS, u);
        key.invoke(mc.keyboardHandler, window, InputConstants.RELEASE, u);
        key.invoke(mc.keyboardHandler, window, InputConstants.RELEASE, new KeyEvent(GLFW.GLFW_KEY_LEFT_ALT, 0, 0));
        creatures = mc.gui.screen();
        require(creatures != null && creatures.getClass().getName().equals(ADDON + "EntityBehaviorScreen"),
                "Alt+U did not open the creature library: " + creatures);
    }

    private static void navigate(Screen screen) throws ReflectiveOperationException {
        int x = number(screen, "x"), y = number(screen, "y"), width = number(screen, "w");
        int first = x + width - 150, second = x + width - 70;
        switch (step) {
            case CREATURES -> {
                int tab = (width - 27) / 6;
                click(screen, x + 12 + 2 * (tab + 1) + tab / 2, y + 53);
                search().setValue("navigation");
                draft().setValue("return 123;");
                click(screen, first, y + 13);
                next(Step.PHENOMENA);
            }
            case PHENOMENA -> {
                require(screen.getClass().getName().equals(ADDON + "PhenomenonScreen"), "Missing phenomena route");
                phenomena = screen;
                require(screen.keyPressed(new KeyEvent(InputConstants.KEY_TAB, 0, 0))
                        && screen.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0)), "Keyboard navigation failed");
                next(Step.DRAFT);
            }
            case DRAFT, REOPEN -> {
                require(screen == creatures && search().getValue().equals("navigation")
                        && draft().getValue().equals("return 123;"), "Lost creature library edits");
                click(screen, step == Step.DRAFT ? second : first, y + 13);
                next(step == Step.DRAFT ? Step.EFFECTS : Step.BACK_TO_EFFECTS);
            }
            case EFFECTS -> {
                require(screen.getClass().getName().equals(ADDON + "InverseMethodLibraryScreen"), "Missing effects route");
                effects = screen;
                click(screen, second, y + 13);
                next(Step.REOPEN);
            }
            case BACK_TO_EFFECTS -> {
                require(screen == phenomena, "Lost the phenomena screen when reopening from creatures");
                click(screen, second, y + 13);
                photograph("01-library", Step.LIBRARY);
            }
        }
    }

    private static EditBox search() {
        return creatures.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> box.visible).findFirst().orElseThrow();
    }

    private static MultiLineEditBox draft() {
        return creatures.children().stream().filter(MultiLineEditBox.class::isInstance).map(MultiLineEditBox.class::cast)
                .filter(box -> box.visible).findFirst().orElseThrow();
    }

    // The add-on is runtime-only. Inspect the actual synchronized client snapshot, never mutate it.
    static Object read(Object record, String name) throws ReflectiveOperationException {
        var accessor = record.getClass().getDeclaredMethod(name);
        accessor.setAccessible(true);
        return accessor.invoke(record);
    }

    private static int number(Screen screen, String name) throws ReflectiveOperationException {
        var field = screen.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(screen);
    }

    @SuppressWarnings("unchecked")
    private static void openFamily(Screen screen, boolean query) throws ReflectiveOperationException {
        if ((boolean) read(screen, "showStarter")) {
            var bounds = read(screen, "starterBounds");
            click(screen, (int) read(bounds, "getX") + 14,
                    (int) read(bounds, "getY") + (int) read(bounds, "getHeight") - 15);
        }
        int y = number(screen, "canvasY");
        if (!(boolean) read(screen, "paletteVisible")) click(screen, number(screen, "leftX") + 8, y + 8);
        int x = (int) read(screen, "paletteX") + (int) read(screen, "paletteWidth") / 2;
        if (query) click(screen, x, y + (int) read(screen, "getPaletteTabOffset") + 6);
        var title = "screen.academy_inverse_reasoning.program.family." + (query ? "observations" : "actions");
        var cards = (List<ProgramPaletteCatalog.Card>) read(screen, "paletteCards");
        var family = cards.stream().filter(card -> card.titleTranslationKey().equals(title)).findFirst().orElseThrow();
        clickPaletteRow(screen, x, y, cards.indexOf(family));
        var members = (List<ProgramPaletteCatalog.Card>) read(screen, "paletteCards");
        require(family.equals(read(screen, "selectedPaletteFamily")) && members.size() == 8
                && members.stream().noneMatch(ProgramPaletteCatalog.Card::family), "Failed to open " + title);
    }

    private static void clickPaletteRow(Screen screen, int x, int y, int row) throws ReflectiveOperationException {
        int visible = Math.max(1, (number(screen, "canvasH") - 67) / 14);
        for (; row >= visible; row--) require(screen.mouseScrolled(x, y + 70, 0, -1), "Cannot scroll the palette");
        click(screen, x, y + 70 + row * 14);
    }

    @SuppressWarnings("unchecked")
    private static void inspector(Screen screen) throws ReflectiveOperationException {
        int y = number(screen, "canvasY");
        if (step == Step.INSPECTOR_ADD) {
            var cards = (List<ProgramPaletteCatalog.Card>) read(screen, "paletteCards");
            var measure = cards.stream().filter(card -> card.members().getFirst().id().getPath()
                    .equals("program/accelerator/measure/displacement_copy")).findFirst().orElseThrow();
            int x = (int) read(screen, "paletteX") + (int) read(screen, "paletteWidth") / 2;
            clickPaletteRow(screen, x, y, cards.indexOf(measure));
            if (!(boolean) read(screen, "inspectorVisible")) read(screen, "toggleRightSidebar");
            next(Step.INSPECTOR_EDIT);
            return;
        }
        var field = screen.getClass().getDeclaredField("configurationInputs");
        field.setAccessible(true);
        var inputs = (Map<String, TextInputWidget>) field.get(screen);
        var input = inputs.get("z");
        require(input != null, "Missing Z field: " + inputs.keySet());
        if (step == Step.INSPECTOR_EDIT) {
            if (!input.isVisible()) {
                require(screen.mouseScrolled((int) read(screen, "inspectorX") + 40, y + 60, 0, -1),
                        "Cannot scroll to Z");
                frames = 0;
                return;
            }
            input.setText("3");
            next(Step.INSPECTOR_CHECK);
            return;
        }
        require(input.isVisible() && Double.parseDouble(input.getText()) == 3
                && input.getAbsoluteY() + 15 <= y + number(screen, "canvasH")
                && (boolean) read(screen, "configurationInputsValid"), "Z edit lost or clipped");
        AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_INSPECTOR scroll={} z={}", number(screen, "inspectorConfigScroll"),
                input.getText());
        photograph("22-translation-inspector-" + LANGUAGE, Boolean.getBoolean("academy.vectorStudyKeys")
                ? Step.KEY_SETUP : Step.FINISH);
    }

    private static void keypad(Minecraft mc) throws ReflectiveOperationException {
        switch (step) {
            case KEY_SETUP -> {
                mc.gui.setScreen(null);
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                keyTarget = mc.player.blockPosition().south(6);
                pending = server.submit(() -> {
                    var level = server.getPlayerList().getPlayer(id).level();
                    require(level.isEmptyBlock(keyTarget) && level.isEmptyBlock(keyTarget.above(3)),
                            "Keypad test area occupied");
                    level.setBlockAndUpdate(keyTarget, Blocks.DIAMOND_BLOCK.defaultBlockState());
                });
                next(Step.KEY_PRESS);
            }
            case KEY_PRESS -> {
                if (ticks < 35 || !mc.isWindowActive() || !mc.level.getBlockState(keyTarget).is(Blocks.DIAMOND_BLOCK)) return;
                // No delay: the custom BEGIN request must not overtake this frame's vanilla rotation.
                mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(keyTarget));
                translationKey(mc, InputConstants.PRESS);
                var wheel = new MouseScrollEvent(0, 2);
                NeoForge.EVENT_BUS.post(wheel);
                require(wheel.isCanceled(), "S1 did not claim the mouse wheel");
                photograph("23-translation-aim-" + LANGUAGE, Step.KEY_RELEASE);
            }
            case KEY_RELEASE -> {
                require(mc.level.getBlockState(keyTarget).is(Blocks.DIAMOND_BLOCK), "Moved before key release");
                translationKey(mc, InputConstants.RELEASE);
                next(Step.KEY_VERIFY);
            }
            case KEY_VERIFY -> {
                if (!mc.level.isEmptyBlock(keyTarget) || !mc.level.getBlockState(keyTarget.above(3)).is(Blocks.DIAMOND_BLOCK))
                    return;
                AcademyCraft.LOGGER.info("VECTOR_STUDY_S1_KEYPAD preset=1 wheel=2 released=3");
                next(Step.FINISH);
            }
        }
    }

    private static void translationKey(Minecraft mc, int action) throws ReflectiveOperationException {
        var key = mc.keyboardHandler.getClass().getDeclaredMethod("keyPress", long.class, int.class, KeyEvent.class);
        key.setAccessible(true);
        key.invoke(mc.keyboardHandler, mc.getWindow().handle(), action, new KeyEvent(GLFW.GLFW_KEY_KP_1, 0, 0));
    }

    private static void click(Screen screen, int x, int y) {
        var mouse = new MouseButtonEvent(x, y, new MouseButtonInfo(0, 0));
        require(screen.mouseClicked(mouse, false), "Unhandled click at " + x + "," + y);
        screen.mouseReleased(mouse);
    }

    private static void next(Step target) {
        step = target;
        ticks = frames = 0;
    }

    private static void photograph(String name, Step target) {
        screenshot = name + ".png";
        capture = new CompletableFuture<>();
        pending = capture;
        next(target);
    }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (RUN == null || step == Step.DONE || ++frames < 5 || screenshot == null) return;
        var mc = Minecraft.getInstance();
        var file = screenshot;
        var result = capture;
        screenshot = null;
        try {
            Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
                if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")
                        && Files.isRegularFile(mc.gameDirectory.toPath().resolve("screenshots").resolve(file))) {
                    AcademyCraft.LOGGER.info("VECTOR_STUDY_CAPTURE {}", file);
                    result.complete(null);
                } else result.completeExceptionally(new IllegalStateException("Cannot save " + file + ": " + message));
            });
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
        }
    }
}
