package org.academy.api.common.structure.upgrade;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.upgrade.StructureProvenance.Metadata;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class StructureRestorationEvent extends Event implements ICancellableEvent {
    private final ServerLevel host;
    private final StructureRef reference;
    private final @Nullable Metadata metadata;
    private final List<StructureGridRestoration.Placement> placements;
    private final boolean offlineOwner;
    private final StructureGridRestoration.Cause cause;
    private final Optional<UUID> actor;

    public StructureRestorationEvent(ServerLevel host, StructureRef reference, StructureProvenance.Metadata metadata,
                                     List<StructureGridRestoration.Placement> placements, boolean offlineOwner) {
        this(host, reference, metadata, placements, offlineOwner, StructureGridRestoration.Cause.MARKED_REST,
                metadata.ownerId());
    }

    public StructureRestorationEvent(ServerLevel host, StructureRef reference, @Nullable Metadata metadata,
                                     List<StructureGridRestoration.Placement> placements, boolean offlineOwner,
                                     StructureGridRestoration.Cause cause, Optional<UUID> actor) {
        this.host = host;
        this.reference = reference;
        this.metadata = metadata;
        this.placements = List.copyOf(placements);
        this.offlineOwner = offlineOwner;
        this.cause = cause;
        this.actor = actor;
    }

    public ServerLevel host() {
        return host;
    }

    public StructureRef reference() {
        return reference;
    }

    public @Nullable Metadata metadata() {
        return metadata;
    }

    public Optional<StructureProvenance.Metadata> provenance() {
        return Optional.ofNullable(metadata);
    }

    public StructureGridRestoration.Cause cause() {
        return cause;
    }

    public Optional<UUID> actor() {
        return actor;
    }

    public List<StructureGridRestoration.Placement> placements() {
        return placements;
    }

    public boolean offlineOwner() {
        return offlineOwner;
    }
}
