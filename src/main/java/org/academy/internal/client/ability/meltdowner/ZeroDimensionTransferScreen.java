package org.academy.internal.client.ability.meltdowner;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.gui.screen.UiScreen;
import org.academy.internal.client.gui.AcademyGuiFont;
import org.academy.internal.common.gui.AcademyTextStyle;
import org.academy.api.client.gui.widget.BlendQuadWidget;
import org.academy.api.client.gui.widget.FrameLayoutWidget;
import org.academy.api.server.ability.spatial.SpatialTransferOperations.Status;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.*;
import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.*;

public final class ZeroDimensionTransferScreen extends UiScreen {
    private enum Page { HOME, DIMENSIONS, MARKS, SELECTION, CONSENT, REVIEW }
    private enum Style { ACTION, SELECTED, PRIMARY }
    private static final int ROW = 22;
    private State state;
    private Settings draft;
    private Page page;
    private Action pending;
    private final Map<String, String> edits = new HashMap<>();
    private final List<Field> inputs = new ArrayList<>();
    private final List<Control> controls = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private Component error;
    private int confirmDelete = -1;
    private int left, top, panelWidth, panelHeight, bodyTop, bodyBottom, rows, scroll;

    public ZeroDimensionTransferScreen(State state) {
        super(text("title"), AcademyGuiFont.get());
        this.state = state;
        draft = editable(state.settings());
        page = inSession(state) ? Page.REVIEW : Page.HOME;
    }

    private static boolean inSession(State state) {
        if (state.session() == null) return false;
        return switch (state.session().status()) {
            case LOADING, SELECTING, CHARGING, READY -> true;
            default -> false;
        };
    }

    private static Settings withTarget(Settings s, Target target) {
        return new Settings(s.mode(), target, s.remote(), s.width(), s.height(), s.depth(),
                s.rotation(), s.forward(), s.up(), s.side(), s.first(), s.second());
    }

    private static Settings editable(Settings s) {
        return s.mode() == Mode.FETCH && s.target() == Target.SELF ? withTarget(s, Target.ENTITY) : s;
    }

    public void accept(State next) {
        var previous = state;
        state = next;
        // OPEN and SYNC carry no command result. They can arrive while an edit is pending.
        var acknowledged = next.message().isEmpty() ? null : pending;
        if (acknowledged != null) pending = null;
        boolean success = "settings_saved".equals(next.message());
        // Coordinate and corner commands also persist the draft and may echo the previous value.
        if (!previous.settings().equals(next.settings()) || success) {
            draft = editable(next.settings());
            edits.keySet().removeIf(key -> !key.equals("mark_name") && !key.equals("player"));
        }
        if (success && acknowledged == Action.SAVE) {
            super.onClose();
            return;
        }
        Page nextPage = page;
        if (inSession(next)) nextPage = Page.REVIEW;
        else if (page == Page.REVIEW || success && acknowledged == Action.LOAD_MARK) nextPage = Page.HOME;
        boolean sessionChanged = !Objects.equals(previous.session() == null ? null : previous.session().status(),
                next.session() == null ? null : next.session().status());
        if (nextPage != page || sessionChanged) scroll = 0;
        page = nextPage;
        boolean choicesChanged = previous.session() != null && next.session() != null
                && !previous.session().candidates().equals(next.session().candidates());
        if (acknowledged != null || success || sessionChanged || choicesChanged || !previous.settings().equals(next.settings())
                || !previous.marks().equals(next.marks()) || !previous.consent().equals(next.consent())
                || !previous.dimensions().equals(next.dimensions()) || previous.enabled() != next.enabled()) {
            error = null;
            confirmDelete = -1;
            if (minecraft != null && minecraft.gui.screen() == this) rebuild();
        }
    }

    @Override protected void onInit() { rebuild(); }

