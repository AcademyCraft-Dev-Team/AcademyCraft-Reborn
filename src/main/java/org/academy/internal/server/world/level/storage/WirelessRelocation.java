package org.academy.internal.server.world.level.storage;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.academy.api.common.wireless.WirelessNode;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.common.world.level.block.entity.MultiBlockEntity;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.academy.internal.server.world.level.storage.WirelessNetworkData.NodeConfig;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-thread companion to a single terrain transaction. All positions refer to the original terrain. */
public final class WirelessRelocation {
    private record Site(ServerLevel level, BlockPos pos) {
        @Nullable BlockEntity loadedEntity() {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockEntity(pos);
        }
    }

    private record Move(BlockEntity entity, @Nullable Site target) {}

    private static final class State {
        final Map<ServerLevel, Map<BlockPos, NodeConfig>> configs = new HashMap<>();
        final Map<Site, @Nullable BlockPos> parents = new HashMap<>();
        final Map<BlockPos, UUID> bindings = new HashMap<>();
        final Map<UUID, @Nullable BlockPos> sisters = new HashMap<>();

        Map<BlockPos, NodeConfig> nodes(ServerLevel level) {
            return configs.computeIfAbsent(level, ignored -> new HashMap<>());
        }
    }

    private final Map<Site, Move> moves = new HashMap<>();
    private final Map<ServerLevel, Set<BlockPos>> affected = new HashMap<>();
    private final Set<BlockPos> bindingSlots = new HashSet<>();
    private final State before = new State();
    private final State after = new State();
    private boolean checked;
    private boolean valid;

    /** A null destination means that the old block entity is overwritten, not swapped. */
    public void include(ServerLevel from, BlockEntity entity, ServerLevel to, @Nullable BlockPos destination) {
        if (checked) throw new IllegalStateException("Wireless relocation already checked");
        if (!(entity instanceof WirelessNode || entity instanceof WirelessUser)) return;
        var source = new Site(from, entity.getBlockPos().immutable());
        var move = new Move(entity, destination == null ? null : new Site(to, destination.immutable()));
        var previous = moves.putIfAbsent(source, move);
        if (previous != null && !previous.equals(move)) throw new IllegalArgumentException("Conflicting wireless moves");
    }

    public boolean validate() {
        if (checked) return valid;
        checked = true;
        if (moves.isEmpty()) {
            valid = true;
            return true;
        }
        var server = server();
        var levels = new HashSet<ServerLevel>();
        var targets = new HashSet<Site>();
        for (var entry : moves.entrySet()) {
            var source = entry.getKey();
            var move = entry.getValue();
            var target = move.target;
            if (source.level.getServer() != server || !server.isSameThread()) return false;
            levels.add(source.level);
            if (target != null) {
                if (target.level.getServer() != server || !targets.add(target)) return false;
                levels.add(target.level);
                if (!movingNode(target) && WirelessNetworkData.get(target.level).getNodeConfig(target.pos) != null)
                    return false;
            }
            if (move.entity instanceof WirelessNode) {
                touchNode(source);
                if (target != null) touchNode(target);
            }
            // Only the main part stores the connection. Writing null through every proxy would erase it.
            if (move.entity instanceof WirelessUser user
                    && (!(user instanceof MultiBlockEntity part) || part.isMain())) {
                before.parents.put(source, user.getConnectedNodePosition());
                if (target != null) after.parents.put(target, null);
            }
        }
        for (var level : levels) {
            for (var entry : WirelessNetworkData.get(level).getAllNodes().entrySet()) {
                if (!planNode(new Site(level, entry.getKey()), entry.getValue(), targets)) return false;
            }
        }
        if (!namesAvailable()) return false;
        if (!bindingSlots.isEmpty()) planIdentities(server);
        valid = true;
        return true;
    }

    private boolean movingNode(Site site) {
        var move = moves.get(site);
        return move != null && move.entity instanceof WirelessNode;
    }

    private void touchNode(Site site) {
        affected.computeIfAbsent(site.level, ignored -> new HashSet<>()).add(site.pos);
        if (site.level == site.level.getServer().overworld()) bindingSlots.add(site.pos);
    }

    private @Nullable Site destination(Site site) {
        var move = moves.get(site);
        return move == null ? site : move.target;
    }

