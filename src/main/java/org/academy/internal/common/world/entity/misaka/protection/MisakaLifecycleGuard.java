package org.academy.internal.common.world.entity.misaka.protection;

import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterRosterSync;
import org.academy.internal.server.misaka.MisakaLoadedSisterIndex;
import org.academy.internal.server.misaka.MisakaTrackingProtocol;
import org.academy.internal.server.terminal.ControlTerminal;
import org.academy.mixin.common.EntityStateAccessor;
import org.academy.mixin.common.MisakaEntityLifecycleAccess;
import org.academy.mixin.common.MisakaChunkMapAccess;
import org.academy.mixin.common.MisakaServerLevelStateAccess;
import org.academy.mixin.common.ServerLevelEntityManagerAccessor;
import org.jspecify.annotations.Nullable;

import java.lang.StackWalker.StackFrame;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * Lifecycle authority is independent of the entity's mutable removal flag and world indexes.
 * A permit is bound to one instance, world, generation and game thread, and every sink checks
 * the live call path again. A reason value alone never grants removal authority.
 */
public final class MisakaLifecycleGuard {
    public enum IndexOperation { LOOKUP, SECTION, TICK, TRACKING, CALLBACK }
    private enum Phase { PRESENT, UNLOADED, TRANSFERRING, RETIRED }

    public interface ClientPolicy {
        boolean allowRemoval(Entity entity, Entity.RemovalReason reason);
        boolean allowIndexMutation(Entity entity, IndexOperation operation);
        boolean isRemoved(Entity entity, boolean vanilla);
        Entity.@Nullable RemovalReason removalReason(Entity entity, Entity.@Nullable RemovalReason vanilla);
        void onAdded(Entity entity);
    }

    private static final Map<Entity, Entry> ENTRIES = new IdentityHashMap<>();
    private static final MisakaWeakIdentityMap<Entity, Entity.RemovalReason> REMOVED = new MisakaWeakIdentityMap<>();
    private static final Map<MinecraftServer, Map<UUID, Reservation>> OFFLINE = new WeakHashMap<>();
    private static final ThreadLocal<Entry> REPAIR = new ThreadLocal<>();
    private static final ThreadLocal<MisakaSisterEntity> TERMINAL_RETIREMENT = new ThreadLocal<>();
    private static final ThreadLocal<Logout> LOGOUT = new ThreadLocal<>();
    private static volatile @Nullable ClientPolicy clientPolicy;
    private static long nextGeneration;
    private static final Set<String> SMOKE_DECISIONS = new HashSet<>();

    private MisakaLifecycleGuard() {
    }

    public static void installClientPolicy(ClientPolicy policy) {
        try {
            var owner = Class.forName("org.academy.internal.client.misaka.MisakaClientLifecycleGuard", false,
                    MisakaLifecycleGuard.class.getClassLoader());
            var caller = MisakaCallProvenance.stack().stream()
                    .filter(frame -> frame.getDeclaringClass() != MisakaCallProvenance.class
                            && frame.getDeclaringClass() != MisakaLifecycleGuard.class)
                    .findFirst().orElseThrow();
            if (caller.getDeclaringClass() != owner || policy.getClass().getNestHost() != owner) {
                throw new SecurityException("Untrusted client lifecycle policy");
            }
            clientPolicy = policy;
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static boolean allowRemoval(Entity entity, Entity.RemovalReason reason) {
        if (!(entity instanceof MisakaSisterEntity)) return true;
        if (EntityExecutionService.isTerminal(entity)) return true;
        if (entity.level().isClientSide()) {
            var policy = clientPolicy;
            return policy != null && policy.allowRemoval(entity, reason);
        }
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
        var frames = MisakaCallProvenance.stack();
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            if (entry == null || entry.world != level || entry.phase == Phase.RETIRED) return false;
            if (!validRemovalPath(entity, reason, frames)) {
                if (reason == Entity.RemovalReason.CHANGED_DIMENSION) smokeDecision(entity, "transfer-removal", false,
                        "target=" + entry.transferTarget + ",phase=" + entry.phase + ",frames=" + frames.stream().limit(18).toList());
                return false;
            }
            // Only the actual flag-writing method commits the transition. Earlier remove() gates are pure.
            if (MisakaCallProvenance.contains(frames, Entity.class, "setRemoved")) {
                // A raw-field write must not divert an otherwise genuine unload into a null or
                // foreign callback, nor make vanilla apply a forged destruction reason.
                ((MisakaEntityLifecycleAccess) entity).academy$setLifecycleCallback(entry.callback);
                ((EntityStateAccessor) entity).academy$setRemovalReason(null);
                entry.phase = reason == Entity.RemovalReason.CHANGED_DIMENSION ? Phase.TRANSFERRING : Phase.UNLOADED;
                entry.removal = reason;
                entry.removalThread = Thread.currentThread();
            }
            return true;
        }
    }

    public static boolean isRemoved(Entity entity, boolean vanilla) {
        if (!(entity instanceof MisakaSisterEntity)) return vanilla;
        if (EntityExecutionService.isTerminal(entity)) return vanilla;
        if (entity.level().isClientSide()) {
            var policy = clientPolicy;
            return policy != null && policy.isRemoved(entity, vanilla);
        }
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            return entry != null ? entry.phase != Phase.PRESENT : REMOVED.containsKey(entity);
        }
    }

