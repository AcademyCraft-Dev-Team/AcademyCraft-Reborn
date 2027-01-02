package org.academy.internal.client.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.Tags;
import org.academy.internal.common.world.item.Items;

import java.util.concurrent.CompletableFuture;

import static net.minecraft.world.item.Items.*;

public final class AcademyCraftRecipeProvider extends RecipeProvider {
    private AcademyCraftRecipeProvider(HolderLookup.Provider registries, RecipeOutput output) {
        super(registries, output);
    }

    @Override
    protected void buildRecipes() {
        buildMisakaNetworkRecipes();
        buildLaboratoryRecipes();

        shaped(RecipeCategory.TOOLS, Items.SPATIAL_STORAGE_UNIT.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('E', ENDER_PEARL)
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('U', Items.EMPTY_UNIT.get())
                .pattern("PEP")
                .pattern("CUC")
                .pattern("PEP")
                .unlockedBy("has_imag_phase_plate", has(Items.IMAG_PHASE_PLATE.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.ICON.get())
                .define('A', AMETHYST_SHARD)
                .define('P', PAPER)
                .define('R', REDSTONE)
                .pattern(" A ")
                .pattern("APA")
                .pattern(" R ")
                .unlockedBy("has_amethyst_shard", has(AMETHYST_SHARD))
                .save(output);

        shaped(RecipeCategory.COMBAT, Items.DARK_MATTER_HELMET.get())
                .define('D', Items.DARKMATTER.get())
                .define('N', NETHERITE_HELMET)
                .pattern("DDD")
                .pattern("DND")
                .unlockedBy("has_netherite_helmet", has(NETHERITE_HELMET))
                .save(output);

        shaped(RecipeCategory.COMBAT, Items.DARK_MATTER_CHESTPLATE.get())
                .define('D', Items.DARKMATTER.get())
                .define('N', NETHERITE_CHESTPLATE)
                .pattern("DND")
                .pattern("DDD")
                .pattern("DDD")
                .unlockedBy("has_netherite_chestplate", has(NETHERITE_CHESTPLATE))
                .save(output);

        shaped(RecipeCategory.COMBAT, Items.DARK_MATTER_LEGGINGS.get())
                .define('D', Items.DARKMATTER.get())
                .define('N', NETHERITE_LEGGINGS)
                .pattern("DDD")
                .pattern("DND")
                .pattern("D D")
                .unlockedBy("has_netherite_leggings", has(NETHERITE_LEGGINGS))
                .save(output);

        shaped(RecipeCategory.COMBAT, Items.DARK_MATTER_BOOTS.get())
                .define('D', Items.DARKMATTER.get())
                .define('N', NETHERITE_BOOTS)
                .pattern("DND")
                .pattern("D D")
                .unlockedBy("has_netherite_boots", has(NETHERITE_BOOTS))
                .save(output);

        shaped(RecipeCategory.MISC, Items.DATA_TERMINAL.get())
                .define('G', GLASS_PANE)
                .define('I', IRON_INGOT)
                .define('R', REDSTONE)
                .pattern("IRI")
                .pattern("RGR")
                .pattern("III")
                .unlockedBy("has_redstone", has(REDSTONE))
                .save(output);

        shaped(RecipeCategory.MISC, Items.TUTORIAL.get())
                .define('A', AMETHYST_SHARD)
                .define('B', BOOK)
                .define('I', IRON_INGOT)
                .define('R', REDSTONE)
                .pattern(" A ")
                .pattern("RBR")
                .pattern(" I ")
                .unlockedBy("has_book", has(BOOK))
                .save(output);

        shaped(RecipeCategory.MISC, Items.IMAG_PHASE_DOWSING_ROD.get())
                .define('Q', COMPARATOR)
                .define('L', LIGHTNING_ROD.weathering().unaffected())
                .define('C', COMPASS)
                .define('I', IRON_INGOT)
                .pattern(" Q ")
                .pattern("LCI")
                .pattern("  I")
                .unlockedBy("has_compass", has(COMPASS))
                .save(output);

        shaped(RecipeCategory.MISC, Items.COIN.get())
                .define('N', IRON_NUGGET)
                .pattern("NN")
                .pattern("NN")
                .unlockedBy("has_iron_nugget", has(IRON_NUGGET))
                .save(output);

        shapeless(RecipeCategory.MISC, Items.PAPER_AIRPLANE.get())
                .requires(PAPER)
                .unlockedBy("has_paper", has(PAPER))
                .save(output);

        shaped(RecipeCategory.TOOLS, Items.MAGNETIC_HOOK.get())
                .define('I', IRON_INGOT)
                .pattern(" I ")
                .pattern("III")
                .pattern(" I ")
                .unlockedBy("has_iron_ingot", has(IRON_INGOT))
                .save(output);

        shaped(RecipeCategory.TOOLS, Items.CALCULATION_ASSIST_ELECTRODE.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('R', REDSTONE)
                .pattern("PCP").pattern("R R").pattern("PPP")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.TOOLS, Items.ELECTROMAGNETIC_LOCKING_GOGGLES.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('G', GLASS).define('R', REDSTONE)
                .pattern("PCP").pattern("GRG").pattern("P P")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.TOOLS, Items.CLOCKWORK_BANDAGE.get())
                .define('S', STRING).define('L', LEATHER)
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('P', Items.IMAG_PHASE_POLYMER.get())
                .pattern("SPS").pattern("LCL").pattern("SPS")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.TOOLS, Items.COMPRESSED_AIR_CANISTER.get())
                .define('P', Items.IMAG_PHASE_PLATE.get()).define('I', IRON_INGOT)
                .define('L', LEVER).define('G', GLASS)
                .pattern(" L ").pattern("PGP").pattern("PIP")
                .unlockedBy("has_imag_phase_plate", has(Items.IMAG_PHASE_PLATE.get()))
                .save(output);

        shaped(RecipeCategory.TOOLS, Items.IRON_SAND_UNIT.get())
                .define('P', Items.IMAG_PHASE_PLATE.get()).define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('I', IRON_INGOT).define('R', REDSTONE)
                .pattern("PCP").pattern("IRI").pattern("PPP")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.WIRELESS_NODE.get())
                .define('E', ENDER_PEARL)
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('C', Items.IMAG_PHASE_CRYSTAL.get())
                .define('R', Items.IMAG_PHASE_CIRCUIT.get())
                .pattern("IEI")
                .pattern("ECE")
                .pattern("IRI")
                .unlockedBy("has_ender_pearl", has(ENDER_PEARL))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.WIND_GEN_BASE.get())
                .define('S', Items.WIND_GEN_BASE_SCREEN.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .pattern(" S ")
                .pattern("PCP")
                .pattern("III")
                .unlockedBy("has_academy_display", has(Items.WIND_GEN_BASE_SCREEN.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.WIND_GEN_TOP.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .pattern("PP ")
                .pattern("ICP")
                .pattern("PP ")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.WIND_GEN_PILLAR.get(), 2)
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .pattern("PIP")
                .pattern("PIP")
                .pattern("PIP")
                .unlockedBy("has_imag_phase_plate", has(Items.IMAG_PHASE_PLATE.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.WIND_GEN_FAN_ITEM.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .pattern(" P ")
                .pattern(" I ")
                .pattern("P P")
                .unlockedBy("has_imag_phase_plate", has(Items.IMAG_PHASE_PLATE.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.OMNI_CRAFTING_TABLE.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('S', Items.WIND_GEN_BASE_SCREEN.get())
                .define('R', Items.IMAG_PHASE_CIRCUIT.get())
                .define('U', Items.EMPTY_UNIT.get())
                .define('O', OBSERVER)
                .define('C', CRAFTING_TABLE)
                .define('F', FURNACE)
                .pattern("UPS")
                .pattern("OCF")
                .pattern("IRI")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.CAT_ENGINE.get())
                .define('B', BREAD)
                .define('C', COOKED_COD)
                .define('I', IRON_INGOT)
                .define('R', REDSTONE)
                .pattern("B B")
                .pattern(" C ")
                .pattern("IRI")
                .unlockedBy("has_cooked_cod", has(COOKED_COD))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.GEOTHERMAL_GEN.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('C', COPPER_INGOT)
                .define('M', MAGMA_BLOCK)
                .define('R', REDSTONE)
                .define('P', Items.IMAG_PHASE_POLYMER.get())
                .pattern("CRC")
                .pattern("IMI")
                .pattern("PCP")
                .unlockedBy("has_magma_block", has(MAGMA_BLOCK))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.SOLAR_GEN.get())
                .define('G', Tags.Items.GLASS_PANES)
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('D', DAYLIGHT_DETECTOR)
                .define('P', Items.IMAG_PHASE_POLYMER.get())
                .define('R', REDSTONE)
                .pattern("GGG")
                .pattern("IDI")
                .pattern("PRP")
                .unlockedBy("has_daylight_detector", has(DAYLIGHT_DETECTOR))
                .save(output);

        shaped(RecipeCategory.MISC, Items.IMAG_PHASE_PLATE.get())
                .define('P', Items.IMAG_PHASE_POLYMER.get())
                .pattern("PP")
                .pattern("PP")
                .unlockedBy("has_imag_phase_polymer", has(Items.IMAG_PHASE_POLYMER.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.WIND_GEN_BASE_SCREEN.get())
                .define('G', Tags.Items.GLASS_PANES)
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('P', Items.IMAG_PHASE_POLYMER.get())
                .define('R', REDSTONE)
                .pattern("GGG")
                .pattern("III")
                .pattern("PRP")
                .unlockedBy("has_imag_phase_ingot", has(Items.IMAG_PHASE_INGOT.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.IMAG_PHASE_CIRCUIT.get())
                .define('G', GLOWSTONE_DUST)
                .define('R', REDSTONE)
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .pattern("GRG")
                .pattern("PPP")
                .unlockedBy("has_imag_phase_plate", has(Items.IMAG_PHASE_PLATE.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.ABILITY_CONTROL_TABLET.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('S', Items.WIND_GEN_BASE_SCREEN.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('Q', COMPARATOR)
                .pattern("PQS")
                .pattern("PCQ")
                .pattern("IPP")
                .unlockedBy("has_academy_display", has(Items.WIND_GEN_BASE_SCREEN.get()))
                .save(output);

        shaped(RecipeCategory.COMBAT, Items.NEEDLE.get())
                .define('N', IRON_NUGGET)
                .pattern("N")
                .pattern("N")
                .pattern("N")
                .unlockedBy("has_iron_nugget", has(IRON_NUGGET))
                .save(output);

        shaped(RecipeCategory.MISC, Items.EMPTY_UNIT.get())
                .define('I', IRON_INGOT)
                .define('G', GLASS)
                .pattern(" I ")
                .pattern("IGI")
                .pattern(" I ")
                .unlockedBy("has_iron_ingot", has(IRON_INGOT))
                .save(output);
    }

    private void buildMisakaNetworkRecipes() {
        shapeless(RecipeCategory.FOOD, Items.MISAKA_TOWER.get())
                .requires(BREAD)
                .requires(COOKED_BEEF)
                .requires(BAKED_POTATO)
                .requires(CARROT)
                .unlockedBy("has_cooked_beef", has(COOKED_BEEF))
                .save(output);

        shapeless(RecipeCategory.FOOD, Items.MISAKA_TOWER_PROMAX.get())
                .requires(Items.MISAKA_TOWER.get())
                .requires(CHORUS_FRUIT)
                .requires(PITCHER_PLANT)
                .unlockedBy("has_misaka_tower", has(Items.MISAKA_TOWER.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.MISAKA_DINING_TABLE.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('T', Items.MISAKA_TOWER.get())
                .define('H', HOPPER)
                .define('I', IRON_INGOT)
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .pattern("PTP")
                .pattern(" H ")
                .pattern("ICI")
                .unlockedBy("has_misaka_tower", has(Items.MISAKA_TOWER.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.SATELLITE_LAUNCH_PAD.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('I', IRON_BLOCK)
                .define('T', PISTON)
                .pattern("PPP")
                .pattern("ITI")
                .pattern("ICI")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.AEROSPACE_SIGNAL_CABIN.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('S', Items.WIND_GEN_BASE_SCREEN.get())
                .define('T', Items.DATA_TERMINAL.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .pattern("PSP")
                .pattern("CTC")
                .pattern("III")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);

        shaped(RecipeCategory.REDSTONE, Items.ENERGY_LASER_TOWER.get())
                .define('A', AMETHYST_SHARD)
                .define('G', GLASS)
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('N', Items.WIRELESS_NODE.get())
                .pattern("GAG")
                .pattern("ICI")
                .pattern("INI")
                .unlockedBy("has_wireless_node", has(Items.WIRELESS_NODE.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.NETWORK_RELAY_SATELLITE.get())
                .define('R', LIGHTNING_ROD.weathering().unaffected())
                .define('S', Items.SOLAR_GEN.get())
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('I', Items.IMAG_PHASE_INGOT.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .pattern(" R ")
                .pattern("SCS")
                .pattern("PIP")
                .unlockedBy("has_solar_gen", has(Items.SOLAR_GEN.get()))
                .save(output);

        shaped(RecipeCategory.MISC, Items.HYPER_NETWORK_RELAY_SATELLITE.get())
                .define('E', ENDER_EYE)
                .define('C', Items.IMAG_PHASE_CRYSTAL.get())
                .define('R', Items.IMAG_PHASE_CIRCUIT.get())
                .define('S', Items.NETWORK_RELAY_SATELLITE.get())
                .pattern(" E ")
                .pattern("CSC")
                .pattern(" R ")
                .unlockedBy("has_network_relay_satellite", has(Items.NETWORK_RELAY_SATELLITE.get()))
                .save(output);

        shaped(RecipeCategory.TOOLS, Items.LASER_DESIGNATOR.get())
                .define('A', AMETHYST_SHARD)
                .define('C', Items.IMAG_PHASE_CIRCUIT.get())
                .define('P', Items.IMAG_PHASE_PLATE.get())
                .define('U', Items.EMPTY_UNIT.get())
                .pattern("ACP")
                .pattern(" PU")
                .unlockedBy("has_imag_phase_circuit", has(Items.IMAG_PHASE_CIRCUIT.get()))
                .save(output);
    }

    private void buildLaboratoryRecipes() {
        laboratoryWallPanel(Items.LABORATORY_LIGHT_WALL_PANEL.get(), DYE.white());
        laboratoryWallPanel(Items.LABORATORY_GRAY_WALL_PANEL.get(), DYE.gray());
        laboratoryWallPanel(Items.LABORATORY_DARK_WALL_PANEL.get(), DYE.black());

        laboratoryGrate(Items.LABORATORY_LIGHT_GRATE.get(), DYE.white());
        laboratoryGrate(Items.LABORATORY_GRAY_GRATE.get(), DYE.gray());
        laboratoryGrate(Items.LABORATORY_DARK_GRATE.get(), DYE.black());

        laboratoryBricks(Items.LABORATORY_LIGHT_BRICKS.get(), DYE.white());
        laboratoryBricks(Items.LABORATORY_DARK_BRICKS.get(), DYE.black());

        shaped(RecipeCategory.REDSTONE, Items.LABORATORY_METAL_TRAPDOOR.get(), 2)
                .define('P', Items.LABORATORY_GRAY_WALL_PANEL.get())
                .define('I', IRON_INGOT)
                .pattern("PP")
                .pattern("II")
                .unlockedBy("has_laboratory_gray_wall_panel", has(Items.LABORATORY_GRAY_WALL_PANEL.get()))
                .save(output);
    }

    private void laboratoryWallPanel(Item panel, Item dye) {
        shaped(RecipeCategory.BUILDING_BLOCKS, panel, 4)
                .define('S', SMOOTH_STONE)
                .define('I', IRON_NUGGET)
                .define('D', dye)
                .pattern("ISI")
                .pattern("SDS")
                .pattern("ISI")
                .unlockedBy("has_smooth_stone", has(SMOOTH_STONE))
                .save(output);
    }

    private void laboratoryGrate(Item grate, Item dye) {
        shaped(RecipeCategory.BUILDING_BLOCKS, grate, 4)
                .define('I', IRON_NUGGET)
                .define('D', dye)
                .pattern("III")
                .pattern(" D ")
                .pattern("III")
                .unlockedBy("has_iron_nugget", has(IRON_NUGGET))
                .save(output);
    }

    private void laboratoryBricks(Item bricks, Item dye) {
        shaped(RecipeCategory.BUILDING_BLOCKS, bricks, 4)
                .define('B', STONE_BRICKS)
                .define('D', dye)
                .pattern(" B ")
                .pattern("BDB")
                .pattern(" B ")
                .unlockedBy("has_stone_bricks", has(STONE_BRICKS))
                .save(output);
    }

    public static final class Runner extends RecipeProvider.Runner {
        public Runner(PackOutput output, CompletableFuture<HolderLookup.Provider> lookupProvider) {
            super(output, lookupProvider);
        }

        @Override
        protected RecipeProvider createRecipeProvider(HolderLookup.Provider lookupProvider, RecipeOutput output) {
            return new AcademyCraftRecipeProvider(lookupProvider, output);
        }

        @Override
        public String getName() {
            return "AcademyCraft recipes";
        }
    }
}
