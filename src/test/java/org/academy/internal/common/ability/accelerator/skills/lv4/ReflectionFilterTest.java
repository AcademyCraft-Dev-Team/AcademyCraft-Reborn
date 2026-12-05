package org.academy.internal.common.ability.accelerator.skills.lv4;

import com.google.gson.Gson;
import net.minecraft.world.effect.MobEffectCategory;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilterScreenKt.assignReflectionFilterEffect;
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
        assertEquals(Set.of(GLFW.GLFW_KEY_EQUAL),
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
    void fullDestinationLeavesBothExceptionListsUntouched() {
        var full = IntStream.range(0, ReflectionFilter.MAX_EFFECT_LIST_SIZE)
                .mapToObj(i -> "test:effect_" + i).toList();
        var source = List.of("minecraft:poison", "minecraft:speed");
        var target = new ArrayList<>(full);
        var other = new ArrayList<>(source);

        assertFalse(assignReflectionFilterEffect(target, other, "minecraft:speed"));
        assertEquals(full, target);
        assertEquals(source, other);
    }

    @Test
    void transfersIntoLastFreeSlotAndThenTreatsRepeatsAsNoOps() {
        var target = new ArrayList<>(IntStream.range(0, ReflectionFilter.MAX_EFFECT_LIST_SIZE - 1)
                .mapToObj(i -> "test:effect_" + i).toList());
        var other = new ArrayList<>(List.of("minecraft:poison", "minecraft:speed"));

        assertTrue(assignReflectionFilterEffect(target, other, "minecraft:speed"));
        assertEquals(ReflectionFilter.MAX_EFFECT_LIST_SIZE, target.size());
        assertEquals("minecraft:speed", target.getLast());
        assertEquals(List.of("minecraft:poison"), other);

        target.removeFirst();
        var afterTransfer = List.copyOf(target);
        assertFalse(assignReflectionFilterEffect(target, other, "minecraft:speed"));
        assertEquals(afterTransfer, target);
        assertEquals(List.of("minecraft:poison"), other);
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
}
