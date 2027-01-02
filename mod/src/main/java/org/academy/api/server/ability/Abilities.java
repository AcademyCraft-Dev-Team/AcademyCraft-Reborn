package org.academy.api.server.ability;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.academy.api.common.ability.AbilityDescriptionFormatter;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

public interface Abilities {
    void registerContext(ServerContext serverContext);

    ServerAbilities system(Entity entity);

    void registerSubsystem(AbilitySubsystem subsystem, Identifier syncType);

    ArgumentType<Integer> abilityLevelArgument();

    default CompletableFuture<Suggestions> suggestLearnedSkills(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return suggestLearnedSkills(context.getSource().getEntity(), builder);
    }

    CompletableFuture<Suggestions> suggestLearnedSkills(@Nullable Entity entity, SuggestionsBuilder builder);

    ServerAbilities system(CommandContext<CommandSourceStack> context);

    void registerExtension(String key);

    void registerRestriction(String skill, Predicate<Abilities.Policy> restriction);

    Abilities.Policy serverPolicy(ServerPlayer player);

    Abilities.Policy clientPolicy();

    Gson createGson();

    AbilitySave getWorldData(File file);

    ServerAbilities system(MinecraftServerContext context);

    AbilitySettings settings(MinecraftServerContext context);

    AbilitySave readSave(String json);

    AbilityPlayerData readPlayer(String json);

    interface Policy extends AbilityDescriptionFormatter.Policy {
        boolean enabled();

        boolean allowMentalTakeoverExtendedControls();
    }
}
