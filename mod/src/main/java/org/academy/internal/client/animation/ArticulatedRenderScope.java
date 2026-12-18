package org.academy.internal.client.animation;

import net.minecraft.client.model.geom.ModelPart;
import org.jspecify.annotations.Nullable;

public final class ArticulatedRenderScope {
    private static final int MAX_DEPTH = 16;

    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);

    private ArticulatedRenderScope() {
    }

    public static void beginHumanoidPass() {
        STATE.get().humanoidPassDepth++;
    }

    public static void endHumanoidPass() {
        State s = STATE.get();
        if (s.humanoidPassDepth > 0) {
            s.humanoidPassDepth--;
        }
    }

    public static boolean isInHumanoidPass() {
        return STATE.get().humanoidPassDepth > 0;
    }

    public static @Nullable JointBendField current() {
        State s = STATE.get();
        if (s.humanoidPassDepth <= 0) {
            return null;
        }
        return s.peek();
    }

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
