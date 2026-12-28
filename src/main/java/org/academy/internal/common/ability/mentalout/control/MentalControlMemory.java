package org.academy.internal.common.ability.mentalout.control;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.academy.api.common.entitycontrol.MentalRosterRole;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public final class MentalControlMemory {
    public static final String TAG_PREFIX = "academy.mentalout_controlled_by.";

    private MentalControlMemory() {
    }

    public static void remember(@Nullable ServerPlayer controller, LivingEntity subject) {
        if (controller == null || !(subject instanceof Mob) || MentalControlRuntime.isProtectedTarget(subject)) {
            return;
        }
        subject.addTag(tag(controller.getUUID()));
    }

    /**
     * Removes the persistent recall marker after the controller explicitly releases a subject.
     */
    public static void forget(@Nullable ServerPlayer controller, @Nullable LivingEntity subject) {
        if (controller == null || subject == null) return;
        subject.removeTag(tag(controller.getUUID()));
        setRole(controller, subject, MentalRosterRole.GENERAL);
    }

    public static MentalRosterRole role(ServerPlayer controller, LivingEntity subject) {
        if (!(subject instanceof Mob)) return MentalRosterRole.GENERAL;
        for (var role : MentalRosterRole.values()) {
            if (role != MentalRosterRole.GENERAL && subject.entityTags().contains(roleTag(controller, role))) return role;
        }
        return MentalRosterRole.GENERAL;
    }

    public static void setRole(ServerPlayer controller, LivingEntity subject, MentalRosterRole selected) {
        if (!(subject instanceof Mob)) return;
        for (var role : MentalRosterRole.values()) {
            if (role == MentalRosterRole.GENERAL) continue;
            if (role == selected) subject.addTag(roleTag(controller, role));
            else subject.removeTag(roleTag(controller, role));
        }
    }

    private static String roleTag(ServerPlayer controller, MentalRosterRole role) {
        return tag(controller.getUUID()) + "." + role.id();
    }

    public static boolean wasControlledBy(@Nullable Mob subject, @Nullable UUID controllerId) {
        return subject != null && controllerId != null && subject.entityTags().contains(tag(controllerId));
    }

    public static String tag(UUID controllerId) {
        return TAG_PREFIX + controllerId;
    }
}
