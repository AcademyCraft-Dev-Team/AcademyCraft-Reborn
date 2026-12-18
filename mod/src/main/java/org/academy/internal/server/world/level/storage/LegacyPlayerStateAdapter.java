package org.academy.internal.server.world.level.storage;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.jspecify.annotations.Nullable;

import java.io.IOException;

final class LegacyPlayerStateAdapter implements TypeAdapterFactory {
    @Override
    public <T> @Nullable TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
        if (type.getRawType() != PlayerData.class) return null;
        var delegate = gson.getDelegateAdapter(this, type);
        var tree = gson.getAdapter(JsonElement.class);
        return new TypeAdapter<T>() {
            @Override
            public void write(JsonWriter out, T value) throws IOException {
                delegate.write(out, value);
            }

            @Override
            public T read(JsonReader in) throws IOException {
                var json = tree.read(in);
                var value = delegate.fromJsonTree(json);
                if (value instanceof PlayerData player && json.isJsonObject()) {
                    json.getAsJsonObject().entrySet().forEach(entry -> {
                        if (entry.getKey().endsWith("State") && !entry.getValue().isJsonNull()) {
                            player.retainLegacyState(entry.getKey(), entry.getValue());
                        }
                    });
                }
                return value;
            }
        }.nullSafe();
    }
}
