package org.academy.internal.coremod.transform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalVitalFlowIndexTest {
    private static final String OWNER = Type.getInternalName(Commands.class);
    private static final String HIT = Type.getMethodDescriptor(Type.VOID_TYPE, Type.getType(ServerPlayer.class),
            Type.getType(ServerPlayer.class), Type.getType(DamageSource.class));

    @Test
    void connectsSameStateAcrossClassesRegardlessOfScanOrder() throws IOException {
        var index = index(Commands.class, Storage.class);
        assertTrue(index.matches(OWNER, "direct", HIT));
        assertTrue(index.matches(OWNER, "capped", HIT));
        assertTrue(index.matches(OWNER, "pulse", HIT));
        assertFalse(index.matches(OWNER, "unrelatedPayload", HIT));
        assertTrue(index(Storage.class, Commands.class).matches(OWNER, "direct", HIT));
        assertFalse(index.matches(OWNER, "direct", "()V"));
        assertFalse(index.matches(Type.getInternalName(Storage.class), "direct", HIT));
    }

    @Test
    void rejectsUnresolvedAndDuplicateSuppliers() throws IOException {
        assertFalse(index(Commands.class).matches(OWNER, "direct", HIT));
        assertFalse(index(Commands.class, Storage.class, Storage.class).matches(OWNER, "direct", HIT));
    }

    @Test
    void distinguishesAttackFromSyncRecoveryAndMixedOperations() throws IOException {
        var index = index(Storage.class, Commands.class);
        for (String method : new String[]{"sync", "repay", "negative", "otherKey", "otherReader", "otherTarget",
                "mixedTarget", "otherLimit", "otherValue", "wrongDirection", "independent", "branch"}) {
            assertFalse(index.matches(OWNER, method, HIT), method);
        }
    }

    private static ExternalVitalFlowIndex index(Class<?>... fixtures) throws IOException {
        var index = new ExternalVitalFlowIndex();
        for (var type : fixtures) {
            try (var stream = Objects.requireNonNull(type.getResourceAsStream("/" + Type.getInternalName(type) + ".class"))) {
                byte[] data = stream.readAllBytes();
                index.inspect(data, new String(data, StandardCharsets.ISO_8859_1));
            }
        }
        index.finish();
        return index;
    }

    record Pulse(int player, int amount, Object context) implements CustomPacketPayload {
        @Override public CustomPacketPayload.@NonNull Type<Pulse> type() { throw new UnsupportedOperationException(); }
    }

    static class Storage {
        static void send(ServerPlayer player, CustomPacketPayload payload) {}

        static int read(ServerPlayer player) {
            for (var tag : player.entityTags()) {
                if (tag.startsWith("q9:")) {
                    try {
                        return Integer.parseInt(tag.substring("q9:".length()));
                    } catch (NumberFormatException ignored) {
                        return 0;
                    }
                }
            }
            return 0;
        }

        static void replace(ServerPlayer player, int pulse, int next) {
            for (var tag : new ArrayList<>(player.entityTags())) {
                if (tag.startsWith("q9:")) player.removeTag(tag);
            }
            if (next > 0) player.addTag("q9:" + next);
            send(player, new Pulse(player.getId(), next, player));
        }

        static void other(ServerPlayer player, int next) {
            for (var tag : new ArrayList<>(player.entityTags())) {
                if (tag.startsWith("abc")) player.removeTag(tag);
            }
            if (next > 0) player.addTag("abc" + next);
        }

        static void limit(ServerPlayer player, int next) {
            float ceiling = Math.max(1.0f, player.getMaxHealth() - next);
            if (player.getHealth() > ceiling) player.setHealth(ceiling);
        }

        static void heal(ServerPlayer player, int next) {
            float floor = player.getMaxHealth() - next;
            if (player.getHealth() < floor) player.setHealth(floor);
        }

        static void synchronize(ServerPlayer player) {}
    }

    static class Commands {
        static void pulse(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            Storage.send(attacker, new Pulse(victim.getId(), 1, source));
            var next = Storage.read(victim) + 2;
            Storage.replace(victim, 1, next);
            Storage.limit(victim, next);
        }

        static void unrelatedPayload(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            Storage.send(victim, new Pulse(victim.getId(), 1, victim));
            var next = Storage.read(victim) + 2;
            Storage.replace(victim, 1, next);
            Storage.limit(victim, next);
        }

        static void direct(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + 2;
            Storage.replace(victim, 1, next);
            Storage.limit(victim, next);
        }

        static void capped(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            int cap = Math.max(1, (int) Math.floor(victim.getMaxHealth()) - 1);
            var next = Math.min(cap, Storage.read(victim) + 3);
            Storage.replace(victim, 1, next);
            Storage.limit(victim, next);
        }

        static void sync(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim);
            Storage.replace(victim, 0, next);
            Storage.limit(victim, next);
        }

        static void repay(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) - 1;
            Storage.replace(victim, 0, next);
            Storage.limit(victim, next);
        }

        static void negative(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + (-2);
            Storage.replace(victim, 0, next);
            Storage.limit(victim, next);
        }

        static void otherKey(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + 2;
            Storage.other(victim, next);
            Storage.limit(victim, next);
        }

        static void otherReader(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(attacker) + 2;
            Storage.replace(victim, 1, next);
            Storage.limit(victim, next);
        }

        static void otherTarget(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + 2;
            Storage.replace(attacker, 1, next);
            Storage.limit(victim, next);
        }

        static void mixedTarget(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var subject = victim.isAlive() ? victim : attacker;
            var next = Storage.read(subject) + 2;
            Storage.replace(subject, 1, next);
            Storage.limit(subject, next);
        }

        static void otherLimit(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + 2;
            Storage.replace(victim, 1, next);
            Storage.limit(attacker, next);
        }

        static void otherValue(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + 2;
            Storage.replace(victim, 1, next);
            Storage.limit(victim, next + 1);
        }

        static void wrongDirection(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + 2;
            Storage.replace(victim, 1, next);
            Storage.heal(victim, next);
        }

        static void independent(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            Storage.synchronize(victim);
            var next = Storage.read(victim) + 2;
            Storage.replace(victim, 1, next);
            Storage.limit(victim, next);
        }

        static void branch(ServerPlayer victim, ServerPlayer attacker, DamageSource source) {
            var next = Storage.read(victim) + 2;
            if (victim.isAlive()) Storage.replace(victim, 1, next);
            Storage.limit(victim, next);
        }
    }
}
