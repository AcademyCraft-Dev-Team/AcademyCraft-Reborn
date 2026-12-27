package org.academy.internal.client.resources.model.cuboid;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.IModelBuilder;
import net.neoforged.neoforge.client.model.geometry.IGeometryBakingContext;
import net.neoforged.neoforge.client.model.geometry.IGeometryLoader;
import net.neoforged.neoforge.client.model.geometry.SimpleUnbakedGeometry;
import net.neoforged.neoforge.client.model.geometry.UnbakedGeometryHelper;

import java.util.function.Function;

import static org.academy.AcademyCraft.academy;

@EventBusSubscriber(Dist.CLIENT)
public final class CoinModelGenerator extends SimpleUnbakedGeometry<CoinModelGenerator> {
    public static final ResourceLocation COIN_ITEM_MODEL_ID = academy("builtin/coin");

    private CoinModelGenerator() {
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterGeometryLoaders event) {
        IGeometryLoader<CoinModelGenerator> loader = (json, context) -> new CoinModelGenerator();
        event.register(COIN_ITEM_MODEL_ID, loader);
    }

    @Override
    protected void addQuads(IGeometryBakingContext context, IModelBuilder<?> builder, ModelBaker baker,
                            Function<Material, TextureAtlasSprite> spriteGetter, ModelState state) {
        var front = spriteGetter.apply(context.getMaterial("front"));
        var back = spriteGetter.apply(context.getMaterial("back"));
        for (var element : UnbakedGeometryHelper.createUnbakedItemElements(0, front)) {
            element.faces.forEach((direction, face) -> {
                var sprite = direction == Direction.NORTH ? back : front;
                builder.addUnculledFace(UnbakedGeometryHelper.bakeElementFace(element, face, sprite, direction, state));
            });
        }
    }
}