    private void rebuild() {
        setFocused(null);
        clearWidgets();
        getRoot().clearChildren();
        controls.clear();
        inputs.clear();
        labels.clear();
        rows = 0;
        panelWidth = Math.min(432, width - 12);
        panelHeight = Math.min(height - 12, page == Page.HOME && draft.mode() == Mode.CUT ? 146 : 256);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        bodyTop = top + (page == Page.HOME ? 53 : 30);
        bodyBottom = top + panelHeight - 43;
        var background = new BlendQuadWidget();
        background.setDrawLine(false);
        background.setAlpha(.50f);
        background.setLayoutParams(new FrameLayoutWidget.LayoutParams().width(panelWidth).height(panelHeight).marginLeft(left).marginTop(top));
        getRoot().addChild("zero_transfer_panel", background);

        if (page == Page.HOME) {
            for (var mode : Mode.values()) {
                fixed(mode.ordinal(), 3, top + 27, name("mode", mode), mode == draft.mode() ? Style.SELECTED : Style.ACTION, () -> chooseMode(mode));
            }
            home();
        } else {
            switch (page) {
                case DIMENSIONS -> dimensions();
                case MARKS -> marks();
                case SELECTION -> selection();
                case CONSENT -> consent();
                case REVIEW -> review();
            }
        }
        footer();
        scroll = Math.clamp(scroll, 0, maxScroll());
        if (maxScroll() > 0) {
            scrollButton(false);
            scrollButton(true);
        }
        layout();
    }

    private void go(Page next) {
        page = next;
        scroll = 0;
        confirmDelete = -1;
        error = null;
        rebuild();
    }

    private void chooseMode(Mode mode) {
        draft = editable(draft.mode(mode));
        go(Page.HOME);
    }

    private void chooseTarget(Target target) {
        draft = withTarget(draft, target);
        go(Page.HOME);
    }

    private void home() {
        if (draft.mode() == Mode.CUT) {
            label(0, text("cut_hint", InputSystem.formatKeyBinding(ZeroDimensionPoint.Client.KEY)));
            action(1, 0, 1, text("page.consent"), () -> go(Page.CONSENT));
            return;
        }
        boolean fetch = draft.mode() == Mode.FETCH;
        int count = fetch ? 2 : 3;
        for (int i = 0; i < count; i++) {
            var target = Target.values()[i];
            control(0, i, count, name("target", target), target == draft.target() ? Style.SELECTED : Style.ACTION, () -> chooseTarget(target));
        }
        label(1, routeHint());
        input("dimension", 2, 0, 2, draft.remote().dimension(), 128, text(fetch ? "remote_source" : "remote_destination"));
        action(2, 1, 2, text("dimensions"), () -> go(Page.DIMENSIONS));
        input("x", 3, 0, 3, number(draft.remote().x()), 24);
        input("y", 3, 1, 3, number(draft.remote().y()), 24);
        input("z", 3, 2, 3, number(draft.remote().z()), 24);
        action(4, 0, 3, text("page.marks"), () -> go(Page.MARKS));
        action(4, 1, 3, text("record_current"), () -> send(Action.RECORD_CURRENT, "", -1, null));
        action(4, 2, 3, text("record_aim"), () -> pick(Action.RECORD_AIM));
        boolean geometry = fetch || draft.target() == Target.BLOCKS;
        if (geometry) action(5, 0, 2, text("page.selection"), () -> go(Page.SELECTION));
        action(5, geometry ? 1 : 0, geometry ? 2 : 1, text("page.consent"), () -> go(Page.CONSENT));
    }

    private Component routeHint() {
        return text(draft.mode().name().toLowerCase(Locale.ROOT) + "_" + draft.target().name().toLowerCase(Locale.ROOT) + "_hint");
    }

    private void dimensions() {
        for (int i = 0; i < state.dimensions().size(); i++) {
            String dimension = state.dimensions().get(i);
            boolean current = dimension.equals(edits.getOrDefault("dimension", draft.remote().dimension()));
            control(i, 0, 1, Component.literal(dimension), current ? Style.SELECTED : Style.ACTION, () -> {
                edits.put("dimension", dimension);
                go(Page.HOME);
            });
        }
    }

