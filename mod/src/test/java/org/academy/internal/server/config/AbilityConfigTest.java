package org.academy.internal.server.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.server.ability.SkillTuningCore;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AbilityConfigTest {
    private static AbilityConfig.SkillSettings requiredSkill(AbilityConfig config, String id) {
        var skill = config.skillSettings(id);
        assertNotNull(skill, id);
        return skill;
    }

    @Test
    void skillAndCategoryOverridesReachClientDescriptions() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        var beam = config.seed("single_high_speed_electron_beam");
        beam.costMultiplier = 1.5f;
        beam.floatMap.put("attackDelayTicks", 17.0f);
        beam.floatMap.put("invalid", Float.NaN);
        config.electromaster.paralysisMinimumDamage = 5.5f;
        config.aeromanip.compressedAirCapacity = 187;
        config.aeromanip.compressedAirRecoveryPerTick = 2.5f;
        var previous = SkillTuning.clientRevision();
        var buf = Unpooled.buffer();
        try {
            SkillTuning.SyncPacket.CODEC.encode(buf, SkillTuningCore.snapshot(config));
            SkillTuning.Client.receive(SkillTuning.SyncPacket.CODEC.decode(buf));
            assertFalse(buf.isReadable());
            var entry = SkillTuning.clientEntry("academy:single_high_speed_electron_beam");
            assertEquals(entry, SkillTuning.clientEntry("single_high_speed_electron_beam"));
            assertEquals(1.5f, entry.costMultiplier());
            assertEquals(17.0f, entry.floatParams().get("attackDelayTicks"));
            assertFalse(entry.floatParams().containsKey("invalid"));
            var category = SkillTuning.clientCategoryTuning();
            assertEquals(5.5f, category.paralysisMinimumDamage());
            assertEquals(187, category.compressedAirCapacity());
            assertEquals(2.5f, category.compressedAirRecoveryPerTick());
            assertNotEquals(previous, SkillTuning.clientRevision());
        } finally {
            buf.release();
            SkillTuning.Client.receive(SkillTuningCore.snapshot(null));
        }
    }

    @Test
    void clientAcceptsNamespacedKeysAndLegacySnapshots() {
        var config = new AbilityConfig();
        config.ensureSkill("electromaster", "academy:arc_generate").rangeMultiplier = 1.75f;
        var buf = Unpooled.buffer();
        try {
            SkillTuning.SyncPacket.CODEC.encode(buf, SkillTuningCore.snapshot(config));
            SkillTuning.Client.receive(SkillTuning.SyncPacket.CODEC.decode(buf));
            assertEquals(1.75f, SkillTuning.clientEntry("arc_generate").rangeMultiplier());
            assertEquals(SkillTuning.CategoryTuningSnapshot.DEFAULT, SkillTuning.clientCategoryTuning());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
            SkillTuning.Client.receive(SkillTuningCore.snapshot(null));
        }
    }

    @Test
    void paralysisDamageIsConfigurableAndUsesTheLargerTerm() {
        var settings = new AbilityConfig.ElectromasterSettings();
        assertEquals(2.0f, settings.paralysisDamage(20));
        assertEquals(2.0f, settings.paralysisDamage(200));
        assertEquals(10.0f, settings.paralysisDamage(1000));
        settings.paralysisMinimumDamage = 3;
        settings.paralysisMaxHealthFraction = 0.02f;
        assertEquals(3.0f, settings.paralysisDamage(100));
        assertEquals(20.0f, settings.paralysisDamage(1000));
        settings.paralysisDamageEnabled = false;
        assertEquals(0.0f, settings.paralysisDamage(1000));
    }

    @Test
    void paralysisSettingsRoundTripAndOldFilesReceiveDefaults() {
        var gson = new GsonBuilder().create();
        var adapter = AbilityConfig.Action.INSTANCE.getAdapter(gson);
        var defaults = adapter.fromJsonTree(JsonParser.parseString("{}"));
        assertTrue(defaults.electromaster.paralysisDamageEnabled);
        assertEquals(10.0f, defaults.electromaster.paralysisDamage(1000));
        defaults.electromaster.paralysisMinimumDamage = 5;
        defaults.electromaster.paralysisMaxHealthFraction = 0.03f;
        defaults.electromaster.paralysisDamageEnabled = false;
        var tree = adapter.toJsonTree(defaults);
        assertTrue(tree.getAsJsonObject().has("electromaster"));
        var restored = adapter.fromJsonTree(tree).electromaster;
        assertFalse(restored.paralysisDamageEnabled);
        assertEquals(5, restored.paralysisMinimumDamage);
        assertEquals(0.03f, restored.paralysisMaxHealthFraction);
    }

    @Test
    void invalidParalysisNumbersCannotProduceInvalidDamage() {
        var settings = new AbilityConfig.ElectromasterSettings();
        settings.paralysisMinimumDamage = Float.NaN;
        settings.paralysisMaxHealthFraction = Float.POSITIVE_INFINITY;
        assertEquals(10.0f, settings.paralysisDamage(1000));
        settings.paralysisMinimumDamage = -2;
        settings.paralysisMaxHealthFraction = -1;
        assertEquals(0.0f, settings.paralysisDamage(1000));
    }

    @Test
    void defaultsSingleBeamAttackDelayToReferenceTiming() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        var settings = requiredSkill(config, "single_high_speed_electron_beam");

        assertEquals(10.0f, settings.floatMap.get("attackDelayTicks"));
    }

    @Test
    void miningLevelsRoundTripIndependentlyAndOldSkillsKeepDefaults() {
        var adapter = AbilityConfig.Action.INSTANCE.getAdapter(new GsonBuilder().create());
        var config = adapter.fromJsonTree(JsonParser.parseString("""
                {"skills":{"aeromanip":{"laminar_cutter":{"advanced":{"blockDestruction":true}}}}}
                """));
        var cutter = requiredSkill(config, "laminar_cutter").advanced;
        assertEquals(0, cutter.halfChargeMiningLevel);
        assertEquals(3, cutter.miningLevel);
        cutter.halfChargeMiningLevel = 1;
        cutter.miningLevel = 2;
        var miningBeam = requiredSkill(config, "mining_beam").advanced;
        assertEquals(3, miningBeam.miningLevel);
        miningBeam.miningLevel = 0;
        requiredSkill(config, "single_high_speed_electron_beam").advanced.miningLevel = 1;
        var restored = adapter.fromJsonTree(adapter.toJsonTree(config));
        var restoredCutter = requiredSkill(restored, "laminar_cutter").advanced;
        assertEquals(1, restoredCutter.halfChargeMiningLevel);
        assertEquals(2, restoredCutter.miningLevel);
        assertEquals(0, requiredSkill(restored, "mining_beam").advanced.miningLevel);
        assertEquals(1, requiredSkill(restored, "single_high_speed_electron_beam").advanced.miningLevel);
    }

    @Test
    void aeromanipResourceDefaultsMatchEffectBasedConsumption() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();

        assertEquals(2.0f, requiredSkill(config, "pneumatic_grasp")
                .floatMap.get("compressedAirPerInterval"));
        assertEquals(8.0f, requiredSkill(config, "atmosphere_shield")
                .floatMap.get("compressedAirPerEffect"));
    }

    @Test
    void everySkillDefaultsToUnchangedNumbers() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();

        assertEquals(1.0f, config.damageMultiplier);
        assertEquals(1.0f, SkillTuningCore.globalDamageMultiplier(config));

        assertEquals(1.0f, SkillTuningCore.damageMultiplier(config, "vector_blast"));
        assertEquals(1.0f, SkillTuningCore.rangeMultiplier(config, "vector_blast"));
        assertEquals(1.0f, SkillTuningCore.costMultiplier(config, "vector_blast"));
        assertEquals(-1, SkillTuningCore.iterationTicks(config, "vector_blast", -1));
        assertEquals(-1, SkillTuningCore.maxStacks(config, "vector_blast", -1));
        assertTrue(SkillTuningCore.isSkillEnabled(config, "vector_blast"));
        assertTrue(SkillTuningCore.allowBlockDestruction(config, "vector_blast"));
    }

    @Test
    void defaultsGroupSkillsByAbilityCategory() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();

        assertTrue(config.group("aeromanip").containsKey("flight"));
        assertTrue(config.group("teleport").containsKey("disarm"));
        assertTrue(config.group("meltdowner").containsKey("single_high_speed_electron_beam"));
        assertNotNull(config.skillSettings("flight"));
        assertNotNull(config.skillSettings("disarm"));
    }

    @Test
    void seededSkillIsReusedNotDuplicated() {
        var config = new AbilityConfig();
        var first = config.seed("disarm");
        var second = config.seed("disarm");

        assertSame(first, second);
        assertEquals(1, config.group("teleport").size());
    }

    @Test
    void perSkillTuningMultipliesGlobalDamage() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        var settings = new AbilityConfig.SkillSettings();
        settings.damageMultiplier = 2.0f;
        config.ensureSkill("electromaster", "railgun").damageMultiplier = 2.0f;
        config.damageMultiplier = 1.5f;

        assertEquals(3.0f, SkillTuningCore.damageMultiplier(config, "railgun"));

        assertEquals(1.5f, SkillTuningCore.damageMultiplier(config, "vector_blast"));
    }

    @Test
    void perSkillIterationAndStacksOverrideBuilderDefaults() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        var settings = config.ensureSkill("electromaster", "railgun");
        settings.iterationTicks = 7;
        settings.maxStacks = 4;

        assertEquals(7, SkillTuningCore.iterationTicks(config, "railgun", 20));
        assertEquals(4, SkillTuningCore.maxStacks(config, "railgun", 20));

        assertEquals(20, SkillTuningCore.iterationTicks(config, "vector_blast", 20));
    }

    @Test
    void legacyAeromanipIdStillFindsItsRenamedEntry() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        config.seed("laminar_buffer").rangeMultiplier = 1.5f;

        assertEquals(1.5f, SkillTuningCore.rangeMultiplier(config, "air_cushion"));
    }

    @Test
    void advancedBlockDestructionDefaultsOnAndCanBeDisabled() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        assertTrue(SkillTuningCore.allowBlockDestruction(config, "railgun"));

        config.seed("railgun").advanced.blockDestruction = false;
        assertFalse(SkillTuningCore.allowBlockDestruction(config, "railgun"));
    }

    @Test
    void disarmPlayersDefaultsOffAndCanBeEnabled() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();

        assertFalse(SkillTuningCore.allowDisarmPlayers(config, "disarm"));

        config.seed("disarm").advanced.disarmPlayers = true;
        assertTrue(SkillTuningCore.allowDisarmPlayers(config, "disarm"));
    }

    @Test
    void maxHealthDamageIsIndependentOfThePlainDamageMultiplier() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        var settings = config.seed("thunderclap");
        settings.damageMultiplier = 4.0f;
        settings.maxHealthDamageMultiplier = 2.0f;
        config.damageMultiplier = 3.0f;

        assertEquals(12.0f, SkillTuningCore.damageMultiplier(config, "thunderclap"));

        assertEquals(2.0f, SkillTuningCore.maxHealthDamageMultiplier(config, "thunderclap"));
        assertEquals(20.0f, SkillTuningCore.scaleMaxHealthDamage(config, "thunderclap", 10.0f));
    }

    @Test
    void maxHealthDamageGateZeroesOnlyThePercentageTerm() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        var settings = config.seed("mind_destruction");
        settings.advanced.maxHealthDamage = false;
        settings.maxHealthDamageMultiplier = 2.0f;

        assertFalse(SkillTuningCore.allowsMaxHealthDamage(config, "mind_destruction"));
        assertEquals(0.0f, SkillTuningCore.scaleMaxHealthDamage(config, "mind_destruction", 10.0f));
    }

    @Test
    void maxHealthDefaultsAreNeutralAndSeeded() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();

        assertEquals(1.0f, SkillTuningCore.maxHealthDamageMultiplier(config, "thunderclap"));
        assertTrue(SkillTuningCore.allowsMaxHealthDamage(config, "thunderclap"));
        assertEquals(7.5f, SkillTuningCore.scaleMaxHealthDamage(config, "thunderclap", 7.5f));

        for (var path : SkillTuning.maxHealthDamageSkillIds()) {
            assertNotNull(config.skillSettings(path), "Missing seeded max-health entry: " + path);
        }
    }

    @Test
    void legacyFlatSkillsMapMigratesIntoCategoryGroups() {
        var json = """
                {
                  "skills": {
                    "flight": { "floatMap": { "compressedAirPerInterval": 2.0 } },
                    "railgun": { "damageMultiplier": 1.5 }
                  }
                }
                """;
        var adapter = AbilityConfig.Action.INSTANCE.getAdapter(new GsonBuilder().create());
        var config = adapter.fromJsonTree(JsonParser.parseString(json));

        var flight = requiredSkill(config, "flight");
        var railgun = requiredSkill(config, "railgun");
        assertEquals(2.0f, flight.floatMap.get("compressedAirPerInterval"));
        assertEquals(1.5f, railgun.damageMultiplier);
    }

    @Test
    void legacyFloatMapValuesMigrateIntoTypedFields() {
        var json = """
                {
                  "skills": {
                    "aeromanip": {
                      "airflow_jet": {
                        "floatMap": {
                          "damageMultiplier": 1.75,
                          "rangeMultiplier": 0.5,
                          "cpMultiplier": 2.0
                        }
                      }
                    }
                  }
                }
                """;
        var adapter = AbilityConfig.Action.INSTANCE.getAdapter(new GsonBuilder().create());
        var config = adapter.fromJsonTree(JsonParser.parseString(json));

        var settings = requiredSkill(config, "airflow_jet");
        assertEquals(1.75f, settings.damageMultiplier);
        assertEquals(0.5f, settings.rangeMultiplier);
        assertEquals(2.0f, settings.costMultiplier);
        assertFalse(settings.floatMap.containsKey("damageMultiplier"));
        assertFalse(settings.floatMap.containsKey("cpMultiplier"));
    }

    @Test
    void serializedDefaultsOmitDeadLegacySections() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        var json = new GsonBuilder().create().toJson(config);
        var root = JsonParser.parseString(json).getAsJsonObject();

        assertFalse(root.has("brainDevelopment"));
        assertTrue(root.has("damageMultiplier"));
        assertTrue(root.has("skills"));
    }
}
