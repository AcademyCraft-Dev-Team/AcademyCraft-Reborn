package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** Only deals with existing, mutable numerical entity attachments. */
public final class ExternalAttachmentFields {
    private static final String FIELD_PATH = "attachment/";
    private static final ClassValue<Map<String, Field>> FIELDS = new ClassValue<>() {
        @Override
        protected Map<String, Field> computeValue(Class<?> type) {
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

    public interface Storage {
        Object academy$getExternalBinding();
        void academy$setExternalBinding(Object binding);
    }

    private record Binding(WeakReference<ServerPlayer> owner, AttachmentType<?> type,
                           Map<String, String> keys) {
    }

    public static void observe(ServerPlayer player, AttachmentType<?> type, Object value) {
        if (!(value instanceof Storage storage) || !player.level().getServer().isSameThread()) return;
        if (storage.academy$getExternalBinding() instanceof Binding binding
                && binding.owner.get() == player && binding.type == type) return;
        var id = NeoForgeRegistries.ATTACHMENT_TYPES.getKey(type);
        if (id == null || !externalNamespace(id.getNamespace())) return;
        var keys = new HashMap<String, String>();
        for (var field : FIELDS.get(value.getClass()).keySet()) {
            keys.put(field, fieldId(id, field));
        }
        if (!keys.isEmpty()) storage.academy$setExternalBinding(new Binding(
                new WeakReference<>(player), type, Map.copyOf(keys)));
    }

    private static boolean externalNamespace(String namespace) {
        return !namespace.equals("academy") && !namespace.equals("minecraft") && !namespace.equals("neoforge");
    }

    static String fieldId(Identifier attachment, String field) {
        // Escape upper-case letters and underscores without collapsing distinct Java field names.
        var path = new StringBuilder();
        for (var letter : field.toCharArray()) {
            if (letter == '_') path.append("__");
            else if (letter >= 'A' && letter <= 'Z') path.append('_').append(Character.toLowerCase(letter));
            else path.append(letter);
        }
        return attachment.getNamespace() + ":" + FIELD_PATH + attachment.getPath() + "/" + path;
    }

    public static boolean isFieldId(Identifier id) {
        if (!externalNamespace(id.getNamespace()) || !id.getPath().startsWith(FIELD_PATH)) return false;
        int separator = id.getPath().lastIndexOf('/');
        return separator > FIELD_PATH.length() && id.getPath().substring(separator + 1).matches("[a-z0-9_]+");
    }

    public static List<String> catalog(ServerPlayer player) {
        var keys = new TreeSet<String>();
        for (var type : NeoForgeRegistries.ATTACHMENT_TYPES) {
            var value = player.getExistingDataOrNull(type);
            if (!(value instanceof Storage storage)) continue;
            observe(player, type, storage);
            if (storage.academy$getExternalBinding() instanceof Binding binding && binding.owner.get() == player
                    && binding.type == type) keys.addAll(binding.keys.values());
        }
        return keys.stream().limit(256).toList();
    }

    public static boolean active(ServerPlayer player) {
        return Skills.REFLECTION_FILTER.get().isEnabled(player) && VectorReflection.Server.isActive(player);
    }

    private static boolean blocks(Object value, String field) {
        if (!(value instanceof Storage storage) || !(storage.academy$getExternalBinding() instanceof Binding binding)) {
            return false;
        }
        var owner = binding.owner.get();
        var id = binding.keys.get(field);
        return owner != null && id != null && owner.level().getServer().isSameThread()
                && active(owner) && ReflectionFilter.Server.getOrCreateData(owner).isExternalFieldBlocked(id)
                && owner.getExistingDataOrNull(binding.type) == storage;
    }

    public static int guard(Object value, String field, int current, int requested) {
        return current != requested && blocks(value, field) ? current : requested;
    }

    public static long guard(Object value, String field, long current, long requested) {
        return current != requested && blocks(value, field) ? current : requested;
    }

    public static float guard(Object value, String field, float current, float requested) {
        return Float.floatToRawIntBits(current) != Float.floatToRawIntBits(requested)
                && blocks(value, field) ? current : requested;
    }

    public static double guard(Object value, String field, double current, double requested) {
        return Double.doubleToRawLongBits(current) != Double.doubleToRawLongBits(requested)
                && blocks(value, field) ? current : requested;
    }
}
