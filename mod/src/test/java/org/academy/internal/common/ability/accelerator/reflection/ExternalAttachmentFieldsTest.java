package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExternalAttachmentFieldsTest {
    @Test
    void missingTypesAndBrokenBindingsLeaveTheOriginalOperationIntact() {
        var holder = new CustomHolder(4);
        var fields = ExternalAttachmentFields.declaredNumericFields(HolderScopedProps.class);
        var result = ExternalAttachmentFields.computeDefaults(holder, ignored -> {
            throw new NoClassDefFoundError("fixture");
        }, HolderScopedProps.class, fields);
        assertTrue(result.values().isEmpty());
        assertFalse(ExternalAttachmentFields.isBypassedFor(holder));
        var storage = new ExternalAttachmentFields.Storage() {
            @Override
            public Object academy$getExternalBinding() {
                throw new IllegalStateException();
            }

            @Override
            public void academy$setExternalBinding(Object binding) {
                fail();
            }
        };
        assertEquals(3.5, ExternalAttachmentFields.guardRead(storage, "value", 3.5));
        assertEquals(5L, ExternalAttachmentFields.guardWrite(storage, "value", 1L, 5L));
        assertEquals(ExternalAttachmentFields.RestoreOutcome.UNAVAILABLE,
                ExternalAttachmentFields.restoreFieldDirect(holder, storage, "value", result.values()));
    }

    @Test
    void extractsPristineDefaultsFromPureSupplierAndRestoresAllNumericTypes() {
        var declared = ExternalAttachmentFields.declaredNumericFields(SampleProps.class);
        var snapshot = ExternalAttachmentFields.computeDefaults(
                null, ignored -> new SampleProps(), SampleProps.class, declared);

        assertTrue(snapshot.cacheable());
        assertEquals((byte) 3, snapshot.values().get("level"));
        assertEquals((short) 120, snapshot.values().get("capacity"));
        assertEquals(100, snapshot.values().get("stamina"));
        assertEquals(42L, snapshot.values().get("ticks"));
        assertEquals(0.0f, snapshot.values().get("radiation"));
        assertEquals(36.5, snapshot.values().get("temperature"));

        var live = new SampleProps();
        live.level = 99;
        live.capacity = 5;
        live.stamina = 0;
        live.ticks = 9999L;
        live.radiation = 800.0f;
        live.temperature = 98.6;

        for (var field : declared.keySet()) {
            assertEquals(ExternalAttachmentFields.RestoreOutcome.RESTORED,
                    ExternalAttachmentFields.restoreFieldDirect(null, live, field, snapshot.values()));
            assertEquals(ExternalAttachmentFields.RestoreOutcome.UNCHANGED,
                    ExternalAttachmentFields.restoreFieldDirect(null, live, field, snapshot.values()));
        }

        assertEquals((byte) 3, live.level);
        assertEquals((short) 120, live.capacity);
        assertEquals(100, live.stamina);
        assertEquals(42L, live.ticks);
        assertEquals(0.0f, live.radiation);
        assertEquals(36.5, live.temperature);
    }

    @Test
    void fallsBackToOwnerHolderWhenSupplierRequiresSpecificHolderType() {
        var owner = new CustomHolder(250);
        var declared = ExternalAttachmentFields.declaredNumericFields(HolderScopedProps.class);
        var snapshot = ExternalAttachmentFields.computeDefaults(
                owner,
                holder -> new HolderScopedProps(((CustomHolder) holder).initialHealth),
                HolderScopedProps.class,
                declared);

        assertFalse(snapshot.cacheable());
        assertEquals(250, snapshot.values().get("baseHealth"));

        var live = new HolderScopedProps(10);
        assertEquals(ExternalAttachmentFields.RestoreOutcome.RESTORED,
                ExternalAttachmentFields.restoreFieldDirect(owner, live, "baseHealth", snapshot.values()));
        assertEquals(250, live.baseHealth);
    }

    @Test
    void bypassScopeIsIsolatedPerHolderAndCleansUpOnNestedExit() {
        var holderA = new Object();
        var holderB = new Object();

        assertFalse(ExternalAttachmentFields.isBypassedFor(holderA));
        assertFalse(ExternalAttachmentFields.isBypassedFor(holderB));

        ExternalAttachmentFields.enterBypass(holderA);
        assertTrue(ExternalAttachmentFields.isBypassedFor(holderA));
        assertFalse(ExternalAttachmentFields.isBypassedFor(holderB),
                "Bypassing holderA must not bypass unrelated holderB");

        ExternalAttachmentFields.enterBypass(holderA);
        ExternalAttachmentFields.exitBypass(holderA);
        assertTrue(ExternalAttachmentFields.isBypassedFor(holderA));

        ExternalAttachmentFields.exitBypass(holderA);
        assertFalse(ExternalAttachmentFields.isBypassedFor(holderA));
    }

    @Test
    void extractsAttachmentIdDirectlyFromFieldId() {
        var fieldId = Identifier.parse("fixture:attachment/living_props/radiation");
        assertEquals(Identifier.parse("fixture:living_props"), ExternalAttachmentFields.attachmentIdOf(fieldId));
        var nested = Identifier.parse("fixture:attachment/sub/living_props/rad__level");
        assertEquals(Identifier.parse("fixture:sub/living_props"), ExternalAttachmentFields.attachmentIdOf(nested));
        assertNull(ExternalAttachmentFields.attachmentIdOf(Identifier.parse("minecraft:poison")));
    }

    private static final class SampleProps {
        byte level = 3;
        short capacity = 120;
        int stamina = 100;
        long ticks = 42L;
        float radiation = 0.0f;
        double temperature = 36.5;
    }

    private static final class HolderScopedProps {
        int baseHealth;

        HolderScopedProps(int baseHealth) {
            this.baseHealth = baseHealth;
        }
    }

    private static final class CustomHolder implements IAttachmentHolder {
        final int initialHealth;

        CustomHolder(int initialHealth) {
            this.initialHealth = initialHealth;
        }

        @Override
        public boolean hasAttachments() {
            return false;
        }

        @Override
        public boolean hasData(AttachmentType<?> type) {
            return false;
        }

        @Override
        public <T> T getData(AttachmentType<T> type) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> @Nullable T getExistingDataOrNull(AttachmentType<T> type) {
            return null;
        }

        @Override
        public <T> T setData(AttachmentType<T> type, T data) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T removeData(AttachmentType<T> type) {
            throw new UnsupportedOperationException();
        }
    }
}