    private void selection() {
        int row = 0;
        boolean fetch = draft.mode() == Mode.FETCH;
        if (fetch) {
            label(row++, text("offsets"));
            input("forward", row, 0, 3, number(draft.forward()), 16);
            input("up", row, 1, 3, number(draft.up()), 16);
            input("side", row++, 2, 3, number(draft.side()), 16);
        }
        if (draft.target() != Target.BLOCKS) return;
        int span = state.maximumSpan();
        label(row++, text("capacity", span + "×" + span + "×" + span));
        if (fetch) {
            input("width", row, 0, 3, Integer.toString(draft.width()), 1);
            input("height", row, 1, 3, Integer.toString(draft.height()), 1);
            input("depth", row++, 2, 3, Integer.toString(draft.depth()), 1);
        } else {
            label(row++, text("first", coordinate(draft.first())));
            label(row++, text("second", coordinate(draft.second())));
            action(row, 0, 2, text("pick_first"), () -> pick(Action.CORNER_FIRST));
            action(row++, 1, 2, text("pick_second"), () -> pick(Action.CORNER_SECOND));
            action(row++, 0, 1, text("clear_selection"), () -> send(Action.CLEAR_CORNERS, "", -1, null));
        }
        action(row, 0, 1, text("rotation", draft.rotation() * 90), () -> {
            draft = new Settings(draft.mode(), draft.target(), draft.remote(), draft.width(), draft.height(), draft.depth(),
                    (draft.rotation() + 1) % 4, draft.forward(), draft.up(), draft.side(), draft.first(), draft.second());
            rebuild();
        });
    }

    private void marks() {
        input("mark_name", 0, 0, 2, "", 32);
        var add = control(0, 1, 2, text("add_mark"), Style.ACTION,
                () -> send(Action.SAVE_MARK, edits.getOrDefault("mark_name", ""), state.marks().size(), null));
        add.available = state.marks().size() < 8 && state.enabled();
        if (state.marks().isEmpty()) label(1, text("marks_empty"));
        for (int i = 0; i < state.marks().size(); i++) {
            int slot = i;
            var mark = state.marks().get(slot);
            int row = 1 + i;
            addControl(row, x(0, 1), cell(1) - 2 * cell(5) - 4,
                    Component.literal(mark.name() + "   " + coordinate(mark.point())), Style.ACTION,
                    () -> send(Action.LOAD_MARK, "", slot, null));
            action(row, 3, 5, text("replace_mark"), () -> {
                String title = edits.getOrDefault("mark_name", "");
                send(Action.SAVE_MARK, title.isBlank() ? mark.name() : title, slot, null);
            });
            action(row, 4, 5, text(confirmDelete == slot ? "confirm_delete" : "delete_mark"), () -> {
                if (confirmDelete == slot) send(Action.DELETE_MARK, "", slot, null);
                else { confirmDelete = slot; rebuild(); }
            });
        }
    }

    private void consent() {
        input("player", 0, 0, 2, "", 32);
        action(0, 1, 2, text("consent_toggle"), () -> send(Action.CONSENT, edits.getOrDefault("player", "").trim(), -1, null));
        label(1, text("consent_hint"));
        if (state.consent().isEmpty()) label(2, text("permissions_empty"));
        for (int i = 0; i < state.consent().size(); i++) label(i + 2, Component.literal(state.consent().get(i)));
    }

    private void review() {
        var session = state.session();
        label(0, () -> text("source", coordinate(state.session().source())));
        label(1, () -> text("destination", coordinate(state.session().destination())));
        int row = 2;
        if (session.quote() != null) label(row++, text("quote", number(session.quote().cp()), session.quote().iterationPoints()));
        if (session.status() == Status.SELECTING) {
            label(row++, text("candidate_hint"));
            for (var candidate : session.candidates()) {
                action(row++, 0, 1, Component.literal(candidate.name()), () -> send(Action.SELECT, "", -1, candidate.id()));
            }
        }
    }

