package org.academy.api.common.entitycontrol;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.*;

public final class MentalControlRosterApi {
    public enum RosterEnrollmentOutcome {
        ADDED,
        ALREADY_CONTROLLED,
        REJECTED,
        UNSUPPORTED,
        INSUFFICIENT_CP,
        INVALID
    }

    public interface Backend {
        List<LivingEntity> subjects(ServerPlayer controller);

        Set<UUID> subjectIds(ServerPlayer controller);

        RosterEnrollmentOutcome addTarget(ServerPlayer controller, LivingEntity target);

        void releaseInterventionSubjects(ServerPlayer controller, Set<UUID> subjectIds);
    }

    private static volatile @Nullable Backend backend;

    private MentalControlRosterApi() {
    }

    public static void registerBackend(Backend backend) {
        MentalControlRosterApi.backend = Objects.requireNonNull(backend);
    }

    public static List<LivingEntity> subjects(ServerPlayer controller) {
        var current = backend;
        return current == null ? List.of() : current.subjects(controller);
    }

    public static EnrollmentBatch enroll(
            ServerPlayer controller,
            List<? extends LivingEntity> candidates
    ) {
        var current = backend;
        if (current == null) {
            var count = candidates.size();
            return new EnrollmentBatch(0, 0, count, Collections.nCopies(count, RosterEnrollmentOutcome.UNSUPPORTED));
        }
        var added = 0;
        var alreadyControlled = 0;
        var rejected = 0;
        var results = new ArrayList<RosterEnrollmentOutcome>();
        var existing = new HashSet<>(current.subjectIds(controller));
        for (var candidate : List.copyOf(candidates)) {
            if (existing.contains(candidate.getUUID())) {
                alreadyControlled++;
                continue;
            }
            var result = current.addTarget(controller, candidate);
            results.add(result);
            if (result == RosterEnrollmentOutcome.ADDED) {
                added++;
                existing = new HashSet<>(current.subjectIds(controller));
            } else {
                rejected++;
            }
        }
        return new EnrollmentBatch(added, alreadyControlled, rejected, results);
    }

    public static int release(ServerPlayer controller, Set<UUID> subjectIds) {
        var current = backend;
        if (current == null || subjectIds.isEmpty()) return 0;
        var controlled = new HashSet<UUID>();
        for (var id : current.subjectIds(controller)) {
            if (subjectIds.contains(id)) controlled.add(id);
        }
        if (controlled.isEmpty()) return 0;
        current.releaseInterventionSubjects(controller, Set.copyOf(controlled));
        return controlled.size();
    }

    public record EnrollmentBatch(
            int added,
            int alreadyControlled,
            int rejected,
            List<RosterEnrollmentOutcome> results
    ) {
        public EnrollmentBatch {
            results = List.copyOf(results);
        }
    }
}
