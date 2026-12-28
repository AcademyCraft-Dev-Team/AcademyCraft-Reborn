package org.academy.api.server.ability.program;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.LearningHelper;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.registries.Registries;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class ProgramSkillCasting {
    private static final ConcurrentHashMap<ResourceLocation, Entry> ENTRIES = new ConcurrentHashMap<>();
    private static final ThreadLocal<@Nullable UUID> ACTIVE = new ThreadLocal<>();

    private ProgramSkillCasting() {
    }

    public static void register(Skill skill, Predicate<ServerPlayer> cast) {
        Objects.requireNonNull(cast, "cast");
        ENTRIES.compute(skill.getKey(), (id, existing) -> {
            if (existing != null && existing.skill != skill) {
                throw new IllegalStateException("Duplicate program cast entry " + id);
            }
            return new Entry(skill, cast);
        });
    }

    public static List<ResourceLocation> skills() {
        return ENTRIES.keySet().stream().sorted().toList();
    }

    public static List<ResourceLocation> skillsForCategory(ResourceLocation category) {
        if (ENTRIES.isEmpty()) return List.of();
        var owner = Registries.ABILITY_CATEGORIES.get(category);
        if (owner == null) return List.of();
        return ENTRIES.values().stream().map(Entry::skill)
                .filter(skill -> LearningHelper.isSkillAvailableForCategory(owner, skill))
                .map(Skill::getKey).sorted().toList();
    }

    public static boolean tryCast(ServerPlayer player, ResourceLocation id) {
        if (!player.serverLevel().getServer().isSameThread() || player.hasDisconnected() || !player.isAlive()) return false;
        var entry = ENTRIES.get(id);
        if (entry == null || !entry.skill.isEnabled(player) || ACTIVE.get() != null) return false;
        ACTIVE.set(player.getUUID());
        try {
            return entry.cast.test(player);
        } finally {
            ACTIVE.remove();
        }
    }

    public static boolean isProgramCast(ServerPlayer player) {
        return player.getUUID().equals(ACTIVE.get());
    }

    private record Entry(Skill skill, Predicate<ServerPlayer> cast) {
    }
}
