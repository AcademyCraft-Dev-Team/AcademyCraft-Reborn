package org.academy.internal.client.app.tutorial

import net.minecraft.world.level.ItemLike
import org.academy.internal.common.world.inventory.OmniCraftingMenu
import net.minecraft.world.item.Items as VanillaItems
import org.academy.internal.common.world.item.Items as AcademyItems

object TutorialCatalog {
    const val TOTAL_STAGES = 7

    enum class Section(val id: String, val keyLabel: String) {
        PROGRESSION("progression", "app.academy.tutorial.section.progression"),
        RECIPES("recipes", "app.academy.tutorial.section.recipes"),
        POWER("power", "app.academy.tutorial.section.power"),
        MISAKA("misaka", "app.academy.tutorial.section.misaka")
    }

    data class RecipeVariant(
        val keyLabel: String? = null,
        val rows: () -> List<List<ItemLike?>>,
        val result: () -> ItemLike,
        val resultCount: Int = 1,
        val energyCost: Int = 0,
        val fluidCostMb: Int = 0
    ) {
        val isOmniCrafting: Boolean
            get() = energyCost > 0 || fluidCostMb > 0
    }

    data class FusionEntry(
        val input: () -> ItemLike,
        val inputCount: Int,
        val output: () -> ItemLike,
        val ticks: Int
    )

    data class Page(
        val id: String,
        val section: Section,
        val keyNav: String,
        val keyEyebrow: String,
        val keyTitle: String,
        val keyBrief: String,
        val keysBody: List<String>,
        val stage: Int? = null,
        val keyPreview: String? = null,
        val recipes: List<RecipeVariant> = emptyList(),
        val isFusion: Boolean = false,
        val relatedPageIds: List<String> = emptyList()
    )

    val fusionEntries: List<FusionEntry> = listOf(
        FusionEntry({ VanillaItems.CLAY_BALL }, 1, { AcademyItems.IMAG_PHASE_POLYMER.get() }, 10),
        FusionEntry({ VanillaItems.IRON_NUGGET }, 36, { AcademyItems.IMAG_PHASE_INGOT.get() }, 10),
        FusionEntry({ VanillaItems.DIAMOND }, 4, { AcademyItems.IMAG_PHASE_CRYSTAL.get() }, 40),
        FusionEntry({ VanillaItems.EMERALD }, 4, { AcademyItems.IMAG_PHASE_CRYSTAL.get() }, 40),
        FusionEntry({ VanillaItems.GLOW_INK_SAC }, 1, { VanillaItems.GLOWSTONE_DUST }, 20),
        FusionEntry({ VanillaItems.AMETHYST_SHARD }, 32, { VanillaItems.NETHERITE_SCRAP }, 40)
    )

