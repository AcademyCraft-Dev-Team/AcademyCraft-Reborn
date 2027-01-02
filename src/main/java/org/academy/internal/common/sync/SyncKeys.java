package org.academy.internal.common.sync;

import com.google.common.base.Suppliers;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.AcademyCraft;
import org.academy.api.common.registries.Registries;
import org.academy.api.common.sync.SyncField;
import org.academy.api.common.sync.SyncKey;

import java.util.function.Supplier;

public final class SyncKeys {
    public static final DeferredRegister<SyncKey> SYNC_KEYS =
            DeferredRegister.create(Registries.Keys.SYNC_KEYS, AcademyCraft.MOD_ID);
    public static final DeferredHolder<SyncKey, SyncKey> VECTOR_REFLECTION_ACTIVE =
            SYNC_KEYS.register("vector_reflection_active", SyncKey::new);
    private static final DeferredHolder<SyncKey, SyncKey> RAILGUN_CHARGING_KEY =
            SYNC_KEYS.register("railgun_charging", SyncKey::new);
    public static final Supplier<SyncField<Boolean>> RAILGUN_CHARGING =
            Suppliers.memoize(() -> new SyncField<>(RAILGUN_CHARGING_KEY.get(), DataTypes.BOOL.get()));

    private SyncKeys() {
    }
}
