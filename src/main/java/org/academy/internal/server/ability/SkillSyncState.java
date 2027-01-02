package org.academy.internal.server.ability;

import org.academy.internal.common.skilldata.SkillData;
import org.academy.api.common.ability.pakcet.SkillDataUpdate;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

final class SkillSyncState {
    private static final int FULL_SYNC_INTERVAL_TICKS = 600;
    private final Map<String, SkillDataUpdate.Value> previous = new HashMap<>();
    private long lastFullTick = Long.MIN_VALUE;
    private long lastTick = Long.MIN_VALUE;
    private boolean acknowledgeToggle;

    void requestToggleReply() {
        acknowledgeToggle = true;
    }

    void sync(Map<String, SkillData> visible, long tick, Consumer<SkillDataUpdate> send) {
        var full = lastFullTick == Long.MIN_VALUE || tick < lastTick
                || tick - lastFullTick >= FULL_SYNC_INTERVAL_TICKS || !previous.keySet().equals(visible.keySet());
        var changes = new HashMap<String, SkillDataUpdate.Value>();
        visible.forEach((key, data) -> {
            var old = full ? null : previous.get(key);
            if (old != null && old.matches(data)) return;
            var value = SkillDataUpdate.Value.capture(data);
            if (!value.equals(old)) changes.put(key, value);
        });
        if (!full && changes.isEmpty() && !acknowledgeToggle) {
            lastTick = tick;
            return;
        }
        send.accept(new SkillDataUpdate(full, changes));
        if (full) {
            previous.clear();
            lastFullTick = tick;
        }
        lastTick = tick;
        previous.putAll(changes);
        acknowledgeToggle = false;
    }
}
