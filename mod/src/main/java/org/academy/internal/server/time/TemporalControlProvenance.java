package org.academy.internal.server.time;

import net.minecraft.world.entity.Entity;
import net.neoforged.fml.loading.FMLLoader;
import org.academy.AcademyCraft;
import org.academy.internal.common.authority.CallerAuthority;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class TemporalControlProvenance {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final ClassValue<Map<String, String>> MIXIN_SOURCES = new ClassValue<>() {
        @Override
        protected Map<String, String> computeValue(Class<?> type) {
            var sources = new HashMap<String, String>();
            for (var method : type.getDeclaredMethods()) {
                var merged = method.getDeclaredAnnotation(MixinMerged.class);
                if (merged != null) {
                    var descriptor = MethodType.methodType(
                            method.getReturnType(), method.getParameterTypes()).descriptorString();
                    sources.put(method.getName() + descriptor, merged.mixin());
                }
            }
            return Map.copyOf(sources);
        }
    };
    private static final Map<String, Boolean> SHOULDER_CAMERA_SOURCES = new ConcurrentHashMap<>();
    private static final Set<String> MUTATION_WRAPPERS = Set.of(
            "setCanceled", "setKeyBindingEnabled", "setPos", "setPosRaw", "setDeltaMovement", "addDeltaMovement",
            "setXRot", "setYRot", "setYHeadRot", "setYBodyRot", "setRot", "move", "push",
            "setPosition", "setRotation", "setEntity",
            "teleport", "teleportTo", "teleportRelative", "teleportSetPosition",
            "absSnapTo", "snapTo", "copyPosition", "lerpMotion", "lerpPositionAndRotationStep"
    );

    private TemporalControlProvenance() {
    }

    public static boolean isExternalControl() {
        return WALKER.walk(frames -> frames.filter(frame -> !infrastructure(frame))
                .limit(1).allMatch(frame -> !trusted(frame)));
    }

    public static boolean isExternalCameraControl(boolean shoulderView) {
        return WALKER.walk(frames -> frames.map(CallerAuthority::frame)
                .filter(caller -> !cameraInfrastructure(caller))
                .limit(1).allMatch(caller -> !caller.isAcademy()
                        && (caller.merged() || !CallerAuthority.sameArtifact(caller, Entity.class))
                        && !cameraProvider(caller, shoulderView)));
    }

    private static boolean cameraInfrastructure(CallerAuthority.Caller caller) {
        var declaringClass = caller.declaringClass();
        if (declaringClass == null) return false;
        if (caller.isAcademy()) {
            if (caller.merged()) return caller.method().contains("academy$guardCamera");
            return declaringClass == TemporalControlProvenance.class
                    || declaringClass.getName().equals("org.academy.internal.client.time.TemporalClientRuntime");
        }
        if (caller.merged() || !CallerAuthority.sameArtifact(caller, Entity.class)) return false;
        var type = declaringClass.getName();
        return type.equals("net.minecraft.client.Camera") && MUTATION_WRAPPERS.contains(caller.method())
                || type.equals("net.minecraft.client.Minecraft") && caller.method().equals("setCameraEntity");
    }

    private static boolean cameraProvider(CallerAuthority.Caller caller, boolean shoulderView) {
        var type = caller.declaringClass();
        if (type == null) return false;
        var name = caller.merged() ? MIXIN_SOURCES.get(type).get(caller.method() + caller.descriptor()) : type.getName();
        if (name == null) return false;
        if (name.startsWith("org.academy.addon.")) return ownedBy(name, "academy_addon");
        return shoulderView && caller.merged() && type.getName().equals("net.minecraft.client.Camera")
                && SHOULDER_CAMERA_SOURCES.computeIfAbsent(name, source -> ownedBy(source, "shouldersurfing"));
    }

    private static boolean ownedBy(String name, String modId) {
        var mods = FMLLoader.getLoadingModList();
        var owner = mods.getModFileById(modId);
        var path = name.replace('.', '/') + ".class";
        return owner != null && Files.isRegularFile(owner.getFile().findResource(path))
                && mods.getModFiles().stream().noneMatch(file -> file.getFile() != owner.getFile()
                        && Files.isRegularFile(file.getFile().findResource(path)));
    }

    private static boolean infrastructure(StackWalker.StackFrame frame) {
        var name = frame.getClassName();
        if (name.equals(TemporalControlProvenance.class.getName())
                || name.equals("org.academy.internal.server.time.TemporalMutationProtection")
                || name.equals("org.academy.internal.client.time.TemporalClientRuntime")
                || name.equals("org.academy.api.client.input.TemporalInputAccess")
                || name.equals("org.academy.internal.client.time.TemporalInputAccessBridge")
                || name.equals("org.academy.internal.common.entitycontrol.EntityMotionGuard")) return true;
        var method = frame.getMethodName();
        if (name.startsWith("org.academy.mixin.") || method.startsWith("academy$guard")
                || method.contains("$academy$guard") || method.startsWith("academy$protectTemporal")
                || method.contains("$academy$protectTemporal")) return true;
        return (name.startsWith("net.minecraft.") || name.startsWith("org.academy."))
                && MUTATION_WRAPPERS.contains(frame.getMethodName());
    }

    private static boolean trusted(StackWalker.StackFrame frame) {
        var caller = frame.getDeclaringClass();
        var mixedSource = MIXIN_SOURCES.get(caller).get(frame.getMethodName() + frame.getDescriptor());
        if (mixedSource != null) return mixedSource.startsWith("org.academy.");
        if (caller.getName().startsWith("net.minecraft.")) return true;
        try {
            var source = caller.getProtectionDomain().getCodeSource();
            var academy = AcademyCraft.class.getProtectionDomain().getCodeSource();
            return source != null && academy != null
                    && Objects.equals(source.getLocation(), academy.getLocation());
        } catch (SecurityException ignored) {
            return false;
        }
    }
}
