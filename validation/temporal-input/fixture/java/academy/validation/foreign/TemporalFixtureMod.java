package academy.validation.foreign;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/** Deliberately separate artifact: its callers must never inherit Academy's authority. */
@Mod(TemporalFixtureMod.ID)
@EventBusSubscriber(modid = TemporalFixtureMod.ID, value = Dist.CLIENT)
public final class TemporalFixtureMod {
    public static final String ID = "academy_temporal_fixture";
    public static volatile boolean attacking;
    public static volatile int rawKeyAttempts;
    public static volatile int rawMouseAttempts;
    public static volatile int inputAttempts;
    public static volatile int cameraAttempts;
    public static volatile boolean offsetCamera;
    public static volatile boolean replaceAttack;
    public static volatile boolean cancelKeybinds;
    public static volatile boolean consumeRawInput;
    public static volatile int blockedKey = InputConstants.UNKNOWN.getValue();
    public static volatile int replacementAttempts;
    private static final KeyMapping SHARED = new KeyMapping("key.academy_temporal_fixture.shared",
            InputConstants.KEY_R, new KeyMapping.Category(Identifier.fromNamespaceAndPath(ID, "input")));

    public static void attack(boolean enabled) { attacking = enabled; }

    public static void blockKey(int key) { blockedKey = key; }

    public static KeyMapping sharedMapping() { return SHARED; }

    @SubscribeEvent
    public static void registerMappings(RegisterKeyMappingsEvent event) {
        event.register(SHARED);
    }
}
