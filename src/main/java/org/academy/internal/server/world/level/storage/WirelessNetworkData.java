package org.academy.internal.server.world.level.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Keyable;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.academy.AcademyCraft;
import org.academy.api.server.wireless.WirelessManager;
import org.academy.internal.common.util.ServerHost;
import org.academy.internal.server.misaka.MisakaComputeIndex;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.academy.AcademyCraft.academy;

public final class WirelessNetworkData extends SavedData {
    private static final Codec<BlockPos> BLOCKPOS_AS_STRING_CODEC = Codec.STRING.flatXmap(
            s -> {
                try {
                    var parts = s.split(",");
                    if (parts.length != 3) {
                        return DataResult.error(() -> "Invalid Block Pos string format: " + s);
                    }
                    var x = Integer.parseInt(parts[0].trim());
                    var y = Integer.parseInt(parts[1].trim());
                    var z = Integer.parseInt(parts[2].trim());
                    return DataResult.success(new BlockPos(x, y, z));
                } catch (NumberFormatException e) {
                    return DataResult.error(() -> "Failed to parse Block Pos from string: " + s);
                }
            },
            pos -> DataResult.success(pos.getX() + ", " + pos.getY() + ", " + pos.getZ())
    ).stable();
    public static final Codec<WirelessNetworkData> CODEC = RecordCodecBuilder.create(instance ->
            instance.group(
                    Codec.simpleMap(BLOCKPOS_AS_STRING_CODEC, NodeConfig.CODEC, Keyable.forStrings(Stream::empty))
                            .fieldOf("nodes")
                            .forGetter(data -> data.nodes.getPrimaryMap())
            ).apply(instance, WirelessNetworkData::new)
    );
    public static final SavedDataType<WirelessNetworkData> SAVED_DATA_TYPE = new SavedDataType<>(
            academy("wireless"),
            WirelessNetworkData::new,
            CODEC
    );
    private static final Logger LOGGER = AcademyCraft.getLogger();

    public static final String DEFAULT_PASSWORD = "";
    public static final int DEFAULT_RADIUS = 32;
    public static final int DEFAULT_MAX_CONNECTIONS = 8;
    private static final int MAX_AUTO_NAME_SUFFIX = 1_000;

    private final DualKeyMap<BlockPos, String, NodeConfig> nodes =
            new DualKeyMap<>(nodeConfig -> nodeConfig.name);
    private @Nullable transient MinecraftServer owningServer;
    private @Nullable transient Map<BlockPos, List<BlockPos>> upstreamNodes;

    public WirelessNetworkData() {
    }

    private WirelessNetworkData(Map<BlockPos, NodeConfig> initialNodes) {
        initialNodes.forEach(nodes::put);
    }

    public static WirelessNetworkData get(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(SAVED_DATA_TYPE);
        data.owningServer = level.getServer();
        return data;
    }

    private void markTopologyDirty() {
        upstreamNodes = null;
        if (owningServer != null) {
            MisakaComputeIndex.get(owningServer).markTopologyDirty();
        }
    }

    /** Wireless power links are stored on the supplier only. Misaka membership is bidirectional. */
    List<BlockPos> upstreamNodes(BlockPos node) {
        if (upstreamNodes == null) {
            upstreamNodes = new HashMap<>();
            nodes.getPrimaryMap().forEach((supplier, config) -> {
                for (var user : config.connectedUsers.keySet()) {
                    if (nodes.containsPrimary(user)) {
                        upstreamNodes.computeIfAbsent(user, ignored -> new ArrayList<>()).add(supplier.immutable());
                    }
                }
            });
        }
        return upstreamNodes.getOrDefault(node, List.of());
    }

    /**
     * Display name for a wireless node.
     *
     * @param fallbackOverworld when the node is missing in {@code level}, also try the server overworld
     *                          (Misaka topology is overworld-authoritative).
     */
    public static String displayName(@Nullable ServerLevel level, @Nullable BlockPos pos, boolean fallbackOverworld) {
        if (level == null || pos == null) {
            return "";
        }
        var config = get(level).getNodeConfig(pos);
        if (config == null && fallbackOverworld) {
            var server = ServerHost.server(level);
            if (server != null) {
                var overworld = server.overworld();
                if (overworld != level) {
                    config = get(overworld).getNodeConfig(pos);
                }
            }
        }
        return config != null ? config.name : "";
    }

    public boolean registerNode(BlockPos pos, String name, String password, int radius, int maxConnections) {
        if (nodes.containsPrimary(pos) || nodes.containsSecondary(name)) {
            LOGGER.warn("Register failed: Node at {} or name '{}' already exists.", pos, name);
            return false;
        }

        var config = new NodeConfig(name, password, radius, maxConnections, new HashMap<>());
        nodes.put(pos, config);
        markTopologyDirty();
        setDirty();
        LOGGER.debug("Registered node '{}' at {}", name, pos);
        return true;
    }