    public static Entity.@Nullable RemovalReason removalReason(Entity entity, Entity.@Nullable RemovalReason vanilla) {
        if (!(entity instanceof MisakaSisterEntity)) return vanilla;
        if (EntityExecutionService.isTerminal(entity)) return vanilla;
        if (entity.level().isClientSide()) {
            var policy = clientPolicy;
            return policy == null ? null : policy.removalReason(entity, vanilla);
        }
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            return entry == null ? REMOVED.get(entity) : entry.phase == Phase.PRESENT ? null : entry.removal;
        }
    }

    public static boolean isAlive(Entity entity, boolean vanilla) {
        if (EntityExecutionService.isTerminal(entity)) return false;
        return entity instanceof MisakaSisterEntity ? !isRemoved(entity, false) : vanilla;
    }

    public static boolean isPresent(MisakaSisterEntity entity) {
        if (EntityExecutionService.isTerminal(entity)) return false;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            return entry != null && entry.phase == Phase.PRESENT && entry.world == entity.level();
        }
    }

    public static boolean allowAdmission(Object owner, EntityAccess candidate) {
        if (!(candidate instanceof MisakaSisterEntity sister)) return true;
        if (!(sister.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager() != owner
                || !MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack(), PersistentEntitySectionManager.class, "addEntityWithoutEvent")) return false;
        if (isRepairing(sister)) return true;
        if (manager(level).academy$getKnownUuids().contains(sister.getUUID())) return false;
        MisakaSisterRosterSync.ensureRegistered(sister);
        var record = sister.rosterRecord().orElse(null);
        if (record == null || record.serial <= 0 || !record.misakaUuid.equals(sister.getMisakaUuid())) return false;
        synchronized (ENTRIES) {
            for (var entry : ENTRIES.values()) {
                if (entry.entity == sister || entry.world.getServer() != level.getServer()) continue;
                if (record.misakaUuid.equals(entry.entity.getMisakaUuid()) || record.serial == entry.entity.getSerial()
                        || entry.entityUuid.equals(sister.getUUID())) {
                    if (entry.phase != Phase.TRANSFERRING || entry.transferTarget != level
                            || !entry.entityUuid.equals(sister.getUUID())
                            || !MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack(), Entity.class, "teleportCrossDimension")) return false;
                }
            }
            for (var reservation : OFFLINE.getOrDefault(level.getServer(), Map.of()).entrySet()) {
                if ((record.misakaUuid.equals(reservation.getValue().rosterUuid) || record.serial == reservation.getValue().serial)
                        && !reservation.getKey().equals(sister.getUUID())) return false;
            }
        }
        return true;
    }

    public static void onAdded(Entity entity) {
        if (!(entity instanceof MisakaSisterEntity sister)) return;
        if (entity.level().isClientSide()) {
            var policy = clientPolicy;
            if (policy != null) policy.onAdded(entity);
            return;
        }
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var frames = MisakaCallProvenance.stack();
        if (!registrationPath(frames)) return;
        // A chunk may already contain its saved entities while still hidden. Admission is
        // proved by the manager's UUID reservation, actual section and callback, not only by
        // the visible lookup (which correctly excludes such chunks).
        var registered = ((MisakaEntityLifecycleAccess) entity).academy$getLifecycleCallback();
        if (!(registered instanceof MisakaSectionCallbackState state)
                || state.academy$currentSectionKey() != SectionPos.asLong(entity.blockPosition())
                || !manager(level).academy$getKnownUuids().contains(entity.getUUID())
                || state.academy$currentSection().getEntities().noneMatch(present -> present == entity)) return;
        if (state.academy$currentSection().getStatus().isAccessible()
                && (level.getEntity(entity.getUUID()) != entity || level.getEntity(entity.getId()) != entity)) return;
        synchronized (ENTRIES) {
            var current = ENTRIES.get(entity);
            if (current != null && current.phase == Phase.PRESENT) {
                return;
            }
            for (var previous : List.copyOf(ENTRIES.values())) {
                if (previous.entity != entity && previous.entityUuid.equals(entity.getUUID())
                        && previous.world.getServer() == level.getServer()) {
                    if (previous.phase != Phase.TRANSFERRING || previous.transferTarget != level
                            || !MisakaCallProvenance.trustedPath(frames, Entity.class, "teleportCrossDimension")) return;
                    previous.phase = Phase.RETIRED;
                    REMOVED.put(previous.entity, Entity.RemovalReason.CHANGED_DIMENSION);
                    ENTRIES.remove(previous.entity);
                }
            }
            OFFLINE.computeIfAbsent(level.getServer(), ignored -> new HashMap<>()).remove(entity.getUUID());
            REMOVED.remove(entity);
            ENTRIES.put(entity, new Entry(sister, level, ++nextGeneration));
        }
    }

    public static void onRemoval(Entity entity, Entity.RemovalReason reason) {
        if (!(entity instanceof MisakaSisterEntity sister) || entity.level().isClientSide()) return;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            if (entry == null || entry.removal != reason || entry.removalThread != Thread.currentThread()
                    || !validRemovalPath(entity, reason, MisakaCallProvenance.stack())) return;
            MisakaLoadedSisterIndex.remove(sister);
            entry.removalThread = null;
            if (entry.phase == Phase.UNLOADED) {
                entry.rosterUuid = sister.getMisakaUuid();
                entry.serial = sister.getSerial();
                REMOVED.put(entity, reason);
                OFFLINE.computeIfAbsent(entry.world.getServer(), ignored -> new HashMap<>())
                        .put(entry.entityUuid, new Reservation(entry.rosterUuid, entry.serial, entry.generation));
                ENTRIES.remove(entity);
            }
        }
    }

    public static boolean allowLevelCallback(Entity entity, EntityInLevelCallback callback) {
        if (!(entity instanceof MisakaSisterEntity)) return true;
        if (callback == ((MisakaEntityLifecycleAccess) entity).academy$getLifecycleCallback()) return true;
        if (allowIndexMutation(entity, IndexOperation.CALLBACK)) return true;
        if (callback != EntityInLevelCallback.NULL && entity.level() instanceof ServerLevel level
                && level.getServer().isSameThread()) {
            var frames = MisakaCallProvenance.stack();
            return MisakaCallProvenance.trustedPath(frames, PersistentEntitySectionManager.class, "addEntityWithoutEvent")
                    && manager(level).academy$getKnownUuids().contains(entity.getUUID());
        }
        return false;
    }

    public static boolean allowIndexMutation(Object value, IndexOperation operation) {
        if (!(value instanceof MisakaSisterEntity sister)) return true;
        if (EntityExecutionService.isTerminal(sister)) return true;
        // The passive tick-list buffer is a snapshot, not live membership. It must be clearable
        // even after an old instance has completed an authorized unload and left the ledger.
        if (operation == IndexOperation.TICK && tickListCopy(MisakaCallProvenance.stack())) return true;
        if (sister.level().isClientSide()) {
            var policy = clientPolicy;
            return policy != null && policy.allowIndexMutation(sister, operation);
        }
        if (!(sister.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
        var frames = MisakaCallProvenance.stack();
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(sister);
            if (entry == null) return false;
            if (REPAIR.get() == entry && repairPath(frames)) return true;
            if (entry.world != level || entry.phase == Phase.RETIRED) return false;
            if (entry.removalThread == Thread.currentThread() && entry.removal != null
                    && validRemovalPath(sister, entry.removal, frames)) return true;
            if (operation == IndexOperation.SECTION && movingSection(sister, frames)) return true;
            return (operation == IndexOperation.TICK || operation == IndexOperation.TRACKING
                    || operation == IndexOperation.LOOKUP) && changingVisibility(sister, operation, frames);
        }
    }

    public static boolean mayStopTracking(Entity entity, ServerPlayer player) {
        var tracker = tracked(entity);
        return tracker != null && mayStopTracking(tracker.academy$serverEntity(), entity, player);
    }

    public static boolean mayStopTracking(ServerEntity sender, Entity entity, ServerPlayer player) {
        if (!(entity instanceof MisakaSisterEntity)) return true;
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
        var tracker = tracked(entity);
        if (tracker == null || tracker.academy$serverEntity() != sender || tracker.academy$trackedEntity() != entity) return false;
        if (allowIndexMutation(entity, IndexOperation.TRACKING)) return true;
        var frames = MisakaCallProvenance.stack();
        var trackedEntity = engineClass("net.minecraft.server.level.ChunkMap$TrackedEntity");
        // This is a per-player pairing removal, not removal from the world's global entity index.
        if (!MisakaCallProvenance.trustedPath(frames, trackedEntity, "updatePlayer")
                && !MisakaCallProvenance.trustedPath(frames, ChunkMap.class, "updatePlayerStatus")) return false;
        return !tracker.academy$seenBy().contains(player.connection) && !visibleTo(tracker, entity, player, level);
    }

    public static boolean mayStartTracking(ServerEntity sender, Entity entity, ServerPlayer player) {
        if (!(entity instanceof MisakaSisterEntity sister)) return true;
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
        var raw = ((MisakaChunkMapAccess) level.getChunkSource().chunkMap).academy$getTrackedEntities().get(entity.getId());
        if (!(raw instanceof MisakaTrackedEntityState tracker) || tracker.academy$serverEntity() != sender
                || tracker.academy$trackedEntity() != entity || !tracker.academy$seenBy().contains(player.connection)
                || !visibleTo(tracker, entity, player, level)) {
            smokeDecision(entity, "start-identity", false, String.valueOf(raw));
            return false;
        }
        var frames = MisakaCallProvenance.stack();
        if (!MisakaCallProvenance.trustedPath(frames, raw.getClass(), "updatePlayer")) {
            smokeDecision(entity, "start-path", false, frames.stream().limit(18).toList().toString());
            return false;
        }
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            if (entry == null) {
                if (level.getEntity(entity.getUUID()) != entity) return false;
                entry = new Entry(sister, level, ++nextGeneration);
                ENTRIES.put(entity, entry);
            }
            entry.tracker = tracker;
        }
        smokeDecision(entity, "start", true, "registered native sender");
        return true;
    }

    public static boolean mayChangePairing(Entity entity, ServerEntity sender, ServerPlayerConnection connection, boolean adding) {
        if (!(entity instanceof MisakaSisterEntity)) return true;
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
        var tracker = tracked(entity);
        if (tracker == null || tracker.academy$serverEntity() != sender || tracker.academy$trackedEntity() != entity) {
            smokeDecision(entity, "pairing-identity", false, String.valueOf(tracker));
            return false;
        }
        var frames = MisakaCallProvenance.stack();
        var player = connection.getPlayer();
        if (player.connection != connection) return false;
        if (adding) {
            boolean path = MisakaCallProvenance.trustedPath(frames, tracker.getClass(), "updatePlayer");
            boolean visible = visibleTo(tracker, entity, player, level);
            smokeDecision(entity, "pairing-add", path && visible, "path=" + path + ",visible=" + visible
                    + ",frames=" + frames.stream().limit(18).toList());
            return path && visible;
        }
        return MisakaCallProvenance.trustedPath(frames, tracker.getClass(), "removePlayer")
                && (!visibleTo(tracker, entity, player, level) || allowIndexMutation(entity, IndexOperation.TRACKING));
    }

    public static Predicate<ServerPlayerConnection> pairingChanges(Entity entity, ServerEntity sender, boolean adding) {
        return connection -> mayChangePairing(entity, sender, connection, adding);
    }

    private static void smokeDecision(Entity entity, String stage, boolean allowed, String detail) {
        if (Boolean.getBoolean("academy.misakaProtectionSmoke") && SMOKE_DECISIONS.add(stage + ":" + entity.getId() + ":" + allowed)) {
            AcademyCraft.LOGGER.info("MISAKA_LIFECYCLE_SMOKE stage={} id={} allowed={} {}", stage, entity.getId(), allowed, detail);
        }
    }

    public static void enterLogout(ServerPlayer player, List<Entity> savedPassengers) {
        if (!player.level().getServer().isSameThread()
                || !MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack(), PlayerList.class, "remove")) return;
        var passengers = Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>());
        savedPassengers.stream().filter(entity -> entity.level() == player.level()).forEach(passengers::add);
        LOGOUT.set(new Logout(player, passengers));
    }

    public static void endLogout(ServerPlayer player) {
        var logout = LOGOUT.get();
        if (logout != null && logout.player == player
                && MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack(), PlayerList.class, "remove")) LOGOUT.remove();
    }

    /** Presence reservations survive legitimate unload and transfer, preventing duplicate materialization. */
    public static boolean reserves(MinecraftServer server, UUID misakaUuid, int serial) {
        synchronized (ENTRIES) {
            return OFFLINE.getOrDefault(server, Map.of()).values().stream().anyMatch(reservation -> misakaUuid.equals(reservation.rosterUuid)
                    || serial > 0 && serial == reservation.serial)
                    || ENTRIES.values().stream().anyMatch(entry -> entry.world.getServer() == server
                    && entry.phase != Phase.RETIRED && (misakaUuid.equals(entry.rosterUuid)
                    || serial > 0 && serial == entry.serial));
        }
    }

    public static @Nullable MisakaSisterEntity findPresent(MinecraftServer server, UUID misakaUuid, int serial) {
        synchronized (ENTRIES) {
            for (var entry : ENTRIES.values()) {
                if (entry.world.getServer() == server && entry.phase == Phase.PRESENT
                        && (misakaUuid.equals(entry.entity.getMisakaUuid()) || serial > 0 && entry.entity.getSerial() == serial)) {
                    return entry.entity;
                }
            }
        }
        return null;
    }

    public static @Nullable MisakaSisterEntity findPresent(@Nullable UUID misakaUuid, int serial) {
        synchronized (ENTRIES) {
            for (var entry : ENTRIES.values()) {
                if (entry.phase == Phase.PRESENT && (misakaUuid != null && misakaUuid.equals(entry.entity.getMisakaUuid())
                        || serial > 0 && entry.entity.getSerial() == serial)) return entry.entity;
            }
        }
        return null;
    }

    public static List<MisakaSisterEntity> presentEntities() {
        synchronized (ENTRIES) {
            return ENTRIES.values().stream().filter(entry -> entry.phase == Phase.PRESENT).map(entry -> entry.entity).toList();
        }
    }

    public static boolean canRemoveRosterIndex(MisakaSisterEntity sister) {
        if (TERMINAL_RETIREMENT.get() == sister) return true;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(sister);
            return entry != null && entry.phase != Phase.PRESENT && entry.phase != Phase.RETIRED
                    && entry.removalThread == Thread.currentThread()
                    && validRemovalPath(sister, entry.removal, MisakaCallProvenance.stack());
        }
    }

    public static void retireAfterTerminalRemoval(ServerPlayer actor, MisakaSisterEntity sister) {
        if (!(sister.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !ControlTerminal.authorizesRemoval(actor, sister) || !EntityExecutionService.isTerminal(sister)
                || !sister.isRemoved()) return;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(sister);
            TERMINAL_RETIREMENT.set(sister);
            try {
                MisakaLoadedSisterIndex.remove(sister);
            } finally {
                TERMINAL_RETIREMENT.remove();
            }
            if (entry != null) {
                entry.phase = Phase.RETIRED;
                ENTRIES.remove(sister);
            }
            REMOVED.put(sister, Entity.RemovalReason.KILLED);
        }
    }

    public static boolean canWriteRosterIndex(MisakaSisterEntity sister) {
        if (canRemoveRosterIndex(sister)) return true;
        if (canClearRosterIndex()) return true;
        for (var frame : MisakaCallProvenance.stack()) {
            var owner = frame.getDeclaringClass();
            if (owner == MisakaLifecycleGuard.class && frame.getMethodName().equals("repair")) {
                return REPAIR.get() != null && REPAIR.get().entity == sister;
            }
            if (owner == MisakaLifecycleGuard.class || owner == MisakaCallProvenance.class
                    || owner.getNestHost() == MisakaGuardedCollections.class || owner == MisakaLoadedSisterIndex.class
                    || owner.getClassLoader() == null && owner.getName().startsWith("java.util.")) continue;
            if (owner == MisakaSisterRosterSync.class
                    && (frame.getMethodName().equals("bindToRecord") || frame.getMethodName().equals("ensureRegistered"))) return true;
            if (owner == MisakaSisterEntity.class && frame.getMethodName().equals("onAddedToLevel")) {
                return registrationPath(MisakaCallProvenance.stack());
            }
            return false;
        }
        return false;
    }

    public static boolean canClearRosterIndex() {
        return MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack(), MinecraftServer.class, "stopServer");
    }

    public static boolean allowUuidRemoval(UUID uuid) {
        synchronized (ENTRIES) {
            for (var entry : ENTRIES.values()) {
                if (entry.entityUuid.equals(uuid) && !allowIndexMutation(entry.entity, IndexOperation.CALLBACK)) return false;
            }
        }
        return true;
    }

    public static boolean isRepairing(MisakaSisterEntity sister) {
        var entry = REPAIR.get();
        return entry != null && entry.entity == sister && entry.world == sister.level()
                && entry.world.getServer().isSameThread() && repairPath(MisakaCallProvenance.stack());
    }

    public static void beginTransfer(Entity source, ServerLevel destination) {
        if (!(source instanceof MisakaSisterEntity) || !(source.level() instanceof ServerLevel level)
                || level == destination || !level.getServer().isSameThread()) return;
        var frames = MisakaCallProvenance.stack();
        boolean path = MisakaCallProvenance.trustedPath(frames, Entity.class, "teleport");
        smokeDecision(source, "transfer-begin", path, frames.stream().limit(18).toList().toString());
        if (!path) return;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(source);
            if (entry != null && entry.phase == Phase.PRESENT) {
                entry.transferTarget = destination;
                entry.transferEquipment.clear();
                for (var slot : EquipmentSlot.VALUES) entry.transferEquipment.put(slot, entry.entity.getItemBySlot(slot).copy());
            }
        }
    }

    public static @Nullable Entity finishTransfer(Entity source, @Nullable Entity result) {
        if (!(source instanceof MisakaSisterEntity) || !(source.level() instanceof ServerLevel)) return result;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(source);
            if (entry == null) return result;
            var frames = MisakaCallProvenance.stack();
            boolean path = MisakaCallProvenance.trustedPath(frames, Entity.class, "teleport");
            smokeDecision(source, "transfer-finish", path, "phase=" + entry.phase + ",result=" + result
                    + ",frames=" + frames.stream().limit(18).toList());
            if (!path) return result;
            if (entry.phase != Phase.TRANSFERRING) {
                if (entry.transferTarget != null) restoreEquipment(entry);
                entry.transferTarget = null;
                return result != null && result.level() instanceof ServerLevel destination
                        && destination.getEntity(result.getUUID()) == result ? result : source;
            }
            if (result == null && entry.transferTarget != null) {
                var candidate = entry.transferTarget.getEntity(entry.entityUuid);
                var replacement = candidate == null ? null : ENTRIES.get(candidate);
                if (replacement != null && replacement != entry && replacement.phase == Phase.PRESENT) result = candidate;
            }
            if (result != null && result.level() instanceof ServerLevel target
                    && target.getEntity(result.getUUID()) == result) {
                entry.phase = Phase.RETIRED;
                REMOVED.put(source, Entity.RemovalReason.CHANGED_DIMENSION);
                ENTRIES.remove(source);
                return result;
            }
            entry.phase = Phase.PRESENT;
            entry.removal = null;
            entry.removalThread = null;
            entry.transferTarget = null;
            restoreEquipment(entry);
            repair(entry);
            AcademyCraft.LOGGER.warn("Restored Misaka #{} after destination rejected dimension transfer", entry.serial);
            return source;
        }
    }

    public static void tickServer(MinecraftServer server) {
        if (!server.isSameThread()
                || !MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack(), MinecraftServer.class, "tickServer")) return;
        synchronized (ENTRIES) {
            for (var entry : List.copyOf(ENTRIES.values())) {
                if (entry.world.getServer() != server) continue;
                if (EntityExecutionService.isTerminal(entry.entity)) {
                    REMOVED.put(entry.entity, Entity.RemovalReason.KILLED);
                    entry.phase = Phase.RETIRED;
                    ENTRIES.remove(entry.entity);
                    continue;
                }
                // A synchronous transfer that escaped exceptionally cannot remain permanently reserved.
                if (entry.phase == Phase.TRANSFERRING) {
                    var destinationEntity = entry.transferTarget == null ? null : entry.transferTarget.getEntity(entry.entityUuid);
                    var destinationEntry = destinationEntity == null ? null : ENTRIES.get(destinationEntity);
                    if (destinationEntry != null && destinationEntry != entry && destinationEntry.phase == Phase.PRESENT) {
                        REMOVED.put(entry.entity, Entity.RemovalReason.CHANGED_DIMENSION);
                        ENTRIES.remove(entry.entity);
                        continue;
                    }
                    entry.phase = Phase.PRESENT;
                    entry.removal = null;
                    entry.removalThread = null;
                    entry.transferTarget = null;
                    restoreEquipment(entry);
                }
                if (entry.phase != Phase.PRESENT) continue;
                repair(entry);
            }
        }
    }

    public static void serverStopped(MinecraftServer server) {
        if (!canClearRosterIndex()) return;
        MisakaTrackingProtocol.clearServer(server);
        synchronized (ENTRIES) {
            MisakaLoadedSisterIndex.clearRuntime();
            ENTRIES.values().removeIf(entry -> entry.world.getServer() == server);
            OFFLINE.remove(server);
            REMOVED.removeIf(entity -> entity.level() instanceof ServerLevel level && level.getServer() == server);
        }
        REPAIR.remove();
        LOGOUT.remove();
    }

    private static void repair(Entry entry) {
        REPAIR.set(entry);
        try {
            var sister = entry.entity;
            ((EntityStateAccessor) sister).academy$setRemovalReason(null);
            MisakaVitalState.maintain(sister);
            manager(entry.world).academy$repairMisaka(sister);
            var callback = ((MisakaEntityLifecycleAccess) sister).academy$getLifecycleCallback();
            if (callback instanceof MisakaSectionCallbackState state) {
                var status = state.academy$currentSection().getStatus();
                var tickList = ((MisakaServerLevelStateAccess) entry.world).academy$getLifecycleTickList();
                if (status.isTicking() && !tickList.contains(sister)) tickList.add(sister);
                else if (!status.isTicking() && tickList.contains(sister)) tickList.remove(sister);
                var trackers = ((MisakaChunkMapAccess) entry.world.getChunkSource().chunkMap).academy$getTrackedEntities();
                if (status.isAccessible() && !trackers.containsKey(sister.getId())) {
                    entry.world.getChunkSource().addEntity(sister);
                } else if (!status.isAccessible() && trackers.containsKey(sister.getId())) {
                    entry.world.getChunkSource().removeEntity(sister);
                }
                var tracked = trackers.get(sister.getId());
                if (tracked instanceof MisakaTrackedEntityState tracker && tracker.academy$trackedEntity() == sister) entry.tracker = tracker;
                if (status.isAccessible() && !sister.isAddedToLevel()) sister.onAddedToLevel();
            }
            entry.callback = ((MisakaEntityLifecycleAccess) sister).academy$getLifecycleCallback();
            entry.rosterUuid = sister.getMisakaUuid();
            entry.serial = sister.getSerial();
            MisakaLoadedSisterIndex.put(sister);
        } finally {
            REPAIR.remove();
        }
    }

    private static void restoreEquipment(Entry entry) {
        entry.transferEquipment.forEach((slot, stack) -> entry.entity.setItemSlot(slot, stack.copy()));
        entry.transferEquipment.clear();
    }

    private static boolean repairPath(List<StackFrame> frames) {
        return MisakaCallProvenance.repairPath(frames);
    }

    private static boolean validRemovalPath(Entity entity, Entity.@Nullable RemovalReason reason, List<StackFrame> frames) {
        if (!(entity.level() instanceof ServerLevel level) || reason == null) return false;
        return switch (reason) {
            case UNLOADED_TO_CHUNK -> MisakaCallProvenance.trustedPath(frames, PersistentEntitySectionManager.class, "processChunkUnload")
                    && MisakaCallProvenance.contains(frames, PersistentEntitySectionManager.class, "unloadEntity")
                    && manager(level).academy$getChunkVisibility().get(entity.chunkPosition().pack()) == Visibility.HIDDEN
                    && actualVisibility(level, entity) == Visibility.HIDDEN;
            case CHANGED_DIMENSION -> MisakaCallProvenance.trustedPath(frames, Entity.class, "teleportCrossDimension")
                    && (MisakaCallProvenance.contains(frames, Entity.class, "removeAfterChangingDimensions")
                    || MisakaCallProvenance.contains(frames, Mob.class, "removeAfterChangingDimensions"))
                    && ENTRIES.get(entity) != null && ENTRIES.get(entity).transferTarget != null;
            case UNLOADED_WITH_PLAYER -> MisakaCallProvenance.trustedPath(frames, PlayerList.class, "remove")
                    && LOGOUT.get() != null && LOGOUT.get().player.level() == level && LOGOUT.get().passengers.contains(entity);
            default -> false;
        };
    }

    private static boolean movingSection(Entity entity, List<StackFrame> frames) {
        var callback = ((MisakaEntityLifecycleAccess) entity).academy$getLifecycleCallback();
        var entry = ENTRIES.get(entity);
        return entry != null && callback == entry.callback && callback instanceof MisakaSectionCallbackState state
                && state.academy$currentSectionKey() != SectionPos.asLong(entity.blockPosition())
                && MisakaCallProvenance.trustedPath(frames, callback.getClass(), "onMove");
    }

    private static boolean changingVisibility(Entity entity, IndexOperation operation, List<StackFrame> frames) {
        var callback = ((MisakaEntityLifecycleAccess) entity).academy$getLifecycleCallback();
        var entry = ENTRIES.get(entity);
        if (entry == null || callback != entry.callback || !(callback instanceof MisakaSectionCallbackState state)) return false;
        var status = state.academy$currentSection().getStatus();
        boolean shouldStop = operation == IndexOperation.TICK ? !status.isTicking() : !status.isAccessible();
        return shouldStop && (MisakaCallProvenance.trustedPath(frames, ChunkMap.class, "onFullChunkStatusChange")
                || MisakaCallProvenance.trustedPath(frames, callback.getClass(), "updateStatus"));
    }

    private static boolean tickListCopy(List<StackFrame> frames) {
        return MisakaCallProvenance.trustedPath(frames, EntityTickList.class, "ensureActiveIsNotIterated");
    }

    private static Visibility actualVisibility(ServerLevel level, Entity entity) {
        var holder = level.getChunkSource().chunkMap.getUpdatingChunkIfPresent(entity.chunkPosition().pack());
        return holder == null ? Visibility.HIDDEN : Visibility.fromFullChunkStatus(holder.getFullStatus());
    }

    private static MisakaPersistentEntityManagerAccess manager(ServerLevel level) {
        return (MisakaPersistentEntityManagerAccess) ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager();
    }

    private static Class<?> engineClass(String name) {
        try {
            return Class.forName(name, false, MisakaLifecycleGuard.class.getClassLoader());
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static boolean registrationPath(List<StackFrame> frames) {
        return MisakaCallProvenance.trustedPath(frames, ServerLevel.class, "addEntity")
                || MisakaCallProvenance.trustedPath(frames, PersistentEntitySectionManager.class, "processPendingLoads")
                || MisakaCallProvenance.trustedPath(frames, PersistentEntitySectionManager.class, "addLegacyChunkEntities")
                || MisakaCallProvenance.trustedPath(frames, PersistentEntitySectionManager.class, "addWorldGenChunkEntities");
    }

    private static @Nullable MisakaTrackedEntityState tracked(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level)) return null;
        var raw = ((MisakaChunkMapAccess) level.getChunkSource().chunkMap).academy$getTrackedEntities().get(entity.getId());
        if (raw instanceof MisakaTrackedEntityState state && state.academy$trackedEntity() == entity) return state;
        synchronized (ENTRIES) {
            var entry = ENTRIES.get(entity);
            return entry == null ? null : entry.tracker;
        }
    }

    private static boolean visibleTo(MisakaTrackedEntityState tracker, Entity entity, ServerPlayer player, ServerLevel level) {
        var chunkMap = (MisakaChunkMapAccess) level.getChunkSource().chunkMap;
        double range = Math.min(tracker.academy$effectiveRange(), chunkMap.academy$getPlayerViewDistance(player) * 16);
        return player.level() == level && !player.hasDisconnected() && !player.isRemoved() && entity.broadcastToPlayer(player)
                && chunkMap.academy$isChunkTracked(player, entity.chunkPosition().x(), entity.chunkPosition().z())
                && entity.position().subtract(player.position()).horizontalDistanceSqr() <= range * range;
    }

    private record Reservation(@Nullable UUID rosterUuid, int serial, long generation) {
    }

    private record Logout(ServerPlayer player, Set<Entity> passengers) {
    }

    private static final class Entry {
        private final MisakaSisterEntity entity;
        private final UUID entityUuid;
        private final ServerLevel world;
        private final long generation;
        private Phase phase = Phase.PRESENT;
        private Entity.@Nullable RemovalReason removal;
        private @Nullable Thread removalThread;
        private @Nullable ServerLevel transferTarget;
        private @Nullable MisakaTrackedEntityState tracker;
        private final Map<EquipmentSlot, ItemStack> transferEquipment = new EnumMap<>(EquipmentSlot.class);
        private EntityInLevelCallback callback;
        private @Nullable UUID rosterUuid;
        private int serial;

        private Entry(MisakaSisterEntity entity, ServerLevel world, long generation) {
            this.entity = entity;
            this.entityUuid = entity.getUUID();
            this.world = world;
            this.generation = generation;
            this.callback = ((MisakaEntityLifecycleAccess) entity).academy$getLifecycleCallback();
            var tracked = ((MisakaChunkMapAccess) world.getChunkSource().chunkMap).academy$getTrackedEntities().get(entity.getId());
            if (tracked instanceof MisakaTrackedEntityState state && state.academy$trackedEntity() == entity) this.tracker = state;
            this.rosterUuid = entity.getMisakaUuid();
            this.serial = entity.getSerial();
        }
    }
}
