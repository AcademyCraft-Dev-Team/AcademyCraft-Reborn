package org.academy.api.server.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.network.PacketTypes;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.*;

public final class SkillTuning {

    private static final float MAX_MULTIPLIER = 4.0f;
    private static final int MAX_ITERATION_TICKS = 20 * 60;
    private static final int MAX_STACKS = 512;

    public static final int USE_DEFAULT = -1;

    private static final Set<String> MAX_HEALTH_DAMAGE_SKILLS = Set.of(
            "bloodflow_reverse",
            "black_wing", "white_wing", "platinum_wing",
            "ball_lightning", "thunderclap", "lightning_storm",
            "mind_destruction",
            "single_high_speed_electron_beam", "scatter_bomb", "particle_wave_cannon",
            "auto_cruise_beam_cannon", "disintegrate",
            "vacuum_domain",
            "self_teleport"
    );

    private static volatile Map<String, Entry> clientSnapshot = Map.of();
    private static volatile float clientGlobalDamageMultiplier = 1.0f;

    public interface Provider {
        Optional<Entry> entry(MinecraftServer server, String skillId);

        float globalDamageMultiplier(MinecraftServer server);

        float maxHealthDamageMultiplier(MinecraftServer server, String skillId);

        boolean allowsMaxHealthDamage(MinecraftServer server, String skillId);

        default int halfChargeMiningLevel(MinecraftServer server, String skillId) { return 0; }
        default int miningLevel(MinecraftServer server, String skillId) { return 3; }

        boolean allowDisarmPlayers(MinecraftServer server, String skillId);
    }

    private static volatile @Nullable Provider provider;

    private SkillTuning() {
    }

    public static void registerProvider(Provider provider) {
        SkillTuning.provider = Objects.requireNonNull(provider);
    }

    public static Set<String> maxHealthDamageSkillIds() {
        return MAX_HEALTH_DAMAGE_SKILLS;
    }

    public record CategoryTuningSnapshot(
            float mentalStuporCostPerTarget,
            float impressionManipulationCostPerTarget,
            float commandPositioningCostPerTarget,
            float mentalTakeoverOccupation,
            float mentalIntrusionMaxDistance,
            boolean paralysisDamageEnabled,
            float paralysisMinimumDamage,
            float paralysisMaxHealthFraction,
            int compressedAirCapacity,
            float compressedAirRecoveryPerTick
    ) {
        public static final CategoryTuningSnapshot DEFAULT = new CategoryTuningSnapshot(
                10.0f, 10.0f, 10.0f, 100.0f, 96.0f,
                true, 2.0f, 0.01f,
                128, 4.0f
        );
    }

    public record Entry(
            boolean enabled,
            float damageMultiplier,
            float rangeMultiplier,
            float costMultiplier,
            int iterationTicks,
            int maxStacks,
            boolean blockDestruction,
            float maxHealthDamageMultiplier,
            boolean maxHealthDamage,
            Map<String, Float> floatParams
    ) {
        public Entry {
            floatParams = Map.copyOf(floatParams);
        }

        public Entry(boolean enabled, float damageMultiplier, float rangeMultiplier, float costMultiplier,
                     int iterationTicks, int maxStacks, boolean blockDestruction) {
            this(enabled, damageMultiplier, rangeMultiplier, costMultiplier, iterationTicks, maxStacks,
                    blockDestruction, 1.0f, true, Map.of());
        }
        public static final Entry DEFAULT = new Entry(true, 1.0f, 1.0f, 1.0f,
                USE_DEFAULT, USE_DEFAULT, true);

    }

    private static @Nullable MinecraftServer serverOf(@Nullable Level level) {
        return level instanceof ServerLevel serverLevel ? serverLevel.getServer() : null;
    }

    private static Optional<Entry> entry(@Nullable MinecraftServer server, @Nullable String skillId) {
        var current = provider;
        if (server == null || skillId == null || current == null) return Optional.empty();
        return current.entry(server, skillId);
    }

