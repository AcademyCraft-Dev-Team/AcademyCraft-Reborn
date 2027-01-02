package org.academy.api.common.structure.upgrade;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.SpaceBlockRef;
import org.academy.api.common.structure.StructureRef;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface StructureDamage {

    StructureOperation.Result<Batch> query(Authority authority, Request request);

    default StructurePathDamage.Result path(Authority authority, StructurePathDamage.Request request) {
        return new StructurePathDamage.Result(StructureOperation.Status.UNSUPPORTED,
                "damage_path_unavailable", 0, new Receipt(0, 0, 0));
    }

    default StructurePathDamage.Result path(Authority authority, StructurePathDamage.Request request,
                                            StructurePathDamage.Transmission transmission) {
        return new StructurePathDamage.Result(StructureOperation.Status.UNSUPPORTED,
                "damage_path_transmission_unavailable", 0, new Receipt(0, 0, 0));
    }

    default StructureCutDamage.Result cut(Authority authority, StructureCutDamage.Request request) {
        return new StructureCutDamage.Result(StructureOperation.Status.UNSUPPORTED,
                "damage_cut_unavailable", new Receipt(0, 0, 0));
    }

    StructureOperation.Result<Receipt> apply(Authority authority, Batch batch);

    StructureOperation.Result<Progress> status(Authority authority, UUID operationId);

    StructureOperation.Result<Progress> cancel(Authority authority, UUID operationId);

    enum DropPolicy {EXISTING_SKILL_RULES, NO_DROPS}

    enum Phase {QUERYING, READY, APPLYING, COMPLETED, CANCELLED, RECOVERY_REQUIRED}

    sealed interface Authority permits ActiveActor, Launched {
    }

    record ActiveActor(StructureOperation.ActorContext context) implements Authority {
        public ActiveActor {
            Objects.requireNonNull(context, "context");
        }
    }

    record Launched(StructureImpactFeed.LaunchAuthority authority) implements Authority {
        public Launched {
            Objects.requireNonNull(authority, "authority");
        }
    }

    record Targets(boolean host, Optional<StructureRef> only, Optional<StructureRef> excluded, boolean descendants) {
        public static final Targets ALL = new Targets(true, Optional.empty(), Optional.empty());

        public Targets(boolean host, Optional<StructureRef> only, Optional<StructureRef> excluded) {
            this(host, only, excluded, false);
        }

        public Targets {
            Objects.requireNonNull(only);
            Objects.requireNonNull(excluded);
        }

        public static Targets excluding(StructureRef source) {
            return new Targets(true, Optional.empty(), Optional.of(source));
        }

        public static Targets structure(StructureRef source) {
            return new Targets(false, Optional.of(source), Optional.empty());
        }

        public static Targets fragments(StructureRef source) {
            return new Targets(false, Optional.of(source), Optional.empty(), true);
        }

        private static boolean same(StructureRef first, StructureRef second) {
            return first.id().equals(second.id()) && first.backend().equals(second.backend())
                    && first.dimension().equals(second.dimension());
        }

        public boolean includes(StructureRef reference) {
            return only.map(value -> same(value, reference)).orElse(true)
                    && excluded.map(value -> !same(value, reference)).orElse(true);
        }
    }

    record Request(UUID effectId, Vec3 center, double radius, double energy,
                   int maxScans, int maxChanges, DropPolicy drops, Targets targets) {
        public Request(UUID effectId, Vec3 center, double radius, double energy,
                       int maxScans, int maxChanges, DropPolicy drops) {
            this(effectId, center, radius, energy, maxScans, maxChanges, drops, Targets.ALL);
        }

        public Request {
            Objects.requireNonNull(effectId, "effectId");
            Objects.requireNonNull(center, "center");
            Objects.requireNonNull(drops, "drops");
            Objects.requireNonNull(targets, "targets");
            if (!Double.isFinite(center.x) || !Double.isFinite(center.y) || !Double.isFinite(center.z)
                    || !Double.isFinite(radius) || radius < 0 || radius > 256
                    || !Double.isFinite(energy) || energy < 0 || energy > 1.0e12
                    || maxScans > 65_536 || maxChanges < 1 || maxChanges > maxScans) {
                throw new IllegalArgumentException("Invalid bounded damage query");
            }
        }
    }

    record Cell(Optional<BlockPos> worldPosition, Optional<SpaceBlockRef> structurePosition,
                long expectedRevision, String expectedStateDigest) {
        public Cell {
            worldPosition = Objects.requireNonNull(worldPosition, "worldPosition").map(BlockPos::immutable);
            Objects.requireNonNull(structurePosition, "structurePosition");
            Objects.requireNonNull(expectedStateDigest, "expectedStateDigest");
            if (worldPosition.isPresent() == structurePosition.isPresent() || expectedRevision < 0
                    || expectedStateDigest.isBlank() || expectedStateDigest.length() > 128) {
                throw new IllegalArgumentException("Invalid cell identity");
            }
        }
    }

    record Batch(UUID planId, Request request, List<Cell> cells) {
        public Batch {
            Objects.requireNonNull(planId, "planId");
            Objects.requireNonNull(request, "request");
            cells = List.copyOf(cells);
            if (cells.size() > request.maxChanges()) throw new IllegalArgumentException("Damage batch exceeds budget");
        }
    }

    record Receipt(int broken, int rejected, int deferred) {
        public Receipt {
            if (broken < 0 || rejected < 0 || deferred < 0) throw new IllegalArgumentException("Negative count");
        }
    }

    record Progress(UUID operationId, UUID effectId, Phase phase, Receipt receipt, Optional<Batch> preparedBatch) {
        public Progress {
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(effectId, "effectId");
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(receipt, "receipt");
            Objects.requireNonNull(preparedBatch, "preparedBatch");
            if (phase == Phase.READY && preparedBatch.isEmpty()) {
                throw new IllegalArgumentException("Ready damage query requires its prepared batch");
            }
            if (preparedBatch.filter(batch -> !batch.request().effectId().equals(effectId)).isPresent()) {
                throw new IllegalArgumentException("Damage progress cannot expose another effect's plan");
            }
        }
    }
}
