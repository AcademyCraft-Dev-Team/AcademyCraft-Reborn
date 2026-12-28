package org.academy.internal.common.world.entity.misaka.protection;

import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.commands.AttributeCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.entitycontrol.HealthOffsetAccess;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.TrueDamageCompatibility;
import org.academy.internal.common.network.misaka.TogglePickUpMisakaPacket;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterRosterSync;
import org.academy.internal.common.world.entity.misaka.favor.FavorContext;
import org.academy.internal.common.world.entity.misaka.favor.FavorRuleRegistry;
import org.academy.internal.server.commands.MisakaCommands;
import org.academy.internal.server.misaka.MisakaComputeContribution;
import org.academy.internal.server.world.level.storage.MisakaSisterRecord;
import org.academy.internal.server.world.level.storage.MisakaSisterRoster;
import org.academy.mixin.common.LivingHealthDataAccessor;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.lang.invoke.MethodType;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.UUID;
import java.util.function.DoublePredicate;

/**
 * Server-owned life state, independent of writable entity fields and health projections.
 * A write permit binds one subject, revision and exact value; resource-maintenance scopes
 * and arbitrary setHealth calls never grant one. Loading-time hooks call this class.
 */
public final class MisakaVitalState {
    private static final StackWalker WALKER = StackWalker.getInstance(Set.of(
            StackWalker.Option.RETAIN_CLASS_REFERENCE, StackWalker.Option.SHOW_REFLECT_FRAMES));
    private static final ReferenceQueue<LivingEntity> COLLECTED = new ReferenceQueue<>();
    private static final Map<IdentityKey, Entry> ENTRIES = new HashMap<>();
    private static final Map<AttributeInstance, WeakReference<MisakaSisterEntity>> MAXIMUM_OWNERS = new WeakHashMap<>();
    private static final ThreadLocal<@Nullable Permit> PERMIT = new ThreadLocal<>();
    private static final ClassValue<Map<String, String>> MERGED_METHODS = new ClassValue<>() {
        @Override protected Map<String, String> computeValue(Class<?> type) {
            Map<String, String> merged = new HashMap<>();
            for (var method : type.getDeclaredMethods()) {
                MixinMerged origin = method.getDeclaredAnnotation(MixinMerged.class);
                if (origin != null) merged.put(method.getName() + MethodType.methodType(
                        method.getReturnType(), method.getParameterTypes()).descriptorString(), origin.mixin());
            }
            return Map.copyOf(merged);
        }
    };

    private MisakaVitalState() {}

    @Contract("null -> false")
    public static boolean protects(@Nullable LivingEntity entity) {
        return entity instanceof MisakaSisterEntity && !EntityExecutionService.isTerminal(entity);
    }

    public static float health(LivingEntity entity, float observed) {
        if (EntityExecutionService.isTerminal(entity)) return 0.0f;
        if (!protects(entity)) return observed;
        Entry entry = entry(entity);
        Permit permit = PERMIT.get();
        return permit != null && permit.subject == entity && permit.revision == entry.snapshot.revision()
                && permit.written ? permit.value : entry.snapshot.health();
    }

    public static float maximum(LivingEntity entity, float observed) {
        return protects(entity) ? entry(entity).snapshot.maximum() : observed;
    }

    public static boolean isIncapacitated(MisakaSisterEntity entity) {
        return entry(entity).snapshot.incapacitated();
    }

    public static @Nullable UUID rosterUuid(MisakaSisterEntity entity, @Nullable UUID observed) {
        Entry entry = findEntry(entity);
        return entry != null && entry.rosterInitialized ? entry.rosterUuid : observed;
    }

    public static int serial(MisakaSisterEntity entity, int observed) {
        Entry entry = findEntry(entity);
        if (entity.level().isClientSide()) return entry == null ? 0 : entry.clientSerial;
        return entry != null && entry.rosterInitialized ? entry.serial : observed;
    }