    private static float globalDamageMultiplier(@Nullable MinecraftServer server) {
        var current = provider;
        if (server == null || current == null) return 1.0f;
        return clampMultiplier(current.globalDamageMultiplier(server));
    }

    private static float damageMultiplier(@Nullable MinecraftServer server, @Nullable String skillId) {
        if (server == null || skillId == null) return 1.0f;
        var local = clampMultiplier(entry(server, skillId).map(Entry::damageMultiplier).orElse(1.0f));
        return local * globalDamageMultiplier(server);
    }

    private static float rangeMultiplier(@Nullable MinecraftServer server, @Nullable String skillId) {
        if (server == null || skillId == null) return 1.0f;
        return clampMultiplier(entry(server, skillId).map(Entry::rangeMultiplier).orElse(1.0f));
    }

    private static float costMultiplier(@Nullable MinecraftServer server, @Nullable String skillId) {
        if (server == null || skillId == null) return 1.0f;
        return clampMultiplier(entry(server, skillId).map(Entry::costMultiplier).orElse(1.0f));
    }

    private static int iterationTicks(@Nullable MinecraftServer server, @Nullable String skillId, int fallback) {
        var configured = entry(server, skillId).map(Entry::iterationTicks).orElse(USE_DEFAULT);
        return configured == USE_DEFAULT
                ? fallback : Math.clamp(configured, 0, MAX_ITERATION_TICKS);
    }

    private static int maxStacks(@Nullable MinecraftServer server, @Nullable String skillId, int fallback) {
        var configured = entry(server, skillId).map(Entry::maxStacks).orElse(USE_DEFAULT);
        if (configured == USE_DEFAULT || configured < 0) return fallback;
        return Math.min(configured, MAX_STACKS);
    }

    private static boolean isSkillEnabled(@Nullable MinecraftServer server, @Nullable String skillId) {
        return entry(server, skillId).map(Entry::enabled).orElse(true);
    }

    private static boolean allowBlockDestruction(@Nullable MinecraftServer server, @Nullable String skillId) {
        return entry(server, skillId).map(Entry::blockDestruction).orElse(true);
    }

    private static boolean allowDisarmPlayers(@Nullable MinecraftServer server, @Nullable String skillId) {
        var current = provider;
        if (server == null || skillId == null || current == null) return false;
        return current.allowDisarmPlayers(server, skillId);
    }

    private static float maxHealthDamageMultiplier(@Nullable MinecraftServer server, @Nullable String skillId) {
        var current = provider;
        if (server == null || skillId == null || current == null) return 1.0f;
        return clampMultiplier(current.maxHealthDamageMultiplier(server, skillId));
    }

    private static boolean allowsMaxHealthDamage(@Nullable MinecraftServer server, @Nullable String skillId) {
        var current = provider;
        if (server == null || skillId == null || current == null) return true;
        return current.allowsMaxHealthDamage(server, skillId);
    }

    private static float scaleMaxHealthDamage(@Nullable MinecraftServer server, @Nullable String skillId,
                                              float maxHealthDamage) {
        if (!Float.isFinite(maxHealthDamage) || maxHealthDamage <= 0.0f) return 0.0f;
        if (!allowsMaxHealthDamage(server, skillId)) return 0.0f;
        var multiplier = maxHealthDamageMultiplier(server, skillId);
        return Float.isFinite(multiplier)
                ? Math.max(0.0f, maxHealthDamage * multiplier)
                : maxHealthDamage;
    }

    public static float maxHealthDamageMultiplier(@Nullable Level level, Skill skill) {
        return maxHealthDamageMultiplier(serverOf(level), path(skill));
    }

    public static float maxHealthDamageMultiplier(@Nullable ServerPlayer owner, Skill skill) {
        return maxHealthDamageMultiplier(owner == null ? null : owner.level(), skill);
    }

    public static boolean allowsMaxHealthDamage(@Nullable Level level, Skill skill) {
        return allowsMaxHealthDamage(serverOf(level), path(skill));
    }

    public static boolean allowsMaxHealthDamage(@Nullable ServerPlayer owner, Skill skill) {
        return allowsMaxHealthDamage(owner == null ? null : owner.level(), skill);
    }