    private void footer() {
        int y = top + panelHeight - 24;
        if (page == Page.REVIEW) {
            fixed(0, 2, y, text("cancel"), Style.ACTION, () -> send(Action.CANCEL, "", -1, null));
            if (state.session().status() == Status.READY) {
                fixed(1, 2, y, text("commit"), Style.PRIMARY, () -> send(Action.COMMIT, "", -1, null));
            }
        } else if (page == Page.HOME) {
            boolean transfer = draft.mode() != Mode.CUT;
            fixed(0, transfer ? 2 : 1, y, text("equip"), transfer ? Style.ACTION : Style.PRIMARY,
                    () -> send(Action.SAVE, "", -1, null)).available = state.enabled();
            if (transfer) {
                var preview = fixed(1, 2, y, text("prepare"), Style.PRIMARY, () -> send(Action.PREPARE, "", -1, null));
                preview.available = state.enabled();
                preview.setTooltip(Tooltip.create(AcademyTextStyle.apply(text("prepare_fee"))));
            }
        } else fixed(0, 1, y, text("back"), Style.ACTION, () -> go(Page.HOME));
    }

    private void pick(Action action) {
        draft = settings(action);
        ZeroDimensionTransferClient.beginPick(action, draft);
    }

    void submitWorldPick(Action action, Settings settings) {
        pending = action;
        layout();
        ZeroDimensionTransferClient.send(new Command(action, settings, "", -1, null, null));
    }

    private void send(Action action, String argument, int slot, UUID target) {
        if (pending != null) return;
        boolean usesDraft = page != Page.REVIEW && action != Action.CONSENT;
        Settings settings = usesDraft ? settings(action) : null;
        pending = action;
        layout();
        ZeroDimensionTransferClient.send(new Command(action, settings, argument, slot,
                state.session() == null ? null : state.session().id(), target));
    }

    private Settings settings(Action action) {
        if (draft.mode() == Mode.CUT) return draft;
        boolean fetch = draft.mode() == Mode.FETCH;
        var remote = draft.remote();
        if (action != Action.LOAD_MARK && action != Action.RECORD_CURRENT && action != Action.RECORD_AIM) {
            String dimension = edits.getOrDefault("dimension", remote.dimension()).trim();
            if (dimension.isEmpty() || Identifier.tryParse(dimension) == null) throw invalid("dimension");
            remote = new Point(dimension, numeric("x", remote.x(), -30000000, 30000000),
                    numeric("y", remote.y(), -1000000, 1000000), numeric("z", remote.z(), -30000000, 30000000));
        }
        double forward = draft.forward(), up = draft.up(), side = draft.side();
        int w = draft.width(), h = draft.height(), d = draft.depth();
        if (fetch) {
            forward = numeric("forward", forward, 1, 8);
            up = numeric("up", up, -8, 8);
            side = numeric("side", side, -8, 8);
            if (forward * forward + up * up + side * side > 64) throw invalid("offsets");
            if (draft.target() == Target.BLOCKS) {
                w = span("width", w); h = span("height", h); d = span("depth", d);
            }
        }
        return new Settings(draft.mode(), draft.target(), remote, w, h, d, draft.rotation(), forward, up, side, draft.first(), draft.second());
    }

    private double numeric(String key, double fallback, double min, double max) {
        try {
            double value = Double.parseDouble(edits.getOrDefault(key, Double.toString(fallback)).trim());
            if (Double.isFinite(value) && value >= min && value <= max) return value;
        } catch (NumberFormatException ignored) {}
        throw invalid(key);
    }

    private int span(String key, int fallback) {
        double value = numeric(key, fallback, 1, state.maximumSpan());
        if (value != Math.rint(value)) throw invalid(key);
        return (int) value;
    }

    private IllegalArgumentException invalid(String key) {
        return new IllegalArgumentException(text("field_error", text(key)).getString());
    }

