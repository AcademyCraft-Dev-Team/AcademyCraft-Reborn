package org.academy.internal.client.ability.meltdowner;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.api.client.gui.widget.BlendQuadWidget;
import org.academy.api.client.gui.widget.FrameLayoutWidget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.*;
import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.*;

/** Compact neutral instrument panel over UiScreen's shared world blur. */
public final class ZeroDimensionTransferScreen extends UiScreen {
    private enum Page { ADDRESS, SELECTION, MARKS, CONSENT, TARGETS }
    private static final int ROW = 24;
    private State state;
    private Settings draft;
    private Page page;
    private int left, top, panelWidth, panelHeight, bodyTop, bodyBottom, rows, scroll;
    private final Map<String, EditBox> fields = new HashMap<>();
    private final List<Field> inputs = new ArrayList<>();
    private final List<ActionButton> buttons = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private String localError = "";
    private String markName = "";
    private String playerName = "";
    private int selectedMark = -1;

    public ZeroDimensionTransferScreen(State state) {
        super(Component.translatable("screen.academy.zero_transfer.title"));
        this.state = state;
        draft = state.settings();
        page = state.session() != null && state.session().status()
                == org.academy.api.server.ability.spatial.SpatialTransferOperations.Status.SELECTING ? Page.TARGETS : Page.ADDRESS;
    }

    public void accept(State next) {
        boolean changed = !state.settings().equals(next.settings()) || !state.marks().equals(next.marks())
                || !state.consent().equals(next.consent()) || state.session() == null && next.session() != null
                || state.session() != null && next.session() != null && !state.session().candidates().equals(next.session().candidates());
        if (!state.settings().equals(next.settings())) draft = next.settings();
        state = next;
        localError = "";
        if (next.session() != null && next.session().status()
                == org.academy.api.server.ability.spatial.SpatialTransferOperations.Status.SELECTING && page != Page.TARGETS) {
            page = Page.TARGETS;
            changed = true;
        }
        if (changed && minecraft != null) rebuild();
    }

    @Override protected void onInit() {
        left = 8;
        panelWidth = Math.min(580, width - 16);
        panelHeight = Math.min(350, height - 16);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        bodyTop = top + 54;
        bodyBottom = top + panelHeight - 46;
        var background = new BlendQuadWidget();
        background.setAlpha(.45f);
        background.setDrawLine(false);
        background.setLayoutParams(new FrameLayoutWidget.LayoutParams().width(panelWidth).height(panelHeight).marginLeft(left).marginTop(top));
        getRoot().addChild("zero_transfer_panel", background);
        rebuild();
    }

    private void rebuild() {
        clearWidgets();
        fields.clear(); inputs.clear(); buttons.clear(); labels.clear();
        rows = 0;
        int tabWidth = (panelWidth - 20) / Page.values().length;
        for (var tab : Page.values()) {
            int index = tab.ordinal();
            fixed(left + 10 + index * tabWidth, top + 27, tabWidth - 2, 18,
                    text("page." + tab.name().toLowerCase(java.util.Locale.ROOT)), () -> true, () -> changePage(tab));
        }
        switch (page) {
            case ADDRESS -> address();
            case SELECTION -> selection();
            case MARKS -> marks();
            case CONSENT -> consent();
            case TARGETS -> targets();
        }
        int controlWidth = (panelWidth - 26) / 4;
        fixed(left + 10, top + panelHeight - 25, controlWidth, 18, text("save"),
                () -> state.enabled() && !ZeroDimensionTransferClient.active(), () -> command(Action.SAVE, "", -1, null));
        fixed(left + 14 + controlWidth, top + panelHeight - 25, controlWidth, 18, text("prepare"),
                () -> state.enabled() && !ZeroDimensionTransferClient.active(), () -> command(Action.PREPARE, "", -1, null));
        fixed(left + 18 + controlWidth * 2, top + panelHeight - 25, controlWidth, 18, text("commit"),
                () -> state.session() != null && state.session().status()
                        == org.academy.api.server.ability.spatial.SpatialTransferOperations.Status.READY,
                () -> command(Action.COMMIT, "", -1, null));
        fixed(left + 22 + controlWidth * 3, top + panelHeight - 25, controlWidth, 18, text("cancel"),
                ZeroDimensionTransferClient::active, () -> command(Action.CANCEL, "", -1, null));
        scroll = Math.min(scroll, Math.max(0, rows - visibleRows()));
        layout();
    }

