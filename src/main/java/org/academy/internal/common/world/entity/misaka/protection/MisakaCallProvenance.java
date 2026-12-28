package org.academy.internal.common.world.entity.misaka.protection;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.server.misaka.MisakaLoadedSisterIndex;
import org.academy.internal.server.misaka.MisakaTrackingProtocol;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Exact loaded-class and descriptor checks; a merged method keeps its original owner. */
public final class MisakaCallProvenance {
    private static final StackWalker WALKER = StackWalker.getInstance(Set.of(
            StackWalker.Option.RETAIN_CLASS_REFERENCE, StackWalker.Option.SHOW_REFLECT_FRAMES));
    private static final Set<String> OWN_MIXINS = Set.of(
            "org.academy.mixin.common.MixinMisakaLifecycleEntity",
            "org.academy.mixin.common.MixinMisakaPersistentEntityManager",
            "org.academy.mixin.common.MixinMisakaPersistentEntityCallback",
            "org.academy.mixin.common.MixinMisakaTransientEntityCallback",
            "org.academy.mixin.common.MixinMisakaEntityLookup",
            "org.academy.mixin.common.MixinMisakaEntitySection",
            "org.academy.mixin.common.MixinMisakaEntityTickList",
            "org.academy.mixin.common.MixinMisakaClassInstanceMultiMap",
            "org.academy.mixin.common.MixinMisakaEntitySectionStorage",
            "org.academy.mixin.common.MixinMisakaServerLevelCallbacks",
            "org.academy.mixin.common.MixinMisakaServerPairing",
            "org.academy.mixin.common.MixinMisakaChunkMap",
            "org.academy.mixin.common.MixinMisakaTrackedEntity",
            "org.academy.mixin.common.MixinMisakaPlayerList",
            "org.academy.mixin.common.MixinMisakaLifecycleServer",
            "org.academy.mixin.common.MixinHealthDataItem",
            "org.academy.mixin.common.MixinMisakaMaximumAttribute",
            "org.academy.mixin.client.MixinMisakaClientLevel",
            "org.academy.mixin.client.MixinMisakaClientPacketListener");
    private static final Map<String, String> MIXIN_TARGETS = Map.ofEntries(
            Map.entry("MixinMisakaLifecycleEntity", "net.minecraft.world.entity.Entity"),
            Map.entry("MixinMisakaPersistentEntityManager", "net.minecraft.world.level.entity.PersistentEntitySectionManager"),
            Map.entry("MixinMisakaPersistentEntityCallback", "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback"),
            Map.entry("MixinMisakaTransientEntityCallback", "net.minecraft.world.level.entity.TransientEntitySectionManager$Callback"),
            Map.entry("MixinMisakaEntityLookup", "net.minecraft.world.level.entity.EntityLookup"),
            Map.entry("MixinMisakaEntitySection", "net.minecraft.world.level.entity.EntitySection"),
            Map.entry("MixinMisakaEntityTickList", "net.minecraft.world.level.entity.EntityTickList"),
            Map.entry("MixinMisakaClassInstanceMultiMap", "net.minecraft.util.ClassInstanceMultiMap"),
            Map.entry("MixinMisakaEntitySectionStorage", "net.minecraft.world.level.entity.EntitySectionStorage"),
            Map.entry("MixinMisakaServerLevelCallbacks", "net.minecraft.server.level.ServerLevel$EntityCallbacks"),
            Map.entry("MixinMisakaServerPairing", "net.minecraft.server.level.ServerEntity"),
            Map.entry("MixinMisakaChunkMap", "net.minecraft.server.level.ChunkMap"),
            Map.entry("MixinMisakaTrackedEntity", "net.minecraft.server.level.ChunkMap$TrackedEntity"),
            Map.entry("MixinMisakaPlayerList", "net.minecraft.server.players.PlayerList"),
            Map.entry("MixinMisakaLifecycleServer", "net.minecraft.server.MinecraftServer"),
            Map.entry("MixinHealthDataItem", "net.minecraft.network.syncher.SynchedEntityData$DataItem"),
            Map.entry("MixinMisakaMaximumAttribute", "net.minecraft.world.entity.ai.attributes.AttributeInstance"),
            Map.entry("MixinMisakaClientLevel", "net.minecraft.client.multiplayer.ClientLevel"),
            Map.entry("MixinMisakaClientPacketListener", "net.minecraft.client.multiplayer.ClientPacketListener"));
    private static final ClassValue<Map<String, Origin>> ORIGINS = new ClassValue<>() {
        @Override protected Map<String, Origin> computeValue(Class<?> type) {
            var result = new HashMap<String, Origin>();
            for (var method : type.getDeclaredMethods()) {
                var merged = method.getDeclaredAnnotation(MixinMerged.class);
                result.put(key(method), new Origin(merged == null ? null : merged.mixin(), method.isSynthetic()));
            }
            return Map.copyOf(result);
        }
    };
    private static final Map<Class<?>, Set<String>> ENGINE_METHODS = engineMethods();

