package org.academy.api.common.ability.darkmatter;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluids;

public enum DarkmatterLiquid implements StringRepresentable {
    WATER("water", 1),
    LAVA("lava", 2);

    public static final StringRepresentable.EnumCodec<DarkmatterLiquid> CODEC = StringRepresentable.fromEnum(DarkmatterLiquid::values);

    private final String id;
    private final float costMultiplier;

    DarkmatterLiquid(String id, float costMultiplier) {
        this.id = id;
        this.costMultiplier = costMultiplier;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public Item bucket() {
        return this == WATER ? Items.WATER_BUCKET : Items.LAVA_BUCKET;
    }

    public FlowingFluid fluid() {
        return this == WATER ? Fluids.WATER : Fluids.LAVA;
    }

    public float baseMatterCost() {
        return DarkmatterShape.BLOCK.baseMatterCost() * costMultiplier;
    }
}
