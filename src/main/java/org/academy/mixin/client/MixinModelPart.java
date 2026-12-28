package org.academy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.academy.internal.client.animation.ArticulatedLimbDeformer;
import org.academy.internal.client.animation.ArticulatedPartAccess;
import org.academy.internal.client.animation.ArticulatedRenderScope;
import org.academy.internal.client.animation.JointBendField;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Enables Epic Fight-style multi-ring curved bending on individual {@link ModelPart}s
 * (and automatically propagates parent bends into child overlays like {@code jacket},
 * {@code rightSleeve}, {@code leftSleeve}, {@code rightPants}, {@code leftPants})
 * with guaranteed balanced push/pop scope cleanup.
 */
@Mixin(ModelPart.class)
public abstract class MixinModelPart implements ArticulatedPartAccess {
    @Shadow
    @Final
    private List<ModelPart.Cube> cubes;

    @Unique
    private @Nullable JointBendField academy$bendField;

    @Override
    public @Nullable JointBendField academy$getBendField() {
        return this.academy$bendField;
    }

    @Override
    public void academy$setBendField(@Nullable JointBendField field) {
        this.academy$bendField = field;
    }

    @WrapMethod(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V")
    private void academy$wrapCurvedJointRender(
            PoseStack poseStack,
            VertexConsumer consumer,
            int packedLight,
            int packedOverlay,
            int color,
            Operation<Void> original
    ) {
        boolean pushed = ArticulatedRenderScope.enterPart(ModelPart.class.cast(this), this.academy$bendField);
        try {
            original.call(poseStack, consumer, packedLight, packedOverlay, color);
        } finally {
            if (pushed) {
                ArticulatedRenderScope.pop();
            }
        }
    }

    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void academy$compileCurvedJoint(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            int packedLight,
            int packedOverlay,
            int color,
            CallbackInfo ci
    ) {
        JointBendField activeField = ArticulatedRenderScope.current();
        if (activeField == null || !activeField.isActive()) {
            return;
        }
        ArticulatedLimbDeformer.compileDeformed(
                this.cubes,
                activeField,
                pose,
                consumer,
                packedLight,
                packedOverlay,
                color
        );
        ci.cancel();
    }
}
