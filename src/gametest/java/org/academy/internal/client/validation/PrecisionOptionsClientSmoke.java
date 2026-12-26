package org.academy.internal.client.validation;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.gui.screen.ScreenDispatcher;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.client.gui.widget.ScrollPanelWidget;
import org.academy.api.client.gui.widget.Widget;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.internal.client.ability.mentalout.ModularProgramEditorSession;
import org.academy.internal.client.ability.mentalout.ModularProgramScreen;
import org.academy.internal.client.ability.mentalout.ProgramUiGraphics;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.jspecify.annotations.NonNull;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Real inspector, input dispatch and document edits without a world or a server. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class PrecisionOptionsClientSmoke {
    private static final String ORIGINAL = "academy:program_type/world_position_set";
    private static final boolean ENABLED = Boolean.getBoolean("academy.precisionOptionsSmoke");
    private static final boolean TELEPORT = Boolean.getBoolean("academy.relativeTeleportSmoke");
    private static final boolean SPATIAL = Boolean.getBoolean("academy.spatialSelectionSmoke");
    private static final Identifier NEARBY = AcademyCraft.academy("program/core/query/factor_nearby");
    private static ModularProgramScreen screen;
    private static Session session;
    private static CompletableFuture<Void> capture = CompletableFuture.completedFuture(null);
    private static int ticks, step;
    private static float searchY;
    private static boolean done;

    private PrecisionOptionsClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || done) return;
        var client = Minecraft.getInstance();
        try {
            if (++ticks > 1200) throw new AssertionError("Timeout at step " + step + ": " + client.gui.screen());
            if (screen == null) {
                if (!client.isGameLoadFinished() || client.gui.overlay() != null
                        || !(client.gui.screen() instanceof TitleScreen)) return;
                check(client.gameDirectory.toPath().toRealPath().getFileName().toString().startsWith("precision-options-"),
                        "Expected an isolated game directory");
                session = new Session(SPATIAL ? Session.legacySelection() : TELEPORT ? Session.legacyTeleport() : Session.fixture());
                screen = new ModularProgramScreen(session);
                client.gui.setScreen(screen);
                inspect(0);
                ticks = 0;
                return;
            }
            if (ticks % 12 != 0 || !capture.isDone()) return;
            capture.join();
            check(client.gui.screen() == screen, "Editor closed unexpectedly");
            if (SPATIAL) {
                switch (step++) {
                    case 0 -> clickOption(NEARBY, 1);
                    case 1 -> {
                        check(popup() != null, "Missing entity type dropdown");
                        screenshot("entity-types");
                    }
                    case 2 -> {
                        typeQuery(Component.translatable("screen.academy.program.configuration.entity_type.player").getString());
                        key(InputConstants.KEY_RETURN);
                        check(popup() == null && type(0).equals("player"), "Player filter not persisted");
                    }
                    case 3 -> screenshot("player-selection");
                    case 4 -> {
                        done = true;
                        AcademyCraft.LOGGER.info("SPATIAL_SELECTION_SMOKE_PASSED");
                        client.stop();
                    }
                }
                return;
            }
            if (TELEPORT) {
                verifyRelativeMode(client);
                return;
            }
            switch (step++) {
                case 0 -> open();
                case 1 -> {
                    var popup = popup();
                    check(popup.getAbsoluteX() >= 0 && popup.getAbsoluteY() >= 0
                            && popup.getAbsoluteX() + popup.getWidth() <= screen.getRoot().getWidth()
                            && popup.getAbsoluteY() + popup.getHeight() <= screen.getRoot().getHeight(), "Popup outside screen");
                    check(list().getScrollY() > 0, "Current variable type was not revealed");
                    searchY = popup.getChildren().get("search").getAbsoluteY();
                    screenshot("current");
                }
                case 2 -> {
                    var list = list();
                    var offset = list.getScrollY();
                    screen.mouseScrolled(list.getAbsoluteX() + 6, list.getAbsoluteY() + 6, 0, 1);
                    check(list.getScrollY() < offset, "Wheel did not scroll the list");
                    key(InputConstants.KEY_PAGEUP);
                    key(InputConstants.KEY_ESCAPE);
                    check(popup() == null && type(0).equals(ORIGINAL), "Escape committed an edit");
                    open();
                }
                case 3 -> {
                    var name = nameInput();
                    click(name.getAbsoluteX() + 4, name.getAbsoluteY() + 27 + 6);
                    check(popup() == null && !name.isFocused(), "Outside click fell through");
                    open();
                    typeQuery("not-a-type");
                    key(InputConstants.KEY_RETURN);
                    check(popup() != null && type(0).equals(ORIGINAL), "Empty results accepted Enter");
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL));
                    typeQuery(Component.translatable("screen.academy.program.configuration.value_type.direction").getString());
                }
                case 4 -> {
                    check(list().getHeight() == 32, "Filtered list retained empty rows");
                    check(popup().getChildren().get("search").getAbsoluteY() == searchY, "Filtering moved the search box");
                    screenshot("filtered");
                }
                case 5 -> {
                    key(InputConstants.KEY_DOWN);
                    key(InputConstants.KEY_RETURN);
                    check(popup() == null && type(0).equals("academy:program_type/direction_set"), "Keyboard selection failed");
                    open();
                    key(InputConstants.KEY_RETURN);
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL));
                    check(type(0).equals(ORIGINAL), "Undo did not restore the original type");
                    inspect(1);
                }
                case 6 -> {
                    var name = nameInput();
                    click(name.getAbsoluteX() + name.getWidth() - 6, name.getAbsoluteY() + 27 + 6);
                    check(popup() == null && type(1).endsWith("/boolean"), "Short type list stopped wrapping");
                    inspect(2);
                }
                case 7 -> {
                    open();
                    typeQuery("program_type/vector");
                }
                case 8 -> {
                    var list = list();
                    click(list.getAbsoluteX() + 12, list.getAbsoluteY() + 6);
                    check(popup() == null && type(2).endsWith("/boolean") && session.program.graph().edges().size() == 1,
                            "Incompatible type broke the connected boolean input");
                    inspect(0);
                }
                case 9 -> {
                    open();
                    typeQuery("program_type/vector");
                }
                case 10 -> {
                    var list = list();
                    click(list.getAbsoluteX() + 12, list.getAbsoluteY() + 6);
                    check(popup() == null && type(0).endsWith("/vector"), "Mouse selection failed");
                    done = true;
                    AcademyCraft.LOGGER.info("PRECISION_OPTIONS_SMOKE_PASSED");
                    client.stop();
                }
            }
        } catch (Throwable failure) {
            done = true;
            AcademyCraft.LOGGER.error("Precision option smoke failed at step " + step, failure);
            client.stop();
        }
    }

    private static void verifyRelativeMode(Minecraft client) throws ReflectiveOperationException {
        switch (step++) {
            case 0 -> screenshot("relative-legacy");
            case 1 -> {
                stepRelativeMode();
                check("target".equals(relativeMode()), "Legacy teleport was not in caster mode");
            }
            case 2 -> screenshot("relative-target");
            case 3 -> {
                stepRelativeMode();
                check("caster".equals(relativeMode()), "Could not switch back to caster mode");
                done = true;
                AcademyCraft.LOGGER.info("PRECISION_OPTIONS_SMOKE_PASSED");
                client.stop();
            }
        }
    }

    private static String relativeMode() {
        return session.program.graph().nodes().getFirst().configuration().getAsJsonObject().get("mode").getAsString();
    }

    private static void stepRelativeMode() throws ReflectiveOperationException {
        clickOption(CommonProgramNodeIds.RELATIVE_TELEPORT, 0);
    }

    private static void clickOption(Identifier node, int row) throws ReflectiveOperationException {
        var x = ModularProgramScreen.class.getDeclaredMethod("inspectorX");
        var width = ModularProgramScreen.class.getDeclaredMethod("inspectorWidth");
        var y = ModularProgramScreen.class.getDeclaredMethod("inspectorConfigY", int.class);
        x.setAccessible(true);
        width.setAccessible(true);
        y.setAccessible(true);
        var entry = Objects.requireNonNull(AbilityProgramDefinitions.require(TeleportProgramNodeCatalog.TELEPORT).editorCatalog()
                .entry(node));
        int height = ProgramUiGraphics.wrappedHeight(Component.translatable(entry.descriptionTranslationKey()).getString(),
                (int) width.invoke(screen) - 10, ProgramUiGraphics.BODY_FONT_SIZE, 9);
        click((int) x.invoke(screen) + 10, (int) y.invoke(screen, height) + 16 + row * 27);
    }

    private static void inspect(int node) throws ReflectiveOperationException {
        var select = ModularProgramScreen.class.getDeclaredMethod("selectNode", int.class);
        select.setAccessible(true);
        select.invoke(screen, node);
        var drawer = ModularProgramScreen.class.getDeclaredField("rightDrawerOpen");
        drawer.setAccessible(true);
        drawer.setBoolean(screen, true);
    }

    private static FrameLayoutWidget inputs() {
        return (FrameLayoutWidget) screen.getRoot().getChildren().get("input_layer");
    }

    private static Widget nameInput() {
        return inputs().getChildren().get("configuration_input_name");
    }

    private static FrameLayoutWidget popup() {
        return (FrameLayoutWidget) inputs().getChildren().get("option_popup");
    }

    private static ScrollPanelWidget list() {
        return (ScrollPanelWidget) popup().getChildren().get("options");
    }

    private static void open() {
        var name = nameInput();
        click(name.getAbsoluteX() + name.getWidth() / 2, name.getAbsoluteY() + 27 + 6);
        check(popup() != null && popup().getChildren().get("search").isFocused(), "Dropdown did not focus its search");
    }

    private static void click(double x, double y) {
        var event = new MouseButtonEvent(x, y, new MouseButtonInfo(0, 0));
        screen.mouseClicked(event, false);
        screen.mouseReleased(event);
    }

    private static void key(int code) {
        screen.keyPressed(new KeyEvent(code, 0, 0));
    }

    private static void typeQuery(String text) {
        text.codePoints().forEach(code -> screen.charTyped(new CharacterEvent(code)));
    }

    private static String type(int index) {
        return session.program.graph().nodes().get(index).configuration().getAsJsonObject().get("type").getAsString();
    }

    private static void screenshot(String name) {
        capture = new CompletableFuture<>();
        Screenshot.takeScreenshot(ScreenDispatcher.Companion.getRenderTarget(), image -> {
            try (image) {
                var directory = Files.createDirectories(Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots"));
                image.writeToFile(directory.resolve(name + ".png"));
                capture.complete(null);
            } catch (Throwable failure) {
                capture.completeExceptionally(failure);
            }
        });
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private static final class Session implements ModularProgramEditorSession {
        private final AbilityProgram initial;
        private AbilityProgram program;

        private Session(AbilityProgram initial) {
            this.initial = initial;
            this.program = initial;
        }

        private static AbilityProgram legacySelection() {
            var config = new com.google.gson.JsonObject();
            config.addProperty("kind", "entity");
            var node = new ProgramGraph.Node(0, NEARBY, 1, config);
            return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(), "Selection",
                    TeleportProgramNodeCatalog.TELEPORT, new ProgramGraph(List.of(node), List.of()),
                    new ProgramEditorLayout(Map.of(0, new ProgramEditorLayout.NodePosition(0, 0))));
        }

        private static AbilityProgram legacyTeleport() {
            var definition = AbilityProgramDefinitions.require(TeleportProgramNodeCatalog.TELEPORT);
            var id = CommonProgramNodeIds.RELATIVE_TELEPORT;
            var entry = Objects.requireNonNull(definition.editorCatalog().entry(id));
            var node = new ProgramGraph.Node(0, id, entry.type().schemaVersion(),
                    new com.google.gson.JsonObject());
            return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(), "Teleport",
                    definition.category(), new ProgramGraph(List.of(node), List.of()),
                    new ProgramEditorLayout(Map.of(0, new ProgramEditorLayout.NodePosition(0, 0))));
        }

        private static AbilityProgram fixture() {
            var nodes = List.of(variable(0, CommonProgramNodeIds.VARIABLE_SET),
                    variable(1, CommonProgramNodeIds.SHARED_VARIABLE_SET),
                    variable(2, CommonProgramNodeIds.VARIABLE_SET), variable(3, CommonProgramNodeIds.BOOLEAN_CONSTANT));
            var edge = new ProgramGraph.Edge(new ProgramGraph.Endpoint(3, "value"), new ProgramGraph.Endpoint(2, "value"));
            return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(), "Inspector",
                    AbilityProgramDefinitions.mentalout().category(), new ProgramGraph(nodes, List.of(edge)),
                    new ProgramEditorLayout(Map.of(0, new ProgramEditorLayout.NodePosition(0, 0),
                            1, new ProgramEditorLayout.NodePosition(140, 0),
                            2, new ProgramEditorLayout.NodePosition(140, 100),
                            3, new ProgramEditorLayout.NodePosition(0, 100))));
        }

        private static ProgramGraph.Node variable(int id, Identifier type) {
            var entry = Objects.requireNonNull(AbilityProgramDefinitions.mentalout().editorCatalog().entry(type));
            var config = entry.defaultConfiguration().getAsJsonObject().deepCopy();
            if (id == 0) config.addProperty("type", ORIGINAL);
            return new ProgramGraph.Node(id, type, entry.type().schemaVersion(), config);
        }

        @Override public @NonNull Component title() { return Component.translatable("screen.academy.program.editor.title", TELEPORT ? "Teleport" : "Mental Out"); }
        @Override public boolean precisionRules() { return true; }
        @Override public int slotCount() { return 10; }
        @Override public int selectedSlot() { return 0; }
        @Override public long revision() { return 0; }
        @Override public @NonNull AbilityProgram editableProgram(int slot) { return program; }
        @Override public @NonNull AbilityProgram emptyProgram(int slot) { return initial; }
        @Override public AbilityProgram restoredProgram(int slot) { return initial; }
        @Override public @NonNull Set<Identifier> capabilities() { return Set.of(); }
        @Override public void updateLocalProgram(int slot, @NonNull AbilityProgram updated) { program = updated; }
        @Override public void selectSlot(int slot) {}
        @Override public void saveProgram(int slot, AbilityProgram updated, long expectedRevision) {}
        @Override public void closed(@NonNull ModularProgramScreen screen) {}
    }
}
