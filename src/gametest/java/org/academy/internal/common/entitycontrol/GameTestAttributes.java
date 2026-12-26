package org.academy.internal.common.entitycontrol;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;

import java.util.Objects;

public final class GameTestAttributes {
    private GameTestAttributes() {
    }

    public static AttributeInstance requireAttribute(LivingEntity entity, Holder<Attribute> attribute) {
        return Objects.requireNonNull(entity.getAttribute(attribute),
                () -> entity.getType() + " is missing " + attribute.getRegisteredName());
    }
}
