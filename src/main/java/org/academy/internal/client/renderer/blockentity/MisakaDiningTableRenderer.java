package org.academy.internal.client.renderer.blockentity;

import com.geckolib.renderer.GeoBlockRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;
import org.academy.internal.common.world.level.block.entity.MisakaDiningTableBlockEntity;
import org.jspecify.annotations.Nullable;

public final class MisakaDiningTableRenderer
        extends GeoBlockRenderer<MisakaDiningTableBlockEntity, MisakaDiningTableRenderer.State> {
    private static final float SERVING_SCALE = 0.72f;
    private final ItemModelResolver resolver;
    private ItemStack serving = ItemStack.EMPTY;

    public MisakaDiningTableRenderer(BlockEntityRendererProvider.Context context) {
        super(context, BlockEntityTypes.MISAKA_DINING_TABLE.get());
        resolver = context.itemModelResolver();
    }

    public static final class State extends BlockEntityRenderState {
        private final ItemStackRenderState tray = new ItemStackRenderState();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(MisakaDiningTableBlockEntity table, State state, float partialTick,
                                   Vec3 cameraPos, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        super.extractRenderState(table, state, partialTick, cameraPos, breakProgress);
        if (!table.hasFood()) {
            state.tray.clear();
            return;
        }
        // The renderer is constructed during resource reload, before item components are bound.
        if (serving.isEmpty()) serving = Items.MISAKA_TOWER.get().getDefaultInstance();
        resolver.updateForTopItem(state.tray, serving, ItemDisplayContext.FIXED, table.getLevel(), null, 0);
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        super.submit(state, poseStack, collector, camera);
        if (state.tray.isEmpty()) return;

        poseStack.pushPose();
        // The GeoItem's origin is at the bottom of the tray, just above the deck.
        poseStack.translate(0.5, 13.0 / 16.0, 0.5);
        poseStack.scale(SERVING_SCALE, SERVING_SCALE, SERVING_SCALE);
        state.tray.submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
        poseStack.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(MisakaDiningTableBlockEntity table) {
        return new AABB(table.getBlockPos()).expandTowards(0, 0.25, 0);
    }
}
