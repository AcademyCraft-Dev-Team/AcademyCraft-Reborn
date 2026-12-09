package org.academy.internal.client.animation;

import net.minecraft.client.model.geom.ModelPart;
import org.jspecify.annotations.Nullable;

/**
 * Thread-local render scope gating curved-joint compilation strictly to {@link net.minecraft.client.model.HumanoidModel}
 * render passes (preventing vanilla first-person {@code Model.Simple} hands from ever reading stale third-person bends!)
 * and restricting inheritance strictly to zero-offset clothing overlay children ({@code jacket}, {@code sleeve}, {@code pants}).
 */
public final class ArticulatedRenderScope {
    private static final int MAX_DEPTH = 16;

    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);

    private ArticulatedRenderScope() {
    }

    /** Enters a HumanoidModel renderToBuffer pass (player skin or armor). Pair with {@link #endHumanoidPass()}. */
    public static void beginHumanoidPass() {
        STATE.get().humanoidPassDepth++;
    }

    /** Exits a HumanoidModel renderToBuffer pass. */
    public static void endHumanoidPass() {
        State s = STATE.get();
        if (s.humanoidPassDepth > 0) {
            s.humanoidPassDepth--;
        }
    }

    public static boolean isInHumanoidPass() {
        return STATE.get().humanoidPassDepth > 0;
    }

    /** Returns the active bend field for the currently compiling ModelPart, or null if rigid. */
    public static @Nullable JointBendField current() {
        State s = STATE.get();
        if (s.humanoidPassDepth <= 0) {
            return null;
        }
        return s.peek();
    }

    /**
     * Pushes either this part's own active bend field or (for zero-offset overlay children like
     * {@code jacket}/{@code sleeve}/{@code pants}) inherits the parent's bend field.
     * Non-zero-offset custom child parts (e.g. third-party mod attachments) receive {@code null}
     * so they are never deformed in the wrong coordinate frame!
     *
     * @return {@code true} if an entry was pushed (caller MUST call {@link #pop()} in a {@code finally} block)
     */
    public static boolean enterPart(ModelPart part, @Nullable JointBendField ownField) {
        State s = STATE.get();
        if (s.humanoidPassDepth <= 0) {
            return false;
        }
        JointBendField effective;
        if (ownField != null && ownField.isActive()) {
            effective = ownField;
        } else {
            JointBendField parent = s.peek();
            // Only zero-offset, zero-rotation overlay children (jacket/sleeve/pants) inherit parent bend!
            effective = (parent != null && isZeroOffsetOverlay(part)) ? parent : null;
        }
        return s.push(effective);
    }

    public static void pop() {
        STATE.get().pop();
    }

    private static boolean isZeroOffsetOverlay(ModelPart part) {
        return Math.abs(part.x) < 1.0e-4f
                && Math.abs(part.y) < 1.0e-4f
                && Math.abs(part.z) < 1.0e-4f
                && Math.abs(part.xRot) < 1.0e-4f
                && Math.abs(part.yRot) < 1.0e-4f
                && Math.abs(part.zRot) < 1.0e-4f;
    }

    private static final class State {
        private final @Nullable JointBendField[] items = new JointBendField[MAX_DEPTH];
        private int depth = 0;
        private int humanoidPassDepth = 0;

        @Nullable JointBendField peek() {
            return depth > 0 ? items[depth - 1] : null;
        }

        boolean push(@Nullable JointBendField field) {
            if (depth >= MAX_DEPTH) {
                return false;
            }
            items[depth++] = field;
            return true;
        }

        void pop() {
            if (depth > 0) {
                items[--depth] = null;
            }
        }
    }
}
