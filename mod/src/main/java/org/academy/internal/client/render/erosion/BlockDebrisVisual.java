package org.academy.internal.client.render.erosion;

import org.academy.api.client.render.state.PoseTransforms;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

import net.minecraft.client.renderer.texture.TextureAtlas;
import org.academy.api.client.render.state.LightCoordsUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.network.BlockDebrisPacket;
import org.joml.Quaternionf;

import java.util.ArrayDeque;

public final class BlockDebrisVisual {
    private static final int LIFETIME = 40;
    private record Chip(ErosionFragmentRenderer.Surface surface, Vec3 origin, double floor, long born, int light) {}
    private static final ArrayDeque<Chip> chips = new ArrayDeque<>();

    private BlockDebrisVisual() {}
    public static void clear() { chips.clear(); }
    public static void tick(long now) { chips.removeIf(chip -> now - chip.born >= LIFETIME); }

    public static void add(ClientLevel level, BlockDebrisPacket packet) {
        if (packet.grid.count() == 0) return;
        var state = Block.stateById(packet.stateId);
        var pos = packet.pos;
        var piece = new ErosionFragment.Piece(Vec3.ZERO, new Vec3(1, 1, 1), new Quaternionf(), state, -1, packet.grid);
        var sprite = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getTexture(state, level, pos);
        var surface = new ErosionFragmentRenderer.Surface(piece, sprite, ThermalFinish.sprite(MaterialGrid.Finish.CHARRED, level, pos),
                ThermalFinish.sprite(MaterialGrid.Finish.MOLTEN, level, pos));
        var origin = Vec3.atLowerCornerOf(pos);
        var bounds = packet.grid.shape().bounds();
        var from = origin.add(bounds.getCenter().x, -.001, bounds.getCenter().z);
        var ground = level.clip(new ClipContext(from, from.add(0, -12, 0), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, CollisionContext.empty()));
        if (chips.size() >= 32) chips.removeFirst();
        chips.addLast(new Chip(surface, origin, Math.max(0, origin.y + bounds.minY - ground.getLocation().y),
                level.getGameTime(), LightCoordsUtil.getLightCoords(level, pos)));
    }

    public static void draw(LevelRenderEvent event, double now) {
        for (var chip : chips) {
            double age = Math.max(0, now - chip.born);
            var at = chip.origin.subtract(event.getCameraPosition());
            var pose = new PoseStack();
            PoseTransforms.copy(pose.last(), event.poseStack().last());
            pose.translate(at.x, at.y - Math.min(chip.floor, .02 * age * age), at.z);
            event.submitPoseGeometry(pose, RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS),
                    (p, vertices) -> ErosionFragmentRenderer.drawBlock(chip.surface, now, chip.light, p, vertices));
        }
    }
}
