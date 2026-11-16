package org.academy.internal.common.ability.accelerator.reflection;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.authority.CallerAuthority;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Guards auxiliary numeric health storage using fields and their entity owner, without calling extension methods. */
public final class VectorHealthFields {
    private static final ClassValue<List<Field>> OWNER_FIELDS = new ClassValue<>() {
        @Override protected List<Field> computeValue(Class<?> type) {
            var fields = new ArrayList<Field>();
            for (var parent = type; parent != null && parent != Object.class; parent = parent.getSuperclass()) {
                for (var field : parent.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) && !field.getType().isPrimitive()
                            && field.trySetAccessible()) fields.add(field);
                }
            }
            return List.copyOf(fields);
        }
    };

    private VectorHealthFields() {}

    public static float guardFloat(Object storage, float current, float requested, int direction) {
        return (towardDeath(Float.compare(requested, current), direction) || !Float.isFinite(requested))
                && protects(storage) ? current : requested;
    }

    public static double guardDouble(Object storage, double current, double requested, int direction) {
        return (towardDeath(Double.compare(requested, current), direction) || !Double.isFinite(requested))
                && protects(storage) ? current : requested;
    }

    public static int guardInt(Object storage, int current, int requested, int direction) {
        return towardDeath(Integer.compare(requested, current), direction) && protects(storage) ? current : requested;
    }

    public static long guardLong(Object storage, long current, long requested, int direction) {
        return towardDeath(Long.compare(requested, current), direction) && protects(storage) ? current : requested;
    }

    public static int guardByte(Object storage, int current, int requested, int direction) {
        return guardInt(storage, (byte) current, (byte) requested, direction);
    }

    public static int guardShort(Object storage, int current, int requested, int direction) {
        return guardInt(storage, (short) current, (short) requested, direction);
    }

    public static int guardChar(Object storage, int current, int requested, int direction) {
        return guardInt(storage, (char) current, (char) requested, direction);
    }

    private static boolean towardDeath(int change, int direction) {
        return change != 0 && (direction == 0 || Integer.signum(change) == direction);
    }

    private static boolean protects(Object storage) {
        if (storage instanceof Entity && platformStateWrite()) return false;
        var owner = owner(storage);
        return owner instanceof ServerPlayer player && (VectorHealthLedger.isArmed(player)
                || player.level().getServer().isSameThread()
                && VectorReflection.Server.usesFullInstanceProtection(player));
    }

    private static boolean platformStateWrite() {
        var caller = CallerAuthority.first(frame -> frame.getDeclaringClass() == VectorHealthFields.class);
        return caller.isOriginalClass(Entity.class) || caller.isOriginalClass(LivingEntity.class)
                || caller.isOriginalClass(Player.class) || caller.isOriginalClass(ServerPlayer.class)
                || caller.isOriginalClass(VectorReflection.Server.class)
                || caller.isOriginalClass(VectorReflectionRuntime.class);
    }

    private static @Nullable Entity owner(Object storage) {
        if (storage instanceof Entity entity) return entity;
        Entity owner = null;
        for (var field : OWNER_FIELDS.get(storage.getClass())) {
            try {
                if (field.get(storage) instanceof Entity entity) {
                    if (owner != null && owner != entity) return null;
                    owner = entity;
                }
            } catch (IllegalAccessException ignored) {
                // Inaccessible storage has no established owner.
            }
        }
        return owner;
    }
}
