package org.academy.api.client.sync;

import org.academy.api.common.sync.SyncField;
import org.academy.api.common.sync.SyncKey;
import org.academy.api.common.sync.packet.SyncDataPacket;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class ClientSyncManager {
    private static final Map<SyncKey, Binding<?>> BINDINGS = new ConcurrentHashMap<>();

    private ClientSyncManager() {
    }

    public static void init() {
        MisakaNetworkClient.NETWORK_MANAGER.register(ClientSyncManager.class);
    }

    @SubscribePacket
    public static void onSync(SyncDataPacket packet) {
        var value = packet.value();
        var binding = BINDINGS.get(value.field().key());
        if (binding != null) binding.apply(value);
    }

    public static <V> void register(SyncField<V> field, Consumer<V> setter) {
        var binding = new Binding<>(field, Objects.requireNonNull(setter));
        if (BINDINGS.putIfAbsent(field.key(), binding) != null) {
            throw new IllegalStateException("Duplicate sync binding " + field.key().id());
        }
    }

    private record Binding<V>(SyncField<V> field, Consumer<V> setter) {
        void apply(SyncDataPacket.Value<?> value) {
            if (value.field().type() == field.type()) {
                setter.accept(field.type().valueClass().cast(value.data()));
            }
        }
    }
}
