package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.program.ProgramTextOperations;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Bounded server-observed chat history for program queries. */
public final class ProgramChatHistory {
    public static final int MAX_MESSAGES = 32;
    public static final int MAX_CODE_POINTS = 256;
    private static final Map<UUID, ArrayDeque<String>> HISTORY = new HashMap<>();
    private static final Map<UUID, ArrayDeque<String>> SENT_COORDINATES = new HashMap<>();

    private ProgramChatHistory() {
    }

    public static void record(ServerPlayer player, String message) {
        record(player.getUUID(), message);
    }

    static void record(UUID playerId, String message) {
        append(HISTORY, playerId, slice(message, 0, MAX_CODE_POINTS));
    }

    static void recordSentCoordinates(UUID sender, String message) {
        if (ProgramTextOperations.parseCoordinates(message, false, 0)
                .filter(ProgramTextOperations.Coordinates::absolute).isPresent()) {
            append(SENT_COORDINATES, sender, message);
        }
    }

    private static void append(Map<UUID, ArrayDeque<String>> entries, UUID player, String text) {
        var history = entries.computeIfAbsent(player, _ -> new ArrayDeque<>());
        history.addFirst(text);
        while (history.size() > MAX_MESSAGES) history.removeLast();
    }

    public static @Nullable String read(UUID playerId, int distance) {
        return read(playerId, distance, false);
    }

    public static @Nullable String read(UUID playerId, int distance, boolean coordinatesOnly) {
        if (distance < 0 || distance >= MAX_MESSAGES) return null;
        var history = (coordinatesOnly ? SENT_COORDINATES : HISTORY).get(playerId);
        if (history == null) return null;
        var index = 0;
        for (var message : history) {
            if (index++ == distance) return message;
        }
        return null;
    }

    public static String slice(@Nullable String text, int start, int length) {
        if (text == null || start < 0 || length < 0) return "";
        var total = text.codePointCount(0, text.length());
        if (start >= total) return "";
        var from = text.offsetByCodePoints(0, start);
        var to = text.offsetByCodePoints(from, Math.min(length, total - start));
        return text.substring(from, to);
    }

    public static void clear(UUID playerId) {
        HISTORY.remove(playerId);
        SENT_COORDINATES.remove(playerId);
    }

    public static void clear() {
        HISTORY.clear();
        SENT_COORDINATES.clear();
    }
}