    /** Initial client identity comes only from an authenticated server metadata value. */
    public static void clientSerialUpdated(MisakaSisterEntity entity, Object observed) {
        if (!entity.level().isClientSide() || !calledByMethod(MisakaSisterEntity.class, "onSyncedDataUpdated")) return;
        Entry entry = entry(entity);
        if (observed instanceof Integer serial && serial >= MisakaSisterRoster.SERIAL_MIN
                && serial <= MisakaSisterRoster.SERIAL_MAX && (entry.clientSerial == 0 || entry.clientSerial == serial)
                && MisakaClientVitalAccess.isAuthenticSerial(entity, serial)) {
            entry.clientSerial = serial;
        }
    }

    /** An admitted instance cannot be reassigned to another persistent sister through a public binder. */
    public static boolean acceptsRecord(MisakaSisterEntity sister, MisakaSisterRecord record) {
        if (!(sister.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread()
                || MisakaSisterRoster.get(level.getServer()).get(record.misakaUuid).orElse(null) != record) return false;
        Entry entry = entry(sister);
        return !entry.rosterInitialized || record.misakaUuid.equals(entry.rosterUuid) && record.serial == entry.serial;
    }

    /** Called only by the wrapped, post-event vanilla damage/heal/load setHealth instructions. */
    public static void vanillaWrite(LivingEntity entity, float requested, @Nullable DamageSource source,
                                    String operation, DoublePredicate writer) {
        if (!protects(entity)) { writer.test(requested); return; }
        String hook = switch (operation) {
            case "load" -> "academy$misakaLoad";
            case "heal" -> "academy$misakaHeal";
            case "damage" -> "academy$misakaDamage";
            default -> "";
        };
        if (hook.isEmpty() || !calledByMethod(LivingEntity.class, hook)
                || !trustedVanillaInstruction(operation) || offOwningThread(entity)) return;
        Entry entry = entry(entity);
        if (operation.equals("load")) {
            if (entry.live || entry.loaded) return;
            entry.loaded = true;
            commit(entity, requested, null, writer, false, "load");
        } else if (operation.equals("heal")) {
            if (requested < entry.snapshot.health()) return;
            commit(entity, requested, null, writer, false, "heal");
        } else if (operation.equals("damage") && source != null
                && !TrueDamageCompatibility.isHurtNotification(entity)) {
            if (requested > entry.snapshot.health()) return;
            commit(entity, requested, source, writer, true, "damage");
        }
    }

    /** The verified true-damage route delegates the entire final write, including its floor. */
    public static boolean trueDamage(LivingEntity entity, DamageSource source, float requested) {
        if (!protects(entity) || !calledByMethod(CTAEntityActuallyHurt.class, "apply")
                || !trustedTrueDamageInstruction() || offOwningThread(entity)
                || requested > entry(entity).snapshot.health()) return false;
        return commit(entity, requested, source, value -> writeMirror(entity, (float) value), true, "true_damage");
    }

    /** DataItem.setValue hook, including writes that bypass LivingEntity.setHealth. */
    public static boolean writeHealthData(LivingEntity entity, Object requested, DoublePredicate writer) {
        if (!protects(entity)) return requested instanceof Float value && writer.test(value);
        if (!calledByMethod(SynchedEntityData.DataItem.class, "academy$submitHealth")) return false;
        Entry entry = entry(entity);
        Permit permit = PERMIT.get();
        if (permit != null && permit.subject == entity && permit.revision == entry.snapshot.revision()
                && requested instanceof Float value && Float.compare(value, permit.value) == 0 && !permit.written) {
            boolean accepted = writer.test(value);
            permit.written = accepted;
            return accepted;
        }
        if (entity.level().isClientSide() && requested instanceof Float value && Float.isFinite(value)
                && MisakaClientVitalAccess.isAuthenticEntityData(entity, value)) {
            MisakaVitalSnapshot next = entry.snapshot.withHealth(value);
            if (writer.test(next.health())) {
                entry.pendingServerHealth = value;
                recordSnapshot(entry, next, "server_sync");
                return true;
            }
            return false;
        }
        // Rejected writes also repair the storage. They cannot produce damage or a downed transition.
        writer.test(entry.snapshot.health());
        return false;
    }

    /** Recovery is an explicit domain operation, not a naked setHealth call. */
    public static boolean recover(MisakaSisterEntity sister) {
        if ((!calledByMethod(MisakaSisterEntity.class, "mobInteract")
                && !calledByMethod(MisakaCommands.class, "recover")) || offOwningThread(sister)) return false;
        Entry entry = entry(sister);
        float target = Math.max(entry.snapshot.health(), entry.snapshot.maximum() * 0.5f);
        return commit(sister, target, null, value -> writeMirror(sister, (float) value), false, "recover");
    }

    /** Imports a persisted roster state once, then restores the roster mirror on later syncs. */
    public static boolean reconcileRoster(MisakaSisterEntity sister, MisakaSisterRecord record) {
        if (!calledByMethod(MisakaSisterRosterSync.class, "syncFromRecord") || !acceptsRecord(sister, record)) return false;
        Entry entry = entry(sister);
        if (!entry.rosterInitialized) {
            entry.rosterUuid = record.misakaUuid;
            entry.serial = record.serial;
            entry.rosterInitialized = true;
            if (record.incapacitated) {
                commit(sister, 1.0f, null, value -> writeMirror(sister, (float) value), false, "load_roster");
            } else if (entry.loaded && entry.snapshot.incapacitated()) {
                // Existing offline /misaka recover marks the authoritative saved roster before entity load.
                commit(sister, entry.snapshot.maximum() * 0.5f, null,
                        value -> writeMirror(sister, (float) value), false, "offline_recover");
            }
        }
        record.incapacitated = entry.snapshot.incapacitated();
        return true;
    }

    public static void added(MisakaSisterEntity sister) {
        if (!calledByMethod(MisakaSisterEntity.class, "onAddedToLevel")) return;
        entry(sister).live = true;
        maintain(sister);
    }

    /** May be called by the independent lifecycle watchdog even when the entity no longer ticks. */
    public static void maintain(MisakaSisterEntity sister) {
        if (EntityExecutionService.isTerminal(sister)) return;
        Entry entry = entry(sister);
        restoreAttribute(sister, entry);
        float raw = rawHealth(sister);
        if (Float.compare(raw, entry.snapshot.health()) != 0) writeMirror(sister, entry.snapshot.health());
        sister.repairVitalMirrors();
        if (((HealthOffsetAccess) sister).academy$getHealthOffset() != null) {
            TrueHealthOffsetRuntime.clear(sister);
        }
        if (!sister.level().isClientSide()) {
            sister.rosterRecord().ifPresent(record -> {
                var server = sister.level().getServer();
                if (server == null) return;
                if (record.incapacitated != entry.snapshot.incapacitated()) {
                    record.incapacitated = entry.snapshot.incapacitated();
                    MisakaSisterRoster.get(server).setDirty();
                }
            });
        }
    }

    /** Attribute API hooks restore the baseline before accepting a legitimate mutation. */
    public static boolean beforeAttributeMutation(AttributeInstance attribute) {
        MisakaSisterEntity owner = owner(attribute);
        if (owner == null) return true;
        if (!calledByAttributeHook()) return false;
        Entry entry = entry(owner);
        if (entry.attributeRepair) return true;
        if (!trustedAttributeOperation(owner, entry)) {
            restoreAttribute(owner, entry);
            return false;
        }
        if (entry.attributeDepth++ != 0) return true;
        restoreAttribute(owner, entry);
        return true;
    }

    public static void afterAttributeMutation(AttributeInstance attribute, boolean success) {
        MisakaSisterEntity owner = owner(attribute);
        if (owner == null) return;
        if (!calledByAttributeHook()) return;
        Entry entry = entry(owner);
        if (entry.attributeRepair || entry.attributeDepth == 0) return;
        entry.attributeFailed |= !success;
        if (--entry.attributeDepth != 0) return;
        if (entry.attributeFailed) {
            entry.attributeFailed = false;
            restoreAttribute(owner, entry);
            return;
        }
        float value = (float) attribute.getValue();
        if (!Float.isFinite(value) || !Double.isFinite(attribute.getBaseValue())
                || attribute.getModifiers().stream().anyMatch(modifier -> !Double.isFinite(modifier.amount()))) {
            restoreAttribute(owner, entry);
            return;
        }
        MisakaVitalSnapshot previous = entry.snapshot;
        MisakaVitalSnapshot next = previous.withMaximum(value);
        if (owner.level().isClientSide() && Float.isFinite(entry.pendingServerHealth)) {
            // Pairing sends metadata before attributes; retain the authenticated HP until max arrives.
            next = next.withHealth(entry.pendingServerHealth);
        }
        if (PERMIT.get() != null) { restoreAttribute(owner, entry); return; }
        Permit permit = new Permit(owner, previous.revision(), next.health());
        PERMIT.set(permit);
        boolean accepted = false;
        try {
            accepted = writeMirror(owner, next.health()) && permit.written
                    && entry.snapshot.revision() == previous.revision();
            if (accepted) {
                entry.attributeBaseline = copyAttribute(attribute);
                recordSnapshot(entry, next, "maximum_attribute");
            }
        } finally {
            PERMIT.remove();
            if (!accepted) {
                restoreAttribute(owner, entry);
                writeMirror(owner, previous.health());
            }
        }
    }

    private static boolean commit(LivingEntity entity, float requested, @Nullable DamageSource source,
                                  DoublePredicate writer, boolean chargeResources, String reason) {
        if (!Float.isFinite(requested) || PERMIT.get() != null) return false;
        Entry entry = entry(entity);
        MisakaVitalSnapshot previous = entry.snapshot;
        DoublePredicate submit = protectedValue -> {
            MisakaVitalSnapshot next = previous.withHealth((float) protectedValue);
            Permit permit = new Permit(entity, previous.revision(), next.health());
            PERMIT.set(permit);
            boolean accepted = false;
            try {
                accepted = writer.test(next.health()) && (permit.written || next.health() == previous.health())
                        && Float.compare(rawHealth(entity), next.health()) == 0
                        && entry.snapshot.revision() == previous.revision();
                if (accepted) recordSnapshot(entry, next, reason);
                return accepted;
            } finally {
                PERMIT.remove();
                if (!accepted) writeMirror(entity, previous.health());
            }
        };
        boolean accepted = chargeResources
                ? HealthLossGuards.commit(entity, previous.health(), requested, submit)
                : submit.test(requested);
        if (accepted && entry.live && previous.incapacitated() != entry.snapshot.incapacitated()) {
            publishTransition((MisakaSisterEntity) entity, entry.snapshot.incapacitated(), source);
        }
        return accepted;
    }

    private static void publishTransition(MisakaSisterEntity sister, boolean downed, @Nullable DamageSource source) {
        sister.sanitizePoseAfterLoad();
        sister.rosterRecord().ifPresent(record -> {
            var server = sister.level().getServer();
            if (server == null) return;
            record.incapacitated = downed;
            MisakaSisterRoster.get(server).setDirty();
            MisakaSisterRosterSync.syncFromRecord(sister, record);
            MisakaComputeContribution.refreshCpForRecord(server, record);
            if (downed && source != null) {
                LivingEntity killer = source.getEntity() instanceof LivingEntity living ? living : null;
                FavorRuleRegistry.trigger(FavorContext.killedSister(sister, record, killer));
            }
        });
        if (downed) {
            if (sister.getVehicle() instanceof ServerPlayer carrier) {
                TogglePickUpMisakaPacket.Server.release(carrier, sister);
            } else if (sister.isPassenger()) {
                sister.stopRiding();
            }
            if (sister.isSleeping()) sister.stopSleeping();
            sister.applyIncapacitatedHold();
        } else {
            sister.clearIncapacitatedHold();
        }
    }

    private static boolean writeMirror(LivingEntity entity, float value) {
        entity.getEntityData().set(LivingHealthDataAccessor.academy$healthAccessor(), value, true);
        return Float.compare(rawHealth(entity), value) == 0;
    }

    private static float rawHealth(LivingEntity entity) {
        Object raw = entity.getEntityData().get(LivingHealthDataAccessor.academy$healthAccessor());
        return raw instanceof Float value ? value : Float.NaN;
    }

    private static Entry entry(LivingEntity entity) {
        synchronized (ENTRIES) {
            IdentityKey collected;
            while ((collected = (IdentityKey) COLLECTED.poll()) != null) ENTRIES.remove(collected);
            Entry entry = ENTRIES.get(new IdentityKey(entity, null));
            if (entry == null) {
                entry = new Entry();
                ENTRIES.put(new IdentityKey(entity, COLLECTED), entry);
                AttributeInstance attribute = entity.getAttribute(Attributes.MAX_HEALTH);
                if (attribute != null) {
                    entry.attributeBaseline = copyAttribute(attribute);
                    recordSnapshot(entry, entry.snapshot.withMaximum((float) attribute.getValue()), "initialize_maximum");
                    synchronized (MAXIMUM_OWNERS) {
                        MAXIMUM_OWNERS.put(attribute, new WeakReference<>((MisakaSisterEntity) entity));
                    }
                }
            }
            return entry;
        }
    }

    private static @Nullable Entry findEntry(LivingEntity entity) {
        synchronized (ENTRIES) { return ENTRIES.get(new IdentityKey(entity, null)); }
    }

    private static AttributeInstance copyAttribute(AttributeInstance source) {
        AttributeInstance copy = new AttributeInstance(Attributes.MAX_HEALTH, ignored -> {});
        copy.replaceFrom(source);
        return copy;
    }

    private static void restoreAttribute(MisakaSisterEntity sister, Entry entry) {
        if (entry.attributeBaseline == null || entry.attributeRepair) return;
        AttributeInstance attribute = sister.getAttribute(Attributes.MAX_HEALTH);
        if (attribute == null) return;
        synchronized (MAXIMUM_OWNERS) { MAXIMUM_OWNERS.put(attribute, new WeakReference<>(sister)); }
        AttributeInstance baseline = entry.attributeBaseline;
        if (Double.compare(attribute.getBaseValue(), baseline.getBaseValue()) == 0
                && attribute.getModifiers().equals(baseline.getModifiers())
                && attribute.getPermanentModifiers().equals(baseline.getPermanentModifiers())
                && Double.compare(attribute.getValue(), baseline.getValue()) == 0) return;
        entry.attributeRepair = true;
        try { attribute.replaceFrom(baseline); }
        finally { entry.attributeRepair = false; }
    }

    private static @Nullable MisakaSisterEntity owner(AttributeInstance attribute) {
        // Movement modifiers run for every living entity. Only protected maximum health needs provenance checks.
        if (!attribute.getAttribute().equals(Attributes.MAX_HEALTH)) return null;
        synchronized (MAXIMUM_OWNERS) {
            WeakReference<MisakaSisterEntity> owner = MAXIMUM_OWNERS.get(attribute);
            MisakaSisterEntity sister = owner == null ? null : owner.get();
            return sister != null && sister.getAttribute(Attributes.MAX_HEALTH) == attribute ? sister : null;
        }
    }

    private static boolean offOwningThread(LivingEntity entity) {
        return !(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread();
    }

    private static boolean calledByAttributeHook() {
        return WALKER.walk(frames -> frames.dropWhile(frame -> frame.getDeclaringClass() == MisakaVitalState.class)
                .findFirst().map(frame -> frame.getDeclaringClass() == AttributeInstance.class
                        && frame.getMethodName().contains("academy$misakaMaximum")
                        && "org.academy.mixin.common.MixinMisakaMaximumAttribute".equals(mergedOrigin(frame)))
                .orElse(false));
    }

    private static boolean calledByMethod(Class<?> allowed, String method) {
        return WALKER.walk(frames -> frames.dropWhile(frame -> frame.getDeclaringClass() == MisakaVitalState.class)
                .findFirst().map(frame -> frame.getDeclaringClass() == allowed
                        && (frame.getMethodName().equals(method) || frame.getMethodName().endsWith("$" + method))
                        && expectedOrigin(method, mergedOrigin(frame)))
                .orElse(false));
    }

    private static @Nullable String mergedOrigin(StackWalker.StackFrame frame) {
        return MERGED_METHODS.get(frame.getDeclaringClass()).get(frame.getMethodName() + frame.getDescriptor());
    }

    private static boolean trustedVanillaInstruction(String operation) {
        String enclosing = switch (operation) {
            case "damage" -> "actuallyHurt";
            case "heal" -> "heal";
            case "load" -> "readAdditionalSaveData";
            default -> "";
        };
        String descriptor = switch (operation) {
            case "damage" -> "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)V";
            case "heal" -> "(F)V";
            case "load" -> "(Lnet/minecraft/world/level/storage/ValueInput;)V";
            default -> "";
        };
        return WALKER.walk(frames -> {
            for (var frame : frames.limit(16).toList()) {
                if (frame.getDeclaringClass() == MisakaVitalState.class) continue;
                if (frame.getDeclaringClass() != LivingEntity.class) return false;
                String origin = mergedOrigin(frame);
                if (origin != null) {
                    if (origin.equals("org.academy.mixin.common.MixinMisakaVitalWrites")
                            || origin.equals("org.academy.mixin.common.MixinTrueHealthOffset")) continue;
                    return false;
                }
                String method = frame.getMethodName();
                String wrappedPrefix = enclosing + "$mixinextras$wrapped$";
                boolean wrappedBody = method.startsWith(wrappedPrefix)
                        && method.substring(wrappedPrefix.length()).matches("[0-9]+");
                if (frame.getDescriptor().equals(descriptor) && (method.equals(enclosing) || wrappedBody
                        || method.startsWith("original$") && method.endsWith("$" + enclosing))) return true;
                if (!method.startsWith("mixinextras$")) return false;
            }
            return false;
        });
    }

    /** Reflecting directly into the private post-reduction writer must not skip the true-hit pipeline. */
    private static boolean trustedTrueDamageInstruction() {
        return WALKER.walk(frames -> {
            for (var frame : frames.limit(32).toList()) {
                Class<?> type = frame.getDeclaringClass();
                if (type == MisakaVitalState.class) continue;
                if (mergedOrigin(frame) != null) return false;
                String method = frame.getMethodName();
                if (type == CTAEntityActuallyHurt.class) {
                    if (method.equals("actuallyHurt") && frame.getDescriptor().equals(
                            "(Lnet/minecraft/world/damagesource/DamageSource;FZZ)Z")) return true;
                    if (method.equals("apply") || method.matches("lambda\\$actuallyHurt\\$[0-9]+")) continue;
                    return false;
                }
                if (type == PlayerAttributeRuntime.class
                        && method.equals("runWithoutResistance") && frame.getDescriptor().equals("(Ljava/lang/Runnable;)V")) continue;
                if (type == OutputControl.class
                        && method.equals("runWithoutDamageScaling") && frame.getDescriptor().equals("(Ljava/lang/Runnable;)V")) continue;
                return false;
            }
            return false;
        });
    }

    private static boolean expectedOrigin(String method, @Nullable String origin) {
        return switch (method) {
            case "academy$misakaLoad", "academy$misakaHeal", "academy$misakaDamage" ->
                    "org.academy.mixin.common.MixinMisakaVitalWrites".equals(origin);
            case "academy$submitHealth" -> "org.academy.mixin.common.MixinHealthDataItem".equals(origin);
            default -> origin == null;
        };
    }

    private static boolean trustedAttributeOperation(MisakaSisterEntity owner, Entry entry) {
        if (owner.level().isClientSide()) return MisakaClientVitalAccess.isAuthenticAttributeUpdate(owner);
        if (offOwningThread(owner)) return false;
        return WALKER.walk(frames -> {
            for (var frame : frames.limit(64).toList()) {
                Class<?> type = frame.getDeclaringClass();
                String method = frame.getMethodName();
                if (type == MisakaVitalState.class) continue;
                String origin = mergedOrigin(frame);
                if (origin != null) {
                    if (type == AttributeInstance.class
                            && origin.equals("org.academy.mixin.common.MixinMisakaMaximumAttribute")) continue;
                    // A foreign injected callback must not borrow an engine frame farther down the stack.
                    return false;
                }
                if (type == AttributeInstance.class) continue;
                if (type.getModule() == Object.class.getModule() && type.getName().startsWith("java.util.")) continue;
                if (type == AttributeMap.class
                        || type == MobEffect.class) continue;
                if (type == LivingEntity.class) {
                    return switch (method) {
                        case "onEffectAdded", "onEffectUpdated", "onEffectsRemoved", "collectEquipmentChanges",
                                "stopLocationBasedEffects" -> true;
                        case "readAdditionalSaveData" -> !entry.live;
                        default -> method.startsWith("lambda$collectEquipmentChanges$")
                                || method.startsWith("lambda$stopLocationBasedEffects$")
                                || !entry.live && method.startsWith("lambda$readAdditionalSaveData$");
                    };
                }
                if (type == AttributeCommand.class) {
                    return switch (method) {
                        case "setAttributeBase", "resetAttributeBase", "addModifier", "removeModifier" -> true;
                        default -> false;
                    };
                }
                return false;
            }
            return false;
        });
    }

    private static void recordSnapshot(Entry entry, MisakaVitalSnapshot snapshot, String reason) {
        synchronized (entry) {
            entry.history.addLast(new AcceptedSnapshot(snapshot, reason));
            while (entry.history.size() > 8) entry.history.removeFirst();
            entry.snapshot = snapshot;
        }
    }

    private record AcceptedSnapshot(MisakaVitalSnapshot snapshot, String reason) {}

    private static final class IdentityKey extends WeakReference<LivingEntity> {
        private final int hash;
        private IdentityKey(LivingEntity entity, @Nullable ReferenceQueue<LivingEntity> queue) {
            super(entity, queue);
            hash = System.identityHashCode(entity);
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            return this == other || other instanceof IdentityKey key && get() != null && get() == key.get();
        }
    }

    private static final class Entry {
        private volatile MisakaVitalSnapshot snapshot = MisakaVitalSnapshot.initial();
        private final ArrayDeque<AcceptedSnapshot> history = new ArrayDeque<>();
        private @Nullable AttributeInstance attributeBaseline;
        private boolean attributeRepair;
        private boolean attributeFailed;
        private int attributeDepth;
        private boolean live;
        private boolean loaded;
        private boolean rosterInitialized;
        private @Nullable UUID rosterUuid;
        private int serial;
        private volatile int clientSerial;
        private float pendingServerHealth = Float.NaN;
    }

    private static final class Permit {
        private final LivingEntity subject;
        private final long revision;
        private final float value;
        private boolean written;
        private Permit(LivingEntity subject, long revision, float value) {
            this.subject = subject;
            this.revision = revision;
            this.value = value;
        }
    }
}
