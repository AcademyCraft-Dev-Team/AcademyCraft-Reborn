package org.academy.api.common.entitycontrol;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class GroupControlApi {
    public interface Backend {
        void registerAdapter(ResourceLocation id, int priority, GroupControlAdapter adapter);

        GroupControlResult dispatch(GroupControlRequest request);

        void setWorkPaused(MinecraftServer server, UUID controller, Set<UUID> subjects, boolean paused);

        void cancelWork(MinecraftServer server, UUID controller, Set<UUID> subjects);

        Optional<GroupControlInspection> inspect(LivingEntity subject);

        void cancelByControllerAndSource(UUID controllerId, ResourceLocation source);

        void cancelSubjects(UUID controllerId, ResourceLocation source, Set<UUID> subjectIds);
    }

    private static volatile @Nullable Backend backend;

    private GroupControlApi() {
    }

    public static void registerBackend(Backend backend) {
        GroupControlApi.backend = Objects.requireNonNull(backend);
    }

    public static void registerAdapter(ResourceLocation id, int priority, GroupControlAdapter adapter) {
        var current = backend;
        if (current != null) current.registerAdapter(id, priority, adapter);
    }

    public static GroupControlResult dispatch(GroupControlRequest request) {
        var current = backend;
        return current == null ? new GroupControlResult(0, 0, 0, List.of()) : current.dispatch(request);
    }

    public static void pauseWork(@Nullable MinecraftServer server, UUID controller,
                                 Set<UUID> subjects, boolean paused) {
        var current = backend;
        if (current != null && server != null) current.setWorkPaused(server, controller, subjects, paused);
    }

    public static void cancelWork(@Nullable MinecraftServer server, UUID controller,
                                  Set<UUID> subjects) {
        var current = backend;
        if (current != null && server != null) current.cancelWork(server, controller, subjects);
    }

    public static Optional<GroupControlInspection> inspect(LivingEntity subject) {
        var current = backend;
        return current == null ? Optional.empty() : current.inspect(subject);
    }

    @Deprecated(forRemoval = true)
    public static boolean hasExclusiveWorkOrder(LivingEntity subject) {
        return MentalControlApi.hasAiTakeover(subject);
    }

    public static void cancelByControllerAndSource(
            UUID controllerId,
            ResourceLocation source
    ) {
        var current = backend;
        if (current != null) current.cancelByControllerAndSource(controllerId, source);
    }

    public static void cancelSubjects(
            UUID controllerId,
            ResourceLocation source,
            Set<UUID> subjectIds
    ) {
        var current = backend;
        if (current != null) current.cancelSubjects(controllerId, source, subjectIds);
    }
}
