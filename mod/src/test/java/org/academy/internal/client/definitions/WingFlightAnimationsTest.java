package org.academy.internal.client.definitions;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.cache.animation.BakedAnimations;
import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.loading.loader.GeckoLibGsonLoader;
import com.geckolib.loading.math.MathParser;
import com.geckolib.renderer.base.GeoRenderState;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.internal.common.ability.accelerator.Accelerator;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class WingFlightAnimationsTest {
    private static final float EPSILON = 0.0001f;
    private static @Nullable BakedGeoModel rig;
    private static @Nullable BakedAnimations clips;

    @BeforeAll
    static void loadAuthoredGeckoResources() throws IOException {
        var loader = new GeckoLibGsonLoader();
        rig = loader.bakeGeckoLibModelFile(WingFlightAnimations.RESOURCE,
                resource("models/entity/wing_flight.geo.json"));
        clips = loader.bakeGeckoLibAnimationsFile(WingFlightAnimations.RESOURCE,
                resource("animations/entity/wing_flight.animation.json"), MathParser.create());
    }

    private static void assertPoseEquals(Map<String, BoneSnapshot> expected, Map<String, BoneSnapshot> actual) {
        assertEquals(expected.keySet(), actual.keySet());
        expected.forEach((name, bone) -> {
            var other = actual.get(name);
            assertEquals(bone.getRotX(), other.getRotX(), EPSILON, name);
            assertEquals(bone.getRotY(), other.getRotY(), EPSILON, name);
            assertEquals(bone.getRotZ(), other.getRotZ(), EPSILON, name);
            assertEquals(bone.getTranslateX(), other.getTranslateX(), EPSILON, name);
            assertEquals(bone.getTranslateY(), other.getTranslateY(), EPSILON, name);
            assertEquals(bone.getTranslateZ(), other.getTranslateZ(), EPSILON, name);
        });
    }

    private static HumanoidModel<HumanoidRenderState> humanoid() {
        return new HumanoidModel<>(LayerDefinition.create(
                HumanoidModel.createMesh(CubeDeformation.NONE, 0.0f), 64, 64).bakeRoot());
    }

    private static Map<String, BoneSnapshot> sample(String name, double seconds) {
        var animations = Objects.requireNonNull(clips);
        return WingFlightAnimations.sample(Objects.requireNonNull(rig),
                Objects.requireNonNull(animations.getAnimation(name)), seconds, new GeoRenderState.Impl());
    }

    private static JsonObject resource(String path) throws IOException {
        try (var stream = WingFlightAnimationsTest.class.getResourceAsStream("/assets/academy/geckolib/" + path)) {
            assertNotNull(stream, path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void loadsTheCompleteAuthoredRigAndEveryFlightPhase() {
        var model = Objects.requireNonNull(rig);
        assertEquals(9, model.boneLookup().get().size());
        var armParent = model.getBone("rightArm").orElseThrow().parent();
        assertNotNull(armParent);
        assertEquals("body", armParent.name());
        var bodyParent = model.getBone("body").orElseThrow().parent();
        assertNotNull(bodyParent);
        assertEquals("torso", bodyParent.name());
        var legParent = model.getBone("ringhtLeg").orElseThrow().parent();
        assertNotNull(legParent);
        assertEquals("legs", legParent.name());
        var animations = Objects.requireNonNull(clips);
        assertEquals(5, animations.animations().size());
        for (var phase : WingFlightAnimationTimeline.Phase.values()) {
            var name = WingFlightAnimations.clipName(phase);
            if (phase == WingFlightAnimationTimeline.Phase.IDLE) assertNull(name);
            else {
                assertNotNull(name, phase.name());
                assertNotNull(animations.getAnimation(name), phase.name());
            }
        }
        var slow = animations.getAnimation("startFlyingSlow");
        assertNotNull(slow);
        assertEquals(0.5, slow.length(), EPSILON);
        var fast = animations.getAnimation("startFlyingFast");
        assertNotNull(fast);
        assertEquals(1.0, fast.length(), EPSILON);
        var quit = animations.getAnimation("quitFlingFast");
        assertNotNull(quit);
        assertEquals(0.5, quit.length(), EPSILON);
    }

    @Test
    void evaluatesOriginalAxesAndIntermediateFastFlightKeysWithGeckoLib() {
        var fast = sample("flyingFast", 0.2917);
        assertEquals(Math.toRadians(72.5), fast.get("all").getRotX(), EPSILON);
        assertEquals(Math.toRadians(-65.0), fast.get("head").getRotX(), EPSILON);
        assertEquals(Math.toRadians(-1.0563), fast.get("ringhtLeg").getRotY(), EPSILON);
        assertEquals(Math.toRadians(7.266), fast.get("ringhtLeg").getRotZ(), EPSILON);
        assertEquals(Math.toRadians(7.4174), fast.get("leftLeg").getRotX(), EPSILON);
        var slow = sample("startFlyingSlow", 0.5);
        assertEquals(Math.toRadians(20.0), sample("flyingSlow", 0.0).get("all").getRotX(), EPSILON);
        assertEquals(Math.toRadians(2.0399), slow.get("rightArm").getRotY(), EPSILON);
        assertEquals(Math.toRadians(22.3809), slow.get("rightArm").getRotZ(), EPSILON);
    }

    @Test
    void transitionsMeetAtTheSamePoseAndEaseIntoTheTurn() {
        var slow = sample("flyingSlow", 0);
        var fast = sample("flyingFast", 0);
        assertPoseEquals(slow, sample("startFlyingSlow", 0.5));
        assertPoseEquals(slow, sample("startFlyingFast", 0));
        assertPoseEquals(fast, sample("startFlyingFast", 1));
        assertPoseEquals(fast, sample("quitFlingFast", 0));
        assertPoseEquals(slow, sample("quitFlingFast", 0.5));

        var quarter = sample("startFlyingFast", 0.25).get("all");
        var weight = (1 - Math.cos(Math.PI / 4)) / 2;
        assertEquals(Math.toRadians(20 + 52.5 * weight), quarter.getRotX(), EPSILON);
        assertEquals(1 + 12 * weight, quarter.getTranslateZ(), EPSILON);
    }

    @Test
    void loopsAndReversesTheAuthoredClipsWithoutLosingSubtickPrecision() {
        var first = sample("flyingFast", 0.2917);
        var repeated = sample("flyingFast", 8.2917);
        assertEquals(first.get("leftLeg").getRotX(), repeated.get("leftLeg").getRotX(), EPSILON);
        var stop = new WingFlightAnimationTimeline.Playback(
                WingFlightAnimationTimeline.Phase.STOP_FLYING_SLOW, 0.25f);
        var stopClip = WingFlightAnimations.clipName(stop.phase());
        assertNotNull(stopClip);
        var reversed = sample(stopClip, stop.clipTimeSeconds());
        var middle = sample("startFlyingSlow", 0.25);
        assertEquals(middle.get("rightArm").getRotZ(), reversed.get("rightArm").getRotZ(), EPSILON);
    }

    @Test
    void keepsFeetPivotAndTargetLimbOffsetsWhenRetargeting() {
        var model = humanoid();
        model.rightArm.y = 2.5f;
        var fast = sample("flyingFast", 0.0);
        GeckoPlayerModelAdapter.apply(model, fast);
        var angle = Math.toRadians(72.5);
        assertEquals(24.0 * (1.0 - Math.cos(angle)), model.root().y, EPSILON);
        assertEquals(13.0 - 24.0 * Math.sin(angle), model.root().z, EPSILON);
        assertEquals(2.75f, model.rightArm.y, EPSILON);
        assertEquals(-4.75f, model.rightArm.x, EPSILON);
        assertEquals(Math.toRadians(25.0), model.rightLeg.xRot, EPSILON);
    }

    @Test
    void preservesIntermediateTorsoAndBodyHierarchy() {
        var model = humanoid();
        var pose = sample("startFlyingSlow", 0.0);
        pose.get("torso").setTranslation(2.0f, 3.0f, 4.0f);
        pose.get("body").setTranslation(1.0f, 0.0f, 0.0f);
        GeckoPlayerModelAdapter.apply(model, pose);
        assertEquals(2.0f, model.head.x, EPSILON);
        assertEquals(-3.0f, model.head.y, EPSILON);
        assertEquals(4.0f, model.head.z, EPSILON);
        assertEquals(-2.0f, model.rightArm.x, EPSILON);
        assertEquals(-1.0f, model.rightArm.y, EPSILON);
        assertEquals(-1.9f, model.rightLeg.x, EPSILON);
        assertEquals(12.0f, model.rightLeg.y, EPSILON);
    }

    @Test
    void attachesTheWingShoulderToTheFastFlightBodyInsteadOfTheStandingRendererRoot() {
        HumanoidSurfacePose.beginFrame();
        try {
            var model = humanoid();
            var snapshots = sample("flyingFast", 0.0);
            GeckoPlayerModelAdapter.apply(model, snapshots);
            HumanoidSurfacePose.captureRoot(17, new Matrix4f());
            HumanoidSurfacePose.capture(17, model);
            var legArmor = humanoid();
            legArmor.body.visible = false;
            legArmor.head.visible = false;
            HumanoidSurfacePose.capture(17, legArmor);
            var shoulder = Accelerator.Client.WingAvatarRegistry.bodyEntries().get(17)
                    .transformPosition(new Vector3f(0, .30f, .12f));
            var fallback = GeckoPlayerModelAdapter.applyTorso(new Matrix4f(), snapshots)
                    .transformPosition(new Vector3f(0, .30f, .12f));
            assertEquals(shoulder.x, fallback.x, EPSILON);
            assertEquals(shoulder.y, fallback.y, EPSILON);
            assertEquals(shoulder.z, fallback.z, EPSILON);
            var angle = Math.toRadians(72.5);
            assertEquals(1.5 - 1.2 * Math.cos(angle) - .12 * Math.sin(angle), shoulder.y, EPSILON);
            assertEquals(.8125 - 1.2 * Math.sin(angle) + .12 * Math.cos(angle), shoulder.z, EPSILON);
            assertEquals(new Matrix4f(), Accelerator.Client.WingAvatarRegistry.entries().get(17));
        } finally {
            HumanoidSurfacePose.beginFrame();
        }
    }
}
