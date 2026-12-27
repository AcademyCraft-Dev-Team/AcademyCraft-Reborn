package org.academy.api.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.thread.ReentrantBlockableEventLoop;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.gui.environment.UiEnvironment;
import org.academy.api.common.ability.Skill;

public final class ClientUtil {
    private ClientUtil() {
    }

    public static boolean hasScreen() {
        return Minecraft.getInstance().screen != null;
    }

    public static boolean hasNoScreen() {
        return Minecraft.getInstance().screen == null;
    }

    public static boolean lacksSkill(Skill skill) {
        return !AbilitySystemClient.LEARNED_SKILLS.contains(skill);
    }

    public static float animationFactor(float animationDuration) {
        return UiEnvironment.get().frameDeltaTicks() / animationDuration;
    }

    public static double animationFactor(double animationDuration) {
        return UiEnvironment.get().frameDeltaTicks() / animationDuration;
    }

    private static final ResourceLocation UI_SELECT_SOUND = ResourceLocation.fromNamespaceAndPath("academy", "select");

    public static void playDownSound() {
        var minecraft = Minecraft.getInstance();
        BuiltInRegistries.SOUND_EVENT.getOptional(UI_SELECT_SOUND)
                .ifPresent(sound -> minecraft.getSoundManager().play(
                        SimpleSoundInstance.forUI(sound, 1.0F)
                ));
    }

    public static ReentrantBlockableEventLoop<?> getRenderEventLoop() {
        return Minecraft.getInstance();
    }

    public static ReentrantBlockableEventLoop<?> getMainEventLoop() {
        return Minecraft.getInstance();
    }

    public static boolean isControlKey(
            int key, int scancode, int modifiers
    ) {
        var options = Minecraft.getInstance().options;
        var isHotbarKey = false;
        for (var hotbarKey : options.keyHotbarSlots) {
            if (hotbarKey.matches(key, scancode)) {
                isHotbarKey = true;
                break;
            }
        }
        var isMovementKey
                = options.keyUp.matches(key, scancode)
                || options.keyDown.matches(key, scancode)
                || options.keyLeft.matches(key, scancode)
                || options.keyRight.matches(key, scancode)
                || options.keyJump.matches(key, scancode)
                || options.keyShift.matches(key, scancode)
                || options.keySprint.matches(key, scancode);
        return isHotbarKey || isMovementKey;
    }
}
