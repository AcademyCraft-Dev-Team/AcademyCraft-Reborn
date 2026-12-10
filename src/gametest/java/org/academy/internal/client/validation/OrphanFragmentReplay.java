package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.client.render.entitycut.VanillaEntitySnapshot;
import org.academy.internal.common.erosion.ErosionFragment;

import java.io.IOException;
import java.nio.file.Files;

/** Reopens a copied save containing a detached body whose original entity is no longer tracked. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class OrphanFragmentReplay {
    private static final boolean ENABLED = "replay".equals(System.getenv("ACADEMY_BEAM_EROSION_TEST"));
    private static final String SOURCE_TYPE = System.getProperty("academy.erosionReplayType");
    private static final ErosionSceneGate scene = new ErosionSceneGate();
    private static int ticks;

    @SubscribeEvent
    public static void client(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        var mc = Minecraft.getInstance();
        BeamErosionLoad.enterFixture(mc);
        if (mc.level == null || mc.player == null) return;
        if (++ticks > 1200) {
            finish(mc, "FAIL No saved orphan fragment rendered near the player");
            return;
        }
        if (!scene.ready(mc, mc.player.blockPosition(), true)) return;
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ErosionFragment fragment) || fragment.pieces().size() != 1) continue;
            var source = fragment.pieces().getFirst().source();
            if (source.isEmpty() || mc.level.getEntity(source.get().entity()) != null) continue;
            if (SOURCE_TYPE != null && !SOURCE_TYPE.equals(source.get().type().toString())) continue;
            var captured = new VanillaEntitySnapshot().capture(fragment, 1, false);
            if (captured.isEmpty() || captured.get().mesh().isEmpty() || captured.get().materials().isEmpty()) {
                finish(mc, "FAIL Empty saved fragment mesh for " + source.get().type());
                return;
            }
            var snapshot = captured.get();
            AcademyCraft.LOGGER.info("Rendered saved {} fragment at {} with {} triangles and absent source {}",
                    source.get().type(), fragment.position(), snapshot.mesh().triangles().size(), source.get().entity());
            finish(mc, "PASS");
            return;
        }
    }

    private static void finish(Minecraft mc, String result) {
        try {
            Files.writeString(mc.gameDirectory.toPath().resolve("erosion-result.txt"), result);
        } catch (IOException failure) {
            AcademyCraft.LOGGER.error("Cannot record fragment replay result {}", result, failure);
        }
        mc.stop();
    }
}
