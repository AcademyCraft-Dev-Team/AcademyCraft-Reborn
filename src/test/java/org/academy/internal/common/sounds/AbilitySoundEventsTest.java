package org.academy.internal.common.sounds;

import org.academy.internal.server.ability.AbilitySoundCooldowns;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbilitySoundEventsTest {
    @Test
    void listedAbilitySoundsHaveRegisteredSnakeCaseIds() throws IOException {
        var expectedPaths = Set.of("mental_remote_click", "mental_pain_block", "mental_mind_destruction",
                "darkmatter_generate", "darkmatter_phase_tune", "darkmatter_disassemble", "darkmatter_cut",
                "darkmatter_wings", "vector_blast", "vector_deviation", "kinetic_throw_lift", "wing_slash",
                "crossing_the_abyss");

        // Plain JUnit has no FML loader. Verify the compiled registration wiring without initializing Minecraft.
        try (var bytes = SoundEvents.class.getResourceAsStream("SoundEvents.class")) {
            assertNotNull(bytes);
            var registry = ClassFile.of().parse(bytes.readAllBytes());
            var owner = registry.thisClass().asInternalName();
            var registrationHelper = registry.methods().stream()
                    .filter(method -> method.methodName().equalsString("register"))
                    .findFirst().orElseThrow().code().orElseThrow().elementList();
            assertTrue(registrationHelper.stream().anyMatch(element -> element instanceof FieldInstruction field
                    && field.opcode() == Opcode.GETSTATIC && field.owner().asInternalName().equals(owner)
                    && field.name().equalsString("SOUND_EVENTS")));
            assertTrue(registrationHelper.stream().anyMatch(element -> element instanceof InvokeInstruction call
                    && call.owner().asInternalName().equals("net/neoforged/neoforge/registries/DeferredRegister")
                    && call.name().equalsString("register")));

            var initializer = registry.methods().stream()
                    .filter(method -> method.methodName().equalsString("<clinit>"))
                    .findFirst().orElseThrow().code().orElseThrow().elementList().stream()
                    .filter(Instruction.class::isInstance).toList();
            Map<String, String> registeredPaths = new HashMap<>();
            for (int index = 0; index + 2 < initializer.size(); index++) {
                if (initializer.get(index) instanceof ConstantInstruction constant
                        && constant.constantValue() instanceof String path
                        && initializer.get(index + 1) instanceof InvokeInstruction call
                        && call.owner().asInternalName().equals(owner) && call.name().equalsString("register")
                        && initializer.get(index + 2) instanceof FieldInstruction field
                        && field.opcode() == Opcode.PUTSTATIC && field.owner().asInternalName().equals(owner)) {
                    registeredPaths.put(field.name().stringValue(), path);
                }
            }
            for (var expected : expectedPaths) {
                var path = registeredPaths.get(expected.toUpperCase(Locale.ROOT));
                assertEquals(expected, path);
                assertTrue(path.matches("[a-z0-9]+(?:_[a-z0-9]+)*"), path);
            }
        }
    }

    @Test
    void cooldownIsPerActorAndChannelAndExpiresAtExactTick() {
        var cooldowns = new AbilitySoundCooldowns(8);
        var first = new UUID(0, 1);
        var second = new UUID(0, 2);

        assertTrue(cooldowns.tryAcquire(first, "academy:phase", 20, 100));
        assertTrue(cooldowns.tryAcquire(first, "academy:repair", 20, 100));
        assertTrue(cooldowns.tryAcquire(second, "academy:phase", 20, 100));
        assertFalse(cooldowns.tryAcquire(first, "academy:phase", 1, 119));
        assertTrue(cooldowns.tryAcquire(first, "academy:phase", 20, 120));
        assertFalse(cooldowns.tryAcquire(first, "academy:phase", 20, 120));
    }

    @Test
    void fullCacheKeepsActiveCooldownsAndReclaimsExpiredChannels() {
        var cooldowns = new AbilitySoundCooldowns(2);
        var actor = new UUID(0, 1);

        assertTrue(cooldowns.tryAcquire(actor, "academy:long", 50, 100));
        assertTrue(cooldowns.tryAcquire(actor, "academy:short", 8, 100));
        assertFalse(cooldowns.tryAcquire(actor, "academy:new", 10, 107));
        assertTrue(cooldowns.tryAcquire(actor, "academy:unthrottled", 0, 107));
        assertTrue(cooldowns.tryAcquire(actor, "academy:new", 10, 108));
        assertFalse(cooldowns.tryAcquire(actor, "academy:long", 1, 108));
    }

    @Test
    void tickCounterResetDropsOldDeadlines() {
        var cooldowns = new AbilitySoundCooldowns(1);
        var actor = new UUID(0, 1);
        assertTrue(cooldowns.tryAcquire(actor, "academy:phase", 20, 0xffff_ffffL));
        assertTrue(cooldowns.tryAcquire(actor, "academy:repair", 20, 0));
        assertFalse(cooldowns.tryAcquire(actor, "academy:phase", 20, 1));
    }
}
