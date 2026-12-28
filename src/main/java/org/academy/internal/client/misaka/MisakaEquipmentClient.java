package org.academy.internal.client.misaka;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.misaka.EquipmentPerformance;
import org.academy.api.common.misaka.EquipmentTargeting;
import org.academy.api.common.misaka.MisakaEquipmentSlots;
import org.academy.internal.common.network.misaka.MisakaEquipmentActionPacket;
import org.academy.internal.common.network.misaka.MisakaEquipmentStatePacket;
import org.academy.internal.common.world.item.MisakaEquipmentItem;
import org.lwjgl.glfw.GLFW;
import org.misaka.MisakaNetworkClient;
import org.jspecify.annotations.Nullable;

import java.util.List;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class MisakaEquipmentClient {
    private static MisakaEquipmentStatePacket state = empty();
    private static long receivedAt;

    private MisakaEquipmentClient() {
    }

    public static void init() {
        InputSystem.addConfiguredKeyBinding("equipment.lock_target",
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW.GLFW_KEY_GRAVE_ACCENT, InputConstants.PRESS, 0),
                context -> sendLockAction(false));
        InputSystem.addConfiguredKeyBinding("equipment.clear_target",
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW.GLFW_KEY_GRAVE_ACCENT,
                        InputConstants.PRESS, GLFW.GLFW_MOD_SHIFT), context -> sendLockAction(true));
    }

    private static void sendLockAction(boolean clear) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.gui.screen() != null || TerminalHud.Companion.isActive()
                || !client.isWindowActive()
                || MisakaEquipmentSlots.equipped(client.player, MisakaEquipmentItem.Kind.GOGGLES).isEmpty()) return;
        var player = client.player;
        MisakaNetworkClient.send(new MisakaEquipmentActionPacket(clear ? 4 : 3, false, player.getYRot(), player.getXRot()));
    }

    public static void apply(MisakaEquipmentStatePacket packet) {
        state = packet;
        receivedAt = System.nanoTime();
    }

    public static MisakaEquipmentStatePacket state() {
        return state;
    }

    public static @Nullable LivingEntity lockedTarget() {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || client.level == null || !player.isAlive() || player.isSpectator()
                || System.nanoTime() - receivedAt > 1_000_000_000L) return null;
        var goggles = MisakaEquipmentSlots.equipped(player, MisakaEquipmentItem.Kind.GOGGLES);
        if (goggles.isEmpty() || !MisakaEquipmentItem.enabled(goggles)) return null;
        var row = state.rows().get(MisakaEquipmentItem.Kind.GOGGLES.ordinal());
        var entity = client.level.getEntity(state.targetId());
        return entity instanceof LivingEntity target && target.getUUID().equals(state.targetUuid())
                && row.mskPerSecond() > 0 && EquipmentTargeting.canLock(player, target,
                EquipmentPerformance.lockRange(row.mskPerSecond())) ? target : null;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || client.level == null) {
            state = empty();
            return;
        }
        if (client.gui.screen() != null || TerminalHud.Companion.isActive() || !client.isWindowActive()
                || !player.isAlive() || player.isSpectator() || System.nanoTime() - receivedAt > 1_000_000_000L) return;
        var target = lockedTarget();
        if (target == null) return;
        var direction = EquipmentTargeting.headPosition(target).subtract(player.getEyePosition());
        float yaw = (float) (Mth.atan2(direction.z, direction.x) * 180 / Math.PI) - 90;
        float pitch = (float) (-Mth.atan2(direction.y, direction.horizontalDistance()) * 180 / Math.PI);
        player.setYRot(player.getYRot() + Mth.wrapDegrees(yaw - player.getYRot()));
        player.setXRot(Math.clamp(pitch, -90, 90));
        player.setYHeadRot(player.getYRot());
    }

    private static MisakaEquipmentStatePacket empty() {
        var row = new MisakaEquipmentStatePacket.Row(false, false, 0);
        return new MisakaEquipmentStatePacket(List.of(row, row, row), -1, null);
    }
}
