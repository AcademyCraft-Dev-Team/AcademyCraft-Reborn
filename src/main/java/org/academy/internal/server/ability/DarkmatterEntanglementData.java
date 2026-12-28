package org.academy.internal.server.ability;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/** World-wide ledger. Unloaded endpoints keep their last saved balance and life reading. */
public final class DarkmatterEntanglementData extends SavedData {
    private static final Codec<Integer> FREQUENCY = Codec.intRange(0, 65_535);
    private static final Codec<Double> AMOUNT = Codec.doubleRange(0, 1_000_000_000);
    private static final Codec<Location> LOCATION = RecordCodecBuilder.create(instance -> instance.group(
            Identifier.CODEC.fieldOf("dimension").forGetter(Location::dimension),
            BlockPos.CODEC.fieldOf("pos").forGetter(Location::pos)
    ).apply(instance, Location::new));
    private static final Codec<Endpoint> ENDPOINT = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(Endpoint::id),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(Endpoint::owner),
            FREQUENCY.fieldOf("frequency").forGetter(Endpoint::frequency),
            AMOUNT.fieldOf("cp").forGetter(Endpoint::cp),
            AMOUNT.fieldOf("mp").forGetter(Endpoint::mp),
            AMOUNT.fieldOf("life").forGetter(Endpoint::life),
            LOCATION.optionalFieldOf("location").forGetter(Endpoint::location)
    ).apply(instance, Endpoint::new));
    public static final Codec<DarkmatterEntanglementData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ENDPOINT.listOf().fieldOf("endpoints").forGetter(data -> List.copyOf(data.endpoints.values())),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, FREQUENCY).fieldOf("players")
                    .forGetter(data -> Map.copyOf(data.frequencies))
    ).apply(instance, DarkmatterEntanglementData::new));
    public static final SavedDataType<DarkmatterEntanglementData> TYPE = new SavedDataType<>(
            AcademyCraft.academy("darkmatter_entanglement"), DarkmatterEntanglementData::new, CODEC);

    private final Map<UUID, Endpoint> endpoints = new HashMap<>();
    private final Map<UUID, Integer> frequencies = new HashMap<>();
    private boolean settling;

    public DarkmatterEntanglementData() {
    }

    private DarkmatterEntanglementData(List<Endpoint> stored, Map<UUID, Integer> frequencies) {
        stored.forEach(endpoint -> endpoints.put(endpoint.id(), endpoint));
        this.frequencies.putAll(frequencies);
    }

    public static DarkmatterEntanglementData get(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Entanglement requires the server thread");
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public int frequency(UUID owner) {
        return frequencies.getOrDefault(owner, 0);
    }

    public void setFrequency(UUID owner, int frequency) {
        requireFrequency(frequency);
        if (settling) throw new IllegalStateException("Entanglement settlement is in progress");
        if (frequency != frequency(owner)) {
            if (frequency == 0) frequencies.remove(owner);
            else frequencies.put(owner, frequency);
            setDirty();
        }
    }

    public boolean connect(UUID owner, UUID id, int frequency) {
        return connect(owner, id, frequency, null);
    }

    public boolean connect(UUID owner, UUID id, int frequency, @Nullable Location location) {
        requireFrequency(frequency);
        var old = endpoints.get(id);
        if (settling || old != null && !old.owner().equals(owner)) return false;
        var address = location == null && old != null ? old.location() : Optional.ofNullable(location);
        if (old == null || old.frequency() != frequency || !old.location().equals(address)) {
            endpoints.put(id, old == null ? new Endpoint(id, owner, frequency, 0, 0, 0, address)
                    : new Endpoint(id, owner, frequency, old.cp(), old.mp(), old.life(), address));
            setDirty();
        }
        return true;
    }

    public @Nullable UUID find(UUID owner, Location location) {
        return endpoints.values().stream().filter(endpoint -> endpoint.owner().equals(owner)
                        && endpoint.location().filter(location::equals).isPresent())
                .map(Endpoint::id).min(UUID::compareTo).orElse(null);
    }

    public void move(UUID owner, UUID id, Location location) {
        var old = endpoints.get(id);
        if (old != null && !old.location().equals(Optional.of(location))) {
            connect(owner, id, old.frequency(), location);
        }
    }

    public boolean connected(UUID owner, UUID id) {
        var endpoint = endpoints.get(id);
        return endpoint != null && endpoint.owner().equals(owner);
    }

    public void remove(UUID owner, UUID id) {
        if (!settling && connected(owner, id)) {
            endpoints.remove(id);
            setDirty();
        }
    }

    public void update(UUID owner, UUID id, double producedCp, double producedMp, double life,
                       double cpCapacity, double mpCapacity) {
        var old = endpoints.get(id);
        if (settling || old == null || !old.owner().equals(owner)) return;
        checkAmounts(producedCp, producedMp, life, cpCapacity, mpCapacity);
        var next = new Endpoint(id, owner, old.frequency(), Math.min(old.cp() + producedCp, cpCapacity),
                Math.min(old.mp() + producedMp, mpCapacity), life, old.location());
        if (!old.equals(next)) {
            endpoints.put(id, next);
            setDirty();
        }
    }

    public Balance read(UUID owner) {
        var frequency = frequency(owner);
        double cp = 0;
        double mp = 0;
        double life = 0;
        for (var endpoint : endpoints.values()) {
            if (!endpoint.owner().equals(owner) || endpoint.frequency() != frequency) continue;
            cp += endpoint.cp();
            mp += endpoint.mp();
            life += endpoint.life();
        }
        return new Balance(cp, mp, life);
    }

    public boolean collect(UUID owner, UUID endpointId, double cpLimit, double mpLimit, Predicate<Balance> credit) {
        checkAmounts(cpLimit, mpLimit);
        var endpoint = endpoints.get(endpointId);
        if (settling || endpoint == null || !endpoint.owner().equals(owner)) return false;
        var amount = new Balance(Math.min(cpLimit, endpoint.cp()), Math.min(mpLimit, endpoint.mp()), 0);
        if (amount.cp() == 0 && amount.mp() == 0) return false;
        settling = true;
        try {
            if (!credit.test(amount)) return false;
            endpoints.put(endpointId, endpoint.debit(amount.cp(), amount.mp()));
            setDirty();
            return true;
        } finally {
            settling = false;
        }
    }

    public boolean settle(UUID owner, @Nullable UUID local, double cp, double mp, boolean localOnly,
                          Predicate<Balance> settleShortfall) {
        checkAmounts(cp, mp);
        if (settling) return false;
        var frequency = frequency(owner);
        var candidates = endpoints.values().stream().filter(endpoint -> endpoint.owner().equals(owner)
                        && (endpoint.id().equals(local) || !localOnly && endpoint.frequency() == frequency))
                .sorted(Comparator.<Endpoint, Boolean>comparing(endpoint -> !endpoint.id().equals(local))
                        .thenComparing(Endpoint::id)).toList();
        var changes = new ArrayList<Endpoint>();
        for (var endpoint : candidates) {
            if (cp == 0 && mp == 0) break;
            var drawCp = Math.min(cp, endpoint.cp());
            var drawMp = Math.min(mp, endpoint.mp());
            if (drawCp == 0 && drawMp == 0) continue;
            changes.add(endpoint.debit(drawCp, drawMp));
            cp -= drawCp;
            mp -= drawMp;
        }
        settling = true;
        try {
            if (!settleShortfall.test(new Balance(cp, mp, 0))) return false;
            changes.forEach(endpoint -> endpoints.put(endpoint.id(), endpoint));
            if (!changes.isEmpty()) setDirty();
            return true;
        } finally {
            settling = false;
        }
    }

    private static void requireFrequency(int frequency) {
        if (frequency < 0 || frequency > 65_535) throw new IllegalArgumentException("Invalid entanglement frequency");
    }

    private static void checkAmounts(double... amounts) {
        for (var amount : amounts) {
            if (!Double.isFinite(amount) || amount < 0 || amount > 1_000_000_000) {
                throw new IllegalArgumentException("Invalid entanglement resource amount");
            }
        }
    }

    public record Balance(double cp, double mp, double life) {
    }

    public record Location(Identifier dimension, BlockPos pos) {
        public Location {
            pos = pos.immutable();
        }
    }

    private record Endpoint(UUID id, UUID owner, int frequency, double cp, double mp, double life,
                            Optional<Location> location) {
        private Endpoint debit(double cp, double mp) {
            return new Endpoint(id, owner, frequency, this.cp - cp, this.mp - mp, life, location);
        }
    }
}
