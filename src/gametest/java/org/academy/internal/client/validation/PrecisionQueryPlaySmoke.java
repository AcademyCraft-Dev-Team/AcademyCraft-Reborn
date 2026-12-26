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
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.client.gui.widget.ScrollPanelWidget;
import org.academy.api.client.gui.widget.TextInputWidget;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.internal.client.ability.mentalout.ModularProgramScreen;
import org.academy.internal.client.gui.screen.DarkmatterShapingScreen;
import org.academy.internal.client.ability.mentalout.ProgramUiGraphics;
import org.academy.internal.client.ability.program.AbilityProgramEditorClient;
import org.academy.internal.client.ability.program.ProgramPaletteCatalog;
import org.academy.internal.client.ability.program.ProgramRunStatusSelection;
import org.academy.internal.client.ability.program.ProgramTaskTemplates;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.program.AbilityProgramManager;
import org.academy.internal.common.ability.program.ProgramActionSound;
import org.academy.internal.common.ability.program.ProgramNetworkMetrics;
import org.academy.internal.common.ability.program.ProgramPackageNodes;
import org.academy.internal.common.ability.program.ProgramRunTrace;
import org.academy.internal.common.ability.program.ProgramVmDiagnostic;
import org.academy.internal.common.ability.program.PrecisionBoxQuerySmoke;
import org.academy.internal.common.ability.program.PrecisionIdentityPagesSmoke;
import org.academy.internal.common.ability.program.PrecisionDisplacementSmoke;
import org.academy.internal.common.ability.program.PrecisionLookTargetSmoke;
import org.academy.internal.common.ability.program.PrecisionMagnetismSmoke;
import org.academy.internal.common.ability.program.PrecisionDarkmatterSmoke;
import org.academy.internal.common.ability.program.PrecisionMentalSettlementSmoke;
import org.academy.internal.common.ability.program.PrecisionWorkModesSmoke;
import org.academy.internal.common.ability.program.PrecisionStructurePushSmoke;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeIds;

import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static org.academy.internal.client.validation.PrecisionSmokeSupport.server;