    public static float scaleMaxHealthDamage(@Nullable Level level, Skill skill, float maxHealthDamage) {
        return scaleMaxHealthDamage(serverOf(level), path(skill), maxHealthDamage);
    }

    public static float scaleMaxHealthDamage(@Nullable ServerPlayer owner, Skill skill, float maxHealthDamage) {
        return scaleMaxHealthDamage(owner == null ? null : owner.level(), skill, maxHealthDamage);
    }

    public static float damageMultiplier(@Nullable Level level, Skill skill) {
        return damageMultiplier(serverOf(level), path(skill));
    }

    public static float damageMultiplier(@Nullable ServerPlayer owner, Skill skill) {
        return damageMultiplier(owner == null ? null : owner.level(), skill);
    }

    public static float rangeMultiplier(@Nullable Level level, Skill skill) {
        return rangeMultiplier(serverOf(level), path(skill));
    }

    public static float rangeMultiplier(@Nullable ServerPlayer owner, Skill skill) {
        return rangeMultiplier(owner == null ? null : owner.level(), skill);
    }

    public static float costMultiplier(@Nullable ServerPlayer owner, Skill skill) {
        return costMultiplier(serverOf(owner == null ? null : owner.level()), path(skill));
    }

    public static float costMultiplier(@Nullable MinecraftServer server, Skill skill) {
        return costMultiplier(server, path(skill));
    }

    public static int iterationTicks(@Nullable ServerPlayer owner, Skill skill, int fallback) {
        return iterationTicks(serverOf(owner == null ? null : owner.level()), path(skill), fallback);
    }

    public static int maxStacks(@Nullable ServerPlayer owner, Skill skill, int fallback) {
        return maxStacks(serverOf(owner == null ? null : owner.level()), path(skill), fallback);
    }

    public static boolean isSkillEnabled(@Nullable ServerPlayer owner, Skill skill) {
        return isSkillEnabled(serverOf(owner == null ? null : owner.level()), path(skill));
    }

    public static boolean allowBlockDestruction(@Nullable ServerPlayer owner, Skill skill) {
        return allowBlockDestruction(serverOf(owner == null ? null : owner.level()), path(skill));
    }

    public static boolean allowDisarmPlayers(@Nullable ServerPlayer owner, Skill skill) {
        return allowDisarmPlayers(serverOf(owner == null ? null : owner.level()), path(skill));
    }

    public static boolean allowDisarmPlayers(@Nullable Level level, Skill skill) {
        return allowDisarmPlayers(serverOf(level), path(skill));
    }

    public static float globalDamageMultiplier(@Nullable Level level) {
        return globalDamageMultiplier(serverOf(level));
    }

    public static float scaleSkillDamage(@Nullable DamageSource source,
                                         float damage) {
        return scaleSkillDamage(source, damage, 0.0f);
    }

    public static float scaleSkillDamage(@Nullable DamageSource source,
                                         float damage,
                                         float maxHealthPart) {
        if (!(source instanceof SkillDamageSource skillSource)
                || skillSource.getSkill() == null || !Float.isFinite(damage)) {
            return damage;
        }
        var skill = skillSource.getSkill();
        var attacker = skillSource.getEntity();
        var level = attacker != null ? attacker.level()
                : skillSource.getDirectEntity() == null ? null : skillSource.getDirectEntity().level();
        var server = serverOf(level);

        var percentagePart = clampedMaxHealthPart(damage, maxHealthPart);
        var ordinaryMultiplier = damageMultiplier(server, path(skill));
        if (attacker instanceof SkillDamagePower powered) {
            var power = powered.skillDamagePower();
            if (Float.isFinite(power) && power >= 0) ordinaryMultiplier *= power;
        }
        return applyDamageParts(
                damage,
                percentagePart,
                ordinaryMultiplier,
                scaleMaxHealthDamage(server, path(skill), percentagePart)
        );
    }

