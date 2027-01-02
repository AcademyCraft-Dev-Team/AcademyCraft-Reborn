package org.academy.api.common.ability.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.data.CommonSkillData;
import org.academy.api.common.ability.data.SkillData;
import org.misaka.api.common.network.PlayChannel;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public record SkillDataUpdate(boolean full, Map<String, Value> entries) {
    public static final StreamCodec<FriendlyByteBuf, SkillDataUpdate> CODEC =
            StreamCodec.of(SkillDataUpdate::write, SkillDataUpdate::read);
    public static final PlayChannel.Clientbound<SkillDataUpdate> CHANNEL =
            new PlayChannel.Clientbound<>(AcademyCraft.academy("skill_data"), "1", CODEC, true);
    private static final int MAX_JSON_LENGTH = 262_144;

    public SkillDataUpdate {
        entries = Map.copyOf(entries);
    }

    private static void write(FriendlyByteBuf buf, SkillDataUpdate packet) {
        buf.writeBoolean(packet.full);
        buf.writeVarInt(packet.entries.size());
        packet.entries.forEach((id, value) -> {
            buf.writeUtf(id);
            switch (value) {
                case Common(float proficiency, boolean enabled) -> {
                    buf.writeByte(enabled ? 1 : 0);
                    buf.writeFloat(proficiency);
                }
                case Custom(String json) -> {
                    buf.writeByte(2);
                    buf.writeUtf(json, MAX_JSON_LENGTH);
                }
            }
        });
    }

    private static SkillDataUpdate read(FriendlyByteBuf buf) {
        var full = buf.readBoolean();
        var size = buf.readVarInt();
        if (size < 0 || size > buf.readableBytes() / 3) throw new IllegalArgumentException("Invalid skill count");
        var entries = new HashMap<String, Value>();
        for (int i = 0; i < size; i++) {
            var id = buf.readUtf();
            var kind = buf.readUnsignedByte();
            Value value = switch (kind) {
                case 0, 1 -> new Common(buf.readFloat(), kind == 1);
                case 2 -> new Custom(buf.readUtf(MAX_JSON_LENGTH));
                default -> throw new IllegalArgumentException("Invalid skill data kind");
            };
            if (ResourceLocation.tryParse(id) == null || entries.put(id, value) != null) {
                throw new IllegalArgumentException("Invalid or duplicate skill id");
            }
        }
        return new SkillDataUpdate(full, entries);
    }

    public Map<String, SkillData> decodeEntries() {
        var result = new HashMap<String, SkillData>();
        entries.forEach((key, value) -> result.put(key, value.decode()));
        return result;
    }

    public sealed interface Value permits Common, Custom {
        static Value capture(SkillData data) {
            return data.getClass() == CommonSkillData.class
                    ? new Common(data.getProficiency(), data.isEnabled())
                    : new Custom(SyncSkillDataPacket.GSON.toJson(data, SkillData.class));
        }

        default boolean matches(SkillData data) {
            return data.getClass() == CommonSkillData.class && this instanceof Common(
                    float proficiency, boolean enabled
            )
                    && enabled == data.isEnabled() && Float.compare(proficiency, data.getProficiency()) == 0;
        }

        SkillData decode();
    }

    private record Common(float proficiency, boolean enabled) implements Value {
        @Override
        public SkillData decode() {
            var result = new CommonSkillData();
            result.setProficiency(proficiency);
            result.setEnabled(enabled);
            return result;
        }
    }

    private record Custom(String json) implements Value {
        @Override
        public SkillData decode() {
            return Objects.requireNonNull(SyncSkillDataPacket.GSON.fromJson(json, SkillData.class));
        }
    }
}
