package org.academy.api.common.ability;

import com.google.gson.JsonParser;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.server.config.AbilityConfig;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class AbilityDescriptionFormatterTest {
    @Test
    void defaultContextResolvesToExactDefaultNumbersAndPreservesLiteralTokens() {
        var ctx = new AbilityDescriptionFormatter.Context(
                "railgun",
                1.0f, 1.0f, 1.0f, 1.0f, true,
                AbilityConfig.SkillSettings.USE_DEFAULT,
                Map.of(),
                SkillTuning.CategoryTuningSnapshot.DEFAULT,
                ProficiencyPolicy.Snapshot.DEFAULT,
                1.0,
                AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR),
                AbilityDescriptionFormatter.SkillLookup.DEFAULT
        );

        assertEquals(
                "射程 48 格，消耗 200 CP，造成 75 点加 5% 伤害，迭代 50 点，最远 24 格，保留 {value} 与 {unknown}",
                AbilityDescriptionFormatter.format(
                        "射程 {range:48} 格，消耗 {cost:200} CP，造成 {damage:75} 点加 {max_hp_pct:5}% 伤害，迭代 {iter:50} 点，最远 {op_range} 格，保留 {value} 与 {unknown}",
                        ctx
                )
        );
    }

    @Test
    void multipliersPolicyCapsAndPrecisionRangeAttributeUpdateFormattedOutput() {
        var policy = new ProficiencyPolicy.Snapshot(
                true, true, true, true, true,
                34, 10, 80
        );
        var categoryTuning = new SkillTuning.CategoryTuningSnapshot(
                15.0f, 12.0f, 10.0f, 80.0f, 110.0f,
                true, 3.0f, 0.025f, 128, 4.0f
        );
        var ctx = new AbilityDescriptionFormatter.Context(
                "high_speed_jet",
                2.5f,
                1.5f,
                0.5f,
                0.5f,
                true,
                30,
                Map.of("maximumNozzles", 10.0f, "compressedAirPerEffect", 6.0f, "durationMultiplier", 1.5f),
                categoryTuning,
                policy,
                2.0,
                AcademyCraft.academy(AbilityCategoryNames.MENTALOUT),
                skillPath -> "crossing_the_abyss".equals(skillPath)
                        ? new SkillTuning.Entry(true, 1.0f, 1.0f, 0.5f, 60, -1, true)
                        : SkillTuning.Entry.DEFAULT
        );

        assertEquals("24", AbilityDescriptionFormatter.format("{range:16}", ctx));
        assertEquals("50", AbilityDescriptionFormatter.format("{cost:100}", ctx));
        assertEquals("30", AbilityDescriptionFormatter.format("{damage:12}", ctx));
        assertEquals("2.5", AbilityDescriptionFormatter.format("{max_hp_pct:5}", ctx));
        assertEquals("30", AbilityDescriptionFormatter.format("{iter:80}", ctx));
        assertEquals("3", AbilityDescriptionFormatter.format("{dur:2}", ctx));
        assertEquals("128", AbilityDescriptionFormatter.format("{op_range}", ctx));
        assertEquals("48", AbilityDescriptionFormatter.format("{op_range:accelerator}", ctx));
        assertEquals("120", AbilityDescriptionFormatter.format("{skill_cost:crossing_the_abyss:240}", ctx));
        assertEquals("60", AbilityDescriptionFormatter.format("{skill_iter:crossing_the_abyss:80}", ctx));
        assertEquals("32/34/34", AbilityDescriptionFormatter.format("{area_axis_base}/{area_axis_p2}/{area_axis_p3}", ctx));
        assertEquals("10", AbilityDescriptionFormatter.format("{vortex_max_proj}", ctx));
        assertEquals("64/80", AbilityDescriptionFormatter.format("{flow_sense_cap_base}/{flow_sense_cap_p2}", ctx));
        assertEquals("10/14", AbilityDescriptionFormatter.format("{jet_nozzles_base}/{jet_nozzles_p1}", ctx));
        assertEquals("6", AbilityDescriptionFormatter.format("{atmo_air_effect}", ctx));
        assertEquals("7.5/6.75/6", AbilityDescriptionFormatter.format("{mental_stupor_cost}/{mental_stupor_cost_p1}/{mental_stupor_cost_p2}", ctx));
        assertEquals("40/36", AbilityDescriptionFormatter.format("{takeover_cost}/{takeover_cost_p1}", ctx));
        assertEquals("110/128", AbilityDescriptionFormatter.format("{intrusion_dist_base}/{intrusion_dist_p2}", ctx));
    }

    @Test
    void disabledMaxHealthDamageResolvesToZeroAndPrecisionRangeCapsAt256() {
        var ctx = new AbilityDescriptionFormatter.Context(
                "disintegrate",
                1.0f, 1.0f, 1.0f, 2.0f, false,
                AbilityConfig.SkillSettings.USE_DEFAULT,
                Map.of(),
                SkillTuning.CategoryTuningSnapshot.DEFAULT,
                ProficiencyPolicy.Snapshot.DEFAULT,
                10.0,
                AcademyCraft.academy(AbilityCategoryNames.TELEPORT),
                AbilityDescriptionFormatter.SkillLookup.DEFAULT
        );

        assertEquals("0%", AbilityDescriptionFormatter.format("{max_hp_pct:5}%", ctx));
        assertEquals("256", AbilityDescriptionFormatter.format("{op_range}", ctx));
        // Unclosed or malformed tokens never throw and remain untouched.
        assertEquals("{range:abc {unclosed", AbilityDescriptionFormatter.format("{range:abc {unclosed", ctx));
    }

    @Test
    void allDynamicTokensInBothLangFilesResolveCleanlyAndMatchKeys() throws Exception {
        var defaultSkillCtx = new AbilityDescriptionFormatter.Context(
                "test", 1.0f, 1.0f, 1.0f, 1.0f, true,
                AbilityConfig.SkillSettings.USE_DEFAULT, Map.of(),
                SkillTuning.CategoryTuningSnapshot.DEFAULT,
                ProficiencyPolicy.Snapshot.DEFAULT,
                1.0,
                AcademyCraft.academy(AbilityCategoryNames.MENTALOUT),
                AbilityDescriptionFormatter.SkillLookup.DEFAULT
        );
        var leftoverToken = Pattern.compile("\\{(?!value})[a-z0-9_]+(?::[^}]+)?}");
        var dynamicKeysByLang = new HashMap<String, Set<String>>();
        for (var lang : new String[]{"zh_cn", "en_us"}) {
            var langPath = Path.of("src/main/resources/assets/academy/lang/" + lang + ".json");
            var root = JsonParser.parseString(Files.readString(langPath, StandardCharsets.UTF_8)).getAsJsonObject();
            var dynamicKeys = new TreeSet<String>();
            for (var entry : root.entrySet()) {
                String key = entry.getKey();
                if (!key.startsWith("skill.academy.")
                        && !key.startsWith("screen.academy.precision_operation.node.")
                        && !key.startsWith("screen.academy.program.")) {
                    continue;
                }
                String raw = entry.getValue().getAsString();
                if (raw.contains("{value}")) {
                    assertEquals(raw, AbilityDescriptionFormatter.format(raw, defaultSkillCtx), lang + ":" + key);
                    continue;
                }
                if (raw.indexOf('{') >= 0) {
                    dynamicKeys.add(key);
                    String resolved = AbilityDescriptionFormatter.format(raw, defaultSkillCtx);
                    assertFalse(leftoverToken.matcher(resolved).find(),
                            "Unresolved dynamic token in " + lang + " " + key + ": " + resolved);
                }
            }
            assertFalse(dynamicKeys.isEmpty(), "Expected dynamic tokens in " + lang + ".json");
            dynamicKeysByLang.put(lang, dynamicKeys);
        }
        assertEquals(dynamicKeysByLang.get("zh_cn"), dynamicKeysByLang.get("en_us"),
                "zh_cn and en_us must expose dynamic tokens on the exact same key set");
    }
}