    static float applyDamageParts(float damage, float maxHealthPart,
                                  float ordinaryMultiplier, float scaledPercentagePart) {
        if (!Float.isFinite(damage)) return damage;
        var percentagePart = clampedMaxHealthPart(damage, maxHealthPart);
        var ordinaryPart = Math.max(0.0f, damage - percentagePart);
        var multiplier = Float.isFinite(ordinaryMultiplier) ? Math.max(0.0f, ordinaryMultiplier) : 1.0f;
        var percentage = Float.isFinite(scaledPercentagePart) ? Math.max(0.0f, scaledPercentagePart) : 0.0f;
        return Math.max(0.0f, ordinaryPart * multiplier + percentage);
    }

    private static float clampedMaxHealthPart(float damage, float maxHealthPart) {
        return Float.isFinite(maxHealthPart) && maxHealthPart > 0.0f
                ? Math.min(maxHealthPart, Math.max(0.0f, damage))
                : 0.0f;
    }

    private static @Nullable String path(@Nullable Skill skill) {
        return skill == null ? null : skill.getKey().getPath();
    }

    private static float clampMultiplier(float value) {
        return Float.isFinite(value) ? Math.clamp(value, 0.0f, MAX_MULTIPLIER) : 1.0f;
    }

    public static float clientDamageMultiplier(Skill skill) {
        var entry = clientEntry(skill);
        return clampMultiplier(entry.damageMultiplier() * clientGlobalDamageMultiplier);
    }

    public static float clientRangeMultiplier(Skill skill) {
        return clampMultiplier(clientEntry(skill).rangeMultiplier());
    }

    public static float clientCostMultiplier(Skill skill) {
        return clampMultiplier(clientEntry(skill).costMultiplier());
    }

    public static int clientIterationTicks(Skill skill, int fallback) {
        var value = clientEntry(skill).iterationTicks();
        return value == USE_DEFAULT
                ? fallback : Math.clamp(value, 0, MAX_ITERATION_TICKS);
    }

    public static int clientMaxStacks(Skill skill, int fallback) {
        var entry = clientEntry(skill);
        if (entry.maxStacks() == USE_DEFAULT || entry.maxStacks() < 0) {
            return fallback;
        }
        return Math.min(entry.maxStacks(), MAX_STACKS);
    }

    public static boolean isSkillEnabledOnClient(Skill skill) {
        return clientEntry(skill).enabled();
    }

    public static boolean clientBlockDestructionAllowed(Skill skill) {
        return clientEntry(skill).blockDestruction();
    }

    public static Entry clientEntry(Skill skill) {
        if (skill == null) return Entry.DEFAULT;
        return clientSnapshot.getOrDefault(skill.getKeyString(), Entry.DEFAULT);
    }

    public static void initClient() {
        MisakaNetworkClient.NETWORK_MANAGER.register(Client.class);
    }

    public static final class Client {
        private Client() {
        }

        @SubscribePacket
        public static void receive(SyncPacket packet) {
            clientSnapshot = packet.entries;
            clientGlobalDamageMultiplier = packet.globalDamageMultiplier;
        }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class SyncPacket extends Packet<ClientPacketListener, SyncPacket> {
        public static final StreamCodec<ByteBuf, SyncPacket> CODEC = StreamCodec.of(
                SyncPacket::write,
                SyncPacket::read
        );
        private final Map<String, Entry> entries;
        private final float globalDamageMultiplier;

        public SyncPacket(Map<String, Entry> entries, float globalDamageMultiplier) {
            this.entries = entries == null ? Map.of() : Map.copyOf(entries);
            this.globalDamageMultiplier = globalDamageMultiplier;
        }

        @Override
        public PacketType<ClientPacketListener, SyncPacket> getPacketType() {
            return PacketTypes.SKILL_TUNING_SYNC.get();
        }

        private static void write(ByteBuf buf, SyncPacket packet) {
            var keys = new ArrayList<>(packet.entries.keySet());
            ByteBufCodecs.VAR_INT.encode(buf, keys.size());
            for (var key : keys) {
                var entry = packet.entries.get(key);
                ByteBufCodecs.STRING_UTF8.encode(buf, key);
                ByteBufCodecs.BOOL.encode(buf, entry.enabled());
                ByteBufCodecs.FLOAT.encode(buf, entry.damageMultiplier());
                ByteBufCodecs.FLOAT.encode(buf, entry.rangeMultiplier());
                ByteBufCodecs.FLOAT.encode(buf, entry.costMultiplier());
                ByteBufCodecs.VAR_INT.encode(buf, entry.iterationTicks());
                ByteBufCodecs.VAR_INT.encode(buf, entry.maxStacks());
                ByteBufCodecs.BOOL.encode(buf, entry.blockDestruction());
                buf.writeFloat(entry.maxHealthDamageMultiplier());
                buf.writeBoolean(entry.maxHealthDamage());
                ByteBufCodecs.VAR_INT.encode(buf, entry.floatParams().size());
                entry.floatParams().forEach((id, value) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, id);
                    buf.writeFloat(value);
                });
            }
            ByteBufCodecs.FLOAT.encode(buf, packet.globalDamageMultiplier);
        }

