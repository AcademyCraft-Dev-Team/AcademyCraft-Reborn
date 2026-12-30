package org.academy.api.server.util;

import io.netty.buffer.Unpooled;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import org.academy.api.common.vanilla.OpenScreenPacket;
import org.jspecify.annotations.Nullable;
import org.misaka.api.common.network.packet.S2CPacket;

import java.util.function.Consumer;

public final class ServerPlayerUtil {
    public interface OpeningData {
        void writeOpeningData(FriendlyByteBuf buffer);
    }

    private ServerPlayerUtil() {
    }

    public static boolean isOnline(ServerPlayer player) {
        return player.connection != null
                && player.level().getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    public static void openMenuScreen(ServerPlayer serverPlayer, @Nullable MenuProvider menuProvider,
                                      String screenName, Consumer<FriendlyByteBuf> payloadWriter) {
        if (!isOnline(serverPlayer)) return;
        if (menuProvider == null) return;
        if (serverPlayer.containerMenu != serverPlayer.inventoryMenu) {
            serverPlayer.closeContainer();
        }
        serverPlayer.nextContainerCounter();
        var abstractContainerMenu = menuProvider.createMenu(serverPlayer.containerCounter, serverPlayer.getInventory(), serverPlayer);
        if (abstractContainerMenu == null) {
            if (serverPlayer.isSpectator()) {
                serverPlayer.sendOverlayMessage(Component.translatable("container.spectatorCantOpen").withStyle(ChatFormatting.RED));
            }
        } else {
            var payload = new FriendlyByteBuf(Unpooled.buffer());
            payload.writeVarInt(abstractContainerMenu.containerId);
            payload.writeUtf(menuProvider.getDisplayName().getString());
            payloadWriter.accept(payload);
            // The custom screen handler can run after vanilla's initial data packets.
            if (abstractContainerMenu instanceof OpeningData menu) menu.writeOpeningData(payload);

            var readableBytes = payload.readableBytes();
            var payloadBytes = new byte[readableBytes];
            payload.readBytes(payloadBytes);

            serverPlayer.connection.send(new S2CPacket(new OpenScreenPacket(screenName, payloadBytes)));
            serverPlayer.initMenu(abstractContainerMenu);
            serverPlayer.containerMenu = abstractContainerMenu;
        }
    }
}
