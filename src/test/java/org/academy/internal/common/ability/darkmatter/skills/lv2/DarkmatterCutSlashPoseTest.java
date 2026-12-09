package org.academy.internal.common.ability.darkmatter.skills.lv2;

import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterCut.Server.encodeSlashPoseRoll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DarkmatterCutSlashPoseTest {
    private static final double EPSILON = 1.0e-6;

    @Test
    void forehandPreservesInRangeAnglesAndWrapsOutsideAngles() {
        float pi = (float) Math.PI;
        for (float roll : new float[]{radians(-179), radians(-45), 0.0f, radians(45), pi}) {
            assertEquals(roll, encodeSlashPoseRoll(roll, 1));
        }
        assertEquals(pi, encodeSlashPoseRoll(-pi, 1));
        assertEquals(0.0f, encodeSlashPoseRoll(-0.0f, 1));
        assertEquals(radians(-135), encodeSlashPoseRoll(radians(225), 1), EPSILON);
        assertEquals(radians(135), encodeSlashPoseRoll(radians(-225), 1), EPSILON);
        assertEquals(radians(45), encodeSlashPoseRoll(radians(765), 1), EPSILON);
        assertEquals(radians(45), encodeSlashPoseRoll(radians(45), 0));
    }

    @Test
    void backhandStartsAtOppositeEndOfTheSamePlane() {
        for (float roll : new float[]{0.0f, radians(45), radians(-45), radians(62), radians(-62), Float.MAX_VALUE}) {
            float forehand = encodeSlashPoseRoll(roll, 1);
            float backhand = encodeSlashPoseRoll(roll, -1);
            assertVector(forehand, Math.cos(roll), -Math.sin(roll));
            assertVector(backhand, -Math.cos(forehand), Math.sin(forehand));
            assertTrue(backhand > -(float) Math.PI && backhand <= (float) Math.PI);
        }
    }

    @Test
    void sixWingsMirroredCutReturnsFromUpperLeftToLowerRight() {
        float roll = radians(-45);
        float first = encodeSlashPoseRoll(roll, 1);
        float delayed = encodeSlashPoseRoll(-roll, -1);
        double diagonal = Math.sqrt(0.5);

        assertEquals(radians(-135), delayed, EPSILON);
        assertVector(first, diagonal, diagonal);
        assertVector(first + Math.PI, -diagonal, -diagonal);
        assertVector(delayed, -diagonal, diagonal);
        assertVector(delayed + Math.PI, diagonal, -diagonal);
    }

    @Test
    void nonFiniteRollsEncodeAsZeroInBothDirections() {
        for (float roll : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertEquals(0.0f, encodeSlashPoseRoll(roll, 1));
            assertEquals(0.0f, encodeSlashPoseRoll(roll, -1));
        }
    }

    @Test
    void exposesBothPoseOverloadsWithoutAlternatingHandState() throws NoSuchMethodException {
        var server = DarkmatterCut.Server.class;
        assertThrows(NoSuchFieldException.class, () -> server.getDeclaredField("LAST_SLASH_HAND"));
        for (var method : new Method[]{
                server.getMethod("playSlashPose", ServerPlayer.class, float.class),
                server.getMethod("playSlashPose", ServerPlayer.class, float.class, int.class)
        }) {
            assertTrue(Modifier.isStatic(method.getModifiers()));
            assertEquals(void.class, method.getReturnType());
        }
    }

    private static void assertVector(double roll, double x, double y) {
        assertEquals(x, Math.cos(roll), EPSILON);
        assertEquals(y, -Math.sin(roll), EPSILON);
    }

    private static float radians(double degrees) {
        return (float) Math.toRadians(degrees);
    }
}
