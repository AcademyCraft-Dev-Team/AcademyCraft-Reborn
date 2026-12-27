package org.academy.internal.client.definitions;

import software.bernie.geckolib.animation.state.BoneSnapshot;
import software.bernie.geckolib.loading.object.BakedAnimations;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.loading.json.raw.Model;
import software.bernie.geckolib.loading.json.typeadapter.KeyFramesAdapter;
import software.bernie.geckolib.loading.object.BakedModelFactory;
import software.bernie.geckolib.loading.object.GeometryTree;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.world.entity.LivingEntity;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.internal.client.animation.GeckoPlayerModelAdapter;
import org.academy.api.client.animation.WingFlightAnimationTimeline;
import org.academy.internal.common.ability.accelerator.Accelerator;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WingFlightAnimationsTest {
    private static final float EPSILON = 0.0001f;
    private static BakedGeoModel rig;
    private static BakedAnimations clips;

    @BeforeAll
    static void loadAuthoredGeckoResources() throws IOException {
        var gson = KeyFramesAdapter.GEO_GSON;
        var model = gson.fromJson(resource("geo/entity/wing_flight.geo.json"), Model.class);
        rig = BakedModelFactory.DEFAULT_FACTORY.constructGeoModel(GeometryTree.fromModel(model));
        clips = gson.fromJson(resource("animations/entity/wing_flight.animation.json").get("animations"), BakedAnimations.class);
    }

    @Test
    void loadsTheCompleteAuthoredRigAndEveryFlightPhase() {
        assertEquals(9, sample("flyingFast", 0.0).size());
        assertEquals("body", rig.getBone("rightArm").orElseThrow().getParent().getName());
        assertEquals("torso", rig.getBone("body").orElseThrow().getParent().getName());
        assertEquals("legs", rig.getBone("ringhtLeg").orElseThrow().getParent().getName());
        assertEquals(5, clips.animations().size());
        for (var phase : WingFlightAnimationTimeline.Phase.values()) {
            var name = WingFlightAnimations.clipName(phase);
            if (phase == WingFlightAnimationTimeline.Phase.IDLE) assertNull(name);
            else assertNotNull(clips.getAnimation(name), phase.name());
        }
        assertEquals(0.5, clips.getAnimation("startFlyingSlow").length() / 20, EPSILON);
        assertEquals(1.0, clips.getAnimation("startFlyingFast").length() / 20, EPSILON);
        assertEquals(0.5, clips.getAnimation("quitFlingFast").length() / 20, EPSILON);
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
        assertEquals(Math.toRadians(2.3518), slow.get("rightArm").getRotY(), EPSILON);
        assertEquals(Math.toRadians(24.8632), slow.get("rightArm").getRotZ(), EPSILON);
    }

    @Test
    void loopsAndReversesTheAuthoredClipsWithoutLosingSubtickPrecision() {
        var first = sample("flyingFast", 0.2917);
        var repeated = sample("flyingFast", 8.2917);
        assertEquals(first.get("leftLeg").getRotX(), repeated.get("leftLeg").getRotX(), EPSILON);
        var stop = new WingFlightAnimationTimeline.Playback(
                WingFlightAnimationTimeline.Phase.STOP_FLYING_SLOW, 0.25f);
        var reversed = sample(WingFlightAnimations.clipName(stop.phase()), stop.clipTimeSeconds());
        var middle = sample("startFlyingSlow", 0.25);
        assertEquals(middle.get("rightArm").getRotZ(), reversed.get("rightArm").getRotZ(), EPSILON);
    }

    @Test
    void keepsFeetPivotAndTargetLimbOffsetsWhenRetargeting() {
        var model = humanoid();
        model.rightArm.y = 2.5f;
        var fast = sample("flyingFast", 0.0);
        GeckoPlayerModelAdapter.applyLocal(model, fast);
        var angle = Math.toRadians(72.5);
        assertEquals(2.75f, model.rightArm.y, EPSILON);
        assertEquals(-4.75f, model.rightArm.x, EPSILON);
        assertEquals(Math.toRadians(25.0), model.rightLeg.xRot, EPSILON);
        GeckoPlayerModelAdapter.applyRoot(model, fast);
        assertEquals(24.0 * (1.0 - Math.cos(angle)), model.body.y, EPSILON);
        assertEquals(13.0 - 24.0 * Math.sin(angle), model.body.z, EPSILON);
    }

    @Test
    void preservesIntermediateTorsoAndBodyHierarchy() {
        var model = humanoid();
        var pose = sample("startFlyingSlow", 0.0);
        pose.get("torso").updateOffset(2.0f, 3.0f, 4.0f);
        pose.get("body").updateOffset(1.0f, 0.0f, 0.0f);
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
            GeckoPlayerModelAdapter.apply(model, sample("flyingFast", 0.0));
            HumanoidSurfacePose.captureRoot(17, new Matrix4f());
            HumanoidSurfacePose.capture(17, model);
            var shoulder = Accelerator.Client.WingAvatarRegistry.bodyEntries().get(17)
                    .transformPosition(new Vector3f(0, .30f, .12f));
            var angle = Math.toRadians(72.5);
            assertEquals(1.5 - 1.2 * Math.cos(angle) - .12 * Math.sin(angle), shoulder.y, EPSILON);
            assertEquals(.8125 - 1.2 * Math.sin(angle) + .12 * Math.cos(angle), shoulder.z, EPSILON);
            assertEquals(new Matrix4f(), Accelerator.Client.WingAvatarRegistry.entries().get(17));
        } finally {
            HumanoidSurfacePose.beginFrame();
        }
    }

    private static HumanoidModel<LivingEntity> humanoid() {
        return new HumanoidModel<>(LayerDefinition.create(
                HumanoidModel.createMesh(CubeDeformation.NONE, 0.0f), 64, 64).bakeRoot());
    }

    private static Map<String, BoneSnapshot> sample(String name, double seconds) {
        return WingFlightAnimations.sample(rig, clips.getAnimation(name), seconds);
    }

    private static JsonObject resource(String path) throws IOException {
        try (var stream = WingFlightAnimationsTest.class.getResourceAsStream("/assets/academy/" + path)) {
            assertNotNull(stream, path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
