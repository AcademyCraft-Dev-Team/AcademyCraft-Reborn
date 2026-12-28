package org.academy.internal.common.ability.accelerator.skills.lv4;

import com.google.gson.Gson;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.Unpooled;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectCategory;
import org.academy.api.server.ability.accelerator.ExternalStatusFilter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReflectionFilterTest {
    private static final Gson GSON = new Gson();

    private static ReflectionFilter.Data data(String mode, String whitelist, String blacklist) {
        return GSON.fromJson("{\"mode\":\"" + mode + "\",\"whitelist\":" + whitelist
                + ",\"blacklist\":" + blacklist + "}", ReflectionFilter.Data.class);
    }

    private static boolean accept(ReflectionFilter.Data data, String effectId, MobEffectCategory category) {
        return ReflectionFilter.shouldAcceptNormalizedEffect(data, effectId, category);
    }

    @Test
    void invisibilityUsesTheSameWhitelistAndBlacklistPolicyAsOtherEffects() {
        assertTrue(accept(data("REFLECT_ALL", "[\"minecraft:invisibility\"]", "[]"),
                "minecraft:invisibility", MobEffectCategory.BENEFICIAL));
        assertFalse(accept(data("REFLECT_ALL", "[]", "[]"),
                "minecraft:invisibility", MobEffectCategory.BENEFICIAL));
        assertFalse(accept(data("POSITIVE_FILTER", "[\"minecraft:invisibility\"]",
                        "[\"minecraft:invisibility\"]"),
                "minecraft:invisibility", MobEffectCategory.BENEFICIAL));
    }

    @Test
    void opensOnEqualByDefault() {
        assertEquals(Set.of(InputConstants.KEY_EQUALS),
                ReflectionFilter.defaultOpenKey().keys());
    }

    @Test
    void appliesAllThreeReferenceModes() {
        var data = data("REFLECT_ALL", "[]", "[]");
        assertFalse(accept(data, "minecraft:speed", MobEffectCategory.BENEFICIAL));
        assertFalse(accept(data, "minecraft:poison", MobEffectCategory.HARMFUL));

        data = data("POSITIVE_FILTER", "[]", "[]");
        assertTrue(accept(data, "minecraft:speed", MobEffectCategory.BENEFICIAL));
        assertFalse(accept(data, "minecraft:poison", MobEffectCategory.HARMFUL));

        data = data("NEUTRAL_FILTER", "[]", "[]");
        assertTrue(accept(data, "minecraft:speed", MobEffectCategory.BENEFICIAL));
        assertFalse(accept(data, "minecraft:poison", MobEffectCategory.HARMFUL));
    }

    @Test
    void blacklistWinsAndWhitelistOverridesTheMode() {
        var data = data("REFLECT_ALL", "[\"minecraft:speed\",\"minecraft:poison\"]",
                "[\"minecraft:poison\"]");

        assertTrue(accept(data, "minecraft:speed", MobEffectCategory.BENEFICIAL));
        assertFalse(accept(data, "minecraft:poison", MobEffectCategory.HARMFUL));
    }

    @Test
    void unclassifiedFieldsPassEveryModeUntilExplicitlyBlacklisted() {
        var field = "fixture:attachment/exposure/dose";
        for (var mode : ReflectionFilter.Mode.values()) {
            assertTrue(ReflectionFilter.shouldAcceptUnknownField(data(mode.name(), "[]", "[]"), field));
            assertFalse(ReflectionFilter.shouldAcceptUnknownField(
                    data(mode.name(), "[]", "[\"" + field + "\"]"), field));
        }
    }

    @Test
    void registeredStatusesUseTheSameRulesAsEffects() {
        var status = new ExternalStatusFilter.Status(ResourceLocation.parse("fixture:exposure"),
                MobEffectCategory.HARMFUL, "fixture.exposure");
        assertSame(status, ExternalStatusFilter.register(status));
        assertTrue(ReflectionFilter.shouldBlockExternalStatus(data("NEUTRAL_FILTER", "[]", "[]"), status));
        assertFalse(ReflectionFilter.shouldBlockExternalStatus(data("REFLECT_ALL", "[\"fixture:exposure\"]", "[]"), status));
        assertTrue(ReflectionFilter.shouldBlockExternalStatus(data("REFLECT_ALL", "[\"fixture:exposure\"]",
                "[\"fixture:exposure\"]"), status));
    }

    @Test
    void restoreCooldownAndServerConfirmation() {
        assertTrue(ReflectionFilter.Server.canRestore(0L, null));
        assertFalse(ReflectionFilter.Server.canRestore(3L, 0L));
        assertTrue(ReflectionFilter.Server.canRestore(4L, 0L));
        var key = "fixture:attachment/exposure/dose";
        var buf = Unpooled.buffer();
        try {
            var packet = new ReflectionFilter.SyncPacket("REFLECT_ALL", List.of(), List.of(key), false, List.of(key), key);
            ReflectionFilter.SyncPacket.CODEC.encode(buf, packet);
            var decoded = ReflectionFilter.SyncPacket.CODEC.decode(buf);
            assertEquals(List.of(key), decoded.externalFields());
            assertEquals(key, decoded.restoredField());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test
    void preservesForcedMovementProtectionInCopies() {
        var data = GSON.fromJson("{\"forcedMovementProtection\":true}",
                ReflectionFilter.Data.class);

        assertTrue(data.copy().isForcedMovementProtectionEnabled());
    }

    @Test
    void detectsOnlyEffectiveConfigurationChanges() {
        var original = data("POSITIVE_FILTER", "[\"minecraft:speed\"]", "[]");
        var same = original.copy();
        var changedList = data("POSITIVE_FILTER", "[]", "[\"minecraft:speed\"]");
        var changedMode = data("NEUTRAL_FILTER", "[\"minecraft:speed\"]", "[]");

        assertTrue(ReflectionFilter.hasSameConfiguration(original, same));
        assertFalse(ReflectionFilter.hasSameConfiguration(original, changedList));
        assertFalse(ReflectionFilter.hasSameConfiguration(original, changedMode));
    }

    @Test
    void validatesRestorableExternalFieldsAndPacketRoundTrip() {
        assertTrue(ReflectionFilter.isRestorableExternalField("fixture:attachment/living_props/radiation"));
        assertFalse(ReflectionFilter.isRestorableExternalField("minecraft:poison"));
        assertFalse(ReflectionFilter.isRestorableExternalField("academy:attachment/internal/value"));
        assertFalse(ReflectionFilter.isRestorableExternalField(""));
        assertFalse(ReflectionFilter.isRestorableExternalField(null));

        var buf = Unpooled.buffer();
        try {
            var packet = new ReflectionFilter.RestoreFieldPacket("fixture:attachment/living_props/radiation");
            ReflectionFilter.RestoreFieldPacket.CODEC.encode(buf, packet);
            var decoded = ReflectionFilter.RestoreFieldPacket.CODEC.decode(buf);
            assertEquals("fixture:attachment/living_props/radiation", decoded.fieldId());
        } finally {
            buf.release();
        }
    }
}