    private MisakaCallProvenance() {
    }

    public static List<StackWalker.StackFrame> stack() {
        return WALKER.walk(frames -> frames.limit(96).toList());
    }

    /** Every intervening application frame must be an explicitly enumerated engine operation. */
    public static boolean trustedPath(List<StackWalker.StackFrame> frames, Class<?> anchor, String method) {
        for (var frame : frames) {
            if (infrastructure(frame)) continue;
            if (!engine(frame)) return false;
            if (frame.getDeclaringClass() == anchor && frame.getMethodName().equals(method)) return true;
        }
        return false;
    }

    public static boolean contains(List<StackWalker.StackFrame> frames, Class<?> owner, String method) {
        return frames.stream().anyMatch(frame -> frame.getDeclaringClass() == owner
                && frame.getMethodName().equals(method) && engine(frame));
    }

    public static boolean repairPath(List<StackWalker.StackFrame> frames) {
        for (var frame : frames) {
            if (frame.getDeclaringClass() == MisakaLifecycleGuard.class && frame.getMethodName().equals("repair")) return true;
            if (!infrastructure(frame) && !engine(frame)) return false;
        }
        return false;
    }

    public static boolean clientRepairPath(List<StackWalker.StackFrame> frames) {
        Class<?> authority;
        try {
            authority = Class.forName("org.academy.internal.client.misaka.MisakaClientLifecycleGuard", false,
                    MisakaCallProvenance.class.getClassLoader());
        } catch (ClassNotFoundException absent) {
            return false;
        }
        for (var frame : frames) {
            if (frame.getDeclaringClass() == authority && frame.getMethodName().equals("repair")) return true;
            if (frame.getDeclaringClass().getNestHost() == authority) continue;
            if (!infrastructure(frame) && !engine(frame)) return false;
        }
        return false;
    }

    public static boolean ownCaller(Class<?> expected, String method) {
        return WALKER.walk(frames -> frames.filter(frame -> frame.getDeclaringClass() != MisakaCallProvenance.class
                        && frame.getDeclaringClass() != MisakaLifecycleGuard.class)
                .findFirst().map(frame -> frame.getDeclaringClass() == expected
                        && frame.getMethodName().equals(method)).orElse(false));
    }

