package org.academy.addon;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.academy.addon.registry.AddonAbilityProfiles;
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.api.common.ability.SkillProficiencyProfiles;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class AddonSkillTranslationsTest {
    @BeforeAll
    static void setup() {
        AddonAbilityProfiles.register();
        assertEquals(93, SkillProficiencyProfiles.declaredSkillPaths().size());
        assertTrue(SkillProficiencyProfiles.isDeclared("academy:forced_evolution"));
    }

    private static JsonObject loadLanguage(String language) {
        var path = "assets/academy/lang/" + language + ".json";
        var merged = new JsonObject();
        try {
            var resources = Collections.list(AddonSkillTranslationsTest.class.getClassLoader().getResources(path));
            assertFalse(resources.isEmpty(), path);
            for (var resource : resources) {
                try (var reader = new InputStreamReader(resource.openStream(), StandardCharsets.UTF_8)) {
                    var pack = JsonParser.parseReader(reader).getAsJsonObject();
                    pack.entrySet().forEach(entry -> merged.add(entry.getKey(), entry.getValue()));
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return merged;
    }

    @Test
    void everyAbilityCategoryHasEnglishAndChineseNames() {
        for (var language : new String[]{"en_us", "zh_cn"}) {
            var translations = loadLanguage(language);
            for (var category : new String[]{
                    "accelerator", "aeromanip", "darkmatter", "electromaster",
                    "level0", "meltdowner", "mentalout", "teleport"
            }) {
                var key = "ability_category.academy." + category;
                assertTrue(translations.has(key), language + " missing " + key);
                assertFalse(translations.get(key).getAsString().isBlank(), language + " blank " + key);
            }
        }
    }

    @Test
    void everyDeclaredSkillHasThreeLocalizedMilestoneDescriptions() {
        for (var language : new String[]{"en_us", "zh_cn"}) {
            var translations = loadLanguage(language);
            for (var path : SkillProficiencyProfiles.declaredSkillPaths()) {
                for (var threshold : new int[]{1000, 2000, 3000}) {
                    var key = "skill.academy." + path + ".proficiency." + threshold;
                    assertTrue(translations.has(key), language + " missing " + key);
                    var description = translations.get(key).getAsString();
                    assertFalse(description.isBlank(), language + " blank " + key);
                    if (language.equals("en_us")) {
                        assertFalse(description.matches(".*unlocks its (first|second|final) proficiency enhancement.*"),
                                language + " placeholder " + key);
                    }
                }
            }
        }
    }

    @Test
    void newDarkmatterSkillsHaveExplicitProficiencyPlans() {
        assertTrue(SkillProficiencyProfiles.isDeclared("academy:darkmatter_generation"));
        assertTrue(SkillProficiencyProfiles.isDeclared("academy:darkmatter_phase_tuning"));
        assertNotNull(SkillProficiencyProfiles.customProfileReason(
                "academy:darkmatter_generation"));
        assertNotNull(SkillProficiencyProfiles.customProfileReason(
                "academy:darkmatter_phase_tuning"));
    }

    @Test
    void mindDestructionHasAnExplicitProgressiveCastCostProfile() {
        var id = "academy:mind_destruction";
        assertTrue(SkillProficiencyProfiles.isDeclared(id));
        var profile = SkillProficiencyProfiles.forSkill(id);
        assertEquals(100.0f, profile.adjustCost(
                SkillProficiencyProfile.CostKind.CAST, 0, 100.0f));
        assertEquals(90.0f, profile.adjustCost(
                SkillProficiencyProfile.CostKind.CAST, 1, 100.0f));
        assertEquals(80.0f, profile.adjustCost(
                SkillProficiencyProfile.CostKind.CAST, 2, 100.0f));
        assertEquals(70.0f, profile.adjustCost(
                SkillProficiencyProfile.CostKind.CAST, 3, 100.0f));
    }

    @Test
    void darkmatterSkillsDeclareCustomMultiAxisMilestones() {
        for (var path : new String[]{"darkmatter_generation", "darkmatter_shaping",
                "darkmatter_phase_tuning", "darkmatter_disassemble", "darkmatter_cut",
                "darkmatter_interference", "darkmatter_repair", "darkmatter_creation",
                "darkmatter_six_wings"}) {
            assertNotNull(SkillProficiencyProfiles.customProfileReason("academy:" + path), path);
        }
    }

    @Test
    void darkmatterIterationTimesAreNotSilentlyChangedByGenericProfiles() {
        for (var path : new String[]{"darkmatter_shaping", "darkmatter_disassemble",
                "darkmatter_cut", "darkmatter_interference", "darkmatter_repair"}) {
            var profile = SkillProficiencyProfiles.forSkill("academy:" + path);
            assertEquals(SkillProficiencyProfile.NONE, profile, path);
        }
    }
}
