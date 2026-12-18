package org.academy.api.server.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

public final class CommandExtensions {
    private static final List<Supplier<LiteralArgumentBuilder<CommandSourceStack>>> DEBUG_EXTENSIONS =
            new CopyOnWriteArrayList<>();

    private CommandExtensions() {
    }

    public static void registerDebugSubcommand(Supplier<LiteralArgumentBuilder<CommandSourceStack>> factory) {
        Objects.requireNonNull(factory, "factory");
        if (!DEBUG_EXTENSIONS.contains(factory)) DEBUG_EXTENSIONS.add(factory);
    }

    public static List<Supplier<LiteralArgumentBuilder<CommandSourceStack>>> debugSubcommands() {
        return DEBUG_EXTENSIONS;
    }
}
