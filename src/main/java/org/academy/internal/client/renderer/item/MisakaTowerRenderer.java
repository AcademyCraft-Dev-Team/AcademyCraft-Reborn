package org.academy.internal.client.renderer.item;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.model.DefaultedItemGeoModel;
import com.geckolib.renderer.GeoItemRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import org.academy.AcademyCraft;
import org.jspecify.annotations.NonNull;

public final class MisakaTowerRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<@NonNull T> {
    public MisakaTowerRenderer() {
        super(new DefaultedItemGeoModel<>(AcademyCraft.academy("misaka_tower")));
        useAlternateGuiLighting();
        withRenderLayer(OutlineBoneGeoLayer::new);
    }

    @Override
    public @NonNull RenderType getRenderType(@NonNull GeoRenderState renderState, @NonNull Identifier texture) {
        return MisakaTowerRenderTypes.body(texture);
    }
}
