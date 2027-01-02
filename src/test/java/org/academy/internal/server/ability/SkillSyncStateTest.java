package org.academy.internal.server.ability;

import org.academy.internal.server.world.level.storage.SkillDataSerializer;
import org.academy.api.common.ability.data.SkillStateType;
import com.mojang.serialization.Codec;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import org.academy.internal.common.skilldata.*;
import org.academy.api.common.ability.pakcet.SkillDataUpdate;
import org.academy.api.common.ability.pakcet.SyncSkillDataPacket;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SkillSyncStateTest {
    private static Map<String, SkillData> roundTrip(SkillDataUpdate update) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SkillDataUpdate.CODEC.encode(buffer, update);
            var received = SkillDataUpdate.CODEC.decode(buffer);
            assertEquals(update, received);
            assertFalse(buffer.isReadable());
            return received.decodeEntries();
        } finally {
            buffer.release();
        }
    }

    @Test
    void clockRollbackAfterAnUnchangedPollForcesACompleteTable() {
        var state = new SkillSyncState();
        var sent = new ArrayList<SkillDataUpdate>();
        Map<String, SkillData> skills = Map.of("fixture:one", new CommonSkillData());
        state.sync(skills, 100, sent::add);
        state.sync(skills, 200, sent::add);
        state.sync(skills, 150, sent::add);
        assertEquals(2, sent.size());
        assertTrue(sent.getLast().full());
    }

    @Test
    void oneChangedSkillDoesNotResendTheRest() {
        var state = new SkillSyncState();
        var skills = new HashMap<String, SkillData>();
        for (int i = 0; i < 64; i++) skills.put("fixture:skill_" + i, new CommonSkillData());
        var sent = new ArrayList<SkillDataUpdate>();
        var client = new HashMap<String, SkillData>();
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        int original = 0;
        int compact = 0;
        try {
            for (int i = 0; i <= 100; i++) {
                skills.get("fixture:skill_1").setProficiency(i * 0.125f);
                SyncSkillDataPacket.CODEC.encode(buffer, new SyncSkillDataPacket(skills));
                original += buffer.readableBytes();
                var expected = SyncSkillDataPacket.CODEC.decode(buffer).getSkillDataMap();
                buffer.clear();
                state.sync(skills, i, sent::add);
                assertEquals(i + 1, sent.size());
                var update = sent.getLast();
                assertEquals(i == 0, update.full());
                assertEquals(i == 0 ? 64 : 1, update.entries().size());
                SkillDataUpdate.CODEC.encode(buffer, update);
                compact += buffer.readableBytes();
                var received = SkillDataUpdate.CODEC.decode(buffer);
                assertFalse(buffer.isReadable());
                buffer.clear();
                if (received.full()) client.clear();
                client.putAll(received.decodeEntries());
                assertEquals(expected.keySet(), client.keySet());
                expected.forEach((key, data) -> {
                    assertEquals(data.getProficiency(), client.get(key).getProficiency());
                    assertEquals(data.isEnabled(), client.get(key).isEnabled());
                });
            }
        } finally {
            buffer.release();
        }
        System.out.println("skill sync bytes, 64 entries and 100 changes: " + original + " -> " + compact);
        assertTrue(compact < original / 50);
    }

    @Test
    void snapshotsMutableAddonStateAndReplacesTheRosterOnRemoval() {
        var type = SkillStateType.of(Identifier.fromNamespaceAndPath("fixture", UUID.randomUUID().toString()),
                Codec.INT, () -> 7);
        SkillDataSerializer.registerStateType(type);
        var custom = new CodecSkillData<>(type);
        var common = new CommonSkillData();
        var skills = new HashMap<String, SkillData>();
        skills.put("fixture:custom", custom);
        skills.put("fixture:common", common);
        var state = new SkillSyncState();
        var sent = new ArrayList<SkillDataUpdate>();
        state.sync(skills, 1, sent::add);
        state.sync(skills, 2, sent::add);
        assertEquals(1, sent.size());
        custom.value(99);
        common.setEnabled(false);
        state.sync(skills, 3, sent::add);
        var baseline = roundTrip(sent.getFirst());
        assertEquals(7, assertInstanceOf(CodecSkillData.class, baseline.get("fixture:custom")).value());
        assertTrue(baseline.get("fixture:common").isEnabled());
        assertFalse(sent.getLast().full());
        var changes = roundTrip(sent.getLast());
        assertEquals(99, assertInstanceOf(CodecSkillData.class, changes.get("fixture:custom")).value());
        assertFalse(changes.get("fixture:common").isEnabled());
        skills.remove("fixture:custom");
        state.sync(skills, 4, sent::add);
        assertTrue(sent.getLast().full());
        assertEquals(Set.of("fixture:common"), roundTrip(sent.getLast()).keySet());
        skills.clear();
        state.sync(skills, 5, sent::add);
        assertTrue(sent.getLast().full());
        assertTrue(roundTrip(sent.getLast()).isEmpty());
    }

    @Test
    void onlyAdvancesOnSuccessAndRefreshesAfterReconnectingOrClockReset() {
        var state = new SkillSyncState();
        var skills = Map.<String, SkillData>of("fixture:a", new CommonSkillData());
        var sent = new ArrayList<SkillDataUpdate>();
        assertThrows(IllegalStateException.class, () -> state.sync(skills, 1, _ -> {
            throw new IllegalStateException();
        }));
        state.sync(skills, 2, sent::add);
        state.requestToggleReply();
        state.sync(skills, 3, sent::add);
        state.sync(skills, 4, sent::add);
        state.sync(skills, 602, sent::add);
        state.sync(skills, 0, sent::add);
        new SkillSyncState().sync(skills, 1, sent::add);
        assertEquals(List.of(true, false, true, true, true), sent.stream().map(SkillDataUpdate::full).toList());
        assertTrue(sent.get(1).entries().isEmpty());
    }
}
