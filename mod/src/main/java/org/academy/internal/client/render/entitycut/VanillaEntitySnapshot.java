package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.EntityVisualSnapshotProvider;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.client.animation.EntityRenderContext;
import org.academy.internal.client.render.erosion.AnimatedMaterialSurface;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.LivingErosion.Frame;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

public final class VanillaEntitySnapshot implements EntityVisualSnapshotProvider {
    @Override
    public Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        return capture(entity, partialTick, true);
    }

    public Optional<EntityVisualSnapshot> capture(Entity entity, float partialTick, boolean wounds) {
        if (entity.isInvisible()) return Optional.empty();
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        var renderer = dispatcher.getRenderer(entity);
        int light = dispatcher.getPackedLightCoords(entity, partialTick);
        var pose = new PoseStack();
        var collector = new Collector();
        try (collector) {
            if (wounds && entity.hasData(AttachmentTypes.LIVING_EROSION.get())) {
                dispatcher.render(entity, 0, 0, 0, entity.getYRot(), partialTick, pose, collector, light);
            } else {
                var offset = renderer.getRenderOffset(entity, partialTick);
                pose.translate(offset.x, offset.y, offset.z);
                renderer.render(entity, entity.getYRot(), partialTick, pose, collector, light);
            }
        }
        if (collector.triangles.isEmpty()) return Optional.empty();
        return Optional.of(new EntityVisualSnapshot(new CutMesh(collector.triangles), collector.materials,
                entity.getPosition(partialTick), entity.getDeltaMovement().scale(20), collector.omitted));
    }

    public record Damage(Frame frame, MaterialGrid solid, MaterialGrid original, LivingEntity actor, float partialTick) {}

    public static boolean submitDamaged(Damage damage, PoseStack root, SubmitNodeCollector out,
                                         Consumer<SubmitNodeCollector> submitLocal) {
        var level = Minecraft.getInstance().level;
        double now = level == null ? 0 : (double)level.getGameTime() + damage.partialTick;
        var actor = damage.actor;
        var provided = EntitySnapshotCapture.custom(actor, damage.partialTick);
        if (provided.isPresent()) {
            AnimatedMaterialSurface.submit(actor, provided.get(), damage.frame, damage.solid,
                    damage.original, now, root, out);
            return true;
        }
        var collector = new Collector();
        try (collector) {
            submitLocal.accept(new SubmitNodeCollector(collector));
        }
        if (collector.omitted != 0 || collector.triangles.isEmpty()) return false;
        var state = EntityRenderContext.current(actor);
        var origin = state == null ? actor.getPosition(damage.partialTick) : new Vec3(state.x, state.y, state.z);
        var raw = new EntityVisualSnapshot(new CutMesh(collector.triangles), collector.materials, origin, 0);
        AnimatedMaterialSurface.submit(actor, raw, damage.frame, damage.solid,
                damage.original, now, root, out);
        return true;
    }

    private static final class Collector implements MultiBufferSource, AutoCloseable {
        private final List<CutTriangle> triangles = new ArrayList<>();
        private final Map<Integer, RenderType> materials = new HashMap<>();
        private final Map<RenderType, CutVertexCapture> captures = new HashMap<>();
        private final List<ByteBufferBuilder> unsupported = new ArrayList<>();
        private int nextComponent;
        private int omitted;

        @Override
        public VertexConsumer getBuffer(RenderType source) {
            var material = CutRenderMaterial.forReplay(source);
            if (material == null) {
                omitted++;
                var storage = new ByteBufferBuilder(4096);
                unsupported.add(storage);
                return new BufferBuilder(storage, source.mode(), source.format());
            }
            return captures.computeIfAbsent(material, type -> {
                int id = materials.size();
                materials.put(id, type);
                return new CutVertexCapture(triangles, id, type.mode(), () -> nextComponent++);
            });
        }

        @Override
        public void close() {
            unsupported.forEach(ByteBufferBuilder::close);
            for (var vertices : captures.values()) {
                try {
                    vertices.finish();
                } catch (IllegalArgumentException incompleteGeometry) {
                    omitted++;
                }
            }
        }
    }
}