    private void changePage(Page next) {
        try {
            draft = read();
            page = next;
            scroll = 0;
            rebuild();
        } catch (IllegalArgumentException invalid) { localError = "invalid_settings"; }
    }

    private void address() {
        action(0, 0, 2, Component.translatable("screen.academy.zero_transfer.mode." + draft.mode().name().toLowerCase(java.util.Locale.ROOT)), () -> {
            draft = read().mode(Mode.values()[(draft.mode().ordinal() + 1) % Mode.values().length]); rebuild();
        });
        action(0, 1, 2, Component.translatable("screen.academy.zero_transfer.target." + draft.target().name().toLowerCase(java.util.Locale.ROOT)), () -> {
            var value = read();
            draft = new Settings(value.mode(), Target.values()[(value.target().ordinal() + 1) % Target.values().length], value.remote(),
                    value.width(), value.height(), value.depth(), value.rotation(), value.forward(), value.up(), value.side(), value.first(), value.second());
            rebuild();
        });
        input("dimension", 1, 0, 1, draft.remote().dimension(), 128);
        input("x", 2, 0, 3, number(draft.remote().x()), 24);
        input("y", 2, 1, 3, number(draft.remote().y()), 24);
        input("z", 2, 2, 3, number(draft.remote().z()), 24);
        input("forward", 3, 0, 3, number(draft.forward()), 16);
        input("up", 3, 1, 3, number(draft.up()), 16);
        input("side", 3, 2, 3, number(draft.side()), 16);
        action(4, 0, 2, text("record_current"), () -> command(Action.RECORD_CURRENT, "", -1, null));
        action(4, 1, 2, text("record_aim"), () -> command(Action.RECORD_AIM, "", -1, null));
        action(5, 0, 1, text("cycle_dimension"), () -> {
            var value = read();
            var dimensions = state.dimensions();
            if (dimensions.isEmpty()) return;
            var dimension = dimensions.get((dimensions.indexOf(value.remote().dimension()) + 1) % dimensions.size());
            draft = value.remote(new Point(dimension, value.remote().x(), value.remote().y(), value.remote().z()));
            rebuild();
        });
    }

    private void selection() {
        input("width", 0, 0, 3, Integer.toString(draft.width()), 1);
        input("height", 0, 1, 3, Integer.toString(draft.height()), 1);
        input("depth", 0, 2, 3, Integer.toString(draft.depth()), 1);
        action(1, 0, 1, Component.translatable("screen.academy.zero_transfer.rotation", draft.rotation() * 90), () -> {
            var value = read();
            draft = new Settings(value.mode(), value.target(), value.remote(), value.width(), value.height(), value.depth(),
                    (value.rotation() + 1) % 4, value.forward(), value.up(), value.side(), value.first(), value.second()); rebuild();
        });
        label(2, "first", coordinate(draft.first()));
        label(3, "second", coordinate(draft.second()));
        action(4, 0, 2, text("pick_first"), () -> command(Action.CORNER_FIRST, "", -1, null));
        action(4, 1, 2, text("pick_second"), () -> command(Action.CORNER_SECOND, "", -1, null));
        action(5, 0, 1, text("clear_selection"), () -> command(Action.CLEAR_CORNERS, "", -1, null));
        label(6, "capacity", state.maximumSpan() + "×" + state.maximumSpan() + "×" + state.maximumSpan());
    }

    private void marks() {
        input("mark_name", 0, 0, 1, markName, 32);
        action(1, 0, 1, text("save_mark"), () -> {
            int slot = selectedMark >= 0 && selectedMark < state.marks().size() ? selectedMark : state.marks().size();
            if (slot >= 8) { localError = "mark_full"; return; }
            command(Action.SAVE_MARK, fields.get("mark_name").getValue(), slot, null);
        });
        for (int index = 0; index < state.marks().size(); index++) {
            int slot = index;
            var mark = state.marks().get(index);
            bodyButton(index + 2, left + 12, panelWidth - 62,
                    Component.literal("#" + (index + 1) + " " + mark.name() + "  " + coordinate(mark.point())),
                    () -> { selectedMark = slot; command(Action.LOAD_MARK, "", slot, null); });
            bodyButton(index + 2, left + panelWidth - 42, 26, Component.literal("×"),
                    () -> command(Action.DELETE_MARK, "", slot, null));
        }
        if (state.marks().isEmpty()) label(2, "marks_empty");
    }

