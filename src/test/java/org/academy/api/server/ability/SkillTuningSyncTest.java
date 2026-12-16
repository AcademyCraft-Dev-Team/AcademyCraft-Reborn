package org.academy.api.server.ability;

import io.netty.buffer.Unpooled;
import org.academy.internal.server.config.AbilityConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillTuningSyncTest {
    @AfterEach
    void resetClientSnapshot() {
        SkillTuning.resetClientSnapshotForTest();
    }

    @Test
    void syncPacketRoundTripsExtendedEntryAndCategoryTuning() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        config.damageMultiplier = 1.5f;
        var railgun = config.seed("railgun");
        railgun.damageMultiplier = 2.0f;
        railgun.rangeMultiplier = 1.25f;
        railgun.costMultiplier = 0.75f;
        railgun.maxHealthDamageMultiplier = 0.5f;
        railgun.advanced.maxHealthDamage = false;
        railgun.iterationTicks = 40;
        railgun.maxStacks = 6;
        railgun.floatMap.put("customScale", 3.5f);

        config.mentalout.mentalStuporCostPerTarget = 14.0f;
        config.mentalout.mentalTakeoverOccupation = 85.0f;
        config.mentalout.mentalIntrusionMaxDistance = 120.0f;
        config.electromaster.paralysisDamageEnabled = false;
        config.electromaster.paralysisMinimumDamage = 4.0f;
        config.electromaster.paralysisMaxHealthFraction = 0.03f;
        config.aeromanip.compressedAirCapacity = 256;
        config.aeromanip.compressedAirRecoveryPerTick = 6.5f;

        var packet = SkillTuning.snapshot(config);
        var buf = Unpooled.buffer();
        try {
            SkillTuning.SyncPacket.CODEC.encode(buf, packet);
            var decoded = SkillTuning.SyncPacket.CODEC.decode(buf);
            assertEquals(0, buf.readableBytes());

            assertEquals(1.5f, decoded.globalDamageMultiplier(), 1.0e-5f);
            var entry = decoded.entries().get("railgun");
            assertEquals(2.0f, entry.damageMultiplier(), 1.0e-5f);
            assertEquals(1.25f, entry.rangeMultiplier(), 1.0e-5f);
            assertEquals(0.75f, entry.costMultiplier(), 1.0e-5f);
            assertEquals(0.5f, entry.maxHealthDamageMultiplier(), 1.0e-5f);
            assertFalse(entry.allowsMaxHealthDamage());
            assertEquals(40, entry.iterationTicks());
            assertEquals(6, entry.maxStacks());
            assertEquals(3.5f, entry.floatParam("customScale", 0.0f), 1.0e-5f);

            var category = decoded.categoryTuning();
            assertEquals(14.0f, category.mentalStuporCostPerTarget(), 1.0e-5f);
            assertEquals(85.0f, category.mentalTakeoverOccupation(), 1.0e-5f);
            assertEquals(120.0f, category.mentalIntrusionMaxDistance(), 1.0e-5f);
            assertFalse(category.paralysisDamageEnabled());
            assertEquals(4.0f, category.paralysisMinimumDamage(), 1.0e-5f);
            assertEquals(0.03f, category.paralysisMaxHealthFraction(), 1.0e-5f);
            assertEquals(256, category.compressedAirCapacity());
            assertEquals(6.5f, category.compressedAirRecoveryPerTick(), 1.0e-5f);
        } finally {
            buf.release();
        }
    }

    @Test
    void clientEntryMatchesBothBarePathAndNamespacedKeyAndIncrementsRevision() {
        var config = AbilityConfig.Action.INSTANCE.getDefault();
        config.damageMultiplier = 2.0f;
        var jet = config.seed("high_speed_jet");
        jet.rangeMultiplier = 1.5f;
        jet.costMultiplier = 0.8f;
        jet.damageMultiplier = 3.0f;
        jet.floatMap.put("maximumNozzles", 12.0f);

        int beforeRev = SkillTuning.clientRevision();
        var packet = SkillTuning.snapshot(config);
        SkillTuning.Client.receive(packet);

        assertTrue(SkillTuning.clientRevision() > beforeRev);
        assertEquals(1.5f, SkillTuning.clientRangeMultiplier("high_speed_jet"), 1.0e-5f);
        assertEquals(1.5f, SkillTuning.clientRangeMultiplier("academy:high_speed_jet"), 1.0e-5f);
        assertEquals(0.8f, SkillTuning.clientCostMultiplier("academy:high_speed_jet"), 1.0e-5f);
        // Local 3.0 * global 2.0 = 6.0 (matching server SkillTuning.damageMultiplier)
        assertEquals(6.0f, SkillTuning.clientDamageMultiplier("high_speed_jet"), 1.0e-5f);
        assertEquals(12.0f, SkillTuning.clientSkillFloat("academy:high_speed_jet", "maximumNozzles", 8.0f), 1.0e-5f);
    }
}
