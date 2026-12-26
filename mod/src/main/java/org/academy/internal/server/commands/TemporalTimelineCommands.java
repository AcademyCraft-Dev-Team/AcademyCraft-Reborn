package org.academy.internal.server.commands;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.server.time.TemporalRuntime;

import java.util.Set;

final class TemporalTimelineCommands {
    private TemporalTimelineCommands() {}

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static <T> RequiredArgumentBuilder<CommandSourceStack, T> argument(String name, ArgumentType<T> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    static LiteralArgumentBuilder<CommandSourceStack> register() {
        var id = argument("uuid", UuidArgument.uuid()).suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
            if (!(ctx.getSource().level() instanceof ServerLevel level)) return Suggestions.empty();
            var runtime = (TemporalRuntime) TemporalApi.get(server);
            return SuggestionContext.suggest(runtime.debugTimelines(level), builder,
                    session -> session.id().toString(), session -> Component.literal(describe(session)));
        }));
        return controls(literal("timeline"), false)
                .then(literal("list").executes(TemporalTimelineCommands::list))
                .then(literal("id").then(controls(id, true)))
                .then(literal("record")
                        .then(profiles(literal("dimension"), Target.DIMENSION))
                        .then(literal("entity")
                                .then(profiles(argument("target", EntityArgument.entity()), Target.ENTITY)))
                        .then(literal("sphere")
                                .then(argument("center", Vec3Argument.vec3())
                                        .then(profiles(argument("radius", DoubleArgument.doubleArg(
                                                0.01, TemporalTimeline.MAX_RADIUS)), Target.SPHERE)))));
    }

    private static <B extends ArgumentBuilder<CommandSourceStack, B>> B profiles(B node, Target target) {
        return node.executes(ctx -> record(ctx, target, TemporalTimeline.Profile.MOTION))
                .then(literal("world").executes(ctx -> record(ctx, target, TemporalTimeline.Profile.WORLD)));
    }

    private static <B extends ArgumentBuilder<CommandSourceStack, B>> B controls(B node, boolean byId) {
        return node.executes(ctx -> execute(ctx, Action.STATUS, byId))
                .then(literal("rewind")
                        .then(argument("ticks", IntegerArgument.integer(1, TemporalTimeline.MAX_TICKS))
                                .executes(ctx -> execute(ctx, Action.REWIND, byId))
                                .then(argument("speed", DoubleArgument.doubleArg(
                                                TemporalTimeline.MIN_SPEED, TemporalTimeline.MAX_SPEED))
                                        .executes(ctx -> execute(ctx, Action.RATE, byId)))))
                .then(literal("pause").executes(ctx -> execute(ctx, Action.PAUSE, byId)))
                .then(literal("resume").executes(ctx -> execute(ctx, Action.RESUME, byId)))
                .then(literal("close").executes(ctx -> execute(ctx, Action.CLOSE, byId)))
                .then(literal("status").executes(ctx -> execute(ctx, Action.STATUS, byId)));
    }

    private enum Target { ENTITY, SPHERE, DIMENSION }
    private enum Action { REWIND, RATE, PAUSE, RESUME, CLOSE, STATUS }

    private static TemporalRuntime runtime(CommandSourceStack source) {
        return (TemporalRuntime) TemporalApi.get(source.getServer());
    }

    private static String describe(TemporalTimeline session) {
        return "Timeline " + session.id() + " | " + session.profile() + " " + session.mode() + " | "
                + session.availableTicks() + " ticks available | " + session.skippedChanges() + " skipped | "
                + session.scope();
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        var source = ctx.getSource();
        var sessions = runtime(source).debugTimelines(source.getLevel());
        if (sessions.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No debug timelines in this dimension"), false);
        }
        for (var session : sessions) source.sendSuccess(() -> Component.literal(describe(session)), false);
        return sessions.size();
    }

    private static int record(CommandContext<CommandSourceStack> ctx, Target type, TemporalTimeline.Profile profile)
            throws CommandSyntaxException {
        var source = ctx.getSource();
        var level = source.getLevel();
        try {
            var scope = switch (type) {
                case DIMENSION -> TemporalScope.dimension(level.dimension());
                case ENTITY -> {
                    var target = EntityArgument.getEntity(ctx, "target");
                    if (target.level() != level) throw new IllegalArgumentException("Select an entity in this dimension");
                    yield TemporalScope.entities(Set.of(target.getUUID()));
                }
                case SPHERE -> TemporalScope.sphere(level.dimension(), Vec3Argument.getVec3(ctx, "center"),
                        DoubleArgument.getDouble(ctx, "radius"));
            };
            var session = runtime(source).recordDebug(scope, TemporalTimeline.MAX_TICKS, profile);
            source.sendSuccess(() -> Component.literal(describe(session)), false);
            return 1;
        } catch (IllegalArgumentException | IllegalStateException error) {
            source.sendFailure(Component.literal(error.getMessage()));
            return 0;
        }
    }

    private static int execute(CommandContext<CommandSourceStack> ctx, Action action, boolean byId) {
        var source = ctx.getSource();
        var runtime = runtime(source);
        try {
            var session = byId ? runtime.debugTimeline(source.getLevel(), UuidArgument.getUuid(ctx, "uuid"))
                    : runtime.debugTimeline(source.getLevel());
            int result = 1;
            switch (action) {
                case REWIND, RATE -> {
                    result = session.rewind(IntegerArgument.getInteger(ctx, "ticks"),
                            action == Action.RATE ? DoubleArgument.getDouble(ctx, "speed") : 1.0);
                    if (result == 0) throw new IllegalStateException("No recorded history to rewind");
                }
                case PAUSE -> session.pause();
                case RESUME -> session.resume();
                case CLOSE -> session.close();
                default -> {}
            }
            var message = describe(session)
                    + (action == Action.REWIND || action == Action.RATE ? " | rewinding " + result + " ticks" : "");
            source.sendSuccess(() -> Component.literal(message), false);
            return result;
        } catch (IllegalArgumentException | IllegalStateException error) {
            source.sendFailure(Component.literal(error.getMessage()));
            return 0;
        }
    }
}
