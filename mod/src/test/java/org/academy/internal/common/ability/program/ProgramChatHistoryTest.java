package org.academy.internal.common.ability.program;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProgramChatHistoryTest {
    @Test
    void readsBoundedHistoryByDistanceAndUnicodeCodePoints() {
        var player = UUID.randomUUID();
        try {
            ProgramChatHistory.record(player, "先前消息");
            ProgramChatHistory.record(player, "守卫😀开始");

            assertEquals("守卫😀开始", ProgramChatHistory.read(player, 0));
            assertEquals("先前消息", ProgramChatHistory.read(player, 1));
            assertEquals("😀开", ProgramChatHistory.slice(
                    ProgramChatHistory.read(player, 0), 2, 2));
            assertNull(ProgramChatHistory.read(player, 2));
        } finally {
            ProgramChatHistory.clear(player);
        }
    }

    @Test
    void coordinatesUseOnlyValidTriplesSentByThisPlayer() {
        var player = UUID.randomUUID();
        var other = UUID.randomUUID();
        try {
            ProgramChatHistory.recordSentCoordinates(player, "1, 2, 3");
            ProgramChatHistory.recordSentCoordinates(player, "[-1.5, 64, 7]");
            ProgramChatHistory.recordSentCoordinates(player, "meet me here");
            ProgramChatHistory.recordSentCoordinates(player, "~ ~ ~");
            ProgramChatHistory.recordSentCoordinates(player, "1 2 3 4");
            ProgramChatHistory.recordSentCoordinates(other, "4 5 6");
            ProgramChatHistory.record(player, "4 5 6");
            assertEquals("[-1.5, 64, 7]", ProgramChatHistory.read(player, 0, true));
            assertEquals("1, 2, 3", ProgramChatHistory.read(player, 1, true));
            assertNull(ProgramChatHistory.read(player, 2, true));
            assertEquals("4 5 6", ProgramChatHistory.read(player, 0));
            ProgramChatHistory.clear(player);
            assertNull(ProgramChatHistory.read(player, 0, true));
        } finally {
            ProgramChatHistory.clear(player);
            ProgramChatHistory.clear(other);
        }
    }

    @Test
    void discardsOldMessagesAndTruncatesLongText() {
        var player = UUID.randomUUID();
        try {
            for (var index = 0; index <= ProgramChatHistory.MAX_MESSAGES; index++) {
                ProgramChatHistory.record(player, "message-" + index);
            }
            assertEquals("message-32", ProgramChatHistory.read(player, 0));
            assertEquals("message-1", ProgramChatHistory.read(player, 31));
            ProgramChatHistory.record(player, "😀".repeat(300));
            var newest = ProgramChatHistory.read(player, 0);
            assertNotNull(newest);
            assertEquals(ProgramChatHistory.MAX_CODE_POINTS,
                    newest.codePointCount(0, newest.length()));
        } finally {
            ProgramChatHistory.clear(player);
        }
    }
}
