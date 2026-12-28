package org.academy.api.server.ability;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class VectorWingActions {
    private VectorWingActions() {}

    public record BladeSegment(int blade, Vec3 start, Vec3 end, boolean blocked) {}

    public static AbilityExecutionHandle slash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                                Consumer<BladeSegment> segments) {
        return provider().slash(actor, permitted, segments);
    }

    public static AbilityExecutionHandle slash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                                Consumer<BladeSegment> segments, float damageScale) {
        return provider().slash(actor, permitted, segments, damageScale);
    }

    public static AbilityExecutionHandle dash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                               Consumer<BladeSegment> segments) {
        return provider().dash(actor, permitted, segments);
    }

    public static AbilityExecutionHandle dash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                               Consumer<BladeSegment> segments, float damageScale) {
        return provider().dash(actor, permitted, segments, damageScale);
    }

    public interface Provider {
        AbilityExecutionHandle slash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                                Consumer<BladeSegment> segments);
        AbilityExecutionHandle slash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                                Consumer<BladeSegment> segments, float damageScale);
        AbilityExecutionHandle dash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                               Consumer<BladeSegment> segments);
        AbilityExecutionHandle dash(AbilityActorContext actor, Predicate<LivingEntity> permitted,
                                               Consumer<BladeSegment> segments, float damageScale);
    }

    private static volatile @Nullable Provider provider;

    private static Provider provider() {
        return Objects.requireNonNull(provider, "VectorWingActions has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("VectorWingActions already initialized");
        provider = Objects.requireNonNull(implementation);
    }
}
