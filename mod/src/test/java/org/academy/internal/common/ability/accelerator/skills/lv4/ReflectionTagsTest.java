package org.academy.internal.common.ability.accelerator.skills.lv4;

import io.netty.buffer.Unpooled;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionTags.ActionPacket;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionTags.Result;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionTags.Snapshot;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionTags.SyncPacket;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReflectionTagsTest {
    private static final String TAG = "test:Origin:the_end,1.25,-40.0,0 ";
    private final ReflectionTags.Session session = new ReflectionTags.Session();
    private final HashSet<String> live = new HashSet<>(List.of("other", TAG));
    private final ArrayList<String> history = new ArrayList<>();
    private List<String> prefixes = List.of("*");
    private long now;

    private Snapshot send(ActionPacket action) {
        now += 200;
        return session.update(action, now, prefixes, live, history, live::remove, live::add);
    }

    @Test
    void removalAndRestoreUseOnlyTheOriginalServerString() {
        var view = send(ActionPacket.request());
        var change = new ActionPacket(view.revision(), view.current().indexOf(TAG), false);
        var buf = Unpooled.buffer();
        try {
            ActionPacket.CODEC.encode(buf, change);
            assertEquals(10, buf.readableBytes());
            var removed = send(ActionPacket.CODEC.decode(buf));
            assertEquals(Result.REMOVED, removed.result());
            assertEquals(List.of("other"), removed.current());
            assertEquals(List.of(TAG), removed.removed());
            SyncPacket.CODEC.encode(buf, new SyncPacket(removed));
            assertEquals(removed, SyncPacket.CODEC.decode(buf).view);
            assertFalse(buf.isReadable());
            var restored = send(new ActionPacket(removed.revision(), 0, true));
            assertEquals(Result.RESTORED, restored.result());
            assertEquals(view.current(), restored.current());
            assertTrue(history.isEmpty());
            assertEquals(Result.STALE, send(new ActionPacket(restored.revision(), 0, true)).result());
        } finally {
            buf.release();
        }
    }

    @Test
    void wrongPlayerOldRevisionAndUnknownIndexesCannotSelectOtherTags() {
        var first = send(ActionPacket.request());
        var change = new ActionPacket(first.revision(), 0, false);
        var other = new ReflectionTags.Session();
        other.update(ActionPacket.request(), now, prefixes, live, history, live::remove, live::add);
        assertEquals(Result.STALE, other.update(change, now, prefixes, live, history, live::remove, live::add).result());
        var invalid = send(new ActionPacket(first.revision(), -1, false));
        assertEquals(Result.STALE, invalid.result());
        assertEquals(Result.STALE, send(new ActionPacket(invalid.revision(), Integer.MAX_VALUE, true)).result());
        assertEquals(Result.STALE, send(change).result());
        assertEquals(2, live.size());
        assertTrue(history.isEmpty());
    }

    @Test
    void changedCatalogNeverRetargetsTheRequestedIndex() {
        var view = send(ActionPacket.request());
        live.remove("other");
        live.add("a");
        assertEquals(Result.STALE, send(new ActionPacket(view.revision(), 0, false)).result());
        assertTrue(live.contains("a"));
        assertTrue(history.isEmpty());
    }

    @Test
    void restoresPersistedHistoryAfterReconnectAndRejectsReappliedTags() {
        var view = send(ActionPacket.request());
        var removed = send(new ActionPacket(view.revision(), 1, false));
        var reconnected = new ReflectionTags.Session();
        var next = reconnected.update(ActionPacket.request(), now, prefixes, live, history, live::remove, live::add);
        assertEquals(removed.removed(), next.removed());
        assertFalse(live.contains(TAG));
        live.add(TAG);
        var stale = reconnected.update(new ActionPacket(next.revision(), 0, true), now + 500, prefixes,
                live, history, live::remove, live::add);
        assertEquals(Result.STALE, stale.result());
        assertTrue(history.isEmpty());
        assertTrue(live.contains(TAG));
    }

    @Test
    void respectsScopeAtListingAndExecution() {
        prefixes = List.of();
        assertEquals(Result.DISABLED, send(ActionPacket.request()).result());
        prefixes = List.of("test:", "");
        var view = send(ActionPacket.request());
        assertEquals(List.of(TAG), view.current());
        prefixes = List.of("other");
        assertEquals(Result.STALE, send(new ActionPacket(view.revision(), 0, false)).result());
        assertTrue(live.contains(TAG));
    }

    @Test
    void fullAndThrottledOperationsKeepTheOriginalHistory() {
        var view = send(ActionPacket.request());
        var removed = send(new ActionPacket(view.revision(), 1, false));
        now -= 199;
        var early = send(new ActionPacket(removed.revision(), 0, true));
        assertEquals(Result.COOLDOWN, early.result());
        for (int i = live.size(); i < Entity.MAX_ENTITY_TAG_COUNT; i++) live.add("tag_" + i);
        var full = send(new ActionPacket(early.revision(), 0, true));
        assertEquals(Result.FULL, full.result());
        assertEquals(List.of(TAG), history);
        live.remove("other");
        assertEquals(Result.RESTORED, send(new ActionPacket(full.revision(), 0, true)).result());
    }

    @Test
    void noTruncatedValuesAndNoMutationWithoutAConfirmedRemoval() {
        live.add("x".repeat(ReflectionTags.MAX_TAG_BYTES + 1));
        var view = send(ActionPacket.request());
        assertEquals(2, view.current().size());
        assertEquals(Result.TOO_LONG, view.result());
        var result = session.update(new ActionPacket(view.revision(), 0, false), now + 500, prefixes,
                live, history, ignored -> false, live::add);
        assertEquals(Result.STALE, result.result());
        assertTrue(history.isEmpty());
        assertEquals(3, live.size());
    }
}
