package org.academy.internal.client.misaka;

import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.MessageToMessageDecoder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.SectionPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketBundlePacker;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import org.academy.AcademyCraft;
import org.academy.internal.common.network.misaka.MisakaTrackingPacket;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaTrackingLedger;
import org.academy.internal.common.world.entity.misaka.protection.*;
import org.jspecify.annotations.Nullable;
import org.misaka.api.client.network.ClientReceiveContext;
import org.misaka.api.common.network.packet.Clientbound;
import org.misaka.api.common.network.packet.S2CPacket;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;
import java.lang.invoke.MethodType;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class MisakaClientLifecycleGuard {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final String INGRESS_MIXIN = "org.academy.mixin.client.MixinMisakaPacketBundleIngress";
    private static final boolean TRACE_ENABLED = Boolean.getBoolean("academy.misakaProtectionSmoke");
    private static final AtomicInteger TRACE_COUNT = new AtomicInteger();
    private static final ClassValue<Map<String, String>> MERGED_ORIGINS = new ClassValue<>() {
        @Override
        protected Map<String, String> computeValue(Class<?> type) {
            Map<String, String> result = new HashMap<>();
            for (var method : type.getDeclaredMethods()) {
                MixinMerged annotation = method.getDeclaredAnnotation(MixinMerged.class);
                if (annotation != null) result.put(method.getName() + MethodType.methodType(method.getReturnType(),
                        method.getParameterTypes()).descriptorString(), annotation.mixin());
            }
            return Map.copyOf(result);
        }
    };
    private static final Map<Packet<?>, Receipt> RECEIVED = new IdentityHashMap<>();
    private static final Map<ClientboundAddEntityPacket, MisakaTrackingPacket> ADDITIONS = new IdentityHashMap<>();
    private static final Map<ClientboundRemoveEntitiesPacket, Entry> REMOVALS = new IdentityHashMap<>();
    private static final Map<Entity, Entry> ACTIVE = new IdentityHashMap<>();
    private static final RetiredEntities RETIRED = new RetiredEntities();
    private static final MisakaTrackingLedger LEDGER = new MisakaTrackingLedger();
    private static final ThreadLocal<@Nullable Scope> SCOPE = new ThreadLocal<>();
    private static @Nullable Connection connection;
    private static @Nullable ClientLevel world;

    static {
        MisakaLifecycleGuard.installClientPolicy(new Policy());
        MisakaClientVitalAccess.install(new MisakaClientVitalAccess.Authority() {
            @Override
            public boolean entityData(Entity entity, float incoming) {
                return isAuthenticEntityData(entity, incoming);
            }

            @Override
            public boolean attributes(Entity entity) {
                return isAuthenticAttributeUpdate(entity);
            }

            @Override
            public boolean serial(Entity entity, int incoming) {
                return isAuthenticSerial(entity, incoming);
            }
        });
    }

    private MisakaClientLifecycleGuard() {
    }

    public static void received(PacketBundlePacker packer, ChannelHandlerContext context, Packet<?> packet) {
        Connection source = context.pipeline().get(Connection.class);
        if (source == null || source.getReceiving() != PacketFlow.CLIENTBOUND
                || source.channel() != context.channel() || context.handler() != packer
                || !context.executor().inEventLoop()) return;
        boolean accepted = nativeNetworkCall();
        List<Packet<?>> batch = new ArrayList<>();
        flatten(packet, batch);
        if (TRACE_ENABLED && batch.stream().anyMatch(child -> child instanceof ClientboundAddEntityPacket add
                && add.getType() == EntityTypes.MISAKA_SISTER.get())) {
            trace("ingress accepted={} batch={} stack={}", accepted, batch.stream().map(child -> child.getClass().getSimpleName()).toList(),
                    WALKER.walk(frames -> frames.limit(16).map(frame -> frame.getClassName() + "." + frame.getMethodName()).toList()));
        }
        if (!accepted) return;
        synchronized (RECEIVED) {
            if (RECEIVED.size() > 8192) RECEIVED.clear();
            for (int i = 0; i < batch.size(); i++) {
                Packet<?> child = batch.get(i);
                boolean beforeEntity = child instanceof S2CPacket && i + 1 < batch.size()
                        && (batch.get(i + 1) instanceof ClientboundAddEntityPacket
                        || batch.get(i + 1) instanceof ClientboundRemoveEntitiesPacket);
                if (beforeEntity || child instanceof ClientboundAddEntityPacket
                        || child instanceof ClientboundRemoveEntitiesPacket || child instanceof ClientboundSetEntityDataPacket
                        || child instanceof ClientboundUpdateAttributesPacket || child instanceof ClientboundForgetLevelChunkPacket) {
                    RECEIVED.put(child, new Receipt(source, source.getPacketListener(), batch, i,
                            healthValue(child), serialValue(child), attributeValues(child)));
                }
            }
        }
    }

    private static boolean nativeNetworkCall() {
        return WALKER.walk(frames -> {
            boolean injection = false;
            boolean bundlerDecode = false;
            boolean decoderDispatch = false;
            boolean decodedBytes = false;
            for (var frame : frames.toList()) {
                if (frame.getDeclaringClass() == MisakaClientLifecycleGuard.class) continue;
                String origin = MERGED_ORIGINS.get(frame.getDeclaringClass()).get(frame.getMethodName() + frame.getDescriptor());
                if (!injection) {
                    if (frame.getDeclaringClass() != PacketBundlePacker.class || !INGRESS_MIXIN.equals(origin))
                        return false;
                    injection = true;
                } else if (frame.getDeclaringClass() == PacketBundlePacker.class
                        && frame.getMethodName().equals("decode") && origin == null) {
                    bundlerDecode = true;
                } else if (frame.getDeclaringClass() == MessageToMessageDecoder.class && frame.getMethodName().equals("channelRead")
                        && frame.getDescriptor().equals("(Lio/netty/channel/ChannelHandlerContext;Ljava/lang/Object;)V")
                        && origin == null && bundlerDecode) {
                    decoderDispatch = true;
                } else {
                    if (!decoderDispatch || origin != null) return false;
                    if (channelReadDispatch(frame)) continue;
                    if (frame.getDeclaringClass() == MessageToMessageDecoder.class && frame.getMethodName().equals("channelRead")
                            && frame.getDescriptor().equals("(Lio/netty/channel/ChannelHandlerContext;Ljava/lang/Object;)V"))
                        continue;
                    if (frame.getDeclaringClass() == ByteToMessageDecoder.class && frame.getMethodName().equals("fireChannelRead")
                            && Set.of("(Lio/netty/channel/ChannelHandlerContext;Ljava/util/List;I)V",
                            "(Lio/netty/channel/ChannelHandlerContext;Lio/netty/handler/codec/CodecOutputList;I)V").contains(frame.getDescriptor())) {
                        decodedBytes = true;
                        continue;
                    }
                    return decodedBytes && frame.getDeclaringClass() == ByteToMessageDecoder.class
                            && frame.getMethodName().equals("channelRead")
                            && frame.getDescriptor().equals("(Lio/netty/channel/ChannelHandlerContext;Ljava/lang/Object;)V");
                }
            }
            return false;
        });
    }

    static boolean channelReadDispatch(StackWalker.StackFrame frame) {
        if (!frame.getClassName().equals("io.netty.channel.AbstractChannelHandlerContext")
                || frame.getDeclaringClass().getClassLoader() != ChannelHandlerContext.class.getClassLoader()) return false;
        var descriptor = frame.getDescriptor();
        return switch (frame.getMethodName()) {
            case "fireChannelRead" -> descriptor.equals("(Ljava/lang/Object;)Lio/netty/channel/ChannelHandlerContext;");
            case "invokeChannelRead" -> descriptor.equals("(Ljava/lang/Object;)V")
                    || descriptor.equals("(Lio/netty/channel/AbstractChannelHandlerContext;Ljava/lang/Object;)V");
            default -> false;
        };
    }

    private static void flatten(Packet<?> packet, List<Packet<?>> batch) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            bundle.subPackets().forEach(child -> flatten(child, batch));
        } else {
            batch.add(packet);
        }
    }

    private static @Nullable Float healthValue(Packet<?> packet) {
        if (!(packet instanceof ClientboundSetEntityDataPacket data)) return null;
        int healthId = LivingEntity.DATA_HEALTH_ID.id();
        for (var value : data.packedItems()) {
            if (value.id() == healthId && value.value() instanceof Float health) return health;
        }
        return null;
    }

    private static List<ClientboundUpdateAttributesPacket.AttributeSnapshot> attributeValues(Packet<?> packet) {
        if (!(packet instanceof ClientboundUpdateAttributesPacket attributes)) return List.of();
        return attributes.getValues().stream().map(value -> new ClientboundUpdateAttributesPacket.AttributeSnapshot(
                value.attribute(), value.base(), List.copyOf(value.modifiers()))).toList();
    }

    private static @Nullable Integer serialValue(Packet<?> packet) {
        if (!(packet instanceof ClientboundSetEntityDataPacket data)) return null;
        int serialId = MisakaSisterEntity.serialDataAccessor().id();
        for (var value : data.packedItems()) {
            if (value.id() == serialId && value.value() instanceof Integer serial) return serial;
        }
        return null;
    }

    public static boolean decoded(S2CPacket outer, Clientbound decoded, ClientReceiveContext received) {
        if (!(decoded instanceof MisakaTrackingPacket statement)) {
            take(outer);
            return false;
        }
        if (WALKER.getCallerClass() != S2CPacket.class) return true;
        Receipt receipt = take(outer);
        ensureContext();
        trace("statement tracking={} id={} gen={} seq={} receipt={} world={}", statement.tracking, statement.entityId,
                statement.generation, statement.sequence, valid(receipt), world == null ? null : world.dimension().location());
        if (!valid(receipt) || statement.generation <= 0 || world == null
                || !statement.dimension.equals(world.dimension().location())
                || received.listener() != Minecraft.getInstance().getConnection()) return true;
        Packet<?> following = receipt.index + 1 < receipt.batch.size() ? receipt.batch.get(receipt.index + 1) : null;
        if (statement.tracking && following instanceof ClientboundAddEntityPacket add
                && add.getId() == statement.entityId && add.getUUID().equals(statement.entityUuid)
                && LEDGER.start(statement.session, statement.entityId, statement.entityUuid,
                statement.generation, statement.sequence)) {
            ADDITIONS.put(add, statement);
            trace("statement bound to add id={}", statement.entityId);
        } else if (!statement.tracking && following instanceof ClientboundRemoveEntitiesPacket remove
                && remove.getEntityIds().size() == 1 && remove.getEntityIds().getInt(0) == statement.entityId) {
            Entry entry = find(statement.entityId, statement.entityUuid);
            if (entry != null && entry.generation == statement.generation
                    && LEDGER.stop(statement.session, statement.entityId, statement.entityUuid,
                    statement.generation, statement.sequence)) {
                REMOVALS.put(remove, entry);
                trace("statement bound to remove id={}", statement.entityId);
            }
        }
        return true;
    }

    public static void add(ClientPacketListener listener, ClientboundAddEntityPacket packet, Runnable action) {
        if (!Minecraft.getInstance().isSameThread()) {
            action.run();
            return;
        }
        ensureContext();
        Receipt receipt = take(packet);
        MisakaTrackingPacket statement = ADDITIONS.remove(packet);
        if (packet.getType() == EntityTypes.MISAKA_SISTER.get()) {
            trace("add id={} statement={} receipt={}", packet.getId(), statement != null, valid(receipt));
        }
        if (statement == null || !valid(receipt) || listener != Minecraft.getInstance().getConnection()) {

            if (packet.getType() != EntityTypes.MISAKA_SISTER.get()) action.run();
            return;
        }
        Scope previous = SCOPE.get();
        Scope scope = new Scope(statement, findById(packet.getId()));
        SCOPE.set(scope);
        try {
            action.run();
        } finally {
            finish(scope);
            restore(previous);
        }
    }

    public static void remove(ClientPacketListener listener, ClientboundRemoveEntitiesPacket packet, Runnable action) {
        if (!Minecraft.getInstance().isSameThread()) {
            action.run();
            return;
        }
        ensureContext();
        Receipt receipt = take(packet);
        Entry entry = REMOVALS.remove(packet);
        if (TRACE_ENABLED && entry != null) trace("remove id={} receipt={}", entry.id, valid(receipt));
        Scope previous = SCOPE.get();
        Scope scope = new Scope(null, valid(receipt) && listener == Minecraft.getInstance().getConnection() ? entry : null);
        SCOPE.set(scope);
        try {
            action.run();
        } finally {
            finish(scope);
            restore(previous);
        }
    }

    public static void update(ClientPacketListener listener, Packet<?> packet, int entityId, boolean attributes, Runnable action) {
        if (!Minecraft.getInstance().isSameThread()) {
            action.run();
            return;
        }
        ensureContext();
        Receipt receipt = take(packet);
        Entry entry = findById(entityId);
        Scope previous = SCOPE.get();
        Scope scope = new Scope(null, null);
        if (valid(receipt) && listener == Minecraft.getInstance().getConnection() && entry != null
                && (!attributes || attributeValues(packet).equals(receipt.attributes))) {
            scope.updated = entry;
            scope.attributes = attributes;
            scope.expectedHealth = receipt.health;
            scope.expectedSerial = receipt.serial;
        }
        SCOPE.set(scope);
        try {
            action.run();
        } finally {
            restore(previous);
        }
    }

    public static void forgetChunk(ClientPacketListener listener, ClientboundForgetLevelChunkPacket packet, Runnable action) {
        if (!Minecraft.getInstance().isSameThread()) {
            action.run();
            return;
        }
        ensureContext();
        Receipt receipt = take(packet);
        Scope previous = SCOPE.get();
        Scope scope = new Scope(null, null);
        if (valid(receipt) && listener == Minecraft.getInstance().getConnection()) scope.forgottenChunk = packet.pos();
        SCOPE.set(scope);
        try {
            action.run();
        } finally {
            restore(previous);
        }
    }

    public static boolean isAuthenticEntityData(Entity entity, float incoming) {
        Scope scope = SCOPE.get();
        if (!Minecraft.getInstance().isSameThread() || scope == null || scope.updated == null
                || scope.attributes || scope.updated.entity != entity || scope.updated.world != entity.level()
                || scope.healthConsumed || scope.expectedHealth == null || !Float.isFinite(incoming)
                || Float.compare(scope.expectedHealth, incoming) != 0 || !clientPath("handleSetEntityData")) {
            if (TRACE_ENABLED && scope != null && scope.updated != null)
                trace("health sync denied id={} expected={} incoming={} stack={}",
                        entity.getId(), scope.expectedHealth, incoming,
                        WALKER.walk(frames -> frames.limit(24).map(frame -> frame.getClassName() + "." + frame.getMethodName()).toList()));
            return false;
        }
        scope.healthConsumed = true;
        trace("health sync accepted id={} hp={}", entity.getId(), incoming);
        return true;
    }

    public static boolean isAuthenticAttributeUpdate(Entity entity) {
        Scope scope = SCOPE.get();
        return Minecraft.getInstance().isSameThread() && scope != null && scope.updated != null
                && scope.attributes && scope.updated.entity == entity && scope.updated.world == entity.level()
                && clientPath("handleUpdateAttributes");
    }

    public static boolean isAuthenticSerial(Entity entity, int incoming) {
        Scope scope = SCOPE.get();
        if (!Minecraft.getInstance().isSameThread() || scope == null || scope.updated == null
                || scope.attributes || scope.updated.entity != entity || scope.updated.world != entity.level()
                || scope.serialConsumed || scope.expectedSerial == null || scope.expectedSerial != incoming
                || !clientPath("handleSetEntityData")) return false;
        scope.serialConsumed = true;
        return true;
    }

    public static boolean mayAdd(Entity entity) {
        Scope scope = SCOPE.get();
        boolean accepted = Minecraft.getInstance().isSameThread() && scope != null && scope.addition != null
                && entity.level() == world && scope.addition.entityId == entity.getId()
                && scope.addition.entityUuid.equals(entity.getUUID()) && clientPath("handleAddEntity");
        if (!accepted) trace("add sink denied id={} stack={}", entity.getId(),
                WALKER.walk(frames -> frames.limit(18).map(frame -> frame.getClassName() + "." + frame.getMethodName()).toList()));
        return accepted;
    }

    private static void finish(Scope scope) {
        if (scope.removed != null && scope.removalCommitted) {
            ACTIVE.remove(scope.removed.entity);
            RETIRED.add(scope.removed.entity);
            trace("client retired id={}", scope.removed.id);
        }
    }

    private static void restore(@Nullable Scope scope) {
        if (scope == null) SCOPE.remove();
        else SCOPE.set(scope);
    }

    private static void trace(String message, @Nullable Object... args) {
        if (TRACE_ENABLED && TRACE_COUNT.getAndIncrement() < 128)
            AcademyCraft.LOGGER.info("[Misaka lifecycle] " + message, args);
    }

    private static @Nullable Receipt take(Packet<?> packet) {
        synchronized (RECEIVED) {
            return RECEIVED.remove(packet);
        }
    }

    private static boolean valid(@Nullable Receipt receipt) {
        return receipt != null && Minecraft.getInstance().isSameThread() && connection != null
                && receipt.connection == connection && receipt.listener == Minecraft.getInstance().getConnection()
                && connection.isConnected();
    }

    private static boolean ownInjection(Class<?> owner, String suffix, String mixin) {
        return WALKER.walk(frames -> frames.filter(frame -> frame.getDeclaringClass() != MisakaClientLifecycleGuard.class)
                .limit(1).anyMatch(frame -> frame.getDeclaringClass() == owner && frame.getMethodName().endsWith(suffix)
                        && ("org.academy.mixin.client." + mixin).equals(MERGED_ORIGINS.get(owner)
                        .get(frame.getMethodName() + frame.getDescriptor()))));
    }

    private static @Nullable Entry find(int id, UUID uuid) {
        Entry entry = findById(id);
        return entry != null && entry.uuid.equals(uuid) ? entry : null;
    }

    private static @Nullable Entry findById(int id) {
        for (Entry entry : ACTIVE.values()) if (entry.id == id && entry.world == world) return entry;
        return null;
    }

    private static void ensureContext() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) return;
        Connection current = minecraft.getConnection() == null ? null : minecraft.getConnection().getConnection();
        if (current != connection || minecraft.level != world) {
            RETIRED.addAll(ACTIVE.keySet());
            ACTIVE.clear();
            ADDITIONS.clear();
            REMOVALS.clear();
            if (current != connection) LEDGER.clear();
            else LEDGER.clearWorld();
            if (current != connection) {
                synchronized (RECEIVED) {
                    RECEIVED.entrySet().removeIf(entry -> entry.getValue().connection != current);
                }
            }
            connection = current;
            world = minecraft.level;
        }
    }

    public static void tick() {
        if (!Minecraft.getInstance().isSameThread()) return;
        ensureContext();
        if (world == null || connection == null || !connection.isConnected()) return;
        for (Entry entry : List.copyOf(ACTIVE.values())) repair(entry);
    }

    private static void repair(Entry entry) {
        if (entry.world != world || !LEDGER.contains(entry.id, entry.uuid, entry.generation)) return;
        Scope previous = SCOPE.get();
        Scope scope = new Scope(null, null);
        scope.repair = entry;
        SCOPE.set(scope);
        try {
            MisakaSisterEntity entity = entry.entity;
            entity.setId(entry.id);
            entity.setUUID(entry.uuid);
            entity.deathTime = 0;
            MisakaVitalState.maintain(entity);
            entity.removalReason = null;
            entity.setLevelCallback(entry.callback);
            var levelStorage = entry.world;
            var manager = levelStorage.entityStorage;
            var lookup = manager.entityStorage;
            if (lookup.byId.get(entry.id) != entity) lookup.byId.put(entry.id, entity);
            if (lookup.byUuid.get(entry.uuid) != entity) lookup.byUuid.put(entry.uuid, entity);
            long key = SectionPos.asLong(entity.blockPosition());
            entry.callback.onMove();
            var section = manager.sectionStorage.getOrCreateSection(key);
            if (section.getEntities().noneMatch(candidate -> candidate == entity)) section.add(entity);
            if (entry.callback instanceof TransientEntitySectionManager<?>.Callback) {
                @SuppressWarnings("unchecked")
                var callback = (TransientEntitySectionManager<Entity>.Callback) entry.callback;
                callback.currentSectionKey = key;
                callback.currentSection = section;
            }
            if (entity.isAlwaysTicking() || manager.tickingChunks.contains(entity.chunkPosition().toLong())) {
                if (!levelStorage.tickingEntities.contains(entity)) levelStorage.tickingEntities.add(entity);
            }
            entry.section = key;
        } finally {
            restore(previous);
        }
    }

    private static @Nullable Scope removalScope(Entity entity) {
        Scope scope = SCOPE.get();
        return Minecraft.getInstance().isSameThread() && scope != null && scope.removed != null
                && scope.removed.entity == entity && scope.removed.world == entity.level()
                && clientPath(scope.addition == null ? "handleRemoveEntities" : "handleAddEntity") ? scope : null;
    }

    private static boolean clientPath(String method) {
        return MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack().stream()
                        .filter(frame -> frame.getDeclaringClass().getNestHost() != MisakaClientLifecycleGuard.class).toList(),
                ClientPacketListener.class, method);
    }

    private static boolean nativeMove(Entity entity) {
        Entry entry = ACTIVE.get(entity);
        return entry != null && entry.callback instanceof MisakaSectionCallbackState callback
                && (callback.academy$currentSectionKey() != SectionPos.asLong(entity.blockPosition())
                || entry.section != SectionPos.asLong(entity.blockPosition()))
                && MisakaCallProvenance.trustedPath(MisakaCallProvenance.stack().stream()
                        .filter(frame -> frame.getDeclaringClass().getNestHost() != MisakaClientLifecycleGuard.class).toList(),
                entry.callback.getClass(), "onMove");
    }

    private static final class Policy implements MisakaLifecycleGuard.ClientPolicy {
        @Override
        public boolean allowRemoval(Entity entity, Entity.RemovalReason reason) {
            var scope = reason == Entity.RemovalReason.DISCARDED ? removalScope(entity) : null;
            if (scope == null || scope.removed == null) {
                Scope denied = SCOPE.get();
                if (TRACE_ENABLED && denied != null && denied.removed != null)
                    trace("remove sink denied id={} reason={} stack={}",
                            entity.getId(), reason, WALKER.walk(frames -> frames.limit(28)
                                    .map(frame -> frame.getClassName() + "." + frame.getMethodName() + frame.getDescriptor()).toList()));
                return false;
            }
            if (WALKER.walk(frames -> frames.anyMatch(frame -> frame.getDeclaringClass() == Entity.class
                    && frame.getMethodName().equals("setRemoved")))) {

                entity.setId(scope.removed.id);
                entity.setUUID(scope.removed.uuid);
                entity.levelCallback = scope.removed.callback;
                entity.removalReason = null;
                scope.removalCommitted = true;
            }
            return true;
        }

        @Override
        public boolean allowIndexMutation(Entity entity, MisakaLifecycleGuard.IndexOperation operation) {
            if (!Minecraft.getInstance().isSameThread()) return false;
            if (removalScope(entity) != null) return true;
            Scope scope = SCOPE.get();
            if (scope != null && scope.repair != null && scope.repair.entity == entity
                    && MisakaCallProvenance.clientRepairPath(MisakaCallProvenance.stack())) return true;
            if (operation == MisakaLifecycleGuard.IndexOperation.CALLBACK && mayAdd(entity)) return true;
            if ((operation == MisakaLifecycleGuard.IndexOperation.SECTION || operation == MisakaLifecycleGuard.IndexOperation.TICK)
                    && nativeMove(entity)) return true;
            return operation == MisakaLifecycleGuard.IndexOperation.TICK && scope != null && scope.forgottenChunk != null
                    && entity.level() == world && scope.forgottenChunk.equals(entity.chunkPosition())
                    && clientPath("handleForgetLevelChunk");
        }

        @Override
        public boolean isRemoved(Entity entity, boolean vanilla) {
            if (RETIRED.contains(entity)) return true;
            Scope scope = SCOPE.get();
            return scope != null && scope.removed != null && scope.removed.entity == entity && scope.removalCommitted;
        }

        @Override
        public Entity.@Nullable RemovalReason removalReason(Entity entity, Entity.@Nullable RemovalReason vanilla) {
            return isRemoved(entity, vanilla != null) ? Entity.RemovalReason.DISCARDED : null;
        }

        @Override
        public void onAdded(Entity entity) {
            Scope scope = SCOPE.get();
            if (scope == null || scope.addition == null || world == null || entity.level() != world
                    || entity.getId() != scope.addition.entityId || !entity.getUUID().equals(scope.addition.entityUuid)
                    || world.getEntity(entity.getId()) != entity) return;
            ACTIVE.put(entity, new Entry((MisakaSisterEntity) entity, world, scope.addition.generation));
            RETIRED.remove(entity);
            trace("client admitted id={} hp={}", entity.getId(), ((MisakaSisterEntity) entity).getHealth());
        }
    }

    private record Receipt(Connection connection, @Nullable PacketListener listener, List<Packet<?>> batch,
                           int index, @Nullable Float health, @Nullable Integer serial,
                           List<ClientboundUpdateAttributesPacket.AttributeSnapshot> attributes) {
    }

    private static final class Scope {
        private final @Nullable MisakaTrackingPacket addition;
        private final @Nullable Entry removed;
        private boolean removalCommitted;
        private @Nullable Entry updated;
        private boolean attributes;
        private @Nullable ChunkPos forgottenChunk;
        private @Nullable Entry repair;
        private @Nullable Float expectedHealth;
        private boolean healthConsumed;
        private @Nullable Integer expectedSerial;
        private boolean serialConsumed;

        private Scope(@Nullable MisakaTrackingPacket addition, @Nullable Entry removed) {
            this.addition = addition;
            this.removed = removed;
        }
    }

    private static final class Entry {
        private final MisakaSisterEntity entity;
        private final ClientLevel world;
        private final UUID uuid;
        private final int id;
        private final long generation;
        private final EntityInLevelCallback callback;
        private long section;

        private Entry(MisakaSisterEntity entity, ClientLevel world, long generation) {
            this.entity = entity;
            this.world = world;
            this.uuid = entity.getUUID();
            this.id = entity.getId();
            this.generation = generation;
            this.callback = entity.levelCallback;
            this.section = SectionPos.asLong(entity.blockPosition());
        }
    }

    private static final class RetiredEntities {
        private final ReferenceQueue<Entity> queue = new ReferenceQueue<>();
        private final Set<IdentityReference> entries = new HashSet<>();

        synchronized void add(Entity entity) {
            clean();
            entries.add(new IdentityReference(entity, queue));
        }

        synchronized void addAll(Collection<Entity> entities) {
            clean();
            entities.forEach(entity -> entries.add(new IdentityReference(entity, queue)));
        }

        synchronized void remove(Entity entity) {
            clean();
            entries.remove(new IdentityReference(entity, null));
        }

        synchronized boolean contains(Entity entity) {
            clean();
            return entries.contains(new IdentityReference(entity, null));
        }

        private void clean() {
            for (var reference = queue.poll(); reference != null; reference = queue.poll()) entries.remove(reference);
        }
    }

    private static final class IdentityReference extends WeakReference<Entity> {
        private final int hash;

        private IdentityReference(Entity entity, @Nullable ReferenceQueue<Entity> queue) {
            super(entity, queue);
            hash = System.identityHashCode(entity);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof IdentityReference reference && get() != null && get() == reference.get();
        }
    }
}
