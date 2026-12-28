package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.EntityDeathService;

import java.util.function.Consumer;

/** Opt-in real death-screen and respawn handshake test, for an isolated quick-play world. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class LethalDeathClientSmoke {
    private static boolean started;
    private static boolean respawnSent;
    private static int waited;
    private static volatile boolean settled;
    private static volatile String failure;

    private LethalDeathClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!Boolean.getBoolean("academy.lethalDeathSmoke")) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return;
        if (failure != null) throw new IllegalStateException("Lethal death client smoke failed: " + failure);
        if (++waited > 1600) throw new IllegalStateException("Lethal death client smoke timed out");
        if (!started && waited >= 100) {
            var server = minecraft.getSingleplayerServer();
            if (server == null) return;
            started = true;
            var playerId = minecraft.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                if (player == null) { failure = "Missing integrated player"; return; }
                player.setGameMode(GameType.SURVIVAL);
                player.level().getGameRules().set(GameRules.KEEP_INVENTORY, true, server);
                player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 7));
                Consumer<LivingDeathEvent> revive = death -> {
                    if (death.getEntity() != player) return;
                    death.setCanceled(true);
                    player.setHealth(20);
                };
                NeoForge.EVENT_BUS.addListener(revive);
                try {
                    settled = EntityDeathService.completeLethalDamage(player.level(), player,
                            player.damageSources().generic());
                    if (!settled || player.getHealth() != 0) failure = "Server death settlement failed";
                } catch (RuntimeException error) {
                    failure = error.toString();
                } finally {
                    NeoForge.EVENT_BUS.unregister(revive);
                }
            });
        }
        if (settled && !respawnSent && minecraft.gui.screen() instanceof DeathScreen) {
            AcademyCraft.LOGGER.info("LETHAL_DEATH_CLIENT_SCREEN_OK");
            respawnSent = true;
            minecraft.player.respawn();
        }
        if (respawnSent && minecraft.player.isAlive() && !(minecraft.gui.screen() instanceof DeathScreen)
                && minecraft.player.getInventory().countItem(Items.DIAMOND) == 7) {
            AcademyCraft.LOGGER.info("LETHAL_DEATH_CLIENT_SMOKE_PASSED");
            minecraft.stop();
        }
    }
}
