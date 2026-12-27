package org.academy.internal.client.terminal;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.academy.internal.common.network.ControlTerminalPackets.Action;
import org.academy.internal.common.network.ControlTerminalPackets.Request;
import org.academy.internal.common.network.ControlTerminalPackets.RewindState;
import org.academy.internal.common.network.ControlTerminalPackets.State;
import org.academy.internal.common.world.item.Items;

@EventBusSubscriber(Dist.CLIENT)
public final class ControlTerminalClient {
    private ControlTerminalClient() {}

    public static void handle(State state) {
        var client = Minecraft.getInstance();
        if (state.open()) client.setScreen(new ControlTerminalScreen(state));
        else if (client.screen instanceof ControlTerminalScreen screen) screen.update(state);
    }

    public static void handle(RewindState state) {
        if (Minecraft.getInstance().screen instanceof ControlTerminalScreen screen) screen.update(state);
    }

    @SubscribeEvent
    public static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || client.screen != null || !player.isAlive()
                || !player.hasPermissions(Commands.LEVEL_GAMEMASTERS)
                || !event.isAttack() && !event.isUseItem()) return;
        if (!player.getMainHandItem().is(Items.ACADEMY_CONTROL_TERMINAL)
                && !player.getOffhandItem().is(Items.ACADEMY_CONTROL_TERMINAL)) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        var action = event.isAttack() ? Action.LEFT : client.options.keyShift.isDown() ? Action.OPEN : Action.RIGHT;
        PacketDistributor.sendToServer(Request.click(action));
    }
}
