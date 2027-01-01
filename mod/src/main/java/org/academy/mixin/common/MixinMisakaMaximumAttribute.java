package org.academy.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Collection;

@Mixin(AttributeInstance.class)
public abstract class MixinMisakaMaximumAttribute {
    @WrapMethod(method = "setBaseValue")
    private void academy$misakaMaximumBase(double value, Operation<Void> original) {
        AttributeInstance self = AttributeInstance.class.cast(this);
        if (!MisakaVitalState.beforeAttributeMutation(self)) return;
        boolean success = false;
        try {
            original.call(value);
            success = true;
        } finally {
            MisakaVitalState.afterAttributeMutation(self, success);
        }
    }

    @WrapMethod(method = {"addOrUpdateTransientModifier", "addTransientModifier", "addOrReplacePermanentModifier",
            "addPermanentModifier", "removeModifier(Lnet/minecraft/world/entity/ai/attributes/AttributeModifier;)V"})
    private void academy$misakaMaximumModifier(AttributeModifier modifier, Operation<Void> original) {
        AttributeInstance self = AttributeInstance.class.cast(this);
        if (!MisakaVitalState.beforeAttributeMutation(self)) return;
        boolean success = false;
        try {
            original.call(modifier);
            success = true;
        } finally {
            MisakaVitalState.afterAttributeMutation(self, success);
        }
    }

    @WrapMethod(method = "addPermanentModifiers")
    private void academy$misakaMaximumModifiers(Collection<AttributeModifier> modifiers, Operation<Void> original) {
        AttributeInstance self = AttributeInstance.class.cast(this);
        if (!MisakaVitalState.beforeAttributeMutation(self)) return;
        boolean success = false;
        try {
            original.call(modifiers);
            success = true;
        } finally {
            MisakaVitalState.afterAttributeMutation(self, success);
        }
    }

    @WrapMethod(method = "removeModifiers")
    private void academy$misakaMaximumClear(Operation<Void> original) {
        AttributeInstance self = AttributeInstance.class.cast(this);
        if (!MisakaVitalState.beforeAttributeMutation(self)) return;
        boolean success = false;
        try {
            original.call();
            success = true;
        } finally {
            MisakaVitalState.afterAttributeMutation(self, success);
        }
    }

    @WrapMethod(method = "removeModifier(Lnet/minecraft/resources/Identifier;)Z")
    private boolean academy$misakaMaximumRemove(Identifier id, Operation<Boolean> original) {
        AttributeInstance self = AttributeInstance.class.cast(this);
        if (!MisakaVitalState.beforeAttributeMutation(self)) return false;
        boolean success = false;
        try {
            boolean result = original.call(id);
            success = true;
            return result;
        } finally {
            MisakaVitalState.afterAttributeMutation(self, success);
        }
    }

    @WrapMethod(method = "replaceFrom")
    private void academy$misakaMaximumReplace(AttributeInstance source, Operation<Void> original) {
        AttributeInstance self = AttributeInstance.class.cast(this);
        if (!MisakaVitalState.beforeAttributeMutation(self)) return;
        boolean success = false;
        try {
            original.call(source);
            success = true;
        } finally {
            MisakaVitalState.afterAttributeMutation(self, success);
        }
    }

    @WrapMethod(method = "apply")
    private void academy$misakaMaximumLoad(AttributeInstance.Packed packed, Operation<Void> original) {
        AttributeInstance self = AttributeInstance.class.cast(this);
        if (!MisakaVitalState.beforeAttributeMutation(self)) return;
        boolean success = false;
        try {
            original.call(packed);
            success = true;
        } finally {
            MisakaVitalState.afterAttributeMutation(self, success);
        }
    }
}
