package org.academy.api.common.entitycontrol;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

public final class MentalControlFeedbackApi {
    private MentalControlFeedbackApi() {
    }

    public static void registerImmuneFeedback(ResourceLocation entityTypeId, ImmuneFeedbackProvider provider) {
        MentalControlFeedbackRegistry.register(entityTypeId, provider);
    }

    public static Component immuneFeedback(ServerPlayer controller, LivingEntity subject) {
        return MentalControlFeedbackRegistry.resolve(controller, subject,
                Component.translatable("message.academy.entity_control.protected_target"));
    }

    @FunctionalInterface
    public interface ImmuneFeedbackProvider {
        @Nullable Component feedback(ServerPlayer controller, LivingEntity subject);
    }
}
