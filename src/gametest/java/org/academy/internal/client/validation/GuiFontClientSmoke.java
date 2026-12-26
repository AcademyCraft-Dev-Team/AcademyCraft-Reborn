package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.gui.text.font.FontRepository;
import org.academy.internal.client.ability.meltdowner.ZeroDimensionTransferScreen;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceScreen;
import org.academy.internal.client.gui.AcademyGuiFont;
import org.academy.internal.client.gui.screen.ChunkLeapScreen;
import org.academy.internal.client.gui.screen.LocationTeleportScreen;
import org.academy.internal.client.hud.HudLayoutEditorScreen;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilterScreen;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData;
import org.academy.internal.common.gui.AcademyTextStyle;
import org.jspecify.annotations.NonNull;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class GuiFontClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.guiFontSmoke");
    private static int screenIndex;
    private static int ticks;
    private static boolean finished;
    private static volatile boolean captured;
    private static Screen current;

    private GuiFontClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.getSingleplayerServer() == null || !FontRepository.INSTANCE.isFontsReady()) {
            return;
        }
        try {
            var directory = client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString();
            if (!directory.startsWith("academy-gui-font-")) {
                throw new IllegalStateException("Font smoke requires an isolated world");
            }
            if (++ticks == 1) {
                client.options.pauseOnLostFocus = false;
                verifyGlyphs(client);
                current = switch (screenIndex) {
                    case 0 -> new ReflectionFilterScreen(new ReflectionFilter.Data());
                    case 1 -> new ZeroDimensionTransferScreen(zeroState());
                    case 2 -> new LocationTeleportScreen();
                    case 3 -> new ChunkLeapScreen();
                    case 4 -> new WideAreaInterferenceScreen();
                    case 5 -> new HudLayoutEditorScreen(null);
                    default -> throw new IllegalStateException("Unknown font test screen");
                };
                client.gui.setScreen(current);
                check(screenIndex == 4 || current.getFont() == AcademyGuiFont.get(), "Screen uses the wrong font");
                if (screenIndex == 0) verifySearchInput();
            }
            if (ticks == 15) {
                check(client.gui.screen() == current, "Screen closed before capture");
                Screenshot.grab(client.gameDirectory, current.getClass().getSimpleName() + ".png",
                        client.gameRenderer.mainRenderTarget(), 1, ignored -> captured = true);
            }
            if (captured) {
                captured = false;
                ticks = 0;
                if (++screenIndex == 6) {
                    finished = true;
                    AcademyCraft.LOGGER.info("ACADEMY_GUI_FONT_PASSED language={} scale={}",
                            client.getLanguageManager().getSelected(), client.getWindow().getGuiScale());
                    client.stop();
                }
            } else {
                check(ticks < 200, "Screenshot timed out: " + current);
            }
        } catch (RuntimeException failure) {
            finished = true;
            AcademyCraft.LOGGER.error("ACADEMY_GUI_FONT_FAILED", failure);
            client.stop();
        }
    }

    private static void verifyGlyphs(Minecraft client) {
        var text = Component.literal("ABC 中文");
        var academyFont = AcademyGuiFont.get();
        var marked = AcademyTextStyle.apply(text);
        check(academyFont.width(text) == client.font.width(marked), "Marked text uses different width metrics");
        var glyphs = glyphs(academyFont, text);
        var markedGlyphs = glyphs(client.font, marked);
        var vanillaGlyphs = glyphs(client.font, text);
        check(glyphs.size() == 5 && markedGlyphs.size() == glyphs.size() && vanillaGlyphs.size() == glyphs.size(),
                "One or more English or Chinese glyphs are missing");
        for (int i = 0; i < glyphs.size(); i++) {
            check(glyphs.get(i).textureView() == markedGlyphs.get(i).textureView(), "Marked text bypassed the atlas");
            check(glyphs.get(i).textureView() != vanillaGlyphs.get(i).textureView(), "GUI used a vanilla atlas");
        }
    }

    private static List<TextRenderable.Styled> glyphs(Font font, Component text) {
        var glyphs = new ArrayList<TextRenderable.Styled>();
        font.prepareText(text.getVisualOrderText(), 0, 0, -1, false, false, 0).visit(new Font.GlyphVisitor() {
            @Override public void acceptGlyph(TextRenderable.@NonNull Styled glyph) {
                glyphs.add(glyph);
            }
        });
        return glyphs;
    }

    private static void verifySearchInput() {
        var box = current.children().stream().filter(EditBox.class::isInstance)
                .map(EditBox.class::cast).findFirst().orElseThrow();
        var x = box.getX() + box.getWidth() / 2.0;
        var y = box.getY() + box.getHeight() / 2.0;
        current.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0)), false);
        for (int codePoint : "abc".codePoints().toArray()) current.charTyped(new CharacterEvent(codePoint));
        check(box.getValue().equals("abc"), "Filter search lost input after the font change");
    }

    private static ZeroDimensionTransferData.State zeroState() {
        var point = new ZeroDimensionTransferData.Point("minecraft:overworld", 128.25, 64, -32.5);
        var settings = ZeroDimensionTransferData.Settings.defaults(point).mode(ZeroDimensionTransferData.Mode.SEND);
        return new ZeroDimensionTransferData.State(settings, List.of(), List.of(point.dimension()), List.of(),
                4, 1000, true, true, "", null);
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }
}
