package academy.validation.foreign;

import net.neoforged.fml.common.Mod;

/** Deliberately separate artifact: its callers must never inherit Academy's authority. */
@Mod(TemporalFixtureMod.ID)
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
    public static volatile int replacementAttempts;

    public static void attack(boolean enabled) { attacking = enabled; }
}
