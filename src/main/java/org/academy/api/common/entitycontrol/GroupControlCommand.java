package org.academy.api.common.entitycontrol;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** High-level orders that a compatible entity-control adapter may execute autonomously. */
public sealed interface GroupControlCommand permits GroupControlCommand.MoveTo,
        GroupControlCommand.GatherResources, GroupControlCommand.Farm, GroupControlCommand.Work {
    record Work(BlockWorkRegion region, WorkSettings settings, Optional<UUID> orderId) implements GroupControlCommand {
        public Work(BlockWorkRegion region, WorkSettings settings) {
            this(region, settings, Optional.empty());
        }

        public Work {
            Objects.requireNonNull(region, "region");
            Objects.requireNonNull(settings, "settings");
            Objects.requireNonNull(orderId, "orderId");
            if (region.sparse() && settings.positions().isEmpty()
                    || settings.positions().stream().anyMatch(pos -> !region.contains(pos))) {
                throw new IllegalArgumentException("Work position outside its region");
            }
        }
    }

    record MoveTo(ControlDestination destination) implements GroupControlCommand {
        public MoveTo {
            Objects.requireNonNull(destination, "destination");
        }
    }

    record GatherResources(BlockWorkRegion region) implements GroupControlCommand {
        public GatherResources {
            Objects.requireNonNull(region, "region");
        }
    }

    record Farm(BlockWorkRegion region) implements GroupControlCommand {
        public Farm {
            Objects.requireNonNull(region, "region");
        }
    }
}