    private boolean planNode(Site node, NodeConfig config, Set<Site> targets) {
        var moving = movingNode(node);
        if (!moving && config.connectedUsers.keySet().stream().map(pos -> new Site(node.level, pos))
                .noneMatch(site -> moves.containsKey(site) || targets.contains(site))) return true;
        var target = moving ? destination(node) : node;
        // Build a fresh user map: a swap can write to a coordinate whose old occupant is still to be read.
        var next = new NodeConfig(config.name, config.password, config.radius, config.maxConnections, Map.of());
        for (var entry : config.connectedUsers.entrySet()) {
            var user = new Site(node.level, entry.getKey());
            if (!moves.containsKey(user)) {
                if (targets.contains(user)) return false;
                if (!moving) {
                    next.connectedUsers.put(user.pos, entry.getValue());
                    continue;
                }
            }
            var entity = user.loadedEntity();
            if (!(entity instanceof WirelessUser device)
                    || entity instanceof MultiBlockEntity part && part.getMain() == null) return false;
            var parent = device.getConnectedNodePosition();
            if (parent != null && !parent.equals(node.pos)) continue;
            before.parents.put(user, parent);
            var newUser = destination(user);
            if (newUser == null) continue;
            if (device instanceof MultiBlockEntity part && !part.isMain() && part.mainPos != null) {
                // A legacy connection may be keyed by a proxy that forwards the update to its main part.
                after.parents.remove(destination(new Site(node.level, part.mainPos)), null);
            }
            boolean linked = target != null && target.level == newUser.level && !target.pos.equals(newUser.pos)
                    && target.pos.distSqr(newUser.pos) <= (double) config.radius * config.radius;
            after.parents.put(newUser, linked ? target.pos : null);
            if (linked) next.connectedUsers.put(newUser.pos, entry.getValue());
        }
        affected.computeIfAbsent(node.level, ignored -> new HashSet<>()).add(node.pos);
        before.nodes(node.level).put(node.pos, config);
        return target == null || after.nodes(target.level).putIfAbsent(target.pos, next) == null;
    }

    private boolean namesAvailable() {
        for (var level : affected.keySet()) {
            var data = WirelessNetworkData.get(level);
            var names = new HashSet<String>();
            for (var entry : after.nodes(level).entrySet()) {
                var name = entry.getValue().name;
                var existing = data.findNodePositionByName(name);
                if (!names.add(name) || existing != null && !existing.equals(entry.getKey())
                        && !movingNode(new Site(level, existing))) return false;
            }
        }
        return true;
    }

    // Misaka's coordinate-only registry and roster are authoritative in the overworld only.
    private void planIdentities(MinecraftServer server) {
        var registry = MisakaNetworkRegistry.get(server);
        var home = server.overworld();
        for (var pos : bindingSlots) {
            var id = registry.get(pos).orElse(null);
            if (id == null) continue;
            before.bindings.put(pos, id);
            var source = new Site(home, pos);
            var target = destination(source);
            if (movingNode(source) && target != null && target.level == home) after.bindings.put(target.pos, id);
        }
        for (var sister : MisakaSisterRoster.get(server).all()) {
            if (sister.networkNodePos == null) continue;
            var source = new Site(home, sister.networkNodePos);
            if (!movingNode(source)) continue;
            var target = destination(source);
            before.sisters.put(sister.misakaUuid, source.pos);
            after.sisters.put(sister.misakaUuid, target != null && target.level == home ? target.pos : null);
        }
    }

    public void commit() {
        if (!valid) throw new IllegalStateException("Wireless relocation not validated");
        for (var move : moves.values()) {
            if (move.target == null) continue;
            var placed = move.target.loadedEntity();
            if (placed == null || placed.getType() != move.entity.getType())
                throw new IllegalStateException("Missing relocated wireless device at " + move.target.pos);
        }
        apply(after);
    }

    /** Called after restoring the original terrain, including when only part of commit succeeded. */
    public void rollback() {
        if (valid) apply(before);
    }

    private MinecraftServer server() {
        return moves.keySet().iterator().next().level.getServer();
    }

    private void apply(State state) {
        affected.forEach((level, slots) -> {
            var data = WirelessNetworkData.get(level);
            data.replaceRelocatedNodes(slots, state.nodes(level));
            for (var pos : slots) {
                if (!(new Site(level, pos).loadedEntity() instanceof WirelessNodeBlockEntity node)) continue;
                var config = data.getNodeConfig(pos);
                if (config == null && state == after) config = data.ensureNodeRegistered(pos);
                node.cachedConfig = config;
                if (config == null) continue;
                node.connectedUsersCount = config.connectedUsers.size();
                node.maxConnectedUsers = config.maxConnections;
                node.radius = config.radius;
                node.setChanged();
                level.sendBlockUpdated(pos, node.getBlockState(), node.getBlockState(), Block.UPDATE_CLIENTS);
            }
        });
        if (!bindingSlots.isEmpty()) {
            var server = server();
            MisakaNetworkRegistry.get(server).replaceRelocatedBindings(bindingSlots, state.bindings);
            var roster = MisakaSisterRoster.get(server);
            state.sisters.forEach((id, pos) -> roster.modify(id, sister -> sister.networkNodePos = pos));
        }
        state.parents.forEach((site, parent) -> {
            if (site.loadedEntity() instanceof WirelessUser user) user.setConnectedNodePosition(parent);
        });
    }
}
