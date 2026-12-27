package org.academy.internal.common.ability.level0;

import net.minecraft.resources.ResourceLocation;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityCategory;

public final class Level0 extends AbilityCategory {
    public Level0() {
        super(100);
    }

    @Override
    public boolean supportsCommonSkills() {
        return false;
    }

    @Override
    public ResourceLocation getIcon() {
        return R.textures.ability.level0.icon;
    }

    @Override
    public String getDisplayName() {
        return "N/A";
    }
}