    private void consent() {
        input("player", 0, 0, 1, playerName, 32);
        action(1, 0, 1, text("consent_toggle"), () -> command(Action.CONSENT, fields.get("player").getValue(), -1, null));
        label(2, "consent_hint");
        for (int index = 0; index < state.consent().size(); index++) label(index + 3, "", state.consent().get(index));
    }

    private void targets() {
        var session = state.session();
        if (session == null) { label(0, "targets_empty"); return; }
        if (session.quote() != null) label(0, "quote", (int) session.quote().cp() + " CP / " + session.quote().iterationPoints());
        label(1, "source", coordinate(session.source()));
        label(2, "destination", coordinate(session.destination()));
        for (int index = 0; index < session.candidates().size(); index++) {
            var candidate = session.candidates().get(index);
            action(index + 3, 0, 1, Component.literal(candidate.name()), () -> command(Action.SELECT, "", -1, candidate.id()));
        }
    }

    private void command(Action action, String argument, int slot, UUID target) {
        try {
            draft = read();
            ZeroDimensionTransferClient.send(new Command(action, draft, argument, slot,
                    state.session() == null ? null : state.session().id(), target));
        } catch (IllegalArgumentException invalid) { localError = "invalid_settings"; }
    }

    private Settings read() {
        if (fields.containsKey("mark_name")) markName = fields.get("mark_name").getValue();
        if (fields.containsKey("player")) playerName = fields.get("player").getValue();
        var remote = new Point(value("dimension", draft.remote().dimension()), numeric("x", draft.remote().x()),
                numeric("y", draft.remote().y()), numeric("z", draft.remote().z()));
        var result = new Settings(draft.mode(), draft.target(), remote,
                integer("width", draft.width()), integer("height", draft.height()), integer("depth", draft.depth()), draft.rotation(),
                numeric("forward", draft.forward()), numeric("up", draft.up()), numeric("side", draft.side()), draft.first(), draft.second());
        localError = "";
        return result;
    }

