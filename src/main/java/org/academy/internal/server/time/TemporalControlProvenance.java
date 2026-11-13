package org.academy.internal.server.time;

import net.minecraft.world.entity.Entity;
import org.academy.internal.common.authority.CallerAuthority;
import java.util.Set;

/** Identifies the initiator of legacy control writes at our own public/vanilla entry points. */
public final class TemporalControlProvenance {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final Set<String> MUTATION_WRAPPERS = Set.of(
            "setCanceled", "setKeyBindingEnabled", "setPos", "setPosRaw", "setDeltaMovement", "addDeltaMovement",
            "setXRot", "setYRot", "setYHeadRot", "setYBodyRot", "setRot", "move", "push",
            "teleport", "teleportTo", "teleportRelative", "teleportSetPosition",
            "absSnapTo", "snapTo", "copyPosition", "lerpMotion", "lerpPositionAndRotationStep",
            "setPosition", "setRotation", "setEntity"
    );

    private TemporalControlProvenance() {}

    public static boolean isExternalControl() {
        return WALKER.walk(frames -> frames.filter(frame -> !infrastructure(frame))
                .findFirst().map(frame -> !trusted(frame)).orElse(true));
    }

    private static boolean infrastructure(StackWalker.StackFrame frame) {
        var caller = CallerAuthority.frame(frame);
        var name = frame.getClassName();
        var method = frame.getMethodName();
        if (caller.merged()) {
            // Sable forwards vanilla's front-view inversion through a redirect. Continue to the
            // real initiator to classify Camera.alignWithEntity by its own origin.
            if (name.equals("net.minecraft.client.Camera")
                    && method.endsWith("$sable$redirectSetRotation")
                    && frame.getDescriptor().equals("(Lnet/minecraft/client/Camera;FFF)V")
                    && CallerAuthority.isMergedFrom(caller,
                    "dev.ryanhcode.sable.neoforge.mixin.camera_rotation.CameraMixin")) return true;
            return caller.isAcademy() && (method.startsWith("academy$guard")
                    || method.contains("$academy$guard") || method.startsWith("academy$protectTemporal")
                    || method.contains("$academy$protectTemporal"));
        }
        if (caller.isAcademy() && (name.equals(TemporalControlProvenance.class.getName())
                || name.equals("org.academy.internal.server.time.TemporalMutationProtection")
                || name.equals("org.academy.internal.client.time.TemporalClientRuntime")
                || name.equals("org.academy.internal.common.entitycontrol.EntityMotionGuard"))) return true;
        if (caller.isAcademy() && (name.startsWith("org.academy.mixin.") || method.startsWith("academy$guard")
                || method.contains("$academy$guard") || method.startsWith("academy$protectTemporal")
                || method.contains("$academy$protectTemporal"))) return true;
        return (caller.isAcademy() || CallerAuthority.sameArtifact(caller, Entity.class))
                && MUTATION_WRAPPERS.contains(frame.getMethodName());
    }

    private static boolean trusted(StackWalker.StackFrame frame) {
        var caller = CallerAuthority.frame(frame);
        return caller.isAcademy() || !caller.merged() && CallerAuthority.sameArtifact(caller, Entity.class);
    }
}
