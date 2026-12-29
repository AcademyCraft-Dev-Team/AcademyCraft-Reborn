package org.academy.internal.common.ability.accelerator.skills.lv4;

import org.academy.api.common.network.AcademyStreamCodecs;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.Util;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PacketTypes;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

public final class ReflectionTags {
    static final int MAX_TAG_BYTES = 480;
    private static final AtomicLong REVISIONS = new AtomicLong();
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();

    private ReflectionTags() {}

    public enum Result {
        READY, REMOVED, RESTORED, STALE, FULL, COOLDOWN, DISABLED, TOO_LONG;

        private static Result decode(int id) {
            if (id < 0 || id >= values().length) throw new DecoderException("Invalid tag result");
            return values()[id];
        }
    }

    public record Snapshot(long revision, List<String> current, List<String> removed, Result result) {
        public Snapshot {
            current = List.copyOf(current);
            removed = List.copyOf(removed);
        }
    }

    static void handle(ServerPlayer player, ActionPacket action) {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread()) return;
        var session = SESSIONS.computeIfAbsent(player, ignored -> new Session());
        var now = Util.getMillis();
        if (now - session.lastSync < 50 && (action.revision == 0 || action.revision != session.view.revision())) {
            if (action.revision == 0) {
                MisakaNetworkServer.send(player, new SyncPacket(new Snapshot(0, List.of(), List.of(), Result.COOLDOWN)));
            }
            return;
        }
        if (!Skills.REFLECTION_FILTER.get().isEnabled(player)) {
            session.lastSync = now;
            MisakaNetworkServer.send(player, new SyncPacket(session.publish(List.of(), List.of(), Result.DISABLED)));
            return;
        }
        var prefixes = server.getAcademyCraftServer().getGenericConfig().general.reflectionTagPrefixes;
        var type = AttachmentTypes.REMOVED_PLAYER_TAGS.get();
        var stored = player.getExistingDataOrNull(type);
        var history = stored == null ? new ArrayList<String>() : new ArrayList<>(stored);
        var view = session.update(action, now, prefixes, player.getTags(), history, player::removeTag, player::addTag);
        if (history.isEmpty()) {
            if (stored != null) player.removeData(type);
        } else if (!history.equals(stored)) {
            player.setData(type, List.copyOf(history));
        }
        MisakaNetworkServer.send(player, new SyncPacket(view));
    }

    static final class Session {
        private static final int COOLDOWN_MS = 200;
        private long lastSync = -COOLDOWN_MS;
        private long lastChange = -COOLDOWN_MS;
        private Snapshot view = new Snapshot(0, List.of(), List.of(), Result.READY);

        Snapshot update(ActionPacket action, long now, @Nullable List<@Nullable String> prefixes, Set<String> live,
                        List<String> history, Predicate<String> remove, Predicate<String> restore) {
            lastSync = now;
            var allowed = prefixes == null ? List.<String>of()
                    : prefixes.stream().filter(s -> s != null && !s.isBlank()).toList();
            history.removeIf(live::contains);
            if (allowed.isEmpty()) return publish(List.of(), List.of(), Result.DISABLED);
            Predicate<String> visible = tag -> allowed.stream().anyMatch(s -> s.equals("*") || tag.startsWith(s));
            var result = Result.READY;
            if (action.revision != 0) {
                var source = action.restore ? view.removed : view.current;
                if (view.revision != action.revision || action.index < 0 || action.index >= source.size()
                        || !visible.test(source.get(action.index))) {
                    result = Result.STALE;
                } else if (now - lastChange < COOLDOWN_MS) {
                    result = Result.COOLDOWN;
                } else {
                    var tag = source.get(action.index);
                    result = action.restore ? restoreTag(tag, live, history, restore) : removeTag(tag, live, history, remove);
                    if (result == Result.REMOVED || result == Result.RESTORED) lastChange = now;
                }
            }
            var current = catalog(live, visible);
            var removed = catalog(history, visible);
            if (result == Result.READY && live.stream().anyMatch(tag -> visible.test(tag) && !fits(tag))) {
                result = Result.TOO_LONG;
            }
            return publish(current, removed, result);
        }

        private Snapshot publish(List<String> current, List<String> removed, Result result) {
            view = new Snapshot(REVISIONS.incrementAndGet(), current, removed, result);
            return view;
        }
    }

    private static Result removeTag(String tag, Set<String> live, List<String> history, Predicate<String> remove) {
        if (history.size() >= Entity.MAX_ENTITY_TAG_COUNT) return Result.FULL;
        if (!live.contains(tag) || !remove.test(tag)) return Result.STALE;
        history.add(tag);
        return Result.REMOVED;
    }

    private static Result restoreTag(String tag, Set<String> live, List<String> history, Predicate<String> restore) {
        if (!history.contains(tag) || live.contains(tag)) return Result.STALE;
        if (live.size() >= Entity.MAX_ENTITY_TAG_COUNT) return Result.FULL;
        if (!restore.test(tag)) return Result.STALE;
        history.remove(tag);
        return Result.RESTORED;
    }

    private static List<String> catalog(Collection<String> values, Predicate<String> visible) {
        return values.stream().filter(visible).filter(ReflectionTags::fits).sorted().limit(Entity.MAX_ENTITY_TAG_COUNT).toList();
    }

    private static boolean fits(String value) {
        return value.length() <= MAX_TAG_BYTES && value.getBytes(StandardCharsets.UTF_8).length <= MAX_TAG_BYTES;
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ActionPacket extends Packet<ServerGamePacketListenerImpl, ActionPacket> {
        public static final StreamCodec<ByteBuf, ActionPacket> CODEC = StreamCodec.composite(
                AcademyStreamCodecs.LONG, p -> p.revision,
                ByteBufCodecs.VAR_INT, p -> p.index,
                ByteBufCodecs.BOOL, p -> p.restore,
                ActionPacket::new);
        private final long revision;
        private final int index;
        private final boolean restore;

        public ActionPacket(long revision, int index, boolean restore) {
            this.revision = revision;
            this.index = index;
            this.restore = restore;
        }

        public static ActionPacket request() {
            return new ActionPacket(0, -1, false);
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ActionPacket> getPacketType() {
            return PacketTypes.REFLECTION_TAG_ACTION.get();
        }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class SyncPacket extends Packet<ClientPacketListener, SyncPacket> {
        private static final StreamCodec<ByteBuf, List<String>> TAGS =
                ByteBufCodecs.stringUtf8(MAX_TAG_BYTES).apply(ByteBufCodecs.list(Entity.MAX_ENTITY_TAG_COUNT));
        private static final StreamCodec<ByteBuf, Snapshot> VIEW = StreamCodec.composite(
                AcademyStreamCodecs.LONG, Snapshot::revision,
                TAGS, Snapshot::current,
                TAGS, Snapshot::removed,
                ByteBufCodecs.idMapper(Result::decode, Result::ordinal), Snapshot::result,
                Snapshot::new);
        public static final StreamCodec<ByteBuf, SyncPacket> CODEC = VIEW.map(SyncPacket::new, p -> p.view);
        final Snapshot view;

        SyncPacket(Snapshot view) {
            this.view = view;
        }

        @Override
        public PacketType<ClientPacketListener, SyncPacket> getPacketType() {
            return PacketTypes.REFLECTION_TAG_SYNC.get();
        }
    }
}