    /**
     * Registers a missing node with default settings and a position-derived name.
     * Existing configurations are returned untouched, and the generated name is
     * suffixed if another node already uses it.
     */
    @Nullable
    public NodeConfig ensureNodeRegistered(BlockPos pos) {
        var existing = nodes.getByPrimary(pos);
        if (existing != null) {
            return existing;
        }

        var baseName = defaultNodeName(pos);
        var name = baseName;
        var suffix = 0;
        while (nodes.containsSecondary(name)) {
            suffix++;
            if (suffix > MAX_AUTO_NAME_SUFFIX) {
                LOGGER.error("Failed to auto-register node at {}: no free name based on '{}'.", pos, baseName);
                return null;
            }
            name = baseName + "_" + suffix;
        }

        var config = new NodeConfig(name, DEFAULT_PASSWORD, DEFAULT_RADIUS, DEFAULT_MAX_CONNECTIONS, new HashMap<>());
        nodes.put(pos, config);
        markTopologyDirty();
        setDirty();
        LOGGER.debug("Auto-registered node '{}' at {}", name, pos);
        return config;
    }

    public static String defaultNodeName(BlockPos pos) {
        return "Node_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ();
    }

    /**
     * Removes a node configuration if it exists. Repeated calls are harmless so every
     * block removal path can request cleanup without producing duplicate warnings.
     */
    public boolean unregisterNode(BlockPos pos, ServerLevel level) {
        var config = nodes.removeByPrimary(pos);
        if (config == null) {
            LOGGER.debug("Ignoring unregister request for node at {}: no configuration exists.", pos);
            return false;
        }

        setDirty();
        LOGGER.debug("Unregistered node '{}' at {}. Now disconnecting its users.", config.name, pos);
        markTopologyDirty();

        var usersToDisconnect = new HashSet<>(config.connectedUsers.keySet());
        for (var userPos : usersToDisconnect) {
            WirelessManager.handleDisconnect(null, level, userPos);
        }
        return true;
    }

    public boolean renameNode(BlockPos pos, String newName) {
        var existingPos = nodes.getPrimaryBySecondary(newName);
        if (existingPos != null && !existingPos.equals(pos)) {
            return false;
        }

        var config = nodes.getByPrimary(pos);
        if (config == null) {
            return false;
        }

        nodes.removeByPrimary(pos);
        config.name = newName;
        nodes.put(pos, config);
        setDirty();
        return true;
    }

    @Nullable
    public NodeConfig getNodeConfig(BlockPos pos) {
        return nodes.getByPrimary(pos);
    }

    @Nullable
    public NodeConfig getNodeConfigByName(String name) {
        return nodes.getBySecondary(name);
    }

    @Nullable
    public BlockPos findNodePositionByName(String name) {
        return nodes.getPrimaryBySecondary(name);
    }

    public Map<BlockPos, NodeConfig> getAllNodes() {
        return nodes.getPrimaryMap();
    }

    /** Remove the complete old index first so swapped nodes can retain their names. */
    void replaceRelocatedNodes(Set<BlockPos> affected, Map<BlockPos, NodeConfig> replacements) {
        affected.forEach(nodes::removeByPrimary);
        replacements.forEach(nodes::put);
        setDirty();
        markTopologyDirty();
    }

    public boolean connectUserToNode(BlockPos nodePos, BlockPos userPos) {
        var config = getNodeConfig(nodePos);
        if (config == null) {
            LOGGER.warn("Connect failed: Node at {} not found.", nodePos);
            return false;
        }

        if (!config.connectedUsers.containsKey(userPos)
                && config.connectedUsers.size() >= config.maxConnections) {
            LOGGER.warn("Node '{}' at {} is at full capacity.", config.name, nodePos);
            return false;
        }

        var changed = false;
        for (var entry : nodes.getPrimaryMap().entrySet()) {
            if (!entry.getKey().equals(nodePos)
                    && entry.getValue().connectedUsers.remove(userPos) != null) {
                LOGGER.debug("Removed stale connection for user {} from node '{}'.", userPos, entry.getValue().name);
                changed = true;
            }
        }

        if (!config.connectedUsers.containsKey(userPos)) {
            config.connectedUsers.put(userPos, new UserConfig());
            LOGGER.debug("Connected user {} to node '{}'", userPos, config.name);
            changed = true;
        }
        if (changed) {
            setDirty();
            markTopologyDirty();
        }
        return true;
    }

