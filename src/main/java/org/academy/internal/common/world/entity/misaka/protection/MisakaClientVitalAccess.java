package org.academy.internal.common.world.entity.misaka.protection;

import net.minecraft.world.entity.Entity;

/** Keeps dedicated-server class loading independent of client networking classes. */
public final class MisakaClientVitalAccess {
    public interface Authority {
        boolean entityData(Entity entity, float incoming);
        boolean attributes(Entity entity);
        boolean serial(Entity entity, int incoming);
    }

    private static volatile Authority authority;

    private MisakaClientVitalAccess() {
    }

    public static void install(Authority candidate) {
        Class<?> caller = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass();
        if (!caller.getName().equals("org.academy.internal.client.misaka.MisakaClientLifecycleGuard")
                || caller.getClassLoader() != MisakaClientVitalAccess.class.getClassLoader()
                || candidate.getClass().getNestHost() != caller) throw new SecurityException("Untrusted client vital authority");
        authority = candidate;
    }

    public static boolean isAuthenticEntityData(Entity entity, float incoming) {
        Authority current = authority;
        return current != null && current.entityData(entity, incoming);
    }

    public static boolean isAuthenticAttributeUpdate(Entity entity) {
        Authority current = authority;
        return current != null && current.attributes(entity);
    }

    public static boolean isAuthenticSerial(Entity entity, int incoming) {
        Authority current = authority;
        return current != null && current.serial(entity, incoming);
    }
}
