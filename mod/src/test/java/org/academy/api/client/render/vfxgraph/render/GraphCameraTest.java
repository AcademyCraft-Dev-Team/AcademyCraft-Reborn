package org.academy.api.client.render.vfxgraph.render;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;


final class GraphCameraTest {
    private static final float FOV = (float) Math.toRadians(70.0);
    private static final float ASPECT = 16.0f / 9.0f;

    @Test
    void extendsConventionalFarPlane() {
        var camera = cameraWithProjection(new Matrix4f().setPerspective(FOV, ASPECT, 0.05f, 32.0f));

        var extended = camera.withMinimumFarPlane(512.0f);

        assertEquals(0.05f, extended.projection().perspectiveNear(), 1.0E-3f);
        assertEquals(512.0f, extended.projection().perspectiveFar(), 0.5f);
    }

    @Test
    void extendsReversedZFarPlaneWithoutChangingNearPlane() {
        var camera = cameraWithProjection(new Matrix4f().setPerspective(FOV, ASPECT, 32.0f, 0.05f));

        var extended = camera.withMinimumFarPlane(512.0f);

        assertEquals(512.0f, extended.projection().perspectiveNear(), 0.5f);
        assertEquals(0.05f, extended.projection().perspectiveFar(), 1.0E-3f);
    }

    @Test
    void preservesSubBlockBeamOffsetsWhenExtendingFarPlane() {
        var eye = new Vec3(-10443988.5, 221.625, 9888640.5);
        var muzzle = eye.add(-1, 0.35, 1);
        var camera = GraphCamera.fromGameCamera(eye, new Matrix4f(),
                new Matrix4f().setPerspective(FOV, ASPECT, 0.05f, 32.0f));
        var expected = new Vector3f(1, -0.35f, -1);

        assertEquals(expected, camera.relativeTo(muzzle));
        assertEquals(expected, camera.withMinimumFarPlane(512.0f).relativeTo(muzzle));
    }

    private static GraphCamera cameraWithProjection(Matrix4f projection) {
        return new GraphCamera(new Vector3f(), new Matrix4f(), projection);
    }
}