    public boolean disconnectUserFromNode(BlockPos nodePos, BlockPos userPos) {
        var config = getNodeConfig(nodePos);
        if (config == null) {
            return false;
        }

        if (config.connectedUsers.remove(userPos) != null) {
            LOGGER.debug("Disconnected user {} from node '{}'", userPos, config.name);
            setDirty();
            markTopologyDirty();
            return true;
        }
        return false;
    }

    public boolean disconnectUserFromAllNodes(BlockPos userPos) {
        var removed = false;
        for (var config : nodes.getPrimaryMap().values()) {
            if (config.connectedUsers.remove(userPos) != null) {
                LOGGER.debug("Disconnected user {} from node '{}'.", userPos, config.name);
                removed = true;
            }
        }
        if (removed) {
            setDirty();
            markTopologyDirty();
        }
        return removed;
    }

    public static class NodeConfig {
        public static final Codec<NodeConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("name").forGetter(config -> config.name),
                Codec.STRING.fieldOf("password").forGetter(config -> config.password),
                Codec.INT.fieldOf("radius").forGetter(config -> config.radius),
                Codec.INT.fieldOf("max_connections").forGetter(config -> config.maxConnections),
                Codec.simpleMap(BLOCKPOS_AS_STRING_CODEC, UserConfig.CODEC, Keyable.forStrings(Stream::empty))
                        .fieldOf("users")
                        .forGetter(config -> config.connectedUsers)
        ).apply(instance, NodeConfig::new));
        public final int radius;
        public final int maxConnections;
        public final Map<BlockPos, UserConfig> connectedUsers;
        public String name;
        public String password;

        public NodeConfig(String name, String password, int radius, int maxConnections, Map<BlockPos, UserConfig> connectedUsers) {
            this.name = name;
            this.password = password;
            this.radius = radius;
            this.maxConnections = maxConnections;
            this.connectedUsers = new HashMap<>(connectedUsers);
        }

        public boolean checkPassword(String attempt) {
            return password.equals(attempt);
        }
    }

    public record UserConfig(double receiveWeight, double sendWeight) {
        public static final Codec<UserConfig> CODEC = RecordCodecBuilder.create(
                instance -> instance.group(
                        Codec.DOUBLE.fieldOf("weight_receive")
                                .orElse(1.0)
                                .forGetter(UserConfig::receiveWeight),
                        Codec.DOUBLE.fieldOf("weight_send")
                                .orElse(1.0)
                                .forGetter(UserConfig::sendWeight)
                ).apply(instance, UserConfig::new)
        );

        public UserConfig() {
            this(1.0, 1.0);
        }
    }

    private static class DualKeyMap<K1, K2, V> {
        private final Map<K1, V> primaryMap = new HashMap<>();
        private final Map<K2, K1> secondaryIndex = new HashMap<>();
        private final Function<V, K2> secondaryKeyExtractor;

        public DualKeyMap(Function<V, K2> secondaryKeyExtractor) {
            this.secondaryKeyExtractor = secondaryKeyExtractor;
        }

        public void put(K1 key1, V value) {
            var key2 = secondaryKeyExtractor.apply(value);
            if (secondaryIndex.containsKey(key2) && !secondaryIndex.get(key2).equals(key1)) {
                throw new IllegalArgumentException("Secondary key '" + key2 + "' is already associated with a different primary key.");
            }

            var oldValue = primaryMap.get(key1);
            if (oldValue != null) {
                secondaryIndex.remove(secondaryKeyExtractor.apply(oldValue));
            }

            primaryMap.put(key1, value);
            secondaryIndex.put(key2, key1);
        }

        @Nullable
        public V getByPrimary(K1 key1) {
            return primaryMap.get(key1);
        }

        @Nullable
        public V getBySecondary(K2 key2) {
            var key1 = secondaryIndex.get(key2);
            if (key1 == null) {
                return null;
            }
            return primaryMap.get(key1);
        }

        @Nullable
        public K1 getPrimaryBySecondary(K2 key2) {
            return secondaryIndex.get(key2);
        }

        @Nullable
        public V removeByPrimary(K1 key1) {
            var removedValue = primaryMap.remove(key1);
            if (removedValue != null) {
                secondaryIndex.remove(secondaryKeyExtractor.apply(removedValue));
            }
            return removedValue;
        }

        public boolean containsPrimary(K1 key1) {
            return primaryMap.containsKey(key1);
        }

        public boolean containsSecondary(K2 key2) {
            return secondaryIndex.containsKey(key2);
        }

        public Map<K1, V> getPrimaryMap() {
            return Collections.unmodifiableMap(primaryMap);
        }
    }
}