    private static boolean infrastructure(StackWalker.StackFrame frame) {
        var type = frame.getDeclaringClass();
        if (type == MisakaCallProvenance.class || type == MisakaLifecycleGuard.class
                || type.getNestHost() == MisakaGuardedCollections.class
                || type.getNestHost() == MisakaLifecycleGuard.class) return true;
        if (type == MisakaSisterEntity.class
                && Set.of("onAddedToLevel", "remove", "onSyncedDataUpdated").contains(frame.getMethodName())) return true;
        if (type == MisakaLoadedSisterIndex.class
                && (Set.of("remove", "scrubInstance").contains(frame.getMethodName())
                || frame.getMethodName().equals("clearRuntime") && frame.getDescriptor().equals("()V")
                || frame.getMethodName().startsWith("lambda$scrubInstance$")
                && frame.getDescriptor().equals("(Lorg/academy/internal/common/world/entity/misaka/MisakaSisterEntity;Ljava/util/Map$Entry;)Z")
                && vanillaSynthetic(frame))) return true;
        if (type == MisakaTrackingProtocol.class
                && Set.of("start", "stop").contains(frame.getMethodName())
                && frame.getDescriptor().equals("(Lnet/minecraft/server/level/ServerEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/protocol/Packet;)Lnet/minecraft/network/protocol/Packet;")) return true;
        if (type == MisakaClientVitalAccess.class && Set.of("isAuthenticEntityData", "isAuthenticAttributeUpdate", "isAuthenticSerial").contains(frame.getMethodName())) return true;
        if (type == MisakaVitalState.class && Set.of("writeHealthData", "beforeAttributeMutation", "trustedAttributeOperation", "clientSerialUpdated").contains(frame.getMethodName())) return true;
        var origin = ORIGINS.get(type).get(frame.getMethodName() + frame.getDescriptor());
        if (origin != null && origin.mixin != null) {
            if (!OWN_MIXINS.contains(origin.mixin)) return false;
            String expected = MIXIN_TARGETS.get(origin.mixin.substring(origin.mixin.lastIndexOf('.') + 1));
            if (expected == null) return false;
            try {
                return Class.forName(expected, false, MisakaCallProvenance.class.getClassLoader()) == type;
            } catch (ClassNotFoundException absent) {
                return false;
            }
        }
        // Streams invoke vanilla synthetic lambdas. Reflection and method handles are never authority.
        var name = type.getName();
        return type.getClassLoader() == null && (name.startsWith("java.util.")
                || name.startsWith("java.lang.Iterable"));
    }

    private static boolean engine(StackWalker.StackFrame frame) {
        var allowed = ENGINE_METHODS.get(frame.getDeclaringClass());
        if (allowed == null || !allowed.contains(frame.getMethodName() + frame.getDescriptor())) return false;
        var origin = ORIGINS.get(frame.getDeclaringClass()).get(frame.getMethodName() + frame.getDescriptor());
        return origin != null && origin.mixin == null;
    }

    private static boolean vanillaSynthetic(StackWalker.StackFrame frame) {
        Origin origin = ORIGINS.get(frame.getDeclaringClass()).get(frame.getMethodName() + frame.getDescriptor());
        return origin != null && origin.synthetic && origin.mixin == null;
    }

    private static String key(Method method) {
        return method.getName() + MethodType.methodType(method.getReturnType(), method.getParameterTypes()).descriptorString();
    }

