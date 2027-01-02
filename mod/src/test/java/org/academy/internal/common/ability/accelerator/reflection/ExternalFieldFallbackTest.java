package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;

import static org.academy.internal.common.ability.accelerator.reflection.ExternalAttachmentFields.RestoreOutcome.RESTORED;
import static org.academy.internal.common.ability.accelerator.reflection.ExternalAttachmentFields.RestoreOutcome.UNCHANGED;
import static org.junit.jupiter.api.Assertions.*;

class ExternalFieldFallbackTest {
    private static final Identifier ID = Identifier.parse("fixture:stats");
    private static final String STAMINA = "fixture:attachment/stats/stamina";
    private static final String TEMP = "fixture:attachment/stats/temperature";
    private final Holder holder = new Holder();

    @AfterEach
    void reset() throws ReflectiveOperationException {
        ExternalAttachmentFields.forget(holder);
        var active = ExternalAttachmentFields.class.getDeclaredField("bytecodeHookActive");
        active.setAccessible(true);
        active.setBoolean(null, false);
    }

    @Test
    void discoversOrdinaryFieldsAndRestoresOnlyBlockedMutationsOncePerType() {
        assertEquals(Map.of("stamina", STAMINA, "temperature", TEMP, "free", "fixture:attachment/stats/free"),
                ExternalAttachmentFields.fieldKeys(ID, holder.value));
        assertTrue(ExternalAttachmentFields.fieldKeys(Identifier.parse("academy:stats"), holder.value).isEmpty());
        holder.value.stamina = 63;
        holder.value.temperature = -0.0;
        holder.tick(STAMINA, TEMP);
        holder.value.stamina = 1;
        holder.value.temperature = 0.0;
        holder.value.free = 123;
        holder.tick(STAMINA, TEMP);
        assertEquals(63, holder.value.stamina);
        assertEquals(-0.0, holder.value.temperature);
        assertEquals(123, holder.value.free);
        assertEquals(1, holder.syncs);
        holder.tick(STAMINA, TEMP);
        assertEquals(1, holder.syncs);
        holder.tick(TEMP);
        holder.value.stamina = 99;
        holder.tick(TEMP);
        assertEquals(99, holder.value.stamina);
    }

    @Test
    void restoreRefreshesTheGuardEvenWhenAlreadyAtDefault() {
        for (int before : new int[]{7, 100}) {
            holder.value.stamina = 42;
            holder.tick(STAMINA);
            holder.value.stamina = before;
            assertEquals(before == 100 ? UNCHANGED : RESTORED,
                    ExternalAttachmentFields.restoreField(holder, holder.type, ID, STAMINA));
            assertEquals(100, holder.value.stamina);
            holder.value.stamina = -1;
            holder.tick(STAMINA);
            assertEquals(100, holder.value.stamina);
            holder.tick();
        }
    }

    @Test
    void baselinesArePerPlayerAndDropOnDisableAndLogout() {
        var other = new Holder();
        other.value.stamina = 12;
        holder.tick(STAMINA);
        other.tick(STAMINA);
        other.value.stamina = 0;
        other.tick(STAMINA);
        assertEquals(12, other.value.stamina);
        other.tick();
        other.value.stamina = 45;
        other.tick(STAMINA);
        assertEquals(45, other.value.stamina);
        ExternalAttachmentFields.forget(other);
        other.value.stamina = 67;
        other.tick(STAMINA);
        assertEquals(67, other.value.stamina);
        holder.value.stamina = 25;
        holder.tick(STAMINA);
        assertEquals(100, holder.value.stamina);
        ExternalAttachmentFields.forget(other);
    }

    @Test
    void lookupAndSyncFailuresAreIsolatedAndDoNotResetTheLastGoodSnapshot() {
        holder.tick(STAMINA);
        holder.value.stamina = -10;
        holder.broken = true;
        holder.tick(STAMINA, "bad:attachment/other/test");
        assertEquals(-10, holder.value.stamina);
        holder.broken = false;
        holder.brokenSync = true;
        holder.tick("bad:attachment/other/test", STAMINA);
        assertEquals(100, holder.value.stamina);
        assertFalse(ExternalAttachmentFields.isBypassedFor(holder));
    }

    @Test
    void hookActivationStillProtectsUntransformedAttachments() {
        ExternalAttachmentFields.markBytecodeHookActive();
        holder.value.stamina = 55;
        holder.tick(STAMINA);
        holder.value.stamina = 11;
        holder.tick(STAMINA);
        assertEquals(55, holder.value.stamina);
        assertEquals(1, holder.syncs);
    }

    @Test
    void enhancedHookSkipsSnapshotWritesButStillMasksReadsWritesAndAllowsRestore() {
        holder.tick(STAMINA);
        ExternalAttachmentFields.markBytecodeHookActive();
        var enhanced = new Enhanced();
        holder.value = enhanced;
        enhanced.stamina = 35;
        enhanced.academy$setExternalBinding(new ExternalAttachmentFields.Binding(new WeakReference<>(holder),
                holder.type, Map.of("stamina", STAMINA), Map.of("stamina", 100), (owner, id) -> id.equals(STAMINA)));
        holder.tick(STAMINA);
        assertEquals(0, holder.syncs);
        assertEquals(35, enhanced.stamina);
        assertEquals(100, ExternalAttachmentFields.guardRead(enhanced, "stamina", enhanced.stamina));
        assertEquals(35, ExternalAttachmentFields.guardWrite(enhanced, "stamina", enhanced.stamina, 9));
        assertEquals(9, ExternalAttachmentFields.guardWrite(enhanced, "free", 0, 9));
        assertEquals(RESTORED, ExternalAttachmentFields.restoreField(holder, holder.type, ID, STAMINA));
        assertEquals(100, enhanced.stamina);
        assertEquals(1, holder.syncs);
    }

    private static class Stats {
        int stamina = 100;
        double temperature;
        long free;
    }

    private static final class Enhanced extends Stats implements ExternalAttachmentFields.Storage {
        int stamina = 100;
        private @Nullable Object binding;

        @Override
        public @Nullable Object academy$getExternalBinding() {
            return binding;
        }

        @Override
        public void academy$setExternalBinding(Object binding) {
            this.binding = binding;
        }
    }

    private static final class Holder implements IAttachmentHolder {
        final AttachmentType<Stats> type = AttachmentType.builder(Stats::new).build();
        Stats value = new Stats();
        int lookups;
        int syncs;
        boolean broken;
        boolean brokenSync;

        void tick(String... rules) {
            ExternalAttachmentFields.tickFallbackGuard(this, List.of(rules), id -> {
                if (!ID.equals(id)) throw new NoClassDefFoundError();
                return type;
            });
        }

        @Override
        public boolean hasAttachments() {
            return true;
        }

        @Override
        public boolean hasData(AttachmentType<?> type) {
            return this.type == type;
        }

        @Override
        public <T> T getData(AttachmentType<T> type) {
            throw new AssertionError();
        }

        @Override
        public <T> T setData(AttachmentType<T> type, T data) {
            throw new AssertionError();
        }

        @Override
        public <T> T removeData(AttachmentType<T> type) {
            throw new AssertionError();
        }

        @Override
        public void syncData(AttachmentType<?> type) {
            if (brokenSync) throw new IllegalStateException();
            syncs++;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> @Nullable T getExistingDataOrNull(AttachmentType<T> type) {
            lookups++;
            if (broken) throw new IllegalStateException();
            return this.type == type ? (T) value : null;
        }
    }
}
