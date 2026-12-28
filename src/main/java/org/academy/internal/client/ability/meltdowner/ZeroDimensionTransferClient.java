package org.academy.internal.client.ability.meltdowner;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.hud.ability.ToggleStatusHud;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.Render;
import org.academy.api.client.renderer.LineBoxRenderer;
import org.academy.api.server.ability.spatial.SpatialTransferOperations.Status;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.ArrayList;
import java.util.Locale;

import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.*;
import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.*;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ZeroDimensionTransferClient {
    private static @Nullable State state;
    private static long receivedAt;
    private static boolean initialized;
    private static boolean awaitingOpen;
    private static boolean pickGesture;
    private ZeroDimensionTransferClient() {}

    public static void init() {
        if (initialized) return;
        initialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(ZeroDimensionTransferClient.class);
        var skill = Skills.ZERO_DIMENSION_POINT.get();
        ToggleStatusHud.Companion.registerStateProvider(skill, () -> state != null && state.enabled() && state.settings().mode() != Mode.CUT);
        ToggleStatusHud.Companion.registerDetailProvider(skill, ZeroDimensionTransferClient::statusText);
    }

    public static @Nullable State state() { return state; }

    public static boolean active() {
        return activeSession() != null;
    }

    private static @Nullable Session activeSession() {
        var session = state == null ? null : state.session();
        if (session == null) return null;
        return switch (session.status()) {
            case LOADING, SELECTING, CHARGING, READY -> session;
            default -> null;
        };
    }

    public static void send(Command command) {
        if (Minecraft.getInstance().player != null) MisakaNetworkClient.send(new Request(command));
    }

    public static void open() {
        if (ZeroDimensionWorldPick.active()) {
            ZeroDimensionWorldPick.finish(false);
            return;
        }
        var minecraft = Minecraft.getInstance();
        if (!awaitingOpen && minecraft.player != null && minecraft.gui.screen() == null
                && AbilitySystemClient.canToggleSkill(Skills.ZERO_DIMENSION_POINT.get())) {
            awaitingOpen = true;
            send(Command.action(Action.OPEN));
        }
    }

    public static void beginPick(Action action, Settings draft) { ZeroDimensionWorldPick.begin(action, draft); }

    public static boolean picking() { return ZeroDimensionWorldPick.active(); }

    /** Also supports invoking the selected skill through the ability HUD. */
    public static void press() {
        pickGesture = picking();
        if (pickGesture) ZeroDimensionWorldPick.finish(true);
        else MisakaNetworkClient.send(ZeroDimensionPoint.UsePacket.INSTANCE);
    }

    public static void release() {
        if (pickGesture) { pickGesture = false; return; }
        var minecraft = Minecraft.getInstance();
        if (picking() || minecraft.player == null || minecraft.gui.screen() instanceof ZeroDimensionTransferScreen) return;
        send(Command.action(minecraft.gui.screen() == null ? Action.RELEASE : Action.CANCEL));
    }

    @SubscribePacket public static void handle(Response packet) {
        state = packet.state;
        var minecraft = Minecraft.getInstance();
        receivedAt = minecraft.level == null ? 0 : minecraft.level.getGameTime();
        if (packet.state.open() || !packet.state.enabled()) awaitingOpen = false;
        if (picking()) {
            // A passive sync or delayed OPEN must not steal the cursor during aiming.
            if (packet.state.enabled() && !active()) return;
            ZeroDimensionWorldPick.finish(false);
        }
        var next = state;
        if (next == null) return;
        if (minecraft.gui.screen() instanceof ZeroDimensionTransferScreen screen) {
            screen.accept(next);
        } else if (minecraft.gui.screen() == null && next.enabled()
                && AbilitySystemClient.canToggleSkill(Skills.ZERO_DIMENSION_POINT.get())
                && (next.open() || next.session() != null && next.session().status() == Status.SELECTING)) {
            minecraft.gui.setScreen(new ZeroDimensionTransferScreen(next));
        }
        var current = state;
        if (current != null && !current.message().isEmpty() && minecraft.player != null && minecraft.gui.screen() == null) {
            minecraft.player.sendOverlayMessage(Component.translatable("message.academy.zero_transfer." + current.message()));
        }
    }

    public static String statusText() {
        if (state == null) return "";
        var mode = Component.translatable("screen.academy.zero_transfer.mode." + state.settings().mode().name().toLowerCase(Locale.ROOT)).getString();
        var session = state.session();
        if (session == null || !active()) return mode + " · " + state.settings().remote().dimension();
        var detail = Component.translatable("message.academy.zero_transfer." + session.detail()).getString();
        if (session.quote() == null) return mode + " · " + detail;
        return mode + " · " + detail + " · " + (int) session.quote().cp() + " CP · " + remaining() + "t";
    }

    public static int remaining() {
        if (state == null || state.session() == null || Minecraft.getInstance().level == null) return 0;
        return Math.max(0, state.session().remaining() - (int) (Minecraft.getInstance().level.getGameTime() - receivedAt));
    }

    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn ignored) { send(Command.action(Action.SYNC)); }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        state = null;
        awaitingOpen = false;
        pickGesture = false;
    }

    @SubscribeEvent public static void render(LevelRenderEvent event) {
        var minecraft = Minecraft.getInstance();
        var session = activeSession();
        if (session == null || minecraft.level == null) return;
        var dimension = minecraft.level.dimension().identifier().toString();
        var boxes = new ArrayList<AABB>();
        for (var point : session.sourceBlocks()) if (point.dimension().equals(dimension)) boxes.add(new AABB(point.block()).inflate(.004));
        for (var point : session.destinationBlocks()) if (point.dimension().equals(dimension)) boxes.add(new AABB(point.block()).inflate(.004));
        if (session.sourceBlocks().isEmpty() && session.source() != null && session.source().dimension().equals(dimension)) {
            var point = session.source();
            var entity = session.target() == null ? null : minecraft.level.getEntity(session.target());
            var bounds = new AABB(point.x() - .4, point.y(), point.z() - .4, point.x() + .4, point.y() + 1.8, point.z() + .4);
            if (session.bounds() != null) bounds = session.bounds().bounds();
            if (entity != null) bounds = entity.getBoundingBox().inflate(.01);
            boxes.add(bounds);
        }
        if (session.destinationBlocks().isEmpty() && session.destination() != null && session.destination().dimension().equals(dimension)) {
            var point = session.destination();
            var source = session.source();
            var bounds = new AABB(point.x() - .4, point.y(), point.z() - .4, point.x() + .4, point.y() + 1.8, point.z() + .4);
            if (session.bounds() != null && source != null) {
                bounds = session.bounds().bounds().move(point.x() - source.x(), point.y() - source.y(), point.z() - source.z());
            }
            boxes.add(bounds);
        }
        if (boxes.isEmpty()) return;
        var matrix = event.getMatrixStack();
        var camera = event.getCameraPosition();
        matrix.pushPose();
        matrix.translate((float) -camera.x, (float) -camera.y, (float) -camera.z);
        float alpha = session.status() == Status.READY ? 1 : .55f;
        event.submitCustomGeometry(Render.RenderTypes.MINE_DETECT_LINES, (snapshot, vertices) -> {
            for (var box : boxes) LineBoxRenderer.renderWireframeBox(snapshot, vertices, box, .55f, 1, .65f, alpha);
        });
        matrix.popPose();
    }
}