    private String value(String name, String fallback) { return fields.containsKey(name) ? fields.get(name).getValue().trim() : fallback; }
    private double numeric(String name, double fallback) { return Double.parseDouble(value(name, Double.toString(fallback))); }
    private int integer(String name, int fallback) { return Integer.parseInt(value(name, Integer.toString(fallback))); }
    private static String number(double value) { return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value); }
    private static Component text(String name) { return Component.translatable("screen.academy.zero_transfer." + name); }
    private static String coordinate(Point point) { return point == null ? "—" : point.dimension() + " " + number(point.x()) + ", " + number(point.y()) + ", " + number(point.z()); }

    private void label(int row, String key) { label(row, key, ""); }
    private void label(int row, String key, String value) {
        labels.add(new Label(row, key.isEmpty() ? Component.literal(value) : value.isEmpty() ? text(key) : Component.translatable("screen.academy.zero_transfer." + key, value)));
        rows = Math.max(rows, row + 1);
    }

    private void input(String name, int row, int column, int columns, String value, int length) {
        int cellWidth = (panelWidth - 24) / columns;
        var input = new EditBox(font, left + 12 + column * cellWidth, 0, cellWidth - 6, 16, text(name));
        input.setMaxLength(length);
        input.setBordered(false);
        input.setTextColor(0xFFFFFFFF);
        input.setValue(value);
        fields.put(name, input);
        inputs.add(new Field(input, row, text(name)));
        addRenderableWidget(input);
        rows = Math.max(rows, row + 1);
    }

    private void action(int row, int column, int columns, Component title, Runnable action) {
        int cellWidth = (panelWidth - 24) / columns;
        bodyButton(row, left + 12 + column * cellWidth, cellWidth - 6, title, action);
    }

    private void bodyButton(int row, int x, int width, Component title, Runnable action) {
        var button = new ActionButton(x, 0, width, 18, title, () -> checked(action), () -> true, row);
        buttons.add(button);
        addRenderableWidget(button);
        rows = Math.max(rows, row + 1);
    }

    private void fixed(int x, int y, int width, int height, Component title, BooleanSupplier enabled, Runnable action) {
        var button = new ActionButton(x, y, width, height, title, () -> checked(action), enabled, -1);
        buttons.add(button);
        addRenderableWidget(button);
    }

    private int visibleRows() { return Math.max(1, (bodyBottom - bodyTop) / ROW); }

    private void checked(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException invalid) { localError = "invalid_settings"; }
    }

    private void layout() {
        for (var field : inputs) {
            field.input.setY(bodyTop + (field.row - scroll) * ROW + 8);
            field.input.visible = field.row >= scroll && field.row < scroll + visibleRows();
            field.input.active = field.input.visible;
            if (!field.input.visible) {
                field.input.setFocused(false);
                if (getFocused() == field.input) setFocused(null);
            }
        }
        for (var button : buttons) {
            if (button.row >= 0) {
                button.setY(bodyTop + (button.row - scroll) * ROW + 3);
                button.visible = button.row >= scroll && button.row < scroll + visibleRows();
            }
            button.active = button.visible && button.enabled.getAsBoolean();
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        layout();
        graphics.fill(left + 8, top + 22, left + panelWidth - 8, top + 23, 0xA0FFFFFF);
        graphics.text(font, getTitle(), left + 12, top + 9, 0xFFFFFFFF, false);
        graphics.enableScissor(left + 8, bodyTop, left + panelWidth - 8, bodyBottom);
        for (var label : labels) {
            if (label.row < scroll || label.row >= scroll + visibleRows()) continue;
            graphics.text(font, font.plainSubstrByWidth(label.text.getString(), panelWidth - 28), left + 12,
                    bodyTop + (label.row - scroll) * ROW + 6, 0xBFFFFFFF, false);
        }
        for (var field : inputs) if (field.input.visible) {
            var input = field.input;
            graphics.text(font, field.label, input.getX(), input.getY() - 8, 0x9FFFFFFF, false);
            graphics.fill(input.getX() - 2, input.getY() - 1, input.getX() + input.getWidth() + 2, input.getY() + 15, 0x30000000);
            graphics.fill(input.getX() - 2, input.getY() + 14, input.getX() + input.getWidth() + 2, input.getY() + 15,
                    input.isFocused() ? 0xFFFFFFFF : 0x60FFFFFF);
            input.extractRenderState(graphics, mouseX, mouseY, partialTick);
        }
        for (var button : buttons) if (button.row >= 0 && button.visible) button.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.disableScissor();
        for (var button : buttons) if (button.row < 0) button.extractRenderState(graphics, mouseX, mouseY, partialTick);
        int tabWidth = (panelWidth - 20) / Page.values().length;
        int selectedX = left + 10 + page.ordinal() * tabWidth;
        graphics.fill(selectedX, top + 45, selectedX + tabWidth - 2, top + 46, 0xFFFFFFFF);
        String message = !localError.isEmpty() ? Component.translatable("message.academy.zero_transfer." + localError).getString()
                : state.session() != null ? ZeroDimensionTransferClient.statusText()
                : Component.translatable("message.academy.zero_transfer." + (state.message().isEmpty() ? "settings_hint" : state.message())).getString();
        graphics.text(font, font.plainSubstrByWidth(message, panelWidth - 24), left + 12, top + panelHeight - 40, 0xCFFFFFFF, false);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x >= left && x <= left + panelWidth && y >= bodyTop && y <= bodyBottom) {
            scroll = Math.clamp(scroll - (int) Math.signum(vertical), 0, Math.max(0, rows - visibleRows()));
            layout();
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        if (ZeroDimensionTransferClient.active()) ZeroDimensionTransferClient.send(Command.action(Action.CANCEL));
        super.onClose();
    }

    private record Field(EditBox input, int row, Component label) {}
    private record Label(int row, Component text) {}

    private static final class ActionButton extends Button {
        private final BooleanSupplier enabled;
        private final int row;
        ActionButton(int x, int y, int width, int height, Component label, Runnable action, BooleanSupplier enabled, int row) {
            super(x, y, width, height, label, ignored -> action.run(), DEFAULT_NARRATION);
            this.enabled = enabled;
            this.row = row;
            setTooltip(Tooltip.create(label));
        }
        @Override protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            int color = !active ? 0x45FFFFFF : isHoveredOrFocused() ? 0xFFFFFFFF : 0xBFFFFFFF;
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), isHoveredOrFocused() ? 0x35FFFFFF : 0x18000000);
            graphics.fill(getX(), getY() + getHeight() - 1, getX() + getWidth(), getY() + getHeight(), color);
            var font = Minecraft.getInstance().font;
            graphics.centeredText(font, Component.literal(font.plainSubstrByWidth(getMessage().getString(), getWidth() - 8)),
                    getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, color);
        }
    }
}