    val pages: List<Page> = listOf(
        Page(
            id = "route",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.route",
            keyEyebrow = "app.academy.tutorial.eyebrow.route",
            keyTitle = "app.academy.tutorial.page.route.title",
            keyBrief = "app.academy.tutorial.page.route.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.route.body.1",
                "app.academy.tutorial.page.route.body.2"
            ),
            stage = 0,
            keyPreview = "app.academy.tutorial.page.route.preview",
            relatedPageIds = listOf("step_1", "recipe_terminal", "recipe_developer")
        ),
        Page(
            id = "step_1",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.step.1",
            keyEyebrow = "app.academy.tutorial.eyebrow.tutorial",
            keyTitle = "app.academy.tutorial.page.step.1.title",
            keyBrief = "app.academy.tutorial.page.step.1.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.step.1.body.1",
                "app.academy.tutorial.page.step.1.body.2"
            ),
            stage = 1,
            keyPreview = "app.academy.tutorial.page.step.1.preview",
            relatedPageIds = listOf("recipe_terminal", "recipe_cloud", "step_2")
        ),
        Page(
            id = "step_2",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.step.2",
            keyEyebrow = "app.academy.tutorial.eyebrow.tutorial",
            keyTitle = "app.academy.tutorial.page.step.2.title",
            keyBrief = "app.academy.tutorial.page.step.2.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.step.2.body.1",
                "app.academy.tutorial.page.step.2.body.2"
            ),
            stage = 2,
            keyPreview = "app.academy.tutorial.page.step.2.preview",
            relatedPageIds = listOf("recipe_probe", "recipe_empty_unit", "fusion", "step_3")
        ),
        Page(
            id = "step_3",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.step.3",
            keyEyebrow = "app.academy.tutorial.eyebrow.tutorial",
            keyTitle = "app.academy.tutorial.page.step.3.title",
            keyBrief = "app.academy.tutorial.page.step.3.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.step.3.body.1",
                "app.academy.tutorial.page.step.3.body.2"
            ),
            stage = 3,
            keyPreview = "app.academy.tutorial.page.step.3.preview",
            relatedPageIds = listOf("recipe_plate", "recipe_circuit", "recipe_solar", "recipe_geothermal", "step_4")
        ),
        Page(
            id = "step_4",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.step.4",
            keyEyebrow = "app.academy.tutorial.eyebrow.tutorial",
            keyTitle = "app.academy.tutorial.page.step.4.title",
            keyBrief = "app.academy.tutorial.page.step.4.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.step.4.body.1",
                "app.academy.tutorial.page.step.4.body.2"
            ),
            stage = 4,
            keyPreview = "app.academy.tutorial.page.step.4.preview",
            relatedPageIds = listOf("recipe_tablet", "recipe_solar", "step_5")
        ),
        Page(
            id = "step_5",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.step.5",
            keyEyebrow = "app.academy.tutorial.eyebrow.tutorial",
            keyTitle = "app.academy.tutorial.page.step.5.title",
            keyBrief = "app.academy.tutorial.page.step.5.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.step.5.body.1",
                "app.academy.tutorial.page.step.5.body.2"
            ),
            stage = 5,
            keyPreview = "app.academy.tutorial.page.step.5.preview",
            relatedPageIds = listOf("recipe_wireless_node", "recipe_omni", "energy_wind", "step_6")
        ),
        Page(
            id = "step_6",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.step.6",
            keyEyebrow = "app.academy.tutorial.eyebrow.tutorial",
            keyTitle = "app.academy.tutorial.page.step.6.title",
            keyBrief = "app.academy.tutorial.page.step.6.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.step.6.body.1",
                "app.academy.tutorial.page.step.6.body.2"
            ),
            stage = 6,
            keyPreview = "app.academy.tutorial.page.step.6.preview",
            relatedPageIds = listOf("recipe_developer", "recipe_omni", "step_7")
        ),
        Page(
            id = "step_7",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.step.7",
            keyEyebrow = "app.academy.tutorial.eyebrow.tutorial",
            keyTitle = "app.academy.tutorial.page.step.7.title",
            keyBrief = "app.academy.tutorial.page.step.7.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.step.7.body.1",
                "app.academy.tutorial.page.step.7.body.2"
            ),
            stage = 7,
            keyPreview = "app.academy.tutorial.page.step.7.preview",
            relatedPageIds = listOf("recipe_terminal", "misaka_overview")
        ),
        Page(
            id = "project",
            section = Section.PROGRESSION,
            keyNav = "app.academy.tutorial.nav.project",
            keyEyebrow = "app.academy.tutorial.eyebrow.project",
            keyTitle = "app.academy.tutorial.page.project.title",
            keyBrief = "app.academy.tutorial.page.project.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.project.body.1",
                "app.academy.tutorial.page.project.body.2"
            ),
            keyPreview = "app.academy.tutorial.page.project.preview",
            relatedPageIds = listOf("route", "step_1", "recipe_cloud")
        ),
        recipePage(
            id = "terminal",
            section = Section.RECIPES,
            titleKey = "item.academy.data_terminal",
            relatedPageIds = listOf("step_1", "recipe_cloud"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(VanillaItems.IRON_INGOT, VanillaItems.REDSTONE, VanillaItems.IRON_INGOT),
                        row(VanillaItems.REDSTONE, VanillaItems.GLASS_PANE, VanillaItems.REDSTONE),
                        row(VanillaItems.IRON_INGOT, VanillaItems.IRON_INGOT, VanillaItems.IRON_INGOT)
                    )
                },
                result = { AcademyItems.DATA_TERMINAL.get() }
            )
        ),
        recipePage(
            id = "cloud",
            section = Section.RECIPES,
            titleKey = "item.academy.tutorial",
            relatedPageIds = listOf("route", "recipe_terminal"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(null, VanillaItems.AMETHYST_SHARD, null),
                        row(VanillaItems.REDSTONE, VanillaItems.BOOK, VanillaItems.REDSTONE),
                        row(null, VanillaItems.IRON_INGOT, null)
                    )
                },
                result = { AcademyItems.TUTORIAL.get() }
            )
        ),
        recipePage(
            id = "probe",
            section = Section.RECIPES,
            titleKey = "item.academy.imag_phase_dowsing_rod",
            relatedPageIds = listOf("step_2", "fusion"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(null, VanillaItems.COMPARATOR, null),
                        row(
                            VanillaItems.LIGHTNING_ROD.weathering().unaffected(),
                            VanillaItems.COMPASS,
                            VanillaItems.IRON_INGOT
                        ),
                        row(null, null, VanillaItems.IRON_INGOT)
                    )
                },
                result = { AcademyItems.IMAG_PHASE_DOWSING_ROD.get() }
            )
        ),
        recipePage(
            id = "empty_unit",
            section = Section.RECIPES,
            titleKey = "item.academy.empty_unit",
            relatedPageIds = listOf("step_2", "recipe_omni", "recipe_developer"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(null, VanillaItems.IRON_INGOT, null),
                        row(VanillaItems.IRON_INGOT, VanillaItems.GLASS, VanillaItems.IRON_INGOT),
                        row(null, VanillaItems.IRON_INGOT, null)
                    )
                },
                result = { AcademyItems.EMPTY_UNIT.get() }
            )
        ),
        Page(
            id = "fusion",
            section = Section.RECIPES,
            keyNav = "app.academy.tutorial.nav.fusion",
            keyEyebrow = "app.academy.tutorial.eyebrow.fusion",
            keyTitle = "app.academy.tutorial.page.fusion.title",
            keyBrief = "app.academy.tutorial.page.fusion.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.fusion.body.1",
                "app.academy.tutorial.page.fusion.body.2"
            ),
            keyPreview = "app.academy.tutorial.page.fusion.preview",
            isFusion = true,
            relatedPageIds = listOf("recipe_probe", "recipe_plate", "recipe_circuit")
        ),
        recipePage(
            id = "plate",
            section = Section.RECIPES,
            titleKey = "item.academy.imag_phase_plate",
            relatedPageIds = listOf("fusion", "recipe_circuit", "recipe_tablet"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(AcademyItems.IMAG_PHASE_POLYMER.get(), AcademyItems.IMAG_PHASE_POLYMER.get(), null),
                        row(AcademyItems.IMAG_PHASE_POLYMER.get(), AcademyItems.IMAG_PHASE_POLYMER.get(), null),
                        row(null, null, null)
                    )
                },
                result = { AcademyItems.IMAG_PHASE_PLATE.get() }
            )
        ),
        recipePage(
            id = "screen",
            section = Section.RECIPES,
            titleKey = "item.academy.wind_gen_base_screen",
            relatedPageIds = listOf("fusion", "recipe_tablet", "recipe_omni"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(
                            VanillaItems.STAINED_GLASS_PANE.gray(),
                            VanillaItems.STAINED_GLASS_PANE.gray(),
                            VanillaItems.STAINED_GLASS_PANE.gray()
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            AcademyItems.IMAG_PHASE_INGOT.get()
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_POLYMER.get(),
                            VanillaItems.REDSTONE,
                            AcademyItems.IMAG_PHASE_POLYMER.get()
                        )
                    )
                },
                result = { AcademyItems.WIND_GEN_BASE_SCREEN.get() }
            )
        ),
        recipePage(
            id = "circuit",
            section = Section.RECIPES,
            titleKey = "item.academy.imag_phase_circuit",
            relatedPageIds = listOf("fusion", "recipe_plate", "recipe_tablet", "recipe_omni"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(VanillaItems.GLOWSTONE_DUST, VanillaItems.REDSTONE, VanillaItems.GLOWSTONE_DUST),
                        row(
                            AcademyItems.IMAG_PHASE_PLATE.get(),
                            AcademyItems.IMAG_PHASE_PLATE.get(),
                            AcademyItems.IMAG_PHASE_PLATE.get()
                        ),
                        row(null, null, null)
                    )
                },
                result = { AcademyItems.IMAG_PHASE_CIRCUIT.get() }
            )
        ),
        recipePage(
            id = "tablet",
            section = Section.RECIPES,
            titleKey = "item.academy.ability_control_tablet",
            relatedPageIds = listOf("step_4", "recipe_solar", "recipe_developer"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(
                            AcademyItems.IMAG_PHASE_PLATE.get(),
                            VanillaItems.COMPARATOR,
                            AcademyItems.WIND_GEN_BASE_SCREEN.get()
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_PLATE.get(),
                            AcademyItems.IMAG_PHASE_CIRCUIT.get(),
                            VanillaItems.COMPARATOR
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            AcademyItems.IMAG_PHASE_PLATE.get(),
                            AcademyItems.IMAG_PHASE_PLATE.get()
                        )
                    )
                },
                result = { AcademyItems.ABILITY_CONTROL_TABLET.get() }
            )
        ),
        recipePage(
            id = "omni",
            section = Section.RECIPES,
            titleKey = "block.academy.omni_crafting_table",
            relatedPageIds = listOf("step_5", "recipe_wireless_node", "recipe_empty_unit", "recipe_developer"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(
                            AcademyItems.EMPTY_UNIT.get(),
                            AcademyItems.IMAG_PHASE_PLATE.get(),
                            AcademyItems.WIND_GEN_BASE_SCREEN.get()
                        ),
                        row(VanillaItems.OBSERVER, VanillaItems.CRAFTING_TABLE, VanillaItems.FURNACE),
                        row(
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            AcademyItems.IMAG_PHASE_CIRCUIT.get(),
                            AcademyItems.IMAG_PHASE_INGOT.get()
                        )
                    )
                },
                result = { AcademyItems.OMNI_CRAFTING_TABLE.get() }
            )
        ),
        Page(
            id = "recipe_developer",
            section = Section.RECIPES,
            keyNav = "app.academy.tutorial.nav.recipe.developer",
            keyEyebrow = "app.academy.tutorial.eyebrow.omni",
            keyTitle = "block.academy.ability_developer",
            keyBrief = "app.academy.tutorial.page.recipe.developer.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.recipe.developer.body.1",
                "app.academy.tutorial.page.recipe.developer.body.2"
            ),
            recipes = listOf(
                RecipeVariant(
                    rows = {
                        listOf(
                            row(
                                VanillaItems.STAINED_GLASS_PANE.blue(),
                                VanillaItems.STAINED_GLASS_PANE.blue(),
                                AcademyItems.ABILITY_CONTROL_TABLET.get()
                            ),
                            row(
                                AcademyItems.WIND_GEN_BASE_SCREEN.get(),
                                VanillaItems.BED.red(),
                                AcademyItems.IMAG_PHASE_CIRCUIT.get()
                            ),
                            row(
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_INGOT.get()
                            )
                        )
                    },
                    result = { AcademyItems.ABILITY_DEVELOPER.get() },
                    energyCost = OmniCraftingMenu.SPECIAL_RECIPE_ENERGY,
                    fluidCostMb = OmniCraftingMenu.SPECIAL_RECIPE_FLUID
                )
            ),
            relatedPageIds = listOf("step_6", "recipe_omni", "recipe_tablet", "recipe_wireless_node")
        ),
        recipePage(
            id = "solar",
            section = Section.POWER,
            titleKey = "block.academy.solar_gen",
            relatedPageIds = listOf("step_3", "recipe_tablet", "recipe_wireless_node"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(
                            VanillaItems.STAINED_GLASS_PANE.gray(),
                            VanillaItems.STAINED_GLASS_PANE.gray(),
                            VanillaItems.STAINED_GLASS_PANE.gray()
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            VanillaItems.DAYLIGHT_DETECTOR,
                            AcademyItems.IMAG_PHASE_INGOT.get()
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_POLYMER.get(),
                            VanillaItems.REDSTONE,
                            AcademyItems.IMAG_PHASE_POLYMER.get()
                        )
                    )
                },
                result = { AcademyItems.SOLAR_GEN.get() }
            )
        ),
        recipePage(
            id = "geothermal",
            section = Section.POWER,
            titleKey = "block.academy.geothermal_gen",
            relatedPageIds = listOf("step_3", "recipe_tablet", "recipe_wireless_node"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(VanillaItems.COPPER_INGOT, VanillaItems.REDSTONE, VanillaItems.COPPER_INGOT),
                        row(
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            VanillaItems.MAGMA_BLOCK,
                            AcademyItems.IMAG_PHASE_INGOT.get()
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_POLYMER.get(),
                            VanillaItems.COPPER_INGOT,
                            AcademyItems.IMAG_PHASE_POLYMER.get()
                        )
                    )
                },
                result = { AcademyItems.GEOTHERMAL_GEN.get() }
            )
        ),
        recipePage(
            id = "wireless_node",
            section = Section.POWER,
            titleKey = "block.academy.wireless_node",
            relatedPageIds = listOf("step_5", "recipe_omni", "recipe_developer", "energy_wind"),
            variant = RecipeVariant(
                rows = {
                    listOf(
                        row(
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            VanillaItems.ENDER_PEARL,
                            AcademyItems.IMAG_PHASE_INGOT.get()
                        ),
                        row(
                            VanillaItems.ENDER_PEARL,
                            AcademyItems.IMAG_PHASE_CRYSTAL.get(),
                            VanillaItems.ENDER_PEARL
                        ),
                        row(
                            AcademyItems.IMAG_PHASE_INGOT.get(),
                            AcademyItems.IMAG_PHASE_CIRCUIT.get(),
                            AcademyItems.IMAG_PHASE_INGOT.get()
                        )
                    )
                },
                result = { AcademyItems.WIRELESS_NODE.get() }
            )
        ),
        Page(
            id = "energy_wind",
            section = Section.POWER,
            keyNav = "app.academy.tutorial.nav.energy.wind",
            keyEyebrow = "app.academy.tutorial.eyebrow.power",
            keyTitle = "app.academy.tutorial.page.energy.wind.title",
            keyBrief = "app.academy.tutorial.page.energy.wind.brief",
            keysBody = listOf(
                "app.academy.tutorial.page.energy.wind.body.1",
                "app.academy.tutorial.page.energy.wind.body.2"
            ),
            recipes = listOf(
                RecipeVariant(
                    keyLabel = "app.academy.tutorial.wind.part.base",
                    rows = {
                        listOf(
                            row(null, AcademyItems.WIND_GEN_BASE_SCREEN.get(), null),
                            row(
                                AcademyItems.IMAG_PHASE_PLATE.get(),
                                AcademyItems.IMAG_PHASE_CIRCUIT.get(),
                                AcademyItems.IMAG_PHASE_PLATE.get()
                            ),
                            row(
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_INGOT.get()
                            )
                        )
                    },
                    result = { AcademyItems.WIND_GEN_BASE.get() }
                ),
                RecipeVariant(
                    keyLabel = "app.academy.tutorial.wind.part.pillar",
                    rows = {
                        listOf(
                            row(
                                AcademyItems.IMAG_PHASE_PLATE.get(),
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_PLATE.get()
                            ),
                            row(
                                AcademyItems.IMAG_PHASE_PLATE.get(),
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_PLATE.get()
                            ),
                            row(
                                AcademyItems.IMAG_PHASE_PLATE.get(),
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_PLATE.get()
                            )
                        )
                    },
                    result = { AcademyItems.WIND_GEN_PILLAR.get() },
                    resultCount = 2
                ),
                RecipeVariant(
                    keyLabel = "app.academy.tutorial.wind.part.top",
                    rows = {
                        listOf(
                            row(AcademyItems.IMAG_PHASE_PLATE.get(), AcademyItems.IMAG_PHASE_PLATE.get(), null),
                            row(
                                AcademyItems.IMAG_PHASE_INGOT.get(),
                                AcademyItems.IMAG_PHASE_CIRCUIT.get(),
                                AcademyItems.IMAG_PHASE_PLATE.get()
                            ),
                            row(AcademyItems.IMAG_PHASE_PLATE.get(), AcademyItems.IMAG_PHASE_PLATE.get(), null)
                        )
                    },
                    result = { AcademyItems.WIND_GEN_TOP.get() }
                ),
                RecipeVariant(
                    keyLabel = "app.academy.tutorial.wind.part.fan",
                    rows = {
                        listOf(
                            row(null, AcademyItems.IMAG_PHASE_PLATE.get(), null),
                            row(null, AcademyItems.IMAG_PHASE_INGOT.get(), null),
                            row(AcademyItems.IMAG_PHASE_PLATE.get(), null, AcademyItems.IMAG_PHASE_PLATE.get())
                        )
                    },
                    result = { AcademyItems.WIND_GEN_FAN_ITEM.get() }
                )
            ),
            relatedPageIds = listOf("step_5", "recipe_wireless_node", "recipe_screen")
        ),
        networkPage("overview", relatedPageIds = listOf("misaka_power", "misaka_sisters")),
        networkPage("power", relatedPageIds = listOf("recipe_wireless_node", "misaka_charging")),
        networkPage("sisters", relatedPageIds = listOf("misaka_compute", "misaka_satellites")),
        networkPage("satellites", relatedPageIds = listOf("misaka_overview", "misaka_compute")),
        networkPage("charging", relatedPageIds = listOf("misaka_electrode", "misaka_goggles", "misaka_bandage")),
        networkPage("compute", relatedPageIds = listOf("misaka_sisters", "misaka_electrode")),
        networkPage("electrode", relatedPageIds = listOf("misaka_charging", "misaka_compute")),
        networkPage("goggles", relatedPageIds = listOf("misaka_charging", "misaka_satellites")),
        networkPage("bandage", relatedPageIds = listOf("misaka_charging", "misaka_compute")),
        networkPage(
            "air_canister",
            eyebrowKey = "app.academy.tutorial.eyebrow.portable_resources",
            relatedPageIds = listOf("recipe_plate", "misaka_iron_sand_unit")
        ),
        networkPage(
            "iron_sand_unit",
            eyebrowKey = "app.academy.tutorial.eyebrow.portable_resources",
            relatedPageIds = listOf("recipe_circuit", "misaka_air_canister")
        )
    )

    private val pagesById: Map<String, Page> = pages.associateBy(Page::id)

    fun pageById(id: String): Page? = pagesById[id]

    fun pagesIn(section: Section): List<Page> = pages.filter { it.section == section }

    fun ingredientPageMap(): Map<ItemLike, String> = mapOf(
        AcademyItems.DATA_TERMINAL.get() to "recipe_terminal",
        AcademyItems.TUTORIAL.get() to "recipe_cloud",
        AcademyItems.IMAG_PHASE_DOWSING_ROD.get() to "recipe_probe",
        AcademyItems.EMPTY_UNIT.get() to "recipe_empty_unit",
        AcademyItems.IMAG_PHASE_UNIT.get() to "recipe_empty_unit",
        AcademyItems.IMAG_PHASE_POLYMER.get() to "fusion",
        AcademyItems.IMAG_PHASE_INGOT.get() to "fusion",
        AcademyItems.IMAG_PHASE_CRYSTAL.get() to "fusion",
        VanillaItems.GLOWSTONE_DUST to "fusion",
        AcademyItems.IMAG_PHASE_PLATE.get() to "recipe_plate",
        AcademyItems.WIND_GEN_BASE_SCREEN.get() to "recipe_screen",
        AcademyItems.IMAG_PHASE_CIRCUIT.get() to "recipe_circuit",
        AcademyItems.ABILITY_CONTROL_TABLET.get() to "recipe_tablet",
        AcademyItems.OMNI_CRAFTING_TABLE.get() to "recipe_omni",
        AcademyItems.ABILITY_DEVELOPER.get() to "recipe_developer",
        AcademyItems.SOLAR_GEN.get() to "recipe_solar",
        AcademyItems.GEOTHERMAL_GEN.get() to "recipe_geothermal",
        AcademyItems.WIRELESS_NODE.get() to "recipe_wireless_node",
        AcademyItems.WIND_GEN_BASE.get() to "energy_wind",
        AcademyItems.WIND_GEN_PILLAR.get() to "energy_wind",
        AcademyItems.WIND_GEN_TOP.get() to "energy_wind",
        AcademyItems.WIND_GEN_FAN_ITEM.get() to "energy_wind"
    )

    private fun recipePage(
        id: String,
        section: Section,
        titleKey: String,
        relatedPageIds: List<String>,
        variant: RecipeVariant
    ) = Page(
        id = "recipe_$id",
        section = section,
        keyNav = "app.academy.tutorial.nav.recipe.$id",
        keyEyebrow = if (section == Section.POWER) "app.academy.tutorial.eyebrow.power" else "app.academy.tutorial.eyebrow.recipe",
        keyTitle = titleKey,
        keyBrief = "app.academy.tutorial.page.recipe.$id.brief",
        keysBody = listOf("app.academy.tutorial.page.recipe.$id.body"),
        recipes = listOf(variant),
        relatedPageIds = relatedPageIds
    )

    private fun networkPage(
        id: String,
        eyebrowKey: String = "app.academy.tutorial.eyebrow.misaka",
        relatedPageIds: List<String> = emptyList()
    ) = Page(
        id = "misaka_$id",
        section = Section.MISAKA,
        keyNav = "app.academy.tutorial.nav.misaka.$id",
        keyEyebrow = eyebrowKey,
        keyTitle = "app.academy.tutorial.page.misaka.$id.title",
        keyBrief = "app.academy.tutorial.page.misaka.$id.brief",
        keysBody = listOf(
            "app.academy.tutorial.page.misaka.$id.body.1",
            "app.academy.tutorial.page.misaka.$id.body.2"
        ),
        keyPreview = "app.academy.tutorial.page.misaka.$id.preview",
        relatedPageIds = relatedPageIds
    )

    private fun row(vararg items: ItemLike?): List<ItemLike?> = items.toList()
}