    private static Map<Class<?>, Set<String>> engineMethods() {
        var result = new HashMap<Class<?>, Set<String>>();
        add(result, "net.minecraft.world.entity.Entity", Set.of("setRemoved", "remove", "onRemoval", "setLevelCallback",
                "removeAfterChangingDimensions", "teleportCrossDimension", "teleport", "setPosRaw", "setPos", "move", "onAddedToLevel"));
        add(result, "net.minecraft.world.entity.LivingEntity", Set.of("remove", "onRemoval"));
        add(result, "net.minecraft.world.entity.Mob", Set.of("removeAfterChangingDimensions"));
        add(result, "net.minecraft.world.level.entity.PersistentEntitySectionManager", Set.of("addEntity", "addNewEntity",
                "addEntityWithoutEvent", "addNewEntityWithoutEvent", "addEntityUuid",
                "addLegacyChunkEntities", "addWorldGenChunkEntities", "processPendingLoads", "startTracking", "stopTracking",
                "startTicking", "stopTicking", "updateChunkStatus", "unloadEntity", "processChunkUnload", "storeChunkSections",
                "processUnloads", "autoSave", "saveAll", "tick", "removeSectionIfEmpty"));
        add(result, "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback", Set.of("onMove", "updateStatus", "onRemove"));
        add(result, "net.minecraft.world.level.entity.TransientEntitySectionManager", Set.of("addEntity", "startTicking", "stopTicking", "removeSectionIfEmpty"));
        add(result, "net.minecraft.world.level.entity.TransientEntitySectionManager$Callback", Set.of("onMove", "onRemove"));
        add(result, "net.minecraft.world.level.entity.EntityLookup", Set.of("add", "remove"));
        add(result, "net.minecraft.world.level.entity.EntitySection", Set.of("add", "remove"));
        add(result, "net.minecraft.world.level.entity.EntitySectionStorage", Set.of("remove"));
        add(result, "net.minecraft.world.level.entity.EntityTickList", Set.of("add", "remove", "ensureActiveIsNotIterated"));
        add(result, "net.minecraft.util.ClassInstanceMultiMap", Set.of("add", "remove"));
        add(result, "net.minecraft.server.level.ServerLevel", Set.of("addEntity", "addFreshEntity", "addDuringTeleport"));
        add(result, "net.minecraft.server.level.ServerLevel$EntityCallbacks", Set.of("onTrackingStart", "onTrackingEnd", "onTickingStart", "onTickingEnd", "onSectionChange"));
        add(result, "net.minecraft.server.level.ServerChunkCache", Set.of("addEntity", "removeEntity"));
        add(result, "net.minecraft.server.level.ChunkMap", Set.of("addEntity", "removeEntity", "tick", "move", "updatePlayerStatus", "onFullChunkStatusChange"));
        add(result, "net.minecraft.server.level.ChunkMap$TrackedEntity", Set.of("removePlayer", "broadcastRemoved", "updatePlayer", "updatePlayers"));
        add(result, "net.minecraft.server.level.ServerEntity", Set.of("addPairing", "removePairing"));
        add(result, "net.minecraft.server.players.PlayerList", Set.of("remove"));
        add(result, "net.minecraft.server.MinecraftServer", Set.of("tickServer", "stopServer"));
        add(result, "net.minecraft.network.syncher.SynchedEntityData", Set.of("assignValues", "assignValue"));
        add(result, "net.minecraft.network.syncher.SynchedEntityData$DataItem", Set.of("setValue"));
        add(result, "it.unimi.dsi.fastutil.ints.IntArrayList", Set.of("forEach"));
        add(result, "it.unimi.dsi.fastutil.ints.IntIterable", Set.of("forEach"));
        add(result, "it.unimi.dsi.fastutil.ints.AbstractIntCollection", Set.of("forEach"));
        add(result, "net.minecraft.world.entity.ai.attributes.AttributeInstance", Set.of("setBaseValue", "removeModifiers",
                "removeModifier", "addTransientModifier", "addModifier"));
        addClient(result, "net.minecraft.client.multiplayer.ClientPacketListener", Set.of("handleAddEntity", "handleRemoveEntities",
                "handleSetEntityData", "handleUpdateAttributes", "handleForgetLevelChunk"));
        addClient(result, "net.minecraft.client.multiplayer.ClientLevel", Set.of("addEntity", "removeEntity", "onChunkUnloaded"));
        addClient(result, "net.minecraft.client.multiplayer.ClientLevel$EntityCallbacks", Set.of("onTrackingEnd", "onTickingEnd",
                "onDestroyed", "onTrackingStart", "onTickingStart", "onCreated"));
        return Map.copyOf(result);
    }

    private static void addClient(Map<Class<?>, Set<String>> result, String name, Set<String> methodNames) {
        if (FMLEnvironment.getDist() != Dist.CLIENT) return;
        add(result, name, methodNames);
    }

    private static void add(Map<Class<?>, Set<String>> result, String name, Set<String> methodNames) {
        try {
            var type = Class.forName(name, false, MisakaCallProvenance.class.getClassLoader());
            var methods = new HashSet<String>();
            for (var method : type.getDeclaredMethods()) {
                if (methodNames.contains(method.getName()) || method.isSynthetic()
                        && methodNames.stream().anyMatch(enclosing -> method.getName().startsWith("lambda$" + enclosing + "$"))
                        || methodNames.stream().anyMatch(enclosing -> method.getName().startsWith(enclosing + "$mixinextras$wrapped")
                        || method.isSynthetic() && method.getName().startsWith("mixinextras$bridge$" + enclosing + "$mixinextras$wrapped"))) {
                    methods.add(key(method));
                }
            }
            result.put(type, Set.copyOf(methods));
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException("Missing lifecycle class " + name, exception);
        }
    }

    private record Origin(String mixin, boolean synthetic) {
    }
}
