package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.academy.internal.server.ability.VectorDefenseProtection;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;

@EventBusSubscriber
public final class ExternalAttachmentFields {
    public static final int MAX_FIELD_ID_LENGTH = 256;
    private static final String FIELD_PATH = "attachment/";
    private static final IAttachmentHolder PROBE_HOLDER = new IAttachmentHolder() {
        @Override public boolean hasAttachments() { return false; }
        @Override public boolean hasData(AttachmentType<?> type) { return false; }
        @Override public <T> T getData(AttachmentType<T> type) {
            throw new UnsupportedOperationException("Probe holder does not store attachments");
        }
        @Override public <T> @Nullable T getExistingDataOrNull(AttachmentType<T> type) { return null; }
        @Override public <T> @Nullable T setData(AttachmentType<T> type, T data) {
            throw new UnsupportedOperationException("Probe holder is immutable");
        }
        @Override public <T> @Nullable T removeData(AttachmentType<T> type) {
            throw new UnsupportedOperationException("Probe holder is immutable");
        }
    };
    private static final ThreadLocal<@Nullable List<Object>> BYPASS_HOLDERS = new ThreadLocal<>();
    private static final ExternalFieldSnapshots SNAPSHOTS = new ExternalFieldSnapshots();
    private static volatile boolean bytecodeHookActive;
    private static final Map<DefaultCacheKey, Map<String, Number>> PURE_DEFAULTS = new ConcurrentHashMap<>();
    private static final ClassValue<Map<String, Field>> FIELDS = new ClassValue<>() {
        @Override
        protected Map<String, Field> computeValue(Class<?> type) {
            try {
                return inspect(type);
            } catch (RuntimeException | LinkageError failure) {
                return Map.of();
            }
        }

        private Map<String, Field> inspect(Class<?> type) {
            var fields = new HashMap<String, Field>();
            for (var field : type.getDeclaredFields()) {
                var modifiers = field.getModifiers();
                var value = field.getType();
                if (!Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers) && !field.isSynthetic()
                        && (value == byte.class || value == short.class || value == int.class || value == long.class
                        || value == float.class || value == double.class)
                        && field.getName().matches("[a-zA-Z0-9_]+") && field.trySetAccessible()) {
                    fields.put(field.getName(), field);
                }
            }
            return Map.copyOf(fields);
        }
    };

    private ExternalAttachmentFields() {
    }

    public static void markBytecodeHookActive() {
        bytecodeHookActive = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) tickFallbackGuard(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    static void forget(IAttachmentHolder player) {
        SNAPSHOTS.forget(player);
    }

    public static void tickFallbackGuard(ServerPlayer player) {
        try {
            tickFallbackGuard(player, VectorDefenseProtection.externalFieldRules(player),
                    NeoForgeRegistries.ATTACHMENT_TYPES::get);
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
        }
    }

    static void tickFallbackGuard(IAttachmentHolder player, List<String> rules,
                                  Function<ResourceLocation, @Nullable AttachmentType<?>> resolve) {
        if (isBypassedFor(player)) return;
        SNAPSHOTS.tick(player, rules, resolve);
    }

    static boolean hasGuard(IAttachmentHolder owner, AttachmentType<?> type, Object value, String id) {
        return bytecodeHookActive && value instanceof Storage storage
                && storage.academy$getExternalBinding() instanceof Binding binding
                && binding.owner.get() == owner && binding.type == type && binding.keys.containsValue(id);
    }

    public interface Storage {
        @Nullable Object academy$getExternalBinding();
        void academy$setExternalBinding(Object binding);
    }

    public enum RestoreOutcome {
        RESTORED,
        UNCHANGED,
        UNAVAILABLE
    }

    private record DefaultCacheKey(AttachmentType<?> type, Class<?> storageClass) {
    }

    record Binding(WeakReference<IAttachmentHolder> owner, AttachmentType<?> type,
                   Map<String, String> keys, Map<String, Number> defaults,
                   BiPredicate<IAttachmentHolder, String> policy) {
    }

    public static void enterBypass(Object holder) {
        if (holder == null) return;
        var list = BYPASS_HOLDERS.get();
        if (list == null) {
            list = new ArrayList<>(2);
            BYPASS_HOLDERS.set(list);
        }
        list.add(holder);
    }

    public static void exitBypass(Object holder) {
        var list = BYPASS_HOLDERS.get();
        if (list == null) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i) == holder) {
                list.remove(i);
                break;
            }
        }
        if (list.isEmpty()) BYPASS_HOLDERS.remove();
    }

    static boolean isBypassedFor(@Nullable Object holder) {
        if (holder == null) return false;
        var list = BYPASS_HOLDERS.get();
        if (list == null) return false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == holder) return true;
        }
        return false;
    }

    public static void observe(LivingEntity owner, AttachmentType<?> type, @Nullable Object value) {
        try {
            bind(owner, type, value);
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
        }
    }

    private static void bind(LivingEntity owner, AttachmentType<?> type, @Nullable Object value) {
        if (!(value instanceof Storage storage) || !(owner.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        if (storage.academy$getExternalBinding() instanceof Binding binding
                && binding.owner.get() == owner && binding.type == type) return;
        if (isBypassedFor(owner)) return;
        var id = NeoForgeRegistries.ATTACHMENT_TYPES.getKey(type);
        if (id == null || !externalNamespace(id.getNamespace())) return;
        var declared = FIELDS.get(value.getClass());
        if (declared.isEmpty()) return;
        var keys = fieldKeys(id, value);
        if (keys.isEmpty()) return;
        var defaults = resolveDefaults(owner, type, value.getClass(), declared);
        storage.academy$setExternalBinding(new Binding(
                new WeakReference<>(owner), type, keys, defaults, ExternalAttachmentFields::blockedOnServer));
    }

    private static boolean blockedOnServer(IAttachmentHolder holder, String id) {
        return holder instanceof LivingEntity owner && owner.level() instanceof ServerLevel level
                && level.getServer().isSameThread() && VectorDefenseProtection.blocksExternalField(owner, id);
    }

    static Map<String, String> fieldKeys(ResourceLocation id, Object value) {
        if (!externalNamespace(id.getNamespace())) return Map.of();
        var keys = new HashMap<String, String>();
        for (var field : FIELDS.get(value.getClass()).keySet()) {
            var key = fieldId(id, field);
            if (key.length() <= MAX_FIELD_ID_LENGTH) keys.put(field, key);
        }
        return Map.copyOf(keys);
    }

    private static Map<String, Number> resolveDefaults(IAttachmentHolder owner, AttachmentType<?> type,
                                                       Class<?> storageClass, Map<String, Field> declared) {
        var cacheKey = new DefaultCacheKey(type, storageClass);
        var cached = PURE_DEFAULTS.get(cacheKey);
        if (cached != null) return cached;
        var supplier = defaultValueSupplier(type);
        var computed = computeDefaults(owner, supplier, storageClass, declared);
        if (computed.cacheable && !computed.values.isEmpty()) {
            PURE_DEFAULTS.putIfAbsent(cacheKey, computed.values);
        }
        return computed.values;
    }

    @SuppressWarnings("unchecked")
    private static @Nullable Function<IAttachmentHolder, ?> defaultValueSupplier(AttachmentType<?> type) {
        try {
            var supplier = AttachmentType.class.getField("defaultValueSupplier").get(type);
            return (Function<IAttachmentHolder, ?>) supplier;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    record DefaultSnapshot(Map<String, Number> values, boolean cacheable) {
    }

    static DefaultSnapshot computeDefaults(@Nullable IAttachmentHolder owner,
                                           @Nullable Function<IAttachmentHolder, ?> supplier,
                                           Class<?> storageClass,
                                           Map<String, Field> declared) {
        if (owner != null) enterBypass(owner);
        try {
            if (supplier != null) {
                try {
                    var fresh = supplier.apply(PROBE_HOLDER);
                    if (fresh != null && storageClass.isInstance(fresh)) {
                        return new DefaultSnapshot(readNumericFields(fresh, declared), true);
                    }
                } catch (RuntimeException | LinkageError | AssertionError ignored) {
                }
                if (owner != null) {
                    try {
                        var fresh = supplier.apply(owner);
                        if (fresh != null && storageClass.isInstance(fresh)) {
                            return new DefaultSnapshot(readNumericFields(fresh, declared), false);
                        }
                    } catch (RuntimeException | LinkageError | AssertionError ignored) {
                    }
                }
            }
            try {
                var ctor = storageClass.getDeclaredConstructor();
                if (ctor.trySetAccessible()) {
                    var fresh = ctor.newInstance();
                    return new DefaultSnapshot(readNumericFields(fresh, declared), true);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError | AssertionError ignored) {
            }
            return new DefaultSnapshot(Map.of(), false);
        } finally {
            if (owner != null) exitBypass(owner);
        }
    }

    static Map<String, Field> declaredNumericFields(Class<?> storageClass) {
        return FIELDS.get(storageClass);
    }

    private static Map<String, Number> readNumericFields(Object instance, Map<String, Field> declared) {
        var result = new HashMap<String, Number>(declared.size());
        for (var entry : declared.entrySet()) {
            try {
                var raw = entry.getValue().get(instance);
                if (raw instanceof Number number) result.put(entry.getKey(), number);
            } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
            }
        }
        return Map.copyOf(result);
    }

    static boolean numericEquals(Field field, Object rawCurrent, Number baseline) {
        if (!(rawCurrent instanceof Number current)) return false;
        var type = field.getType();
        if (type == byte.class) return current.byteValue() == baseline.byteValue();
        if (type == short.class) return current.shortValue() == baseline.shortValue();
        if (type == int.class) return current.intValue() == baseline.intValue();
        if (type == long.class) return current.longValue() == baseline.longValue();
        if (type == float.class) {
            return Float.floatToRawIntBits(current.floatValue()) == Float.floatToRawIntBits(baseline.floatValue());
        }
        if (type == double.class) {
            return Double.doubleToRawLongBits(current.doubleValue()) == Double.doubleToRawLongBits(baseline.doubleValue());
        }
        return false;
    }

    static void writeNumericField(Object target, Field field, Number value) throws IllegalAccessException {
        var type = field.getType();
        if (type == byte.class) field.setByte(target, value.byteValue());
        else if (type == short.class) field.setShort(target, value.shortValue());
        else if (type == int.class) field.setInt(target, value.intValue());
        else if (type == long.class) field.setLong(target, value.longValue());
        else if (type == float.class) field.setFloat(target, value.floatValue());
        else if (type == double.class) field.setDouble(target, value.doubleValue());
    }

    private static boolean externalNamespace(String namespace) {
        return !namespace.equals("academy") && !namespace.equals("minecraft") && !namespace.equals("neoforge");
    }

    static String fieldId(ResourceLocation attachment, String field) {
        var path = new StringBuilder();
        for (var letter : field.toCharArray()) {
            if (letter == '_') path.append("__");
            else if (letter >= 'A' && letter <= 'Z') path.append('_').append(Character.toLowerCase(letter));
            else path.append(letter);
        }
        return attachment.getNamespace() + ":" + FIELD_PATH + attachment.getPath() + "/" + path;
    }

    static @Nullable ResourceLocation attachmentIdOf(ResourceLocation fieldId) {
        if (!isFieldId(fieldId)) return null;
        var path = fieldId.getPath();
        int separator = path.lastIndexOf('/');
        var attachmentPath = path.substring(FIELD_PATH.length(), separator);
        return ResourceLocation.tryBuild(fieldId.getNamespace(), attachmentPath);
    }

    public static boolean isFieldId(ResourceLocation id) {
        if (!externalNamespace(id.getNamespace()) || !id.getPath().startsWith(FIELD_PATH)) return false;
        int separator = id.getPath().lastIndexOf('/');
        return separator > FIELD_PATH.length() && id.getPath().substring(separator + 1).matches("[a-z0-9_]+");
    }

    public static List<String> catalog(ServerPlayer player) {
        var keys = new TreeSet<String>();
        try {
            for (var type : NeoForgeRegistries.ATTACHMENT_TYPES) {
                try {
                    var id = NeoForgeRegistries.ATTACHMENT_TYPES.getKey(type);
                    if (id == null || !externalNamespace(id.getNamespace())) continue;
                    var value = player.getExistingDataOrNull(type);
                    if (value != null) keys.addAll(fieldKeys(id, value).values());
                } catch (RuntimeException | LinkageError | AssertionError ignored) {
                }
            }
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
        }
        return keys.stream().limit(256).toList();
    }

    public static RestoreOutcome restoreField(ServerPlayer player, String fieldId) {
        try {
            return restoreExisting(player, fieldId);
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
            return RestoreOutcome.UNAVAILABLE;
        }
    }

    private static RestoreOutcome restoreExisting(ServerPlayer player, String fieldId) {
        if (fieldId.isBlank() || fieldId.length() > MAX_FIELD_ID_LENGTH) return RestoreOutcome.UNAVAILABLE;
        if (!(player.serverLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return RestoreOutcome.UNAVAILABLE;
        }
        var parsed = ResourceLocation.tryParse(fieldId.strip());
        if (parsed == null) return RestoreOutcome.UNAVAILABLE;
        var attachmentId = attachmentIdOf(parsed);
        if (attachmentId == null) return RestoreOutcome.UNAVAILABLE;
        var type = NeoForgeRegistries.ATTACHMENT_TYPES.get(attachmentId);
        if (type == null) return RestoreOutcome.UNAVAILABLE;
        return restoreField(player, type, attachmentId, parsed.toString());
    }

    static RestoreOutcome restoreField(IAttachmentHolder player, AttachmentType<?> type,
                                       ResourceLocation attachmentId, String normalizedId) {
        var value = player.getExistingDataOrNull(type);
        if (value == null) return RestoreOutcome.UNAVAILABLE;
        String fieldName = null;
        for (var entry : fieldKeys(attachmentId, value).entrySet()) {
            if (entry.getValue().equals(normalizedId)) {
                fieldName = entry.getKey();
                break;
            }
        }
        if (fieldName == null) return RestoreOutcome.UNAVAILABLE;
        var defaults = resolveDefaults(player, type, value.getClass(), FIELDS.get(value.getClass()));
        var outcome = restoreFieldDirect(player, value, fieldName, defaults);
        if (outcome != RestoreOutcome.UNAVAILABLE) {
            SNAPSHOTS.reset(player, normalizedId, defaults.get(fieldName));
        }
        if (outcome == RestoreOutcome.RESTORED) sync(player, type);
        return outcome;
    }

    static void sync(IAttachmentHolder player, AttachmentType<?> type) {
        enterBypass(player);
        try {
            player.syncData(type);
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
        } finally {
            exitBypass(player);
        }
    }

    static RestoreOutcome restoreFieldDirect(@Nullable Object holder, Object target,
                                             String fieldName, Map<String, Number> defaults) {
        var baseline = defaults.get(fieldName);
        var field = FIELDS.get(target.getClass()).get(fieldName);
        if (baseline == null || field == null) return RestoreOutcome.UNAVAILABLE;
        if (holder != null) enterBypass(holder);
        try {
            var current = field.get(target);
            if (numericEquals(field, current, baseline)) return RestoreOutcome.UNCHANGED;
            writeNumericField(target, field, baseline);
            return RestoreOutcome.RESTORED;
        } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
            return RestoreOutcome.UNAVAILABLE;
        } finally {
            if (holder != null) exitBypass(holder);
        }
    }

    private static boolean blocks(Object value, String field) {
        try {
            return value instanceof Storage storage
                    && storage.academy$getExternalBinding() instanceof Binding binding
                    && blocksBinding(storage, binding, field);
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
            return false;
        }
    }

    private static @Nullable Number blockedBaseline(Object value, String field) {
        try {
            if (!(value instanceof Storage storage)
                    || !(storage.academy$getExternalBinding() instanceof Binding binding)) return null;
            var baseline = binding.defaults.get(field);
            return baseline != null && blocksBinding(storage, binding, field) ? baseline : null;
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
            return null;
        }
    }

    private static boolean blocksBinding(Storage storage, Binding binding, String field) {
        var owner = binding.owner.get();
        var id = binding.keys.get(field);
        if (owner == null || id == null || isBypassedFor(owner)) return false;
        enterBypass(owner);
        try {
            return binding.policy.test(owner, id)
                    && owner.getExistingDataOrNull(binding.type) == storage;
        } finally {
            exitBypass(owner);
        }
    }

    public static int guardWrite(Object value, String field, int current, int requested) {
        return current != requested && blocks(value, field) ? current : requested;
    }

    public static long guardWrite(Object value, String field, long current, long requested) {
        return current != requested && blocks(value, field) ? current : requested;
    }

    public static float guardWrite(Object value, String field, float current, float requested) {
        return Float.floatToRawIntBits(current) != Float.floatToRawIntBits(requested)
                && blocks(value, field) ? current : requested;
    }

    public static double guardWrite(Object value, String field, double current, double requested) {
        return Double.doubleToRawLongBits(current) != Double.doubleToRawLongBits(requested)
                && blocks(value, field) ? current : requested;
    }

    public static int guardRead(Object value, String field, int current) {
        var baseline = blockedBaseline(value, field);
        return baseline != null ? baseline.intValue() : current;
    }

    public static long guardRead(Object value, String field, long current) {
        var baseline = blockedBaseline(value, field);
        return baseline != null ? baseline.longValue() : current;
    }

    public static float guardRead(Object value, String field, float current) {
        var baseline = blockedBaseline(value, field);
        return baseline != null ? baseline.floatValue() : current;
    }

    public static double guardRead(Object value, String field, double current) {
        var baseline = blockedBaseline(value, field);
        return baseline != null ? baseline.doubleValue() : current;
    }
}
