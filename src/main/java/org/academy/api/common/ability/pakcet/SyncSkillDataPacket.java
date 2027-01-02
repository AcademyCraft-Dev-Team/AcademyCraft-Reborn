package org.academy.api.common.ability.pakcet;

import com.google.common.reflect.TypeToken;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.academy.internal.common.skilldata.SkillData;
import org.academy.internal.server.world.level.storage.SkillDataSerializer;
import org.misaka.api.common.network.packet.Clientbound;

import java.lang.reflect.Type;
import java.util.Map;

public class SyncSkillDataPacket implements Clientbound {
    static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(SkillData.class, new SkillDataSerializer<>())
            .enableComplexMapKeySerialization()
            .create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, SkillData>>() {
    }.getType();
    private static final StreamCodec<ByteBuf, String> PAYLOAD = ByteBufCodecs.stringUtf8(262_144);
    public static final StreamCodec<ByteBuf, SyncSkillDataPacket> CODEC = StreamCodec.of(
            (buf, packet) -> {
                var json = GSON.toJson(packet.skillDataMap, MAP_TYPE);
                PAYLOAD.encode(buf, json);
            },
            (buf) -> {
                var json = PAYLOAD.decode(buf);
                Map<String, SkillData> map = GSON.fromJson(json, MAP_TYPE);
                return new SyncSkillDataPacket(map);
            }
    );
    private final Map<String, SkillData> skillDataMap;

    public SyncSkillDataPacket(Map<String, SkillData> skillDataMap) {
        this.skillDataMap = skillDataMap;
    }

    public Map<String, SkillData> getSkillDataMap() {
        return skillDataMap;
    }
}
