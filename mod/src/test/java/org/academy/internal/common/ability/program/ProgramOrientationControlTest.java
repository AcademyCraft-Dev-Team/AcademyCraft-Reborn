package org.academy.internal.common.ability.program;

import org.academy.api.common.ability.program.ProgramActionTransaction;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ProgramOrientationControlTest {
    @Test
    void lostAuthorityCancelsOnceAndForeignTokensCannotFinishCommands() {
        var frame = new ProgramExecutionFrame(new ProgramActionTransaction(), null);
        var control = frame.orientation();
        var token = UUID.randomUUID();
        var operation = UUID.randomUUID();
        var authorized = new AtomicBoolean(true);
        var stopped = new AtomicInteger();
        assertTrue(control.track(operation, token, authorized::get, stopped::incrementAndGet));
        assertFalse(control.track(operation, token, authorized::get, stopped::incrementAndGet));
        control.complete(operation, UUID.randomUUID());
        assertTrue(control.active(operation, token));
        authorized.set(false);
        assertFalse(control.active(operation, token));
        assertEquals(1, stopped.get());
        assertTrue(control.track(UUID.randomUUID(), token, () -> true, stopped::incrementAndGet));
        ServerProgramExecution.closeOrientationCommands(frame);
        ServerProgramExecution.closeOrientationCommands(frame);
        assertEquals(2, stopped.get());
    }
}
