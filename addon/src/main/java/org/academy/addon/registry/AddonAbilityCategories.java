package org.academy.addon.registry;

import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.mentalout.Mentalout;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.registries.Registries;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonAbilityCategories {
    public static final DeferredRegister<AbilityCategory> ABILITY_CATEGORIES =
            DeferredRegister.create(Registries.Keys.ABILITY_CATEGORIES, MOD_ID);
    public static final DeferredHolder<AbilityCategory, Darkmatter> DARKMATTER =
            ABILITY_CATEGORIES.register(AddonAbilityProfiles.DARKMATTER, Darkmatter::new);
    public static final DeferredHolder<AbilityCategory, Mentalout> MENTALOUT =
            ABILITY_CATEGORIES.register(AddonAbilityProfiles.MENTALOUT, Mentalout::new);

    private AddonAbilityCategories() {
    }
}
