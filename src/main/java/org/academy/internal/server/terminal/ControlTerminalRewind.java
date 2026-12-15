package org.academy.internal.server.terminal;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.common.network.ControlTerminalPackets.Operation;
import org.academy.internal.common.network.ControlTerminalPackets.Options;
import org.academy.internal.common.network.ControlTerminalPackets.Result;
import org.academy.internal.common.network.ControlTerminalPackets.RewindRequest;
import org.academy.internal.common.network.ControlTerminalPackets.RewindState;
import org.academy.internal.common.network.ControlTerminalPackets.Scope;
import org.academy.internal.common.network.ControlTerminalPackets.Timeline;
import org.academy.internal.server.time.TemporalRuntime;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Per-operator controls. The runtime owns the recordings, including those started by commands. */
final class ControlTerminalRewind {
    private Options options = Options.DEFAULT;
    private @Nullable UUID selected;
    private int lastStatus = -5;

    void click(ServerPlayer player, boolean left) {
        var result = execute(player, new RewindRequest(left ? Operation.RECORD : Operation.REWIND, options, selected));
        player.sendOverlayMessage(Component.translatable("screen.academy.control_terminal.rewind.result."
                + result.name().toLowerCase(Locale.ROOT)));
    }

    void handle(ServerPlayer player, RewindRequest request) {
        if (request.operation() == Operation.STATUS) {
            int now = player.level().getServer().getTickCount();
            if (now - lastStatus < 5) return;
        }
        send(player, execute(player, request));
    }

    void sync(ServerPlayer player) {
        send(player, Result.NONE);
    }

    private void send(ServerPlayer player, Result result) {
        var level = player.level();
        lastStatus = level.getServer().getTickCount();
        var runtime = (TemporalRuntime) TemporalApi.get(player);
        var timelines = runtime.debugTimelines(level).stream().map(session -> describe(level, session)).toList();
        if (timelines.stream().noneMatch(line -> line.id().equals(selected))) selected = null;
        PacketDistributor.sendToPlayer(player, new RewindState(options, selected, timelines, result));
    }

    private static Timeline describe(ServerLevel level, TemporalTimeline session) {
        Scope scope;
        String subject;
        if (session.scope() instanceof TemporalScope.Entities entities) {
            scope = Scope.ENTITY;
            var id = entities.entityIds().iterator().next();
            var entity = level.getEntity(id);
            subject = entity == null ? id.toString() : entity.getName().getString(64);
        } else if (session.scope() instanceof TemporalScope.Sphere sphere) {
            scope = Scope.SPHERE;
            var center = sphere.center();
            subject = String.format(Locale.ROOT, "%.1f, %.1f, %.1f  R%s", center.x, center.y, center.z, sphere.radius());
        } else {
            scope = Scope.DIMENSION;
            subject = level.dimension().identifier().toString();
        }
        return new Timeline(session.id(), scope, subject.substring(0, Math.min(80, subject.length())),
                session.profile(), session.mode(), session.availableTicks(), session.skippedChanges());
    }

    private Result execute(ServerPlayer player, RewindRequest request) {
        var operation = request.operation();
        if (operation == Operation.STATUS) return Result.NONE;
        if (operation == Operation.APPLY || operation == Operation.RECORD || operation == Operation.REWIND) {
            if (!request.options().valid()) return Result.INVALID;
            options = request.options();
        }
        if (operation == Operation.APPLY) return Result.SAVED;
        var level = player.level();
        var runtime = (TemporalRuntime) TemporalApi.get(player);
        try {
            if (operation == Operation.RECORD) {
                TemporalScope scope;
                switch (options.scope()) {
                    case ENTITY -> {
                        var target = ControlTerminal.aimed(player, false);
                        if (target == null) return Result.MISSING;
                        scope = TemporalScope.entities(Set.of(target.entity().getUUID()));
                    }
                    case SPHERE -> scope = TemporalScope.sphere(level.dimension(), player.position(), options.radius());
                    case DIMENSION -> scope = TemporalScope.dimension(level.dimension());
                    default -> throw new AssertionError(options.scope());
                }
                selected = runtime.recordDebug(scope, TemporalTimeline.MAX_TICKS, options.profile()).id();
                return Result.RECORDING;
            }
            if (request.id() == null || operation != Operation.SELECT && !request.id().equals(selected)) {
                return Result.UNAVAILABLE;
            }
            var session = runtime.debugTimeline(level, request.id());
            return switch (operation) {
                case SELECT -> {
                    selected = session.id();
                    yield Result.NONE;
                }
                case REWIND -> session.rewind(options.ticks(), options.speed()) > 0 ? Result.REWINDING : Result.EMPTY;
                case PAUSE -> {
                    session.pause();
                    yield Result.PAUSED;
                }
                case RESUME -> {
                    session.resume();
                    yield Result.RESUMED;
                }
                case CLOSE -> {
                    session.close();
                    selected = null;
                    yield Result.CLOSED;
                }
                default -> throw new AssertionError(operation);
            };
        } catch (IllegalArgumentException rejected) {
            return Result.IMMUNE;
        } catch (IllegalStateException rejected) {
            return operation == Operation.RECORD ? Result.CONFLICT : Result.UNAVAILABLE;
        }
    }
}
