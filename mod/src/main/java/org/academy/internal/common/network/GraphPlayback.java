package org.academy.internal.common.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;

record GraphPlayback(ResourceLocation dimension, Optional<UUID> subject, Optional<Refresh> refresh) {
    static Optional<GraphPlayback> read(ByteBuf buffer) {
        if (!buffer.isReadable()) return Optional.empty();
        var dimension = ResourceLocation.STREAM_CODEC.decode(buffer);
        Optional<UUID> subject = buffer.readBoolean() ? Optional.of(UUIDUtil.STREAM_CODEC.decode(buffer)) : Optional.empty();
        Optional<Refresh> refresh = buffer.readBoolean() ? Optional.of(new Refresh(ByteBufCodecs.VAR_LONG.decode(buffer),
                ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer))) : Optional.empty();
        return Optional.of(new GraphPlayback(dimension, subject, refresh));
    }

    void write(ByteBuf buffer) {
        ResourceLocation.STREAM_CODEC.encode(buffer, dimension);
        buffer.writeBoolean(subject.isPresent());
        subject.ifPresent(id -> UUIDUtil.STREAM_CODEC.encode(buffer, id));
        buffer.writeBoolean(refresh.isPresent());
        refresh.ifPresent(value -> {
            ByteBufCodecs.VAR_LONG.encode(buffer, value.cast);
            ByteBufCodecs.VAR_LONG.encode(buffer, value.revision);
            ByteBufCodecs.VAR_LONG.encode(buffer, value.expiresAt);
        });
    }

    record Refresh(long cast, long revision, long expiresAt) {
        Refresh {
            if (cast < 0 || revision < 0) throw new IllegalArgumentException("Invalid graph revision");
        }
    }

    static final class Tracker {
        private final LinkedHashMap<Key, Long> revisions = new LinkedHashMap<>();
        private final int capacity;
        Tracker(int capacity) {
            if (capacity < 1) throw new IllegalArgumentException("Invalid graph history size");
            this.capacity = capacity;
        }

        boolean accept(ResourceLocation asset, GraphPlayback source, ResourceLocation dimension, Optional<UUID> subject, long now) {
            if (!source.dimension.equals(dimension) || !source.subject.equals(subject)) return false;
            if (source.refresh.isEmpty()) return true;
            var refresh = source.refresh.orElseThrow();
            if (now >= refresh.expiresAt) return false;
            var key = new Key(asset, dimension, subject, refresh.cast);
            if (revisions.getOrDefault(key, -1L) >= refresh.revision) return false;
            revisions.putLast(key, refresh.revision);
            if (revisions.size() > capacity) revisions.pollFirstEntry();
            return true;
        }

        void clear() {
            revisions.clear();
        }

        private record Key(ResourceLocation asset, ResourceLocation dimension, Optional<UUID> subject, long cast) {
        }
    }
}
