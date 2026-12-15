package org.academy.internal.server.commands;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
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
        return literal("timeline")
                .executes(ctx -> execute(ctx, Action.STATUS))
                .then(literal("record")
                        .then(literal("entity")
                                .then(argument("target", EntityArgument.entity())
                                        .executes(ctx -> execute(ctx, Action.ENTITY))
                                        .then(literal("world").executes(ctx -> execute(ctx, Action.ENTITY_WORLD)))))
                        .then(literal("sphere")
                                .then(argument("center", Vec3Argument.vec3())
                                        .then(argument("radius", DoubleArgumentType.doubleArg(0.01, TemporalTimeline.MAX_RADIUS))
                                                .executes(ctx -> execute(ctx, Action.SPHERE))
                                                .then(literal("world").executes(ctx -> execute(ctx, Action.SPHERE_WORLD)))))))
                .then(literal("rewind")
                        .then(argument("ticks", IntegerArgumentType.integer(1, TemporalTimeline.MAX_TICKS))
                                .executes(ctx -> execute(ctx, Action.REWIND))
                                .then(argument("speed", DoubleArgumentType.doubleArg(
                                                TemporalTimeline.MIN_SPEED, TemporalTimeline.MAX_SPEED))
                                        .executes(ctx -> execute(ctx, Action.RATE)))))
                .then(literal("pause").executes(ctx -> execute(ctx, Action.PAUSE)))
                .then(literal("resume").executes(ctx -> execute(ctx, Action.RESUME)))
                .then(literal("close").executes(ctx -> execute(ctx, Action.CLOSE)))
                .then(literal("status").executes(ctx -> execute(ctx, Action.STATUS)));
    }

    private enum Action { ENTITY, SPHERE, ENTITY_WORLD, SPHERE_WORLD, REWIND, RATE, PAUSE, RESUME, CLOSE, STATUS }

    private static int execute(CommandContext<CommandSourceStack> ctx, Action action) throws CommandSyntaxException {
        var source = ctx.getSource();
        var level = source.getLevel();
        var runtime = (TemporalRuntime) TemporalApi.get(source.getServer());
        try {
            var profile = action == Action.ENTITY_WORLD || action == Action.SPHERE_WORLD
                    ? TemporalTimeline.Profile.WORLD : TemporalTimeline.Profile.MOTION;
            var session = switch (action) {
                case ENTITY, ENTITY_WORLD -> {
                    var target = EntityArgument.getEntity(ctx, "target");
                    if (target.level() != level) throw new IllegalArgumentException("Select an entity in this dimension");
                    yield runtime.recordDebug(TemporalScope.entities(Set.of(target.getUUID())), TemporalTimeline.MAX_TICKS, profile);
                }
                case SPHERE, SPHERE_WORLD -> runtime.recordDebug(TemporalScope.sphere(level.dimension(),
                        Vec3Argument.getVec3(ctx, "center"), DoubleArgumentType.getDouble(ctx, "radius")),
                        TemporalTimeline.MAX_TICKS, profile);
                default -> runtime.debugTimeline(level);
            };
            int result = 1;
            switch (action) {
                case REWIND, RATE -> {
                    result = session.rewind(IntegerArgumentType.getInteger(ctx, "ticks"),
                            action == Action.RATE ? DoubleArgumentType.getDouble(ctx, "speed") : 1.0);
                    if (result == 0) throw new IllegalStateException("No recorded history to rewind");
                }
                case PAUSE -> session.pause();
                case RESUME -> session.resume();
                case CLOSE -> session.close();
                default -> {}
            }
            var message = "Timeline " + session.profile() + " " + session.mode() + " | " + session.availableTicks()
                    + " ticks available | " + session.skippedChanges() + " skipped | " + session.scope()
                    + (action == Action.REWIND || action == Action.RATE ? " | rewinding " + result + " ticks" : "");
            source.sendSuccess(() -> Component.literal(message), false);
            return result;
        } catch (IllegalArgumentException | IllegalStateException error) {
            source.sendFailure(Component.literal(error.getMessage()));
            return 0;
        }
    }
}