    private static String number(double value) { return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value); }
    private static Component text(String key, Object... args) { return Component.translatable("screen.academy.zero_transfer." + key, args); }
    private static Component name(String key, Enum<?> value) { return text(key + "." + value.name().toLowerCase(Locale.ROOT)); }
    private static String coordinate(Point p) { return p == null ? "—" : p.dimension() + "  " + number(p.x()) + ", " + number(p.y()) + ", " + number(p.z()); }

    private int cell(int columns) { return (panelWidth - 32) / columns; }
    private int x(int column, int columns) { return left + 11 + column * cell(columns); }
    private int visibleRows() { return Math.max(1, (bodyBottom - bodyTop) / ROW); }
    private int maxScroll() { return Math.max(0, rows - visibleRows()); }

    private void label(int row, Component text) {
        label(row, () -> text);
    }
    private void label(int row, Supplier<Component> text) {
        labels.add(new Label(row, text));
        rows = Math.max(rows, row + 1);
    }
    private void input(String key, int row, int col, int cols, String fallback, int limit) {
        input(key, row, col, cols, fallback, limit, text(key));
    }
    private void input(String key, int row, int col, int cols, String fallback, int limit, Component label) {
        var input = new EditBox(font, x(col, cols), 0, cell(cols) - 6, 12, text(key));
        input.setMaxLength(limit);
        input.setBordered(false);
        input.setTextColor(0xFFFFFFFF);
        input.setValue(edits.getOrDefault(key, fallback));
        input.setResponder(value -> { edits.put(key, value); error = null; });
        inputs.add(new Field(input, row, label));
        addRenderableWidget(input);
        rows = Math.max(rows, row + 1);
    }

    private void action(int row, int col, int cols, Component title, Runnable run) {
        control(row, col, cols, title, Style.ACTION, run);
    }
    private Control control(int row, int col, int cols, Component title, Style style, Runnable run) {
        return addControl(row, x(col, cols), cell(cols) - 4, title, style, run);
    }
    private Control fixed(int col, int cols, int y, Component title, Style style, Runnable run) {
        var button = addControl(-1, x(col, cols), cell(cols) - 4, title, style, run);
        button.setY(y);
        return button;
    }
    private Control addControl(int row, int x, int width, Component title, Style style, Runnable run) {
        var control = new Control(x, Math.max(8, width), title, style, row, () -> {
            try { error = null; run.run(); }
            catch (IllegalArgumentException invalid) { error = Component.literal(invalid.getMessage()); }
        });
        controls.add(control);
        addRenderableWidget(control);
        if (row >= 0) rows = Math.max(rows, row + 1);
        return control;
    }

    private void scrollButton(boolean down) {
        var button = addControl(-1, left + panelWidth - 19, 14, text(down ? "scroll_down" : "scroll_up"), Style.ACTION, () -> scrollBy(down ? 1 : -1));
        button.symbol = down ? "▾" : "▴";
        button.setTooltip(Tooltip.create(AcademyTextStyle.apply(button.getMessage())));
        button.setY(down ? bodyBottom - 17 : bodyTop);
    }

    private void scrollBy(int delta) {
        scroll = Math.clamp(scroll + delta, 0, maxScroll());
        layout();
    }
    private void layout() {
        for (var field : inputs) {
            var input = field.input;
            input.setY(bodyTop + (field.row - scroll) * ROW + 10);
            input.visible = visible(field.row);
            input.active = input.visible && pending == null;
        }
        for (var control : controls) {
            if (control.row >= 0) {
                control.setY(bodyTop + (control.row - scroll) * ROW + 2);
                control.visible = visible(control.row);
            }
            control.active = control.visible && control.available && pending == null;
            if (control.symbol != null) control.active &= control.symbol.equals("▴") ? scroll > 0 : scroll < maxScroll();
        }
        if (getFocused() instanceof net.minecraft.client.gui.components.AbstractWidget widget && !widget.visible) setFocused(null);
    }

    private boolean visible(int row) { return row >= scroll && row < scroll + visibleRows(); }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        boolean handled = super.mouseClicked(event, doubleClick);
        // Vanilla focuses the clicked widget after its callback, which may have rebuilt the page.
        if (getFocused() != null && !children().contains(getFocused())) {
            setFocused(null);
            setDragging(false);
        }
        return handled;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (maxScroll() > 0 && x >= left && x < left + panelWidth && y >= bodyTop && y < bodyBottom && vertical != 0) {
            scrollBy(-(int) Math.signum(vertical));
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE && page != Page.HOME && page != Page.REVIEW) {
            go(Page.HOME);
            return true;
        }
        if (event.key() == InputConstants.KEY_PAGEUP || event.key() == InputConstants.KEY_PAGEDOWN) {
            scrollBy((event.key() == InputConstants.KEY_PAGEUP ? -1 : 1) * visibleRows());
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void onClose() {
        if (inSession(state) || pending == Action.PREPARE) ZeroDimensionTransferClient.send(Command.action(Action.CANCEL));
        super.onClose();
    }
    @Override public boolean isPauseScreen() { return false; }

    private Component heading() {
        return switch (page) {
            case HOME -> getTitle();
            case MARKS -> text("page.marks");
            case REVIEW -> text("review");
            case CONSENT -> text("page.consent");
            case SELECTION -> text("page.selection");
            case DIMENSIONS -> text("dimensions");
        };
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int contentX = x(0, 1);
        int right = left + panelWidth - 12;
        g.text(font, heading(), contentX, top + 9, 0xFFFFFFFF, false);
        String meter = number(Math.floor(state.availableCp())) + " CP";
        g.text(font, meter, right - font.width(meter), top + 9, 0xCCFFFFFF, false);
        g.fill(contentX, top + 21, right, top + 22, 0x88FFFFFF);
        for (var label : labels) if (visible(label.row)) {
            g.text(font, font.plainSubstrByWidth(label.text.get().getString(), cell(1) - 4), contentX,
                    bodyTop + (label.row - scroll) * ROW + 6, 0xE0FFFFFF, false);
        }
        for (var field : inputs) if (field.input.visible) {
            var input = field.input;
            g.text(font, field.label, input.getX(), input.getY() - 10, 0xCCFFFFFF, false);
            g.fill(input.getX() - 1, input.getY() - 1, input.getX() + input.getWidth(), input.getY() + 10, 0x42000000);
            g.fill(input.getX() - 1, input.getY() + 10, input.getX() + input.getWidth(), input.getY() + 11,
                    input.isFocused() ? 0xFFFFFFFF : 0x80FFFFFF);
            input.extractRenderState(g, mouseX, mouseY, partialTick);
        }
        for (var control : controls) if (control.visible) control.extractRenderState(g, mouseX, mouseY, partialTick);
        g.fill(contentX, bodyBottom + 1, right, bodyBottom + 2, 0x50FFFFFF);
        Component status = error;
        if (status == null && !state.message().isEmpty()) status = Component.translatable("message.academy.zero_transfer." + state.message());
        if (page == Page.REVIEW && status == null) status = Component.translatable("message.academy.zero_transfer." + state.session().detail());
        if (page == Page.REVIEW && state.session().status() == Status.CHARGING)
            status = text("review_progress", ZeroDimensionTransferClient.remaining());
        if (status == null && page == Page.HOME && draft.mode() != Mode.CUT) status = text("prepare_fee");
        if (status != null) g.text(font, font.plainSubstrByWidth(status.getString(), panelWidth - 24), contentX, bodyBottom + 5, 0xFFFFFFFF, false);
    }

    private record Field(EditBox input, int row, Component label) {}
    private record Label(int row, Supplier<Component> text) {}

    private static final class Control extends Button {
        final int row;
        final Style style;
        boolean available = true;
        String symbol;
        Control(int x, int width, Component title, Style style, int row, Runnable run) {
            super(x, 0, width, 17, title, ignored -> run.run(), DEFAULT_NARRATION);
            this.style = style;
            this.row = row;
            if (AcademyGuiFont.get().width(title) > width - 6) setTooltip(Tooltip.create(AcademyTextStyle.apply(title)));
        }
        @Override protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            boolean focus = isHoveredOrFocused();
            boolean selected = style != Style.ACTION;
            int color = !active ? 0x66FFFFFF : selected || focus ? 0xFFFFFFFF : 0xD0FFFFFF;
            g.fill(getX(), getY(), getRight(), getBottom(), selected ? 0x50FFFFFF : focus ? 0x38FFFFFF : 0x38000000);
            if (selected || focus) g.fill(getX(), getBottom() - 1, getRight(), getBottom(),
                    selected && active ? 0xFFABEFCA : color);
            var font = AcademyGuiFont.get();
            String value = symbol == null ? getMessage().getString() : symbol;
            int limit = getWidth() - 6;
            if (font.width(value) > limit) value = font.plainSubstrByWidth(value, Math.max(0, limit - font.width("…"))) + "…";
            g.centeredText(font, Component.literal(value), getX() + getWidth() / 2, getY() + 5, color);
        }
    }
}