        private static Map<String, Float> readParams(ByteBuf buf) {
            int count = ByteBufCodecs.VAR_INT.decode(buf);
            if (count < 0 || count > 1024) throw new io.netty.handler.codec.DecoderException("Invalid skill parameters");
            var result = new HashMap<String, Float>();
            for (int i = 0; i < count; i++) result.put(ByteBufCodecs.STRING_UTF8.decode(buf), buf.readFloat());
            return result;
        }

        private static SyncPacket read(ByteBuf buf) {
            var size = ByteBufCodecs.VAR_INT.decode(buf);
            if (size < 0 || size > 65536) throw new io.netty.handler.codec.DecoderException("Invalid skill count");
            var entries = new HashMap<String, Entry>(Math.max(16, size));
            for (var i = 0; i < size; i++) {
                var key = ByteBufCodecs.STRING_UTF8.decode(buf);
                entries.put(key, new Entry(
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.FLOAT.decode(buf),
                        ByteBufCodecs.FLOAT.decode(buf),
                        ByteBufCodecs.FLOAT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf), buf.readFloat(), buf.readBoolean(), readParams(buf)
                ));
            }
            return new SyncPacket(entries, ByteBufCodecs.FLOAT.decode(buf));
        }
    }

    public static int miningLevel(net.minecraft.world.level.Level level, Skill skill) {
        var settings = provider;
        return settings != null && level instanceof ServerLevel serverLevel
                ? Math.clamp(settings.miningLevel(serverLevel.getServer(), skill.getKeyString()), 0, 3) : 3;
    }

    public static int iterationTicks(@Nullable MinecraftServer server, Skill skill, int fallback) {
        return iterationTicks(server, path(skill), fallback);
    }

    public static boolean isSkillEnabled(@Nullable MinecraftServer server, Skill skill) {
        return isSkillEnabled(server, path(skill));
    }

    public static int halfChargeMiningLevel(Level level, Skill skill) {
        var settings = provider;
        return level instanceof ServerLevel serverLevel && settings != null
                ? Math.clamp(settings.halfChargeMiningLevel(serverLevel.getServer(), skill.getKeyString()), 0, 3) : 0;
    }

    public static Entry clientEntry(String path) {
        if (path == null) return Entry.DEFAULT;
        return clientSnapshot.getOrDefault(path.contains(":") ? path : "academy:" + path, Entry.DEFAULT);
    }

    public static long clientRevision() {
        return 31L * clientSnapshot.hashCode() + Float.hashCode(clientGlobalDamageMultiplier);
    }

    public static float clientGlobalDamageMultiplier() { return clientGlobalDamageMultiplier; }
    public static CategoryTuningSnapshot clientCategoryTuning() { return CategoryTuningSnapshot.DEFAULT; }
    public static float clientMaxHealthDamageMultiplier(Skill skill) { return clientEntry(skill).maxHealthDamageMultiplier(); }
    public static boolean clientAllowsMaxHealthDamage(Skill skill) { return clientEntry(skill).maxHealthDamage(); }
}
