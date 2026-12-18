package org.academy.internal.common.world.inventory;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import static org.academy.AcademyCraft.MOD_ID;

public class MenuTypes {
    public static final DeferredRegister<MenuType<?>> MENU_TYPES = DeferredRegister.create(BuiltInRegistries.MENU, MOD_ID);
    public static final DeferredHolder<MenuType<?>, MenuType<WindGenMenu>> WIND_GEN = MENU_TYPES.register("wind_gen",
            () -> new MenuType<>(WindGenMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<WirelessNodeMenu>> NODE = MENU_TYPES.register("node",
            () -> new MenuType<>(WirelessNodeMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<OmniCraftingMenu>> OMNI_CRAFTING_TABLE = MENU_TYPES.register("omni_crafting",
            () -> new MenuType<>(OmniCraftingMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<SolarGenMenu>> SOLAR_GEN = MENU_TYPES.register("solar_gen",
            () -> new MenuType<>(SolarGenMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<AerospaceSignalCabinMenu>> AEROSPACE_SIGNAL_CABIN =
            MENU_TYPES.register("aerospace_signal_cabin",
                    () -> new MenuType<>(AerospaceSignalCabinMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<SatelliteLaunchPadMenu>> SATELLITE_LAUNCH_PAD =
            MENU_TYPES.register("satellite_launch_pad",
                    () -> new MenuType<>(SatelliteLaunchPadMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<EnergyLaserTowerMenu>> ENERGY_LASER_TOWER =
            MENU_TYPES.register("energy_laser_tower",
                    () -> new MenuType<>(EnergyLaserTowerMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<MisakaDiningTableMenu>> MISAKA_DINING_TABLE =
            MENU_TYPES.register("misaka_dining_table",
                    () -> new MenuType<>(MisakaDiningTableMenu::new, FeatureFlags.VANILLA_SET));

    private MenuTypes() {
    }

}
