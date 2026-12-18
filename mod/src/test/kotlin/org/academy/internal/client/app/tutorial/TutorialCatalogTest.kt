package org.academy.internal.client.app.tutorial

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

class TutorialCatalogTest {
    private fun loadLanguage(code: String): JsonObject {
        val stream = requireNotNull(
            TutorialCatalogTest::class.java.getResourceAsStream("/assets/academy/lang/$code.json")
        ) { "Missing lang file $code" }
        return stream.use { input ->
            JsonParser.parseReader(InputStreamReader(input, StandardCharsets.UTF_8)).asJsonObject
        }
    }

    @Test
    fun allPagesHaveUniqueIdsValidSectionsAndValidRelatedLinks() {
        val ids = TutorialCatalog.pages.map(TutorialCatalog.Page::id)
        assertEquals(ids.size, ids.toSet().size)

        for (section in TutorialCatalog.Section.entries) {
            assertTrue(TutorialCatalog.pagesIn(section).isNotEmpty(), "Empty section $section")
        }

        for (page in TutorialCatalog.pages) {
            assertNotNull(TutorialCatalog.pageById(page.id))
            for (targetId in page.relatedPageIds) {
                assertNotNull(
                    TutorialCatalog.pageById(targetId),
                    "Broken related link from ${page.id} to $targetId"
                )
            }
        }
    }

    @Test
    fun progressionStagesCoverFullPathFromDataTerminalToAbilityDeveloper() {
        val stages = TutorialCatalog.pagesIn(TutorialCatalog.Section.PROGRESSION)
            .mapNotNull(TutorialCatalog.Page::stage)
        assertEquals((0..TutorialCatalog.TOTAL_STAGES).toList(), stages)

        val developer = requireNotNull(TutorialCatalog.pageById("recipe_developer"))
        assertEquals(1, developer.recipes.size)
        assertTrue(developer.recipes.first().isOmniCrafting)
        assertEquals(4_000, developer.recipes.first().energyCost)
        assertEquals(4_000, developer.recipes.first().fluidCostMb)

        val wind = requireNotNull(TutorialCatalog.pageById("energy_wind"))
        assertEquals(4, wind.recipes.size)
        assertEquals(6, TutorialCatalog.fusionEntries.size)
    }

    @Test
    fun allReferencedTutorialTranslationKeysExistInChineseAndEnglish() {
        val chromeKeys = listOf(
            "app.academy.tutorial.back_history",
            "app.academy.tutorial.click_recipe",
            "app.academy.tutorial.close",
            "app.academy.tutorial.fusion_label",
            "app.academy.tutorial.index",
            "app.academy.tutorial.multiblock_recipe",
            "app.academy.tutorial.name",
            "app.academy.tutorial.next",
            "app.academy.tutorial.omni.energy",
            "app.academy.tutorial.omni.fluid",
            "app.academy.tutorial.omni_recipe",
            "app.academy.tutorial.preview",
            "app.academy.tutorial.previous",
            "app.academy.tutorial.recipe",
            "app.academy.tutorial.recipe.hint",
            "app.academy.tutorial.related",
            "app.academy.tutorial.stage.overview",
            "app.academy.tutorial.title"
        )

        for (language in listOf("zh_cn", "en_us")) {
            val translations = loadLanguage(language)

            fun assertKey(key: String) {
                assertTrue(translations.has(key), "$language missing $key")
                assertFalse(translations.get(key).asString.isBlank(), "$language blank $key")
            }

            chromeKeys.forEach(::assertKey)
            TutorialCatalog.Section.entries.forEach { assertKey(it.keyLabel) }

            for (page in TutorialCatalog.pages) {
                assertKey(page.keyNav)
                assertKey(page.keyEyebrow)
                assertKey(page.keyTitle)
                assertKey(page.keyBrief)
                assertTrue(page.keysBody.isNotEmpty(), "${page.id} has empty body")
                page.keysBody.forEach(::assertKey)
                page.keyPreview?.let(::assertKey)
                page.recipes.forEach { variant ->
                    variant.keyLabel?.let(::assertKey)
                }
            }
        }
    }
}
