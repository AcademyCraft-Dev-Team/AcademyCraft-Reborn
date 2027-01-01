package org.academy.api.common.ability.sovereignty;

import com.google.gson.Gson;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ControlSovereigntyTest {
    @Test
    void independentLeasesSurviveRepeatedReleaseAndInvalidation() {
        var transitions = new ArrayList<Boolean>();
        var book = new LeaseBook(transitions::add);
        var source = Identifier.parse("academy:control");
        var other = Identifier.parse("academy:shield");
        try (var first = book.grant(source); var second = book.grant(source)) {
            book.maintain(other, true);
            book.maintain(other, true);
            first.release();
            first.release();
            book.maintain(other, false);
            assertEquals(List.of(true), transitions);
            book.clear();
            try (var next = book.grant(source)) {
                second.release();
                assertEquals(List.of(true, false, true), transitions);
                next.release();
                assertEquals(List.of(true, false, true, false), transitions);
            }
        }
    }

    @Test
    void policyDefaultsAndInvalidInput() throws IOException {
        var adapter = new SovereigntyPolicy.Action().getAdapter(new Gson());
        assertEquals(31, adapter.fromJson("{}").mask());
        assertEquals(0, adapter.fromJson("{\"enabled\":false}").mask());
        assertEquals(15, adapter.fromJson("{\"serverRecheck\":false}").mask());
        assertEquals(17, adapter.fromJson("{\"protectedMethods\":false}").protectedMethods.size());
        assertFalse(adapter.fromJson("{}").trusted("org.academyfoo.Other"));
    }
}
