package org.academy.internal.common.ability.program;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class ProgramChatActions {
    private static final int MIN_OUTPUT_INTERVAL = 10;
    private static final int MAX_PREFIX_CODE_POINTS = 64;
    private static final Map<UUID, Long> LAST_OUTPUT = new HashMap<>();
    private static final Map<UUID, String> OWN_PREFIX = new HashMap<>();

    private ProgramChatActions() {
    }

    static void send(ServerPlayer player, String text, boolean publicly) {
        if (text.isEmpty() || text.codePointCount(0, text.length()) > ProgramChatHistory.MAX_CODE_POINTS
                || text.codePoints().anyMatch(Character::isISOControl)) {
            throw new ProgramActionFailure(ProgramVmDiagnostic.CHAT_TEXT_INVALID, null);
        }
        var now = player.level().getGameTime();
        var previous = LAST_OUTPUT.get(player.getUUID());
        if (previous != null && now >= previous && now - previous < MIN_OUTPUT_INTERVAL) return;
        LAST_OUTPUT.put(player.getUUID(), now);
        var message = Component.literal(text);
        if (publicly) {
            var players = player.level().getServer().getPlayerList();
            players.broadcastSystemMessage(message, false);
            for (var recipient : players.getPlayers()) ProgramChatHistory.record(recipient, text);
        } else {
            player.sendSystemMessage(message);
            ProgramChatHistory.record(player, text);
        }
    }

    static ProgramActionTransaction.Undo replacePrefix(UUID sender, String prefix) {
        if (prefix.codePointCount(0, prefix.length()) > MAX_PREFIX_CODE_POINTS
                || prefix.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid program chat prefix");
        }
        var previous = prefix.isEmpty() ? OWN_PREFIX.remove(sender) : OWN_PREFIX.put(sender, prefix);
        return () -> {
            if (previous == null) OWN_PREFIX.remove(sender);
            else OWN_PREFIX.put(sender, previous);
        };
    }

    static boolean privateForSender(UUID sender, String message) {
        var prefix = OWN_PREFIX.get(sender);
        return prefix != null && message.startsWith(prefix);
    }

    static void clear(UUID player) {
        LAST_OUTPUT.remove(player);
        OWN_PREFIX.remove(player);
    }

    static void clear() {
        LAST_OUTPUT.clear();
        OWN_PREFIX.clear();
    }
}
