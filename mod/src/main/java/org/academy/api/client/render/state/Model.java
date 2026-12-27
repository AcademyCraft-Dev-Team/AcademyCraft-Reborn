package org.academy.api.client.render.state;

import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

import java.util.function.Function;

public class Model<S> extends HierarchicalModel<Entity> {
    private final ModelPart root;

    protected Model(ModelPart root) {
        this(root, RenderType::entityCutoutNoCull);
    }

    protected Model(ModelPart root, Function<ResourceLocation, RenderType> renderType) {
        super(renderType);
        this.root = root;
    }

    @Override
    public ModelPart root() {
        return root;
    }

    public void resetPose() {
        root.getAllParts().forEach(ModelPart::resetPose);
    }

    public void setupAnim(S state) {
        resetPose();
    }

    @Override
    public void setupAnim(Entity entity, float walk, float speed, float age, float yaw, float pitch) {
        resetPose();
    }

    protected KeyframeAnimation bake(AnimationDefinition definition) {
        return new KeyframeAnimation(this, definition);
    }
}