/** Disposable integrated-world, real client/server subscription and editable-preview acceptance. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class PrecisionQueryPlaySmoke {
    private PrecisionQueryPlaySmoke() {}
    private static final boolean ENABLED = Boolean.getBoolean("academy.precisionQueryPlaySmoke");
    private static final boolean DIAGNOSTICS = Boolean.getBoolean("academy.precisionDiagnosticClientSmoke");
    private static final boolean RELOAD = Boolean.getBoolean("academy.precisionPackageReloadSmoke");
    private static final boolean WORK_MODES = Boolean.getBoolean("academy.precisionWorkModesSmoke");
    private static final Identifier CATEGORY = AcademyCraft.academy("accelerator");
    private static final Identifier TELEPORT = AcademyCraft.academy("teleport");
    private static final List<String> CHECKS = new ArrayList<>(), SCREENSHOTS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
    private static int phase, ticks, phaseTicks;
    private static boolean finished;
    private static CompletableFuture<?> pending;
    private static Runnable verifyDisplacement;
    private static java.util.function.BooleanSupplier delivery;
    private static java.util.function.BooleanSupplier verifyStructurePush;
    private static java.util.function.BooleanSupplier verifyMagnetism;
    private static ProgramGraph graphBeforeVectorControls;
    private static long vfxPacketsBeforeDissolve;
    private static int audibleBeamSounds, mutedBeamSounds;
    private static String language;
    private static long revision;
    private static AbilityProgram manual, template;
    private static int reloadCallId, reloadStopId;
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
            if (Boolean.getBoolean("academy.precisionBoxPagesSmoke")) {
                if (phase == 0) {
                    language = client.getLanguageManager().getSelected();
                    pending = server(player -> {
                        AbilitySystemServer.getSystem(player).setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
                        PrecisionBoxQuerySmoke.verify(player);
                        PrecisionBoxQuerySmoke.verifyPages(player);
                        return true;
                    });
                    next();
                } else if (pending.isDone()) {
                    pending.join();
                    if (phase == 1) CHECKS.add("Dirt exact, air exact and block-exists branches each replaced 2048 cells in two disjoint batches of 1024.");
                    if (Boolean.getBoolean("academy.precisionIdentityPagesSmoke")) {
                        if (phase == 1) {
                            pending = server(PrecisionIdentityPagesSmoke::entities);
                            next();
                        } else if (phase == 2) {
                            CHECKS.add((String) pending.join());
                            pending = server(PrecisionIdentityPagesSmoke::structures);
                            next();
                        } else {
                            CHECKS.add((String) pending.join());
                            finish(client, null);
                        }
                    } else finish(client, null);
                }
                return;
            }
            if (Boolean.getBoolean("academy.vectorDeliverySmoke")) {
                if (phase == 0) {
                    language = client.getLanguageManager().getSelected();
                    client.options.pauseOnLostFocus = false;
                    client.gui.setScreen(null);
                    pending = server(player -> delivery = org.academy.internal.common.ability.program.VectorDeliveryPlaySmoke.start(player));
                    next();
                } else if (pending.isDone()) {
                    if (Boolean.TRUE.equals(pending.join())) {
                        CHECKS.add("A length-seven direction input delivered one physical block sixteen blocks across real server ticks.");
                        finish(client, null);
                    } else {
                        pending = server(player -> delivery.getAsBoolean());
                    }
                }
                return;
            }
            if (DIAGNOSTICS) {
                verifyDiagnostics(client);
                return;
            }
            if (WORK_MODES) {
                verifyWorkModes(client);
                return;
            }
            if (RELOAD) {
                verifyReload(client);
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
                        PrecisionLookTargetSmoke.verifyTeleportQueryRange(player);
                        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
                        system.setPlayerLevel(player.getUUID(), 5); system.setPlayerBaseMaxCP(player.getUUID(), 100_000);
                        system.setPlayerAvailableCP(player.getUUID(), 100_000); system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
                        var skill = Skills.KINETIC_THROW.get(); system.addPlayerSkill(player, skill.getKeyString());
                        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
                        PrecisionBoxQuerySmoke.verify(player);
                        PrecisionLookTargetSmoke.verify(player);
                        verifyDisplacement = PrecisionDisplacementSmoke.start(player);
                        verifyStructurePush = PrecisionStructurePushSmoke.start(player);
                        var retired = new AbilityProgram(1, UUID.randomUUID(), "Retired node", CATEGORY,
                                new ProgramGraph(List.of(new ProgramGraph.Node(0,
                                        AcademyCraft.academy("program/accelerator/action/displace_block"), 1,
                                        new JsonObject())), List.of()), ProgramEditorLayout.EMPTY);
                        var book = ProgramBook.empty(10).replaceSlot(0, manual).replaceSlot(1, retired);
                        system.getPlayerData(player.getUUID()).setAbilityProgramBook(CATEGORY.toString(),
                                Base64.getEncoder().encodeToString(ProgramBookCodec.encode(book)));
                        return book.revision() + 1;
                    });
                    next();
                }
                case 1 -> {
                    if (!pending.isDone() || phaseTicks < 35) return;
                    revision = (long) pending.join();
                    CHECKS.add("Mentalout delivered private chat, settled mixed actions and preserved the empty input diagnostic.");
                    pending = server(player -> { verifyDisplacement.run(); return verifyStructurePush.getAsBoolean(); });
                    phase = 50;
                }
                case 50 -> {
                    if (!pending.isDone()) return;
                    if (!Boolean.TRUE.equals(pending.join())) {
                        pending = server(player -> verifyStructurePush.getAsBoolean());
                        return;
                    }
                    ProgramNetworkMetrics.resetCapture(true);
                    CHECKS.add("Server box query found loaded blocks, air cells and entities, with inclusive corners and the 24-block limit.");
                    CHECKS.add("Player view and block face queries output unit direction vectors.");
                    CHECKS.add("Default Teleport scans and look queries reached targets at 48 and 50 blocks; explicit 16-block scans stayed short.");
                    CHECKS.add("The same direction node moved a real entity four blocks and a real block two cells.");
                    CHECKS.add("Positive, negative and zero vector pushes settled against a live physical structure.");
                    ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.RequestPacket(CATEGORY)); phase = 2;
                }
                case 2 -> {
                    var book = saved(client);
                    if (book == null || book.revision() != revision) return;
                    check(manual.equals(book.slot(0).program()), "request lost the authored WAIT100 graph");
                    check(book.slot(1).empty(), "request left the slot with a removed node active");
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
                    var displacement = vectorPortFixture("accelerator/action/displace_target");
                    check(displacement.id().equals(AcceleratorProgramNodeIds.DISPLACE_TARGET) && displacement.categoryRestricted(),
                            "Target displacement did not retain its exclusive accelerator marker");
                    assertPortName(displacement, displacement.defaultSchema().input("direction").orElseThrow(),
                            "[Direction] Vector", "【方向】向量");
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    setPaletteSearch("");
                    clickAt(number("panelX") + number("panelW") - 9, number("panelY") + 10);
                    requestScreenshot("guide-packages");
                    phase = 16;
                }
                case 16 -> {
                    if (!screenshotDone) return;
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0));
                    var directions = vectorPortFixture("core/spatial/factor_direction_between");
                    assertPortName(directions, directions.defaultSchema().input("from").orElseThrow(),
                            "[Position] Vector", "【坐标】向量");
                    assertPortName(directions, directions.defaultSchema().output("direction").orElseThrow(),
                            "[Direction] Vector", "【方向】向量");
                    requestScreenshot("vector-direction-ports");
                    phase = 25;
                }
                case 25 -> {
                    if (!screenshotDone) return;
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    var motion = vectorPortFixture("factor/core/query/structure_motion");
                    assertPortName(motion, motion.defaultSchema().output("position").orElseThrow(),
                            "[Position] Vector", "【坐标】向量");
                    assertPortName(motion, motion.defaultSchema().output("velocity").orElseThrow(),
                            "[Velocity] Vector", "【速度】向量");
                    assertPortName(motion, motion.defaultSchema().output("angular_velocity").orElseThrow(),
                            "[Velocity] Vector", "【速度】向量");
                    requestScreenshot("vector-velocity-ports");
                    phase = 26;
                }
                case 26 -> {
                    if (!screenshotDone) return;
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    CHECKS.add("Coordinate, direction, and velocity inputs and outputs use the localized vector labels.");
                    vectorPortFixture("core/filter/factor_entity_type");
                    var selection = call("node", new Class<?>[]{int.class}, number("selectedNode"));
                    var bounds = call("targetSelectorBounds", new Class<?>[]{selection.getClass()}, selection);
                    double x = rect(bounds, "x") + rect(bounds, "width") / 2.0;
                    double y = rect(bounds, "y") + rect(bounds, "height") / 2.0;
                    check(screen.mouseScrolled(x, y, 0, -1), "Entity type control did not consume mouse wheel");
                    var type = document().program().graph().nodes().getLast().configuration().getAsJsonObject().get("type");
                    check(type.getAsString().equals("mob"), "Mouse wheel did not select the next entity category");
                    requestScreenshot("entity-type-filter");
                    phase = 27;
                }
                case 27 -> {
                    if (!screenshotDone) return;
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    CHECKS.add("Scrolling the entity type selector picks the next localized category.");
                    assertTargetPaletteNode("factor_to_text", "Factor to text", "因子转字符串");
                    assertTargetPaletteNode("text_concat", "Join text", "字符串拼接");
                    assertTargetPaletteNode("factor_box_targets", "Targets between points", "点到点获取目标");
                    setPaletteSearch("");
                    var box = vectorPortFixture("core/query/factor_box_targets");
                    for (var port : List.of("from", "to")) {
                        assertPortName(box, box.defaultSchema().input(port).orElseThrow(),
                                "[Position] Vector", "【坐标】向量");
                    }
                    var boxNode = call("node", new Class<?>[]{int.class}, number("selectedNode"));
                    var selector = call("targetSelectorBounds", new Class<?>[]{boxNode.getClass()}, boxNode);
                    double selectorX = rect(selector, "x") + rect(selector, "width") / 2.0;
                    double selectorY = rect(selector, "y") + rect(selector, "height") / 2.0;
                    check(screen.mouseScrolled(selectorX, selectorY, 0, -1), "Box target type did not consume mouse wheel");
                    check(document().program().graph().nodes().getLast().configuration().getAsJsonObject()
                            .get("kind").getAsString().equals("block"), "Box query did not switch to block targets");
                    check(configuredFields().equals(List.of("kind", "include_air")), "Block mode is missing its air toggle");
                    boxNode = call("node", new Class<?>[]{int.class}, number("selectedNode"));
                    var companion = field(null, ModularProgramScreen.class, "Companion");
                    var row = companion.getClass().getDeclaredMethod("configurationRowHeight", boxNode.getClass(),
                            String.class, int.class);
                    row.setAccessible(true);
                    int kindHeight = (Integer) row.invoke(companion, boxNode, "kind", numberCall("inspectorWidth") - 10);
                    clickAt(numberCall("inspectorX") + 12, configurationTop(box.id()) + kindHeight + 15);
                    check(document().program().graph().nodes().getLast().configuration().getAsJsonObject()
                            .get("include_air").getAsBoolean(), "The air toggle did not apply");
                    requestScreenshot("target-box-ports");
                    phase = 46;
                }
                case 46 -> {
                    if (!screenshotDone) return;
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    CHECKS.add("The localized box selector scrolls through blocks to air coordinates.");
                    graphBeforeVectorControls = document().program().graph();
                    vectorPortFixture("core/spatial/vector_construct");
                    requestScreenshot("inline-vector");
                    phase = 51;
                }
                case 51 -> {
                    if (!screenshotDone) return;
                    checkInlineVectorAndStructureSelector();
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
                    clickPackageControl("edit");
                    check(screenField("packageEdit") != null && document().program().name().equals("smoke_wait"),
                            "Edit did not load the selected package into the canvas");
                    check(!(boolean) call("precisionHasChanges"), "Arranging the default package boundaries marked the draft as edited");
                    requestScreenshot("packages-edit");
                    phase = 24;
                }
                case 24 -> {
                    if (!screenshotDone) return;
                    var original = smokePackage();
                    addNodeToPackage();
                    check((boolean) call("precisionHasChanges"), "An actual package edit was not marked as changed");
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0));
                    check(screenField("packageEdit") == null && smokePackage().equals(original),
                            "Cancelling did not discard the package draft");
                    var outer = document().program();
                    openPackageLibrary(client);
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_E, 0, InputConstants.MOD_CONTROL));
                    check(screenField("packageEdit") != null, "Ctrl+E did not open the package draft");
                    addNodeToPackage();
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_S, 0, InputConstants.MOD_CONTROL));
                    var updated = smokePackage();
                    check(screenField("packageEdit") == null && document().program().equals(outer),
                            "Applying package changes did not restore the original slot");
                    check(updated.inputs().equals(original.inputs()) && updated.outputs().equals(original.outputs())
                            && updated.program().graph().nodes().size() == original.program().graph().nodes().size() + 1,
                            "Applying did not retain the edited body and caller signature");
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    check(smokePackage().equals(original), "Undo did not restore the original package body");
                    CHECKS.add("The Edit button and Ctrl+E opened the package body. Cancel discarded changes, apply preserved the caller, and undo restored the package.");
                    openPackageLibrary(client);
                    clickPackageControl("delete");
                    check(((Map<?, ?>) screenField("packages")).isEmpty(), "Delete did not remove the final package");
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
                    check(template.graph().nodes().stream().allMatch(node -> {
                        var entry = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(node.type());
                        return entry != null && entry.visible();
                    }),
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
                    var book = saved(client);
                    if (book == null || !book.packages().isEmpty()
                            || status.target().bookRevision() != book.revision()) return;
                    revision = book.revision();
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
                    AbilityProgramEditorClient.openEditor();
                    phase = 30;
                }
                case 30 -> {
                    if (!(client.gui.screen() instanceof ModularProgramScreen current)) return;
                    screen = current;
                    beginPackageEditor(client);
                    createPackage(client);
                    client.gui.setScreen(null);
                    next();
                }
                case 31 -> {
                    var book = Objects.requireNonNull(saved(client), "Lost synchronized book");
                    if (!book.packages().containsKey("smoke_wait")) return;
                    pending = server(PrecisionQueryPlaySmoke::storedBook);
                    next();
                }
                case 32 -> {
                    if (!pending.isDone()) return;
                    var book = (ProgramBook) pending.join();
                    check(book.packages().containsKey("smoke_wait"), "Package save never reached server storage");
                    check(manual.equals(book.slot(0).program()) && book.slot(2).empty(),
                            "Saving the package also saved or changed a slot");
                    check(book.slot(1).empty(), "server storage restored the slot with a removed node");
                    CHECKS.add("The server cleared the obsolete slot once, kept the neighboring program, and persisted the repaired book.");
                    CHECKS.add("Closing the editor immediately after packaging still saved a category library to the server without a slot save.");
                    seedCrossWorldTeleportCache(client);
                    pending = server(player -> {
                        var system = AbilitySystemServer.getSystem(player);
                        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.TELEPORT.get());
                        system.setPlayerLevel(player.getUUID(), 5);
                        system.getPlayerData(player.getUUID()).removeAbilityProgramBook(TELEPORT.toString());
                        var skill = Skills.SELF_TELEPORT.get();
                        system.addPlayerSkill(player, skill.getKeyString());
                        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
                        return true;
                    });
                    phase = 47;
                }
                case 47 -> {
                    if (!pending.isDone()) return;
                    pending.join();
                    if (AbilitySystemClient.category == null || !AbilitySystemClient.category.getKey().equals(TELEPORT)) return;
                    AbilityProgramEditorClient.openEditor();
                    phase = 48;
                }
                case 48 -> {
                    if (!(client.gui.screen() instanceof ModularProgramScreen current)) return;
                    var imported = saved(client, TELEPORT);
                    if (imported == null || imported.revision() != 1) return;
                    check(imported.slot(8).program() != null && imported.slot(9).empty(),
                            "Cross-world import lost the surviving slot or restored an obsolete slot");
                    CHECKS.add("Opening the editor imported the valid slot from the cross-world cache into an empty world.");
                    screen = current;
                    checkTeleportInspector();
                    requestScreenshot("teleport-placement-damage");
                    phase = 49;
                }
                case 49 -> {
                    if (!screenshotDone) return;
                    clickAt(numberCall("inspectorX") + numberCall("inspectorWidth") - 9,
                            configurationTop(TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT) + 15);
                    var configuration = document().program().graph().nodes().getLast().configuration().getAsJsonObject();
                    check(configuration.get("mode").getAsString().equals("collect"), "Mode selector could not switch to collection");
                    check(configuredFields().equals(List.of("mode")), "Collection mode exposed the placement damage toggle");
                    CHECKS.add("Teleport keeps one placement/collection node. The placement toggle works and disappears in collection mode.");
                    AbilityProgramEditorClient.handleResult(CATEGORY, 0, AbilityProgramManager.FeedbackType.ERROR,
                            revision, AbilityProgramManager.ResultCode.EXECUTION_FAILED, null, 2,
                            ProgramVmDiagnostic.CONFIGURATION_INPUT_RANGE, "ticks", "10:0:2", List.of(), false);
                    client.gui.setScreen(null);
                    vfxPacketsBeforeDissolve = org.academy.internal.client.render.vfx.SkillVfxClient.receivedPackets();
                    pending = server(PrecisionQueryPlaySmoke::dissolveProjectile);
                    phase = 52;
                }
                case 52 -> {
                    if (!pending.isDone()) return;
                    pending.join();
                    var vfx = org.academy.internal.client.render.vfx.SkillVfxClient.class;
                    if (org.academy.internal.client.render.vfx.SkillVfxClient.receivedPackets() < vfxPacketsBeforeDissolve + 2) return;
                    var active = (Map<?, ?>) field(null, vfx, "ACTIVE");
                    boolean beam = false;
                    for (var replica : active.values()) {
                        if (field(replica, replica.getClass(), "state") instanceof org.academy.api.common.vfx.SkillVfxState.Beam state
                                && state.fired() && state.length() > 1) {
                            beam = true;
                            break;
                        }
                    }
                    check(beam, "The client did not render a fired electron beam after the projectile was destroyed");
                    CHECKS.add("Projectile dissolution delivered electron-beam VFX with normal and muted sound settlement.");
                    requestScreenshot("projectile-electron-beam");
                    phase = 53;
                }
                case 53 -> {
                    if (!screenshotDone) return;
                    pending = server(player -> {
                        try {
                            verifyMagnetism = PrecisionMagnetismSmoke.start(player);
                        } catch (Exception failure) {
                            throw new IllegalStateException(failure);
                        }
                        return true;
                    });
                    phase = 54;
                }
                case 54 -> {
                    if (!pending.isDone()) return;
                    pending.join();
                    pending = server(player -> verifyMagnetism.getAsBoolean());
                    phase = 55;
                }
                case 55 -> {
                    if (!pending.isDone()) return;
                    if (!(Boolean) pending.join()) {
                        pending = server(player -> verifyMagnetism.getAsBoolean());
                        return;
                    }
                    CHECKS.add("Forced magnetic push used iron sand and the regular skill captured and moved one placed iron block.");
                    pending = server(player -> {
                        verifyMagnetism = PrecisionMagnetismSmoke.startStructureHandoff(player);
                        return verifyMagnetism.getAsBoolean();
                    });
                    phase = 56;
                }
                case 56 -> {
                    if (!pending.isDone()) return;
                    if (!(Boolean) pending.join()) {
                        pending = server(player -> verifyMagnetism.getAsBoolean());
                        return;
                    }
                    CHECKS.add("Forced structure extraction debited iron sand and handed a non-magnetic body to normal magnetic control.");
                    pending = server(player -> {
                        try {
                            PrecisionMagnetismSmoke.verifyTransfer(player);
                        } catch (Exception failure) {
                            throw new IllegalStateException(failure);
                        }
                        verifyMagnetism = PrecisionMagnetismSmoke.startProgramGraph(player);
                        return false;
                    });
                    phase = 57;
                }
                case 57 -> {
                    if (!pending.isDone()) return;
                    if (!(Boolean) pending.join()) {
                        pending = server(player -> verifyMagnetism.getAsBoolean());
                        return;
                    }
                    CHECKS.add("Magnetic transfer stored and deployed a block and a forced item. A look-driven capture graph moved the magnetic structure.");
                    pending = server(player -> {
                        try {
                            verifyMagnetism = PrecisionDarkmatterSmoke.start(player);
                        } catch (Exception failure) {
                            throw new IllegalStateException(failure);
                        }
                        return false;
                    });
                    phase = 58;
                }
                case 58 -> {
                    if (!pending.isDone()) return;
                    if (!(Boolean) pending.join()) {
                        pending = server(player -> verifyMagnetism.getAsBoolean());
                        return;
                    }
                    CHECKS.add("Darkmatter created flowing sources, filled a bucket and preserved matter on rejection. Entanglement nodes tuned, read, settled and collected matter.");
                    requestScreenshot("darkmatter-fence-template");
                    phase = 59;
                }
                case 59 -> {
                    if (!screenshotDone) return;
                    var shaping = new DarkmatterShapingScreen();
                    client.gui.setScreen(shaping);
                    var select = DarkmatterShapingScreen.class.getDeclaredMethod("selectShape",
                            org.academy.api.common.ability.darkmatter.DarkmatterShape.class);
                    select.setAccessible(true);
                    select.invoke(shaping, org.academy.api.common.ability.darkmatter.DarkmatterShape.BLOCK);
                    next();
                }
                case 60 -> {
                    if (phaseTicks < 3 || !(client.gui.screen() instanceof DarkmatterShapingScreen shaping)) return;
                    var panel = (FrameLayoutWidget)
                            shaping.getRoot().getChildren().get("darkmatter_shaping");
                    var children = panel.getChildren();
                    clickWidget(shaping, children.get("block_form_lava"));
                    check(children.get("block_form_lava").isSelected(), "Could not switch shaping to lava");
                    clickWidget(shaping, children.get("block_form_water"));
                    check(children.get("block_form_water").isSelected()
                                    && children.get("block_hardness_input").getVisibility()
                                    == org.academy.api.client.gui.widget.Widget.Visibility.GONE,
                            "Could not switch shaping to water and hide solid block settings");
                    next();
                }
                case 61 -> {
                    if (phaseTicks < 3 || !(client.gui.screen() instanceof DarkmatterShapingScreen shaping)) return;
                    var panel = (FrameLayoutWidget)
                            shaping.getRoot().getChildren().get("darkmatter_shaping");
                    var cost = panel.getChildren().get("cost");
                    var requirement = panel.getChildren().get("parameters");
                    check(cost.getAbsoluteY() + cost.getHeight() <= requirement.getAbsoluteY(),
                            "Liquid cost and bucket requirement overlap");
                    CHECKS.add("The shaping screen switches between water and lava, hides solid settings and separates the cost and bucket requirement.");
                    requestScreenshot("darkmatter-liquid-shaping");
                    next();
                }
                case 62 -> {
                    if (!screenshotDone) return;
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
                var panel = (FrameLayoutWidget)
                        shaping.getRoot().getChildren().get("darkmatter_shaping");
                var children = panel.getChildren();
                ((TextInputWidget) children.get("block_hardness_input")).setText("4.25");
                ((TextInputWidget) children.get("block_resistance_input")).setText("36.75");
                clickWidget(shaping, children.get("block_behavior"));
                check(client.gui.screen() != shaping, "Special properties did not open");
                requestScreenshot("shaping-special-properties");
                next();
            }
            case 3 -> {
                if (!screenshotDone) return;
                if (!(client.gui.screen() instanceof UiScreen properties)) {
                    throw new IllegalStateException("Missing properties screen");
                }
                var frame = (FrameLayoutWidget) properties.getRoot().getChildren().get("behavior");
                var scroll = (ScrollPanelWidget) frame.getChildren().get("scroll");
                if (!(scroll.getContent() instanceof FrameLayoutWidget content)) {
                    throw new IllegalStateException("Missing properties form");
                }
                var form = content.getChildren();
                ((TextInputWidget) form.get("template_input")).setText("minecraft:oak_fence");
                ((TextInputWidget) form.get("range_input")).setText("3");
                clickWidget(properties, form.get("gravity_toggle"));
                clickWidget(properties, frame.getChildren().get("done"));
                check(client.gui.screen() == shapingEditor, "Special properties did not save");
                next();
            }
            case 4 -> {
                if (phaseTicks < 2) return;
                var panel = (FrameLayoutWidget)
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

    private static boolean dissolveProjectile(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.MELTDOWNER.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(player.getUUID(), 10_000);
        system.setPlayerAvailableCP(player.getUUID(), 10_000);
        var skill = Skills.LIGHT_SHIELD.get();
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        int audible = audibleBeamSounds;
        int muted = mutedBeamSounds;
        dissolveArrow(player);
        try (var sound = ProgramActionSound.enter(true)) {
            dissolveArrow(player);
        }
        check(audibleBeamSounds == audible + 1 && mutedBeamSounds == muted + 1,
                "Projectile dissolution did not use the standard beam sound and server mute");
        return true;
    }

    private static void dissolveArrow(ServerPlayer player) {
        var projectile = new net.minecraft.world.entity.projectile.arrow.Arrow(
                net.minecraft.world.entity.EntityTypes.ARROW, player.level());
        projectile.setPos(player.getEyePosition().add(player.getLookAngle().scale(6)).add(0, .5, 0));
        check(player.level().addFreshEntity(projectile), "Projectile fixture could not spawn");
        try {
            new org.academy.internal.common.ability.meltdowner.program.ServerMeltdownerProgramRuntime(player)
                    .destroyProjectile(projectile).apply();
        } catch (Exception error) {
            throw new IllegalStateException("Projectile dissolution failed", error);
        }
        check(projectile.isRemoved(), "Projectile dissolution left the projectile active");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void observeBeamSound(PlayLevelSoundEvent event) {
        if (!ENABLED || !(event.getLevel() instanceof net.minecraft.server.level.ServerLevel)
                || event.getSound() == null || event.getSound().value() !=
                org.academy.internal.common.sounds.SoundEvents.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get()) return;
        if (event.isCanceled()) mutedBeamSounds++;
        else audibleBeamSounds++;
    }

    private static void verifyReload(Minecraft client) throws Exception {
        switch (phase) {
            case 0 -> {
                language = client.getLanguageManager().getSelected();
                client.options.pauseOnLostFocus = false;
                client.gui.setScreen(null);
                pending = server(PrecisionQueryPlaySmoke::storedBook);
                next();
            }
            case 1 -> {
                if (!pending.isDone() || phaseTicks < 25) return;
                var book = (ProgramBook) pending.join();
                check(book.packages().containsKey("smoke_wait"), "Package was lost after restarting the integrated server");
                check(book.slot(2).empty(), "The destination slot must begin empty");
                revision = book.revision();
                AbilityProgramEditorClient.openEditor();
                next();
            }
            case 2 -> {
                if (!(client.gui.screen() instanceof ModularProgramScreen current)) return;
                var book = saved(client);
                if (book == null || book.revision() != revision) return;
                screen = current;
                selectSlot(2);
                openPackageLibrary(client);
                check(smokePackage() != null, "The new editor did not load the saved package library");
                clickPackageControl("insert");
                var inserted = document().program().graph().nodes().stream()
                        .filter(node -> ProgramPackageNodes.isCall(node.type())).findFirst().orElseThrow();
                var decoded = ProgramPackageNodes.decodeCall(inserted);
                check(decoded != null && decoded.name().equals("smoke_wait"),
                        "Other slot could not insert the package");
                var entry = BaseAbilityProgramDefinition.entryId(CATEGORY);
                var selected = document().program();
                var ticksValue = new JsonObject();
                ticksValue.addProperty("type", "integer");
                ticksValue.addProperty("value", "3");
                var entryNode = new ProgramGraph.Node(inserted.id() + 1, entry, 1, new JsonObject());
                var valueNode = new ProgramGraph.Node(inserted.id() + 2, CommonProgramNodeIds.SCALAR_CONSTANT, 1, ticksValue);
                var stop = new ProgramGraph.Node(inserted.id() + 3, CommonProgramNodeIds.STOP, 1, new JsonObject());
                reloadCallId = inserted.id();
                reloadStopId = stop.id();
                var authored = new AbilityProgram(1, selected.id(), selected.name(), CATEGORY,
                        new ProgramGraph(List.of(entryNode, valueNode, inserted, stop),
                                List.of(edge(entryNode.id(), "flow", inserted.id(), "flow"),
                                        edge(valueNode.id(), "value", inserted.id(), "input_1"),
                                        edge(inserted.id(), "flow", stop.id(), "flow"))),
                        selected.editorLayout());
                call("setProgram", new Class<?>[]{AbilityProgram.class, boolean.class}, authored, true);
                check(document().validation().valid(), "Cross-slot package caller did not compile");
                screen.keyPressed(new KeyEvent(InputConstants.KEY_S, 0, InputConstants.MOD_CONTROL));
                next();
            }
            case 3 -> {
                var book = saved(client);
                if (book == null || book.revision() <= revision || book.slot(2).empty()) return;
                client.gui.setScreen(null);
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ExecutePacket(CATEGORY, 2, 1));
                next();
            }
            case 4 -> {
                var trace = traces(client).get(2);
                if (trace == null || trace.isEmpty()) return;
                OBSERVATIONS.put("reload_trace", trace);
                if (trace.stream().noneMatch(step -> step.nodeId() == reloadStopId)) return;
                check(trace.stream().anyMatch(step -> step.nodeId() == reloadCallId),
                        "Completion trace omitted the cross-slot package call");
                CHECKS.add("A restarted server loaded the library. Slot 03 inserted the package created in slot 01, saved the calling graph, and executed the call.");
                finish(client, null);
            }
            default -> throw new IllegalStateException("unexpected reload phase");
        }
    }

    private static final List<String> DIAGNOSTIC_CHAT = new ArrayList<>(), DIAGNOSTIC_OVERLAY = new ArrayList<>();
    private static int diagnosticCast;
    private static long failureResultCount;
    private static AbilityProgram control;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void diagnosticChat(net.neoforged.neoforge.client.event.ClientChatReceivedEvent.System event) {
        if (!DIAGNOSTICS || !ENABLED || finished) return;
        var message = event.getMessage().getString();
        if (message.contains("在服务端执行失败")) {
            (event.isOverlay() ? DIAGNOSTIC_OVERLAY : DIAGNOSTIC_CHAT).add(message);
        }
    }

    private static void verifyDiagnostics(Minecraft client) throws Exception {
        switch (phase) {
            case 0 -> {
                language = client.getLanguageManager().getSelected();
                check("zh_cn".equals(language), "diagnostics require zh_cn in the isolated options");
                client.options.pauseOnLostFocus = false;
                client.gui.setScreen(null);
                client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                client.gui.toastManager().clear();
                manual = delayedDivision(0);
                control = delayedDivision(2);
                pending = server(player -> {
                    var system = AbilitySystemServer.getSystem(player);
                    system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
                    system.setPlayerLevel(player.getUUID(), 5);
                    system.setPlayerBaseMaxCP(player.getUUID(), 100_000);
                    system.setPlayerAvailableCP(player.getUUID(), 100_000);
                    system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
                    var book = ProgramBook.empty(10).replaceSlot(3, manual).replaceSlot(4, control).select(3);
                    check(AbilityProgramDefinitions.require(CATEGORY).compile(manual, Set.of()).valid(),
                            "delayed diagnostic graph must compile");
                    system.getPlayerData(player.getUUID()).setAbilityProgramBook(CATEGORY.toString(),
                            Base64.getEncoder().encodeToString(ProgramBookCodec.encode(book)));
                    return book.revision();
                });
                next();
            }
            case 1 -> {
                if (!pending.isDone() || phaseTicks < 35) return;
                revision = (long) pending.join();
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.RequestPacket(CATEGORY));
                next();
            }
            case 2 -> {
                var book = saved(client);
                if (book == null || book.revision() != revision) return;
                check(manual.equals(book.slot(3).program()) && control.equals(book.slot(4).program()),
                        "saved arithmetic graphs were not synchronized");
                AbilityProgramEditorClient.openEditor();
                if (client.gui.screen() instanceof ModularProgramScreen current) {
                    screen = current;
                    phase = 9; phaseTicks = 0;
                }
            }
            case 9 -> {
                if (phaseTicks < 12) return;
                if (number("slot") != 3) selectSlot(3);
                client.gui.setScreen(null);
                phase = 10; phaseTicks = 0;
            }
            case 10 -> {
                check(client.gui.screen() == null, "manual failure must cast without an open editor");
                ProgramNetworkMetrics.resetCapture(true);
                diagnosticCast = ticks;
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ExecutePacket(CATEGORY, 3, 1));
                phase = 3; phaseTicks = 0;
            }
            case 3 -> {
                if (DIAGNOSTIC_CHAT.isEmpty() && DIAGNOSTIC_OVERLAY.isEmpty()) return;
                check(ticks - diagnosticCast >= 20, "division error arrived before the 60-tick Wait");
                check(DIAGNOSTIC_CHAT.size() == 1 && DIAGNOSTIC_OVERLAY.equals(DIAGNOSTIC_CHAT),
                        "expected exactly one matching message per surface");
                var message = DIAGNOSTIC_CHAT.getFirst();
                check(message.contains("自定义技能槽 4") && message.contains("除数为 0") && message.contains("[#3]"),
                        "missing localized slot, reason or producer: " + message);
                failureResultCount = calls(ProgramNetworkMetrics.snapshot(), "result", "client_result_apply");
                check(failureResultCount == 2, "expected one deferred acknowledgement and one terminal error: " + failureResultCount);
                OBSERVATIONS.put("chat", message);
                OBSERVATIONS.put("action_bar", DIAGNOSTIC_OVERLAY.getFirst());
                OBSERVATIONS.put("ticks_before_failure", ticks - diagnosticCast);
                requestScreenshot("deferred-error-hud");
                next();
            }
            case 4 -> {
                if (!screenshotDone) return;
                client.gui.setScreen(new net.minecraft.client.gui.screens.ChatScreen("", false));
                requestScreenshot("deferred-error-chat");
                next();
            }
            case 5 -> {
                if (!screenshotDone) return;
                client.gui.setScreen(null);
                next();
            }
            case 6 -> {
                if (!(client.gui.screen() instanceof ModularProgramScreen)) {
                    if (client.gui.screen() != null) client.gui.setScreen(null);
                    AbilityProgramEditorClient.openEditor();
                }
                if (!(client.gui.screen() instanceof ModularProgramScreen current)) {
                    var player = Objects.requireNonNull(client.player);
                    check(phaseTicks < 60, "editor unavailable: screen=" + client.gui.screen()
                            + ", client category=" + AbilitySystemClient.category + ", level=" + AbilitySystemClient.getLevel()
                            + ", alive=" + player.isAlive() + ", spectator=" + player.isSpectator());
                    return;
                }
                if (phaseTicks < 12) return;
                screen = current;
                check(number("slot") == 3, "editor did not reopen to the same selected slot");
                check(document().program().id().equals(manual.id())
                                && document().program().graph().edges().equals(manual.graph().edges()),
                        "editor did not load the same saved graph");
                check(number("serverDiagnosticNode") == 3 && screenField("serverVmDiagnostic") == ProgramVmDiagnostic.DIVISION_BY_ZERO
                                && "right".equals(screenField("serverVmPort")),
                        "reopened saved slot failed to restore division at node #3");
                var reason = (String) call("serverDiagnosticText");
                check(reason.contains("除数为 0") && reason.contains("[#3]") && reason.contains("端口：右值"),
                        "editor lost localized diagnostic: " + reason);
                OBSERVATIONS.put("editor", reason);
                requestScreenshot("deferred-error-editor");
                next();
            }
            case 7 -> {
                if (!screenshotDone) return;
                check(calls(ProgramNetworkMetrics.snapshot(), "result", "client_result_apply") == failureResultCount,
                        "failure emitted another result after settlement");
                client.gui.setScreen(null);
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ExecutePacket(CATEGORY, 4, 2));
                next();
            }
            case 8 -> {
                if (phaseTicks == 70) {
                    pending = server(player -> org.academy.internal.common.ability.program.ProgramChatHistory.read(player.getUUID(), 0));
                }
                if (phaseTicks < 70 || !pending.isDone()) return;
                var result = pending.join();
                check("diagnostic-control=3".equals(result), "successful delayed division did not return 3: " + result);
                check(DIAGNOSTIC_CHAT.size() == 1 && DIAGNOSTIC_OVERLAY.size() == 1,
                        "extra failure during successful control");
                var metrics = ProgramNetworkMetrics.snapshot();
                check(calls(metrics, "result", "client_result_apply") == failureResultCount + 2,
                        "successful control must acknowledge and settle exactly once");
                OBSERVATIONS.put("control_result", result);
                OBSERVATIONS.put("network", metrics);
                CHECKS.add("One real delayed division failure per HUD surface, then restored error at the producer in the saved editor.");
                CHECKS.add("Successful delayed division returned exactly 3 and did not add another failure.");
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ExecutePacket(CATEGORY, 3, 3));
                nextToDiagnosticPhase(11);
            }
            case 11 -> {
                if (client.gui.screen() == null) AbilityProgramEditorClient.openEditor();
                if (!(client.gui.screen() instanceof ModularProgramScreen current)) {
                    check(phaseTicks < 40, "could not reopen editor during saved cast");
                    return;
                }
                screen = current;
                check(number("slot") == 3 && DIAGNOSTIC_CHAT.size() == 1, "edit did not precede saved failure");
                var result = document().configureNode(5, diagnosticInteger(5, 2).configuration());
                check(result.successful(), "could not edit the divisor in the local draft");
                call("install", new Class<?>[]{ProgramEditorDocument.class, boolean.class}, result.document(), true);
                var showRunTrace = ModularProgramScreen.class.getDeclaredField("showRunTrace");
                showRunTrace.setAccessible(true);
                showRunTrace.setBoolean(current, true); // Keep the isolated integrated server ticking in the editor.
                check(!current.isPauseScreen(), "isolated editor paused the saved cast");
                next();
            }
            case 12 -> {
                if (DIAGNOSTIC_CHAT.size() < 2 || DIAGNOSTIC_OVERLAY.size() < 2) return;
                check(DIAGNOSTIC_CHAT.size() == 2 && DIAGNOSTIC_CHAT.equals(DIAGNOSTIC_OVERLAY)
                                && DIAGNOSTIC_CHAT.get(1).contains("除数为 0"),
                        "saved run should still emit one localized error to each HUD surface");
                assertCleanDiagnosticDraft();
                var book = saved(client);
                check(book != null && manual.equals(book.slot(3).program()), "the draft was accidentally saved");
                requestScreenshot("unsaved-draft-after-saved-error");
                next();
            }
            case 13 -> {
                if (!screenshotDone) return;
                client.gui.setScreen(null);
                next();
            }
            case 14 -> {
                if (client.gui.screen() == null) AbilityProgramEditorClient.openEditor();
                if (!(client.gui.screen() instanceof ModularProgramScreen current)) return;
                if (phaseTicks < 12) return;
                screen = current;
                check(number("slot") == 3, "dirty draft did not reopen on the same slot");
                assertCleanDiagnosticDraft();
                check(DIAGNOSTIC_CHAT.size() == 2 && DIAGNOSTIC_OVERLAY.size() == 2,
                        "late failure emitted duplicate messages");
                CHECKS.add("A saved delayed cast failed once in chat and HUD without marking the corrected unsaved draft, including after reopening.");
                finish(client, null);
            }
            default -> throw new IllegalStateException("unexpected diagnostics phase: " + phase);
        }
    }

    private static void nextToDiagnosticPhase(int nextPhase) {
        phase = nextPhase;
        phaseTicks = 0;
    }

    private static void assertCleanDiagnosticDraft() throws Exception {
        var divisor = document().program().graph().nodes().stream().filter(node -> node.id() == 5).findFirst().orElseThrow();
        check(divisor.configuration().getAsJsonObject().get("value").getAsInt() == 2,
                "editor lost the unsaved nonzero divisor");
        check(number("serverDiagnosticNode") == -1 && screenField("serverVmDiagnostic") == ProgramVmDiagnostic.NONE
                        && ((List<?>) screenField("runTrace")).isEmpty(),
                "a failure from the saved graph was applied to the modified draft");
    }

    private static AbilityProgram delayedDivision(int divisor) {
        var entry = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entries().stream()
                .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
        var arithmetic = new JsonObject();
        arithmetic.addProperty("type", "integer");
        arithmetic.addProperty("operator", "divide");
        var output = new JsonObject();
        output.addProperty("value_type", "integer");
        output.addProperty("text", "diagnostic-control={value}");
        return new AbilityProgram(1, UUID.randomUUID(), "Delayed integer division", CATEGORY,
                new ProgramGraph(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        new ProgramGraph.Node(1, CommonProgramNodeIds.WAIT, 1, new JsonObject()),
                        diagnosticInteger(2, 60),
                        new ProgramGraph.Node(3, CommonProgramNodeIds.NUMERIC_ARITHMETIC, 1, arithmetic),
                        diagnosticInteger(4, 6), diagnosticInteger(5, divisor),
                        new ProgramGraph.Node(6, CommonProgramNodeIds.DEBUG_OUTPUT, 1, output)
                ), List.of(edge(0, "flow", 1, "flow"), edge(2, "value", 1, "ticks"),
                        edge(1, "flow", 6, "flow"), edge(4, "value", 3, "left"),
                        edge(5, "value", 3, "right"), edge(3, "result", 6, "value"))),
                new ProgramEditorLayout(Map.of(0, new ProgramEditorLayout.NodePosition(40, 65),
                        1, new ProgramEditorLayout.NodePosition(245, 65),
                        2, new ProgramEditorLayout.NodePosition(40, 255),
                        3, new ProgramEditorLayout.NodePosition(470, 245),
                        4, new ProgramEditorLayout.NodePosition(245, 250),
                        5, new ProgramEditorLayout.NodePosition(245, 400),
                        6, new ProgramEditorLayout.NodePosition(690, 65))));
    }

    private static ProgramGraph.Node diagnosticInteger(int id, int value) {
        var configuration = new JsonObject();
        configuration.addProperty("type", "integer");
        configuration.addProperty("value", Integer.toString(value));
        return new ProgramGraph.Node(id, CommonProgramNodeIds.SCALAR_CONSTANT, 1, configuration);
    }

    private static ProgramBook storedBook(ServerPlayer player) {
        var data = AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID());
        var blob = data.getAbilityProgramBook(CATEGORY.toString());
        var decoded = ProgramBookCodec.decode(Base64.getDecoder().decode(blob));
        check(decoded.valid(), "Server player data is not a persisted program book");
        return decoded.book();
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
        int tabWidth = Math.max(11, (width - 8) / ProgramEditorNodeCatalog.Group.values().length);
        var tabY = canvasY + numberCall("getPaletteTabOffset") + 4;
        clickAt(x + 7 + tabWidth * ProgramEditorNodeCatalog.Group.ACTION.ordinal(), tabY);
        var actions = paletteCards().stream().flatMap(card -> card.members().stream()).toList();
        var firstAbilityAction = actions.stream().dropWhile(entry -> !entry.categoryRestricted()).toList();
        check(!firstAbilityAction.isEmpty() && firstAbilityAction.size() < actions.size()
                        && firstAbilityAction.stream().allMatch(ProgramEditorNodeCatalog.Entry::categoryRestricted),
                "The Action tab did not show common actions before Accelerator actions");
        check(firstAbilityAction.stream().anyMatch(entry -> entry.id().equals(AcceleratorProgramNodeIds.DISPLACE_TARGET)),
                "The Action tab did not show target displacement");
        CHECKS.add("The Advanced Action tab displays common actions before the Accelerator's actions.");
        clickAt(x + 7 + tabWidth * ProgramEditorNodeCatalog.Group.COLLECTION.ordinal(), tabY);
        check(paletteCards().stream().limit(3).map(card -> card.members().getFirst().id().getPath()).toList()
                .equals(List.of("program/core/collection/factor_union", "program/core/collection/factor_intersection",
                        "program/core/collection/factor_difference")), "Collection palette rows disagree with the worksheet");
        CHECKS.add("The actual Advanced collection tab opens with union, intersection and difference in worksheet order.");
    }

    private static void setPaletteSearch(String text) throws Exception {
        var search = screenField("search");
        search.getClass().getMethod("setText", String.class).invoke(search, text);
    }

    private static void assertTargetPaletteNode(String path, String english, String chinese) throws Exception {
        setPaletteSearch(language.equals("zh_cn") ? chinese : english);
        check(paletteCards().stream().flatMap(card -> card.members().stream())
                .anyMatch(entry -> entry.group() == ProgramEditorNodeCatalog.Group.TARGET
                        && entry.id().equals(AcademyCraft.academy("program/core/query/" + path))),
                "Localized search could not find " + path);
    }

    private static ProgramEditorNodeCatalog.Entry vectorPortFixture(String path) throws Exception {
        var entry = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(AcademyCraft.academy("program/" + path));
        check(call("addNode", new Class<?>[]{ProgramEditorNodeCatalog.Entry.class, double.class, double.class},
                entry, 360.0, 245.0) != null, "Could not add vector port fixture " + path);
        return entry;
    }

    private static void assertPortName(ProgramEditorNodeCatalog.Entry entry, ProgramPortDefinition port,
                                       String english, String chinese) throws Exception {
        check(port.type().equals(ProgramValueTypes.VECTOR), "Fixture must use a unified vector port");
        var companion = field(null, ModularProgramScreen.class, "Companion");
        var method = companion.getClass().getDeclaredMethod("portLabel",
                ProgramEditorNodeCatalog.Entry.class, String.class, ProgramValueType.class, com.google.gson.JsonElement.class);
        method.setAccessible(true);
        var label = (Component) method.invoke(companion, entry, port.name(), port.type(), entry.defaultConfiguration());
        check(label.getString().equals(language.equals("zh_cn") ? chinese : english),
                "Wrong label for " + port.name() + ": " + label.getString());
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
        var dialog = screenField("packageDialog");
        for (var key : List.of("insert", "edit", "delete")) {
            check(Boolean.FALSE.equals(call("packageControlEnabled", new Class<?>[]{dialog.getClass(), String.class}, dialog, key)),
                    "An empty library enabled " + key);
        }
    }

    private static void checkTeleportInspector() throws Exception {
        var catalog = AbilityProgramDefinitions.require(TELEPORT).editorCatalog();
        var entry = catalog.entry(TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT);
        check(entry != null && entry.visible(), "Missing placement/collection node");
        for (var retired : List.of("factor_block_item_teleport", "factor_structure_teleport")) {
            check(catalog.entry(AcademyCraft.academy("program/core/action/" + retired)) == null,
                    "Retired teleport node remains available: " + retired);
        }
        check(call("addNode", new Class<?>[]{ProgramEditorNodeCatalog.Entry.class, double.class, double.class},
                entry, 360.0, 245.0) != null, "Could not add placement/collection node");
        var node = call("node", new Class<?>[]{int.class}, number("selectedNode"));
        var companion = field(null, ModularProgramScreen.class, "Companion");
        var display = companion.getClass().getDeclaredMethod("configurationDisplayValue", node.getClass(),
                String.class, com.google.gson.JsonElement.class);
        display.setAccessible(true);
        var complex = (Component) display.invoke(companion, node, "mode", new com.google.gson.JsonArray());
        check(complex.getString().isEmpty(), "The canvas tried to format an array as a scalar");
        check(configuredFields().equals(List.of("mode", "impact_damage")), "Placement mode lacks the damage toggle");
        var row = companion.getClass().getDeclaredMethod("configurationRowHeight", node.getClass(), String.class, int.class);
        row.setAccessible(true);
        int modeHeight = (Integer) row.invoke(companion, node, "mode", numberCall("inspectorWidth") - 10);
        int damageRow = configurationTop(entry.id()) + modeHeight;
        clickAt(numberCall("inspectorX") + 12, damageRow + 15);
        check(document().program().graph().nodes().getLast().configuration().getAsJsonObject()
                .get("impact_damage").getAsBoolean(), "Placement damage toggle did not apply");
        check(configuredFields().equals(List.of("mode", "impact_damage", "power")), "Placement damage did not show power");
        node = call("node", new Class<?>[]{int.class}, number("selectedNode"));
        int damageHeight = (Integer) row.invoke(companion, node, "impact_damage", numberCall("inspectorWidth") - 10);
        clickAt(numberCall("inspectorX") + 12, damageRow + damageHeight + 15);
        check(document().program().graph().nodes().getLast().configuration().getAsJsonObject()
                .get("power").getAsFloat() < 1.0f, "Placement damage power slider did not change the configuration");
    }

    @SuppressWarnings("unchecked")
    private static void seedCrossWorldTeleportCache(Minecraft client) throws Exception {
        var entry = new ProgramGraph.Node(0, BaseAbilityProgramDefinition.entryId(TELEPORT), 1, new JsonObject());
        var stop = new ProgramGraph.Node(1, CommonProgramNodeIds.STOP, 1, new JsonObject());
        var valid = new AbilityProgram(1, UUID.randomUUID(), "Cross-world stop", TELEPORT,
                new ProgramGraph(List.of(entry, stop), List.of(edge(0, "flow", 1, "flow"))), ProgramEditorLayout.EMPTY);
        var obsolete = new ProgramGraph.Node(0, AcademyCraft.academy("program/core/action/factor_block_item_teleport"),
                1, new JsonObject());
        var removed = new AbilityProgram(1, UUID.randomUUID(), "Old block teleport", TELEPORT,
                new ProgramGraph(List.of(obsolete), List.of()), ProgramEditorLayout.EMPTY);
        var cache = ProgramBook.empty(10).replaceSlot(8, valid).replaceSlot(9, removed);
        var clientConfig = field(null, AbilityProgramEditorClient.class, "config");
        var books = (Map<String, String>) field(clientConfig, clientConfig.getClass(), "programBooks");
        books.put(PrecisionSmokeSupport.playerId(client) + "|" + TELEPORT,
                Base64.getEncoder().encodeToString(ProgramBookCodec.encode(cache)));
    }

    private static List<?> configuredFields() throws Exception {
        var node = call("node", new Class<?>[]{int.class}, number("selectedNode"));
        var companion = field(null, ModularProgramScreen.class, "Companion");
        var fields = companion.getClass().getDeclaredMethod("configurationFields", node.getClass());
        fields.setAccessible(true);
        return (List<?>) fields.invoke(companion, node);
    }

    private static void checkInlineVectorAndStructureSelector() throws Exception {
        var graphBefore = graphBeforeVectorControls;
        var constructor = Objects.requireNonNull(
                AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(CommonProgramNodeIds.VECTOR_CONSTRUCT));
        check(configuredFields().equals(List.of("x", "y", "z")), "Vector constructor is missing inline fields");
        var base = constructor.defaultSchema().input("vector").orElseThrow();
        check(!base.required(), "Vector constructor requires a base vector");
        assertPortName(constructor, base, "Vector", "向量");
        clickAt(numberCall("inspectorX") + 20, configurationTop(constructor) + 16);
        screen.keyPressed(new KeyEvent(InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL));
        for (int codepoint : "-2.5".codePoints().toArray()) {
            check(screen.charTyped(new CharacterEvent(codepoint)), "Vector component field rejected a character");
        }
        check(document().program().graph().nodes().getLast().configuration().getAsJsonObject()
                .get("x").getAsDouble() == -2.5, "Vector component field did not save a signed decimal");
        call("unfocusConfigurationInputs");
        for (int undo = 0; undo < 5 && !document().program().graph().equals(graphBefore); undo++) {
            screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
        }

        var push = vectorPortFixture("core/action/factor_vector_push");
        var selected = call("node", new Class<?>[]{int.class}, number("selectedNode"));
        var selector = call("targetSelectorBounds", new Class<?>[]{selected.getClass()}, selected);
        check(screen.mouseScrolled(rect(selector, "x") + rect(selector, "width") / 2.0,
                rect(selector, "y") + rect(selector, "height") / 2.0, 0, -1), "Push selector did not consume mouse wheel");
        var config = document().program().graph().nodes().getLast().configuration().getAsJsonObject();
        var schema = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().schema(push.id(), config);
        check(config.get("kind").getAsString().equals("structure")
                && schema != null && schema.input("structure").isPresent()
                && schema.input("entity").isEmpty(), "Push selector did not switch the target port to structures");
        screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
        screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
        check(document().program().graph().equals(graphBefore), "Editor fixtures changed the program");
        CHECKS.add("Inline vector input accepted a signed decimal and the push selector switched to a structure port.");
    }

    private static int configurationTop(Identifier node) throws Exception {
        return configurationTop(AbilityProgramDefinitions.require(TELEPORT).editorCatalog().entry(node));
    }

    private static int configurationTop(ProgramEditorNodeCatalog.Entry entry) throws Exception {
        var description = (Component) call("nodeDescription", new Class<?>[]{ProgramEditorNodeCatalog.Entry.class}, entry);
        int descriptionHeight = ProgramUiGraphics.Companion.wrappedHeight(description.getString(),
                numberCall("inspectorWidth") - 10, ProgramUiGraphics.BODY_FONT_SIZE, 9);
        var companion = field(null, ModularProgramScreen.class, "Companion");
        var offset = companion.getClass().getDeclaredMethod("inspectorConfigurationOffset", int.class);
        offset.setAccessible(true);
        return number("canvasY") + (Integer) offset.invoke(companion, descriptionHeight);
    }

    private static void clickPackageControl(String key) throws Exception {
        var bounds = call("packageBounds");
        var controls = (List<?>) call("packageControls", new Class<?>[]{bounds.getClass()}, bounds);
        var control = controls.stream().map(value -> (kotlin.Pair<?, ?>) value)
                .filter(pair -> pair.getFirst().equals(key)).findFirst().orElseThrow().getSecond();
        clickAt(rect(control, "x") + rect(control, "width") / 2.0,
                rect(control, "y") + rect(control, "height") / 2.0);
    }

    private static ProgramPackage smokePackage() throws Exception {
        return (ProgramPackage) ((Map<?, ?>) screenField("packages")).get("smoke_wait");
    }

    private static void addNodeToPackage() throws Exception {
        var text = AbilityProgramDefinitions.require(CATEGORY).editorCatalog().entry(CommonProgramNodeIds.TEXT_CONSTANT);
        check(call("addNode", new Class<?>[]{ProgramEditorNodeCatalog.Entry.class, double.class, double.class},
                text, 350.0, 155.0) != null, "The package body could not be edited");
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
        var decoded = ProgramPackageNodes.decodeCall(call);
        check(decoded != null && decoded.name().equals("smoke_wait"),
                "Typed package name was not stored");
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
        var states = (Map<?, ?>) field(null, AbilityProgramEditorClient.class, "STATES");
        return states.get(PrecisionSmokeSupport.playerId(client) + "|" + CATEGORY);
    }
    private static ProgramBook saved(Minecraft client) throws Exception {
        var state = state(client); return state == null ? null : (ProgramBook) field(state, state.getClass(), "saved");
    }
    private static ProgramBook saved(Minecraft client, Identifier category) throws Exception {
        var states = (Map<?, ?>) field(null, AbilityProgramEditorClient.class, "STATES");
        var state = states.get(PrecisionSmokeSupport.playerId(client) + "|" + category);
        return state == null ? null : (ProgramBook) field(state, state.getClass(), "saved");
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
            report.put("scope", Boolean.getBoolean("academy.precisionIdentityPagesSmoke") ? List.of("Integrated-server block, entity and Sable structure box selection")
                    : Boolean.getBoolean("academy.precisionBoxPagesSmoke") ? List.of("Integrated-server block selection and filter executors")
                    : Boolean.getBoolean("academy.vectorDeliverySmoke") ? List.of("Integrated-server vector delivery node and physical block flight")
                    : DIAGNOSTICS ? List.of("One isolated zh_cn integrated client/server using real request and execute packets",
                    "Two HUD surfaces and saved-slot editor restoration; no external server or source save modified")
                    : List.of("One real integrated client/server, saved revision and actual Misaka request/execute/observe/status handlers",
                    "Real template picker, editable sample graph, static preview and run monitor; no gameplay action executes in preview",
                    "Integrated local transport, not TCP/WAN or multiplayer throughput; source world remains untouched",
                    "Old-token/revision/dimension rejection is covered separately by unit tests, not simulated here"));
            report.put("error", failure == null ? "" : failure.toString());
            Files.writeString(isolated(client).resolve("precision-query-play-" + language
                            + (DIAGNOSTICS ? "-diagnostics" : RELOAD ? "-reload" : "") + "-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        } catch (Throwable writeFailure) { AcademyCraft.LOGGER.error("PRECISION_QUERY_PLAY_REPORT_FAILED", writeFailure); }
        ProgramNetworkMetrics.resetCapture(false);
        if (failure != null) AcademyCraft.LOGGER.error("PRECISION_QUERY_PLAY_FAILED", failure);
        else AcademyCraft.LOGGER.info("PRECISION_QUERY_PLAY_PASSED language={}", language);
        client.stop();
    }
    private static void check(boolean value, String detail) { if (!value) throw new IllegalStateException(detail); }
}
