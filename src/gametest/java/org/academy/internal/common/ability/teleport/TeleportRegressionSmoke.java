package org.academy.internal.common.ability.teleport;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.darkmatter.CoatingTillSmoke;
import org.academy.internal.common.ability.program.PrecisionRedstoneSmoke;
import org.academy.internal.common.ability.teleport.chunk.ChunkDevicesSmoke;

import java.util.concurrent.CompletableFuture;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TeleportRegressionSmoke {
    private static PrecisionRedstoneSmoke circuit;
    private static CompletableFuture<Void> pulse;
    private static int start;

    private TeleportRegressionSmoke() {}

    public static CompletableFuture<Void> verify(ServerPlayer player) {
        var level = player.level();
        for (var pos : BlockPos.betweenClosed(1, 100, 5, 5, 104, 5)) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        AreaDevicesSmoke.verify(player);
        AcademyCraft.LOGGER.info("TELEPORT_REGRESSION_AREA_PASSED");
        var lighting = ChunkDevicesSmoke.verify(player);
        AcademyCraft.LOGGER.info("TELEPORT_REGRESSION_CHUNK_PASSED");
        CoatingTillSmoke.verify(player);
        AcademyCraft.LOGGER.info("TELEPORT_REGRESSION_TILL_PASSED");
        pulse = new CompletableFuture<>();
        start = level.getServer().getTickCount();
        circuit = PrecisionRedstoneSmoke.verify(player);
        return CompletableFuture.allOf(lighting, pulse);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (circuit == null) return;
        try {
            var elapsed = event.getServer().getTickCount() - start;
            if (elapsed == 6) circuit.verifyPowered();
            if (elapsed >= 20) {
                circuit.verifyExpired();
                circuit = null;
                AcademyCraft.LOGGER.info("TELEPORT_REGRESSION_REDSTONE_PASSED");
                pulse.complete(null);
            }
        } catch (Throwable failure) {
            circuit = null;
            pulse.completeExceptionally(failure);
        }
    }
}
