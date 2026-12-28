package org.academy.internal.common.ability.electromaster;

import net.minecraft.resources.Identifier;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.AbilityResourceSpec;
import org.academy.internal.common.ability.development.AbilityDevelopmentProfiles;

import java.util.Optional;

public final class Electromaster extends AbilityCategory {
    public static final AbilityCategory INSTANCE = new Electromaster();

    public Electromaster() {
        super(0.1F, AbilityDevelopmentProfiles.ELECTROMASTER);
    }

    @Override
    public Optional<AbilityResourceSpec> getResourceSpec() {
        return Optional.of(AbilityResourceSpec.fixed(100));
    }

    @Override
    public Identifier getDeveloperIcon() {
        return R.textures.ability.electromaster.icon;
    }

    @Override
    public String getDisplayName() {
        return "Electromaster";
    }
}
