package org.academy.internal.server.world.level.storage;

import io.netty.buffer.Unpooled;
import org.academy.api.common.ability.data.CommonSkillData;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.packet.SyncSkillDataPacket;
import org.junit.jupiter.api.Test;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

class SkillSyncMigrationTest {
    @Test
    void roundTripsLargeLearnedSkillSets() {
        var skills = new HashMap<String, SkillData>();
        for (var i = 0; i < 512; i++) skills.put("fixture:skill_" + i, new CommonSkillData());
        var buffer = Unpooled.buffer();
        try {
            SyncSkillDataPacket.CODEC.encode(buffer, new SyncSkillDataPacket(skills));
            assertTrue(buffer.readableBytes() > 32767);
            assertEquals(skills.keySet(), SyncSkillDataPacket.CODEC.decode(buffer).getSkillDataMap().keySet());
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }
}
