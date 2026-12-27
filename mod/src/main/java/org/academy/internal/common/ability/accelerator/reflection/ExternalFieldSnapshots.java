package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;

final class ExternalFieldSnapshots {
    private final Map<IAttachmentHolder, Map<String, Snapshot>> players = new WeakHashMap<>();

    void forget(IAttachmentHolder player) {
        players.remove(player);
    }

    void reset(IAttachmentHolder player, String id, Number baseline) {
        var snapshots = players.get(player);
        if (snapshots != null) snapshots.computeIfPresent(id,
                (key, prior) -> new Snapshot(prior.type, prior.field, baseline));
    }

    void tick(IAttachmentHolder player, List<String> rules, Function<ResourceLocation, @Nullable AttachmentType<?>> resolve) {
        if (rules.isEmpty()) {
            forget(player);
            return;
        }
        var snapshots = players.get(player);
        if (snapshots != null) snapshots.keySet().retainAll(rules);
        Set<AttachmentType<?>> changed = null;
        for (var id : rules) {
            if (id == null || !id.contains(":attachment/") || id.length() > ExternalAttachmentFields.MAX_FIELD_ID_LENGTH) continue;
            try {
                var snapshot = snapshots == null ? null : snapshots.get(id);
                if (snapshot == null) {
                    snapshot = capture(player, id, resolve);
                    if (snapshot == null) continue;
                    if (snapshots == null) players.put(player, snapshots = new HashMap<>());
                    snapshots.put(id, snapshot);
                } else if (snapshot.restoreMutation(player, id)) {
                    if (changed == null) changed = new HashSet<>();
                    changed.add(snapshot.type);
                }
            } catch (IllegalAccessException | RuntimeException | LinkageError | AssertionError ignored) {
            }
        }
        if (snapshots != null && snapshots.isEmpty()) forget(player);
        if (changed != null) for (var type : changed) ExternalAttachmentFields.sync(player, type);
    }

    private static @Nullable Snapshot capture(IAttachmentHolder player, String id,
                                              Function<ResourceLocation, @Nullable AttachmentType<?>> resolve)
            throws IllegalAccessException {
        var parsed = ResourceLocation.tryParse(id);
        if (parsed == null) return null;
        var attachment = ExternalAttachmentFields.attachmentIdOf(parsed);
        if (attachment == null) return null;
        var type = resolve.apply(attachment);
        if (type == null) return null;
        var value = player.getExistingDataOrNull(type);
        if (value == null || ExternalAttachmentFields.hasGuard(player, type, value, id)) return null;
        for (var entry : ExternalAttachmentFields.fieldKeys(attachment, value).entrySet()) {
            if (!id.equals(entry.getValue())) continue;
            var field = ExternalAttachmentFields.declaredNumericFields(value.getClass()).get(entry.getKey());
            if (field != null && field.get(value) instanceof Number baseline) return new Snapshot(type, field, baseline);
        }
        return null;
    }

    private record Snapshot(AttachmentType<?> type, Field field, Number baseline) {
        boolean restoreMutation(IAttachmentHolder player, String id) throws IllegalAccessException {
            var target = player.getExistingDataOrNull(type);
            if (!field.getDeclaringClass().isInstance(target)
                    || ExternalAttachmentFields.hasGuard(player, type, target, id)
                    || ExternalAttachmentFields.numericEquals(field, field.get(target), baseline)) return false;
            ExternalAttachmentFields.writeNumericField(target, field, baseline);
            return true;
        }
    }
}
