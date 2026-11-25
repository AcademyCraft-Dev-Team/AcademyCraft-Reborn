package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.program.PrecisionFactorMultiplayerSmoke;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;

import java.nio.file.Files;

import static org.academy.internal.common.ability.program.PrecisionFactorMultiplayerSmoke.*;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class PrecisionFactorMultiplayerClientSmoke {
    private static boolean hiddenReceived;
    private static boolean visibleReceived;
    private static boolean reported;
    private static boolean connecting;
    private static int readyTicks;
    private static int ticks;

    private PrecisionFactorMultiplayerClientSmoke() {}

    @SubscribeEvent
    public static void chat(ClientChatReceivedEvent event) {
        if (!clientRole()) return;
        var message = event.getMessage().getString();
        hiddenReceived |= message.contains(PRIVATE);
        visibleReceived |= message.contains(PUBLIC);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!clientRole()) return;
        var client = Minecraft.getInstance();
        try {
            require(++ticks < 5_000, "Timed out waiting for server and peer");
            var serverResult = root().resolve("server-result.txt");
            if (Files.isRegularFile(serverResult)) {
                if (!reported) report(Files.readString(serverResult));
                client.stop();
                return;
            }
            if (!connecting && client.isGameLoadFinished() && client.gui.overlay() == null && client.gui.screen() instanceof TitleScreen title) {
                connecting = true;
                var address = new ServerAddress("127.0.0.1", 25575);
                ConnectScreen.startConnecting(title, client, address,
                        new ServerData("Precision multiplayer fixture", address.toString(), ServerData.Type.OTHER), true, null);
            }
            if (reported || client.player == null || client.level == null || client.getConnection() == null) return;
            require(!client.getConnection().getConnection().isMemoryConnection(), "Remote TCP connection required");
            var ready = root().resolve("ready.txt");
            if (!Files.isRegularFile(ready)) return;
            var actor = ROLE.equals("actor");
            if (++readyTicks == 8 && actor) client.getConnection().sendChat(PRIVATE);
            if (readyTicks == 24 && actor) client.getConnection().sendChat(PUBLIC);
            if (!visibleReceived || readyTicks < 30) return;
            var coordinate = Files.readString(ready).split(" ");
            var pos = new BlockPos(Integer.parseInt(coordinate[0]), Integer.parseInt(coordinate[1]), Integer.parseInt(coordinate[2]));
            if (!(client.level.getBlockEntity(pos) instanceof DarkmatterBlockEntity block)) return;
            var profile = block.profile().behavior();
            if (profile.template().isEmpty()) return;
            var player = client.player.getUUID();
            require(profile.visibility().permits(player) == actor, "Incorrect recipient visibility");
            require(profile.passage().permits(player) != actor, "Collision rule depended on visibility");
            require(hiddenReceived == actor, "Incorrect private-prefix delivery");
            report("PASS\nreal_tcp=true\nprivate_received=" + hiddenReceived + "\n");
        } catch (Exception failure) {
            AcademyCraft.LOGGER.error("Precision client verification failed", failure);
            try {
                report("FAIL\n" + failure);
            } catch (Exception ignored) {
            }
            client.stop();
        }
    }

    private static boolean clientRole() {
        return PrecisionFactorMultiplayerSmoke.ROLE.equals("actor") || ROLE.equals("observer");
    }

    private static void report(String text) throws java.io.IOException {
        if (reported) return;
        Files.writeString(root().resolve(ROLE + "-result.txt"), text);
        reported = true;
    }
}
