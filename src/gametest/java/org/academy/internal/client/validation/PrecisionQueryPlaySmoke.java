package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.client.ability.mentalout.ModularProgramScreen;
import org.academy.internal.client.gui.screen.DarkmatterShapingScreen;
import org.academy.internal.common.ability.program.PrecisionWorkModesSmoke;
import org.academy.internal.client.ability.program.AbilityProgramEditorClient;
import org.academy.internal.client.ability.program.ProgramPaletteCatalog;
import org.academy.internal.client.ability.program.ProgramRunStatusSelection;
import org.academy.internal.client.ability.program.ProgramTaskTemplates;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.program.AbilityProgramManager;
import org.academy.internal.common.ability.program.ProgramNetworkMetrics;
import org.academy.internal.common.ability.program.ProgramPackageNodes;
import org.academy.internal.common.ability.program.ProgramRunTrace;
import org.academy.internal.common.ability.program.PrecisionMentalSettlementSmoke;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;

import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Disposable integrated-world, real client/server subscription and editable-preview acceptance. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class PrecisionQueryPlaySmoke {
    private PrecisionQueryPlaySmoke() {}
    private static final boolean ENABLED = Boolean.getBoolean("academy.precisionQueryPlaySmoke");
    private static final boolean WORK_MODES = Boolean.getBoolean("academy.precisionWorkModesSmoke");
    private static final Identifier CATEGORY = AcademyCraft.academy("accelerator");
    private static final List<String> CHECKS = new ArrayList<>(), SCREENSHOTS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
    private static int phase, ticks, phaseTicks;
    private static boolean finished;
    private static CompletableFuture<?> pending;
    private static String language;
    private static long revision;
    private static AbilityProgram manual, template;
    private static ModularProgramScreen screen;
    private static List<ProgramRunTrace.Step> completedTrace;
    private static volatile String screenshotRequested;
    private static volatile boolean screenshotDone;
    private static volatile Throwable screenshotFailure;
    private static int screenshotFrames;
    private static java.util.function.BooleanSupplier verifyWorkModes;
    private static DarkmatterShapingScreen shapingEditor;

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null) return;
        try {
            isolated(client); check(++ticks < 2200, "query/play smoke deadline at phase " + phase);
            phaseTicks++;
            if (screenshotFailure != null) throw new IllegalStateException(screenshotFailure);
            if (WORK_MODES) {
                verifyWorkModes(client);
                return;
            }
            switch (phase) {
                case 0 -> {
                    language = client.getLanguageManager().getSelected();
                    check(Set.of("zh_cn", "en_us").contains(language), "expected externally configured zh_cn/en_us");
                    client.options.pauseOnLostFocus = false; client.gui.setScreen(null);
                    client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                    client.gui.toastManager().clear();
                    manual = manualProgram();
                    pending = server(player -> {
                        var system = AbilitySystemServer.getSystem(player);
                        PrecisionMentalSettlementSmoke.verify(player);
                        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
                        system.setPlayerLevel(player.getUUID(), 5); system.setPlayerBaseMaxCP(player.getUUID(), 100_000);
                        system.setPlayerAvailableCP(player.getUUID(), 100_000); system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
                        var skill = Skills.KINETIC_THROW.get(); system.addPlayerSkill(player, skill.getKeyString());
                        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
                        var book = ProgramBook.empty(10).replaceSlot(0, manual);
                        system.getPlayerData(player.getUUID()).setAbilityProgramBook(CATEGORY.toString(),
                                Base64.getEncoder().encodeToString(ProgramBookCodec.encode(book)));
                        return book.revision();
                    });
                    next();
                }
                case 1 -> {
                    if (!pending.isDone() || phaseTicks < 35) return;
                    revision = (long) pending.join(); ProgramNetworkMetrics.resetCapture(true);
                    ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.RequestPacket(CATEGORY)); next();
                }
                case 2 -> {
                    if (saved(client) == null || saved(client).revision() != revision) return;
                    check(saved(client).slot(0).program().equals(manual), "request lost the authored WAIT100 graph");
                    CHECKS.add("Real request synchronized the saved manual WAIT100 -> STOP program");
                    AbilityProgramEditorClient.openEditor(); next();
                }
                case 3 -> {
                    if (!(client.gui.screen() instanceof ModularProgramScreen current) || phaseTicks < 20) return;
                    screen = current;
                    openCollectionPalette();
                    requestScreenshot("worksheet-collections");
                    phase = 17;
                }
                case 17 -> {
                    if (!screenshotDone) return;
                    setPaletteSearch(language.equals("zh_cn") ? "反射" : "reflect");
                    check(paletteCards().stream().filter(card -> !card.family()).map(card -> card.members().getFirst())
                            .anyMatch(entry -> entry.categoryRestricted()
                                    && entry.id().equals(AcademyCraft.academy("program/core/query/reflected_projectiles"))),
                            "Localized search did not find the exclusive reflected projectile query");
                    requestScreenshot("worksheet-badges");
                    phase = 18;
                }
                case 18 -> {
                    if (!screenshotDone) return;
                    setPaletteSearch("");
                    openPackageLibrary(client);
                    requestScreenshot("packages-empty");
                    phase = 19;
                }
                case 19 -> {
                    if (!screenshotDone) return;
                    checkEmptyPackageLibrary(client, manual);
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0));
                    beginPackageEditor(client);
                    requestScreenshot("packages-create");
                    phase = 20;
                }
                case 20 -> {
                    if (!screenshotDone) return;
                    createPackage(client);
                    requestScreenshot("packages-call");
                    phase = 21;
                }
                case 21 -> {
                    if (!screenshotDone) return;
                    openPackageLibrary(client);
                    requestScreenshot("packages-library");
                    phase = 22;
                }
                case 22 -> {
                    if (!screenshotDone) return;
                    check(((Map<?, ?>) screenField("packages")).size() == 1, "Expected the single new package");
                    deleteLastPackage();
                    requestScreenshot("packages-after-delete");
                    phase = 23;
                }
                case 23 -> {
                    if (!screenshotDone) return;
                    var packaged = document().program();
                    checkEmptyPackageLibrary(client, packaged);
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0));
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    check(document().program().equals(packaged) && ((Map<?, ?>) screenField("packages")).size() == 1,
                            "Undo did not restore the deleted package");
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    check(document().program().equals(manual), "Undo did not restore the original graph");
                    check(((Map<?, ?>) screenField("packages")).isEmpty(), "Undo did not restore the original library");
                    CHECKS.add("Box selection, Ctrl+G, keyboard name entry and Enter created a selectable call. Ctrl+Shift+G opened the inline library and undo restored the graph and library.");
                    CHECKS.add("The empty package library rendered and ignored Enter both on first open and after deleting the final package.");
                    selectSlot(1);
                    check((boolean) call("openTaskTemplates"), "empty slot must offer editable task choices");
                    check(tasks().contains(ProgramTaskTemplates.Kind.ACCELERATOR_GUIDE_STRUCTURE), "learned template is inaccessible");
                    check(!tasks().contains(ProgramTaskTemplates.Kind.ACCELERATOR_GUIDE_OWNED_NEARBY), "retired nodes remain creatable via a task template");
                    requestScreenshot("templates"); phase = 4; phaseTicks = 0;
                }
                case 4 -> {
                    if (!screenshotDone) return;
                    var bounds = call("starterBounds"); int row = tasks().indexOf(ProgramTaskTemplates.Kind.ACCELERATOR_GUIDE_STRUCTURE);
                    check((boolean) call("handleStarterClick", new Class<?>[]{double.class, double.class},
                            rect(bounds, "x") + rect(bounds, "width") / 2.0, rect(bounds, "y") + 25 + row * 19 + 8.0),
                            "real task picker did not install the selected template");
                    template = document().program();
                    check(template.graph().nodes().stream().allMatch(node ->
                            AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(node.type()).visible()),
                            "task template inserted a hidden node");
                    check(document().validation().valid(), "selected advanced task is not an editable valid graph");
                    CHECKS.add("The task picker excluded legacy recipes and expanded a learned template into an editable graph");
                    inspectorTab(1); call("taskPreviewLines"); requestScreenshot("preview"); next();
                }
                case 5 -> {
                    if (!screenshotDone) return;
                    check(!((List<?>) call("taskPreviewLines")).isEmpty(), "The task preview is empty");
                    next();
                }
                case 6 -> {
                    if (!screenshotDone) return;
                    check(document().program().equals(template), "reading/scanning the preview changed the draft");
                    CHECKS.add("The task preview preserved the draft");
                    selectSlot(0); inspectorTab(2);
                    check(!screen.isPauseScreen(), "run monitor pauses its integrated server");
                    check(document().program().equals(manual), "run monitor must show the saved manual graph"); next();
                }
                case 7 -> {
                    var status = status();
                    if (status == null || status.phase() != ProgramRunStatus.Phase.IDLE) return;
                    check(status.target().programId().equals(manual.id()) && status.target().bookRevision() == revision,
                            "subscription addressed a draft or stale book");
                    OBSERVATIONS.put("idle", status); CHECKS.add("Run tab subscribed through real packets to the saved revision and received IDLE");
                    ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ExecutePacket(CATEGORY, 0, 1)); next();
                }
                case 8 -> {
                    var status = status(); if (status == null || status.phase() != ProgramRunStatus.Phase.WAITING) return;
                    check(status.waitKind() == ProgramRunStatus.WaitKind.WAIT && status.sourceNodeId() == 2
                                    && CommonProgramNodeIds.WAIT.equals(status.nodeType()) && status.nodeId() == 3,
                            "WAIT source must be node2 while its continuation is node3: " + status);
                    check(status.wakeAtLogicalTick() > status.logicalTick() && status.wakeAtLogicalTick() - status.logicalTick() <= 100,
                            "invalid WAIT logical time remaining");
                    OBSERVATIONS.put("waiting", status); CHECKS.add("Real WAIT status identifies its waiting source node and logical wake time");
                    requestScreenshot("wait"); next();
                }
                case 9 -> {
                    if (!screenshotDone) return;
                    var status = status(); if (status == null || status.phase() != ProgramRunStatus.Phase.COMPLETED) return;
                    check(status.terminal() && status.waitKind() == ProgramRunStatus.WaitKind.NONE && !status.rollbackIncomplete(),
                            "settled completion status was inconsistent");
                    OBSERVATIONS.put("completed", status); completedTrace = traces(client).get(0);
                    check(completedTrace != null && completedTrace.stream().anyMatch(step -> step.nodeId() == 3), "terminal execution trace did not reach STOP");
                    CHECKS.add("Natural integrated server ticks completed WAIT and the real client received settled COMPLETED");
                    requestScreenshot("completed"); next();
                }
                case 10 -> {
                    if (!screenshotDone) return;
                    OBSERVATIONS.put("open_editor_network", ProgramNetworkMetrics.snapshot());
                    client.gui.setScreen(null); next();
                }
                case 11 -> {
                    if (phaseTicks < 12) return;
                    check(field(null, AbilityProgramEditorClient.class, "activeSession") == null, "closing the editor left a live client subscription");
                    ProgramNetworkMetrics.resetCapture(true);
                    ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ExecutePacket(CATEGORY, 0, 2)); next();
                }
                case 12 -> {
                    if (phaseTicks < 140) return;
                    var trace = traces(client).get(0);
                    check(trace != null && trace != completedTrace && trace.stream().anyMatch(step -> step.nodeId() == 3),
                            "unsubscribed real execution did not still complete through the old trace path");
                    var metrics = ProgramNetworkMetrics.snapshot();
                    check(calls(metrics, "run_status", "send") == 0 && calls(metrics, "run_status", "decode") == 0,
                            "closed editor still received/sent new status packets");
                    OBSERVATIONS.put("closed_editor_network", metrics);
                    CHECKS.add("Closing unsubscribed; a second WAIT execution completed with ordinary traces and zero new status sends/decodes");
                    finish(client, null);
                }
                default -> throw new IllegalStateException("unexpected phase");
            }
        } catch (Throwable failure) { finish(client, failure); }
    }

    private static void verifyWorkModes(Minecraft client) throws Exception {
        switch (phase) {
            case 0 -> {
                language = client.getLanguageManager().getSelected();
                client.options.pauseOnLostFocus = false;
                pending = server(player -> {
                    PrecisionWorkModesSmoke.prepareShaping(player);
                    return true;
                });
                next();
            }
            case 1 -> {
                if (!pending.isDone() || phaseTicks < 20) return;
                pending.join();
                var shaping = new DarkmatterShapingScreen();
                shapingEditor = shaping;
                client.gui.setScreen(shaping);
                var select = DarkmatterShapingScreen.class.getDeclaredMethod("selectShape",
                        org.academy.api.common.ability.darkmatter.DarkmatterShape.class);
                select.setAccessible(true);
                select.invoke(shaping, org.academy.api.common.ability.darkmatter.DarkmatterShape.BLOCK);
                requestScreenshot("shaping-block");
                next();
            }
            case 2 -> {
                if (!screenshotDone || !(client.gui.screen() instanceof DarkmatterShapingScreen shaping)) return;
                var panel = (org.academy.api.client.gui.widget.FrameLayoutWidget)
                        shaping.getRoot().getChildren().get("darkmatter_shaping");
                var children = panel.getChildren();
                ((org.academy.api.client.gui.widget.TextInputWidget) children.get("block_hardness_input")).setText("4.25");
                ((org.academy.api.client.gui.widget.TextInputWidget) children.get("block_resistance_input")).setText("36.75");
                clickWidget(shaping, children.get("block_behavior"));
                check(client.gui.screen() != shaping, "Special properties did not open");
                requestScreenshot("shaping-special-properties");
                next();
            }
            case 3 -> {
                if (!screenshotDone) return;
                var properties = (org.academy.api.client.gui.screen.UiScreen) client.gui.screen();
                var frame = (org.academy.api.client.gui.widget.FrameLayoutWidget) properties.getRoot().getChildren().get("behavior");
                var scroll = (org.academy.api.client.gui.widget.ScrollPanelWidget) frame.getChildren().get("scroll");
                var form = ((org.academy.api.client.gui.widget.FrameLayoutWidget) scroll.getContent()).getChildren();
                ((org.academy.api.client.gui.widget.TextInputWidget) form.get("template_input")).setText("minecraft:oak_fence");
                ((org.academy.api.client.gui.widget.TextInputWidget) form.get("range_input")).setText("3");
                clickWidget(properties, form.get("gravity_toggle"));
                clickWidget(properties, frame.getChildren().get("done"));
                check(client.gui.screen() == shapingEditor, "Special properties did not save");
                next();
            }
            case 4 -> {
                if (phaseTicks < 2) return;
                var panel = (org.academy.api.client.gui.widget.FrameLayoutWidget)
                        shapingEditor.getRoot().getChildren().get("darkmatter_shaping");
                clickWidget(shapingEditor, panel.getChildren().get("create"));
                next();
            }
            case 5 -> {
                if (client.gui.screen() != null) return;
                CHECKS.add("Shaping layout, typed physical values, and special properties");
                pending = server(player -> {
                    PrecisionWorkModesSmoke.checkShapedItem(player);
                    verifyWorkModes = PrecisionWorkModesSmoke.start(player);
                    return false;
                });
                next();
            }
            case 6 -> {
                if (!pending.isDone()) return;
                if (Boolean.TRUE.equals(pending.join())) {
                    CHECKS.add("Mixed disassembly, exact mining with ground delivery, and two farm harvests with chest delivery");
                    finish(client, null);
                } else {
                    pending = server(player -> verifyWorkModes.getAsBoolean());
                }
            }
            default -> throw new IllegalStateException("Unexpected work modes smoke phase " + phase);
        }
    }

    private static void clickWidget(net.minecraft.client.gui.screens.Screen screen, org.academy.api.client.gui.widget.Widget widget) {
        var click = new MouseButtonEvent(widget.getAbsoluteX() + widget.getWidth() / 2,
                widget.getAbsoluteY() + widget.getHeight() / 2,
                new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        screen.mouseClicked(click, false);
        screen.mouseReleased(click);
    }

    @SubscribeEvent public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || screenshotRequested == null) return;
        var client = Minecraft.getInstance(); if (client.gui.overlay() != null) return;
        // Fixture-only: allow a complete clean frame after removing tutorial/advancement toasts.
        if (screenshotFrames++ == 0) { client.gui.toastManager().clear(); return; }
        String name = screenshotRequested; screenshotRequested = null;
        Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, message -> {
            try {
                check(Files.size(isolated(client).resolve("screenshots").resolve(name)) > 0, message.getString());
                SCREENSHOTS.add("screenshots/" + name); screenshotDone = true;
            } catch (Throwable failure) { screenshotFailure = failure; }
        });
    }

    private static void requestScreenshot(String name) {
        Minecraft.getInstance().gui.toastManager().clear();
        screenshotFrames = 0; screenshotDone = false;
        screenshotRequested = "precision-query-play-" + language + "-" + name + ".png";
    }
    private static void inspectorTab(int index) throws Exception {
        if (!(boolean) call("inspectorVisible")) call("handleRailClick", new Class<?>[]{double.class, double.class},
                number("rightX") + 8.0, number("canvasY") + 8.0);
        int width = (numberCall("inspectorWidth") - 8) / 3;
        check((boolean) call("handleInspectorClick", new Class<?>[]{double.class, double.class},
                numberCall("inspectorX") + 4.0 + width * index + width / 2.0, number("canvasY") + 8.0), "inspector tab was unreachable");
        check((boolean) screenField(index == 1 ? "showTaskPreview" : "showRunTrace"), "wrong inspector tab selected");
    }
    private static void selectSlot(int selected) throws Exception {
        var chrome = screenField("precisionChrome");
        if (chrome != null) {
            var slots = chrome.getClass().getMethod("getSlots");
            slots.setAccessible(true);
            var bounds = ((List<?>) slots.invoke(chrome)).get(selected);
            check((boolean) call("handlePrecisionChromeClick", new Class<?>[]{double.class, double.class},
                    rect(bounds, "x") + rect(bounds, "width") / 2.0,
                    rect(bounds, "y") + rect(bounds, "height") / 2.0), "precision slot was unreachable");
            check(number("slot") == selected, "wrong precision slot was selected");
            return;
        }
        int start = number("panelX") + 4 + (number("panelW") >= 620 ? 96 : 0);
        int width = (int) call("slotTabWidth", new Class<?>[]{int.class}, start);
        check((boolean) call("handleTopBarClick", new Class<?>[]{double.class, double.class},
                start + (width + 2.0) * selected + width / 2.0, number("panelY") + 8.0), "slot tab was unreachable");
        check(number("slot") == selected, "wrong slot was selected");
    }

    private static void openCollectionPalette() throws Exception {
        var x = numberCall("paletteX");
        var width = numberCall("paletteWidth");
        var canvasY = number("canvasY");
        clickAt(x + 7 + (width - 8) / 2, canvasY + numberCall("getPaletteLayerOffset") + 4);
        clickAt(x + 7 + Math.max(11, (width - 8) / 7), canvasY + numberCall("getPaletteTabOffset") + 4);
        check(paletteCards().stream().limit(3).map(card -> card.members().getFirst().id().getPath()).toList()
                .equals(List.of("program/core/collection/factor_union", "program/core/collection/factor_intersection",
                        "program/core/collection/factor_difference")), "Collection palette rows disagree with the worksheet");
        CHECKS.add("The actual Advanced collection tab opens with union, intersection and difference in worksheet order.");
    }

    private static void setPaletteSearch(String text) throws Exception {
        var search = screenField("search");
        search.getClass().getMethod("setText", String.class).invoke(search, text);
    }

    @SuppressWarnings("unchecked")
    private static List<ProgramPaletteCatalog.Card> paletteCards() throws Exception {
        return (List<ProgramPaletteCatalog.Card>) call("paletteCards");
    }

    private static void openPackageLibrary(Minecraft client) throws Exception {
        screen.keyPressed(new KeyEvent(InputConstants.KEY_G, 0, InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT));
        check(screenField("packageDialog") != null && client.gui.screen() == screen, "Library shortcut did not open the inline view");
    }

    private static void checkEmptyPackageLibrary(Minecraft client, AbilityProgram expected) throws Exception {
        check(((Map<?, ?>) screenField("packages")).isEmpty(), "Expected an empty package library");
        check(screen.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0)), "The empty library did not handle Enter");
        check(screenField("packageDialog") != null && client.gui.screen() == screen, "Enter closed the empty library");
        check(document().program().equals(expected), "Enter mutated the graph without a package selected");
    }

    private static void deleteLastPackage() throws Exception {
        var bounds = call("packageBounds");
        var x = rect(bounds, "x");
        var y = rect(bounds, "y");
        var width = (rect(bounds, "width") - 16 - 4 * 4) / 5;
        var height = rect(bounds, "height");
        clickAt(x + 8 + 3 * (width + 4) + width / 2.0, y + height - 15);
        check(((Map<?, ?>) screenField("packages")).isEmpty(), "Delete did not remove the final package");
    }

    private static void clickAt(double x, double y) {
        var click = new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        check(screen.mouseClicked(click, false), "The editor did not handle the click at " + x + ", " + y);
        screen.mouseReleased(click);
    }

    private static void beginPackageEditor(Minecraft client) throws Exception {
        selectSlot(0);
        var start = mouseAt(309, 67);
        var end = mouseAt(460, 155);
        check(screen.mouseClicked(start, false), "Canvas did not start box selection");
        check(screen.mouseDragged(end, end.x() - start.x(), end.y() - start.y()), "Canvas did not update box selection");
        check(screen.mouseReleased(end), "Canvas did not finish box selection");
        check(screenField("selectedNodes").equals(Set.of(2)), "Box selection did not isolate the wait node");
        check(screen.keyPressed(new KeyEvent(InputConstants.KEY_G, 0, InputConstants.MOD_CONTROL)), "Ctrl+G was not consumed");
        check(client.gui.screen() == screen && screenField("packageNameInput") != null, "Ctrl+G did not open inline naming");
    }

    private static void createPackage(Minecraft client) throws Exception {
        for (int codepoint : "smoke_wait".codePoints().toArray()) {
            check(screen.charTyped(new CharacterEvent(codepoint)), "Package name input rejected a character");
        }
        screen.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0));
        check(client.gui.screen() == screen && screenField("packageDialog") == null, "Enter did not complete packaging");
        var call = document().program().graph().nodes().stream()
                .filter(node -> node.type().equals(ProgramPackageNodes.CALL)).findFirst().orElseThrow();
        check(ProgramPackageNodes.decodeCall(call).name().equals("smoke_wait"), "Typed package name was not stored");
        var position = document().program().editorLayout().nodePositions().get(call.id());
        var click = mouseAt(position.x() + 50, position.y() + 6);
        screen.mouseClicked(click, false);
        screen.mouseReleased(click);
        check(number("selectedNode") == call.id(), "Package call could not be selected");
        check(ProgramPaletteCatalog.Layer.values().length == 2, "Catalog contains a legacy tab");
        var retired = CommonProgramNodeIds.collection("entity", "union");
        for (var layer : ProgramPaletteCatalog.Layer.values()) {
            check(ProgramPaletteCatalog.cards(AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entries(), Set.of(), true, layer,
                    retired.toString(), Function.identity()).isEmpty(), "Retired collection remains in the palette");
        }
    }

    private static MouseButtonEvent mouseAt(double graphX, double graphY) throws Exception {
        var zoom = ((Number) screenField("zoom")).doubleValue();
        return new MouseButtonEvent(number("canvasX") + ((Number) screenField("panX")).doubleValue() + graphX * zoom,
                number("canvasY") + ((Number) screenField("panY")).doubleValue() + graphY * zoom,
                new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
    }
    private static AbilityProgram manualProgram() {
        var scalar = new JsonObject(); scalar.addProperty("type", "integer"); scalar.addProperty("value", "100");
        return new AbilityProgram(1, UUID.nameUUIDFromBytes("precision-d-query-play-wait".getBytes(StandardCharsets.UTF_8)),
                "Observe WAIT 100", CATEGORY, new ProgramGraph(List.of(
                new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(CATEGORY), 1, new JsonObject()),
                new ProgramGraph.Node(1, CommonProgramNodeIds.SCALAR_CONSTANT, 1, scalar),
                new ProgramGraph.Node(2, CommonProgramNodeIds.WAIT, 1, new JsonObject()),
                new ProgramGraph.Node(3, CommonProgramNodeIds.STOP, 1, new JsonObject())
        ), List.of(edge(0, "flow", 2, "flow"), edge(1, "value", 2, "ticks"), edge(2, "flow", 3, "flow"))),
                new ProgramEditorLayout(Map.of(0, new ProgramEditorLayout.NodePosition(40, 80),
                        1, new ProgramEditorLayout.NodePosition(40, 250), 2, new ProgramEditorLayout.NodePosition(330, 80),
                        3, new ProgramEditorLayout.NodePosition(620, 80))));
    }
    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
    }
    private static ProgramRunStatus status() throws Exception {
        var session = field(null, AbilityProgramEditorClient.class, "activeSession");
        if (session == null) return null;
        var selection = (ProgramRunStatusSelection) field(session, session.getClass(), "observation");
        return selection == null ? null : selection.current();
    }
    private static Object state(Minecraft client) throws Exception {
        return ((Map<?, ?>) field(null, AbilityProgramEditorClient.class, "STATES")).get(client.player.getUUID() + "|" + CATEGORY);
    }
    private static ProgramBook saved(Minecraft client) throws Exception {
        var state = state(client); return state == null ? null : (ProgramBook) field(state, state.getClass(), "saved");
    }
    @SuppressWarnings("unchecked") private static Map<Integer, List<ProgramRunTrace.Step>> traces(Minecraft client) throws Exception {
        var state = state(client); return (Map<Integer, List<ProgramRunTrace.Step>>) field(state, state.getClass(), "runTraces");
    }
    @SuppressWarnings("unchecked") private static List<ProgramTaskTemplates.Kind> tasks() throws Exception { return (List<ProgramTaskTemplates.Kind>) call("starterTasks"); }
    private static ProgramEditorDocument document() throws Exception { return (ProgramEditorDocument) screenField("document"); }
    private static Object screenField(String name) throws Exception { return field(screen, ModularProgramScreen.class, name); }
    private static int number(String name) throws Exception { return ((Number) screenField(name)).intValue(); }
    private static int numberCall(String name) throws Exception { return ((Number) call(name)).intValue(); }
    private static Object field(Object owner, Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    private static int rect(Object bounds, String name) throws Exception {
        var method = bounds.getClass().getDeclaredMethod("get" + Character.toUpperCase(name.charAt(0)) + name.substring(1));
        method.setAccessible(true); return (int) method.invoke(bounds);
    }
    private static Object call(String name) throws Exception { return call(name, new Class<?>[0]); }
    private static Object call(String name, Class<?>[] types, Object... args) throws Exception {
        var method = ModularProgramScreen.class.getDeclaredMethod(name, types); method.setAccessible(true);
        try { return method.invoke(screen, args); }
        catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Exception exception) throw exception;
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }
    @SuppressWarnings("unchecked") private static long calls(Map<String, Object> metrics, String kind, String phase) {
        return ((List<Map<String, Object>>) metrics.get("operations")).stream()
                .filter(row -> kind.equals(row.get("kind")) && phase.equals(row.get("phase")))
                .mapToLong(row -> ((Number) row.get("calls")).longValue()).sum();
    }
    private static <T> CompletableFuture<T> server(Function<ServerPlayer, T> action) {
        var client = Minecraft.getInstance(); var id = client.player.getUUID(); var server = client.getSingleplayerServer();
        var result = new CompletableFuture<T>();
        server.execute(() -> {
            try { result.complete(action.apply(Objects.requireNonNull(server.getPlayerList().getPlayer(id)))); }
            catch (Throwable failure) { result.completeExceptionally(failure); }
        });
        return result;
    }
    private static Path isolated(Minecraft client) {
        var directory = client.gameDirectory.toPath().toAbsolutePath().normalize();
        check(directory.getParent().getFileName().toString().equals("run")
                && directory.getFileName().toString().startsWith("native-sublevel-direct-smoke-precision-query-play-"),
                "a uniquely named disposable query/play copied world is required");
        return directory;
    }
    private static void next() { phase++; phaseTicks = 0; }
    private static void finish(Minecraft client, Throwable failure) {
        finished = true;
        try {
            var report = new LinkedHashMap<String, Object>();
            report.put("passed", failure == null); report.put("language", language); report.put("phase", phase); report.put("client_ticks", ticks);
            report.put("checks", CHECKS); report.put("screenshots", SCREENSHOTS); report.put("observations", OBSERVATIONS);
            report.put("scope", List.of("One real integrated client/server, saved revision and actual Misaka request/execute/observe/status handlers",
                    "Real template picker, editable sample graph, static preview and run monitor; no gameplay action executes in preview",
                    "Integrated local transport, not TCP/WAN or multiplayer throughput; source world remains untouched",
                    "Old-token/revision/dimension rejection is covered separately by unit tests, not simulated here"));
            report.put("error", failure == null ? "" : failure.toString());
            Files.writeString(isolated(client).resolve("precision-query-play-" + language + "-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        } catch (Throwable writeFailure) { AcademyCraft.LOGGER.error("PRECISION_QUERY_PLAY_REPORT_FAILED", writeFailure); }
        ProgramNetworkMetrics.resetCapture(false);
        if (failure != null) AcademyCraft.LOGGER.error("PRECISION_QUERY_PLAY_FAILED", failure);
        else AcademyCraft.LOGGER.info("PRECISION_QUERY_PLAY_PASSED language={}", language);
        client.stop();
    }
    private static void check(boolean value, String detail) { if (!value) throw new IllegalStateException(detail); }
}
