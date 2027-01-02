package org.academy.api.common.structure;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.util.Objects;

public final class StructureInteractionEvent extends Event implements ICancellableEvent {
    private final ServerPlayer actor;
    private final StructureHit hit;
    private final SpaceContext context;
    private final Action action;
    public StructureInteractionEvent(ServerPlayer actor, StructureHit hit, SpaceContext context) {
        this(actor, hit, context, Action.USE_LEVER);
    }

    public StructureInteractionEvent(ServerPlayer actor, StructureHit hit, SpaceContext context, Action action) {
        this.actor = actor;
        this.hit = hit;
        this.context = context;
        this.action = Objects.requireNonNull(action, "action");
    }

    public ServerPlayer actor() {
        return actor;
    }

    public StructureHit hit() {
        return hit;
    }

    public SpaceContext context() {
        return context;
    }

    public Action action() {
        return action;
    }

    public enum Action {USE_LEVER, OPEN_CONTAINER}
}
