package org.academy.api.common.structure.upgrade;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.common.structure.StructureRef;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface StructureProvenance {
    ResourceLocation SKILL_REST_POLICY = ResourceLocation.fromNamespaceAndPath("academy", "marked_rest");
    int MAX_POLICY_PARAMETERS = 16;
    int MAX_PARAMETER_NAME_LENGTH = 64;
    double MAX_PARAMETER_MAGNITUDE = 1_000_000.0;

    StructureOperation.Result<Metadata> query(StructureOperation.Context context);

    StructureOperation.Result<Preparation> prepare(StructureOperation.Context context, Metadata metadata);

    record SkillCreation(UUID ownerId, ResourceLocation skillId, RestorePolicy restorePolicy) {
        public SkillCreation {
            Objects.requireNonNull(ownerId, "ownerId");
            Objects.requireNonNull(skillId, "skillId");
            Objects.requireNonNull(restorePolicy, "restorePolicy");
        }

        public static SkillCreation resting(UUID ownerId, ResourceLocation skillId) {
            return new SkillCreation(ownerId, skillId, new RestorePolicy(SKILL_REST_POLICY, 1, Map.of()));
        }

        public Metadata capture(UUID operationId, long gameTime) {
            return new Metadata(CreationKind.SKILL_CAPTURE, operationId, operationId, Optional.empty(),
                    Optional.of(ownerId), skillId, new GridRotation(0, 0, 0, 1), restorePolicy, gameTime);
        }
    }

    enum CreationKind {
        SKILL_CAPTURE,
        SKILL_FRAGMENT
    }

    record GridRotation(double x, double y, double z, double w) {
        public GridRotation {
            var normalized = new StructurePose(Vec3.ZERO, x, y, z, w);
            x = normalized.rotationX();
            y = normalized.rotationY();
            z = normalized.rotationZ();
            w = normalized.rotationW();
        }
    }

    record RestorePolicy(ResourceLocation id, int version, Map<String, Double> parameters) {
        public RestorePolicy {
            Objects.requireNonNull(id, "id");
            if (version < 1) throw new IllegalArgumentException("policy version must be positive");
            Objects.requireNonNull(parameters, "parameters");
            if (parameters.size() > MAX_POLICY_PARAMETERS) {
                throw new IllegalArgumentException("too many restore policy parameters");
            }
            for (var parameter : parameters.entrySet()) {
                var name = Objects.requireNonNull(parameter.getKey(), "parameter name");
                double value = Objects.requireNonNull(parameter.getValue(), "parameter value");
                if (name.isBlank() || name.length() > MAX_PARAMETER_NAME_LENGTH) {
                    throw new IllegalArgumentException("invalid restore policy parameter name");
                }
                if (!Double.isFinite(value) || Math.abs(value) > MAX_PARAMETER_MAGNITUDE) {
                    throw new IllegalArgumentException("restore policy parameter must be finite and bounded");
                }
            }
            parameters = Map.copyOf(parameters);
        }
    }

    record Metadata(CreationKind source, UUID creationOperationId, UUID rootLineageId,
                    Optional<StructureRef> parent, Optional<UUID> ownerId, ResourceLocation skillId,
                    GridRotation sourceGridRotation, RestorePolicy restorePolicy, long createdGameTime) {
        public Metadata {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(creationOperationId, "creationOperationId");
            Objects.requireNonNull(rootLineageId, "rootLineageId");
            Objects.requireNonNull(parent, "parent");
            Objects.requireNonNull(ownerId, "ownerId");
            Objects.requireNonNull(skillId, "skillId");
            Objects.requireNonNull(sourceGridRotation, "sourceGridRotation");
            Objects.requireNonNull(restorePolicy, "restorePolicy");
            if (createdGameTime < 0) throw new IllegalArgumentException("createdGameTime cannot be negative");
            if (source == CreationKind.SKILL_CAPTURE && parent.isPresent()) {
                throw new IllegalArgumentException("a new skill capture cannot have a fragment parent");
            }
            if (source == CreationKind.SKILL_FRAGMENT && parent.isEmpty()) {
                throw new IllegalArgumentException("a skill fragment requires its parent identity");
            }
        }
    }

    record Preparation(StructureRef reference, UUID runtimeId, long contentRevision, Metadata metadata) {
        public Preparation {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(runtimeId, "runtimeId");
            Objects.requireNonNull(metadata, "metadata");
            if (contentRevision < 0) throw new IllegalArgumentException("contentRevision cannot be negative");
            if (metadata.parent().filter(reference::equals).isPresent()) {
                throw new IllegalArgumentException("a structure cannot be its own fragment parent");
            }
        }
    }
}
