package org.academy.internal.client.terminal;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.network.ControlTerminalPackets.Action;
import org.academy.internal.common.network.ControlTerminalPackets.Request;
import org.academy.internal.common.network.ControlTerminalPackets.RewindState;
import org.academy.internal.common.network.ControlTerminalPackets.State;
import org.academy.internal.common.world.item.Items;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ControlTerminalClient {
    private ControlTerminalClient() {}

    @SubscribeEvent
    public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(State.TYPE, (state, context) -> {
            var gui = Minecraft.getInstance().gui;
            if (state.open()) gui.setScreen(new ControlTerminalScreen(state));
            else if (gui.screen() instanceof ControlTerminalScreen screen) screen.update(state);
        });
        event.register(RewindState.TYPE, (state, context) -> {
            if (Minecraft.getInstance().gui.screen() instanceof ControlTerminalScreen screen) screen.update(state);
        });
    }

    @SubscribeEvent
    public static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || client.gui.screen() != null || !player.isAlive()
                || !Commands.LEVEL_GAMEMASTERS.check(player.permissions())
                || !event.isAttack() && !event.isUseItem()) return;
        if (!player.getMainHandItem().is(Items.ACADEMY_CONTROL_TERMINAL)
                && !player.getOffhandItem().is(Items.ACADEMY_CONTROL_TERMINAL)) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        var action = event.isAttack() ? Action.LEFT : client.options.keyShift.isDown() ? Action.OPEN : Action.RIGHT;
        ClientPacketDistributor.sendToServer(Request.click(action));
    }
}
