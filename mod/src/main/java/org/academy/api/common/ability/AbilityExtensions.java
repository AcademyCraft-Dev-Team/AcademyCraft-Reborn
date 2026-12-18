package org.academy.api.common.ability;

import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class AbilityExtensions {
    private static final Map<Identifier, Integer> THRESHOLDS = new ConcurrentHashMap<>();
    private static final Set<String> OPTIONS = ConcurrentHashMap.newKeySet();
    private static final Set<String> AUTOMATIC = ConcurrentHashMap.newKeySet();
    private static final Set<String> DESTRUCTIVE = ConcurrentHashMap.newKeySet();

    private AbilityExtensions() {
    }

    public static void registerAdvancement(Identifier category, int level) {
        THRESHOLDS.put(category, level);
    }

    public static Map<Identifier, Integer> advancements() {
        return Map.copyOf(THRESHOLDS);
    }

    public static void registerOption(String option) {
        OPTIONS.add(option);
    }

    public static boolean hasOption(String option) {
        return OPTIONS.contains(option);
    }

    public static void registerAutomaticDamage(Identifier skill) {
        AUTOMATIC.add(skill.toString());
    }

    public static boolean automaticDamage(Identifier skill) {
        return AUTOMATIC.contains(skill.toString());
    }

    public static void registerDestructiveSkill(Identifier skill) {
        DESTRUCTIVE.add(skill.toString());
    }

    public static Set<String> destructiveSkills() {
        return Set.copyOf(DESTRUCTIVE);
    }
}
