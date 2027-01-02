package org.academy.internal.client.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.academy.api.client.animation.WingFlightAnimationTimeline.Phase;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.internal.client.definitions.SkillCastAnimations;
import org.academy.internal.client.definitions.WingFlightAnimations;
import org.academy.internal.common.world.effect.StatusEffects;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class YsmAnimations {
    static final Map<String, String> BONES = Map.of(
            "all", "Root", "torso", "UpBody", "head", "Head", "rightArm", "RightArm",
            "leftArm", "LeftArm", "ringhtLeg", "RightLeg", "leftLeg", "LeftLeg"
    );

    private YsmAnimations() {}

    public static JsonObject append(ResourceProvider resources, JsonObject geometry, JsonObject main) throws IOException {
        var names = new HashMap<String, String>();
        for (var bone : geometry.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones")) {
            var name = bone.getAsJsonObject().get("name").getAsString();
            names.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
        }
        var mapping = new HashMap<String, String>();
        for (var entry : BONES.entrySet()) {
            var name = names.get(entry.getValue().toLowerCase(Locale.ROOT));
            if (name == null) throw new IOException("Missing YSM bone " + entry.getValue());
            mapping.put(entry.getKey(), name);
        }

        var animations = main.getAsJsonObject("animations");
        var controllers = new JsonObject();
        var flight = new Controller(StatusEffects.FLIGHT_ANIMATION.getId());
        var wings = load(resources, WingFlightAnimations.ANIMATIONS);
        for (var phase : Phase.values()) {
            var source = WingFlightAnimations.clipName(phase);
            if (source == null) continue;
            var name = "academy_" + phase.name().toLowerCase(Locale.ROOT);
            var clip = retarget(wings.getAsJsonObject(source), mapping, false);
            alignFlight(clip);
            if (phase == Phase.STOP_FLYING_SLOW) reverse(clip);
            resetFlightJoints(clip, names);
            install(animations, name, clip);
            flight.add(phase.ordinal(), name);
        }
        var hover = animations.has("fly") ? "fly" : "academy_flying_slow";
        flight.add(YsmAnimationClient.HOVER, hover);
        controllers.add("player.parallel_academy_flight", flight.build());

        var cast = new Controller(StatusEffects.CAST_ANIMATION.getId());
        var skills = load(resources, SkillCastAnimations.ANIMATION_RESOURCE);
        for (var pose : SkillCastPoseId.values()) {
            if (pose == SkillCastPoseId.NONE) continue;
            var source = skills.getAsJsonObject(pose.clipName());
            var name = "academy_" + pose.clipName();
            install(animations, name, retarget(source, mapping, false));
            install(animations, name + "_left", retarget(source, mapping, true));
            cast.add(pose.ordinal(), name);
            cast.add(pose.ordinal() + YsmAnimationClient.MIRRORED, name + "_left");
        }
        controllers.add("player.parallel_academy_skill", cast.build());
        var result = new JsonObject();
        result.addProperty("format_version", "1.19.0");
        result.add("animation_controllers", controllers);
        return result;
    }

    private static JsonObject load(ResourceProvider resources, ResourceLocation location) throws IOException {
        try (var reader = resources.openAsReader(location)) {
            return JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        }
    }

    private static void install(JsonObject animations, String name, JsonObject clip) throws IOException {
        if (animations.has(name)) throw new IOException("Duplicate animation " + name);
        animations.add(name, clip);
    }

    private static JsonObject retarget(JsonObject source, Map<String, String> mapping, boolean mirror) throws IOException {
        var clip = source.deepCopy();
        var bones = new JsonObject();
        for (var entry : clip.getAsJsonObject("bones").entrySet()) {
            String key = entry.getKey();
            var bone = entry.getValue().getAsJsonObject();
            if (mirror) {
                key = switch (key) {
                    case "leftArm" -> "rightArm";
                    case "rightArm" -> "leftArm";
                    case "leftLeg" -> "ringhtLeg";
                    case "ringhtLeg" -> "leftLeg";
                    default -> key;
                };
                for (var rotation : bone.getAsJsonObject("rotation").entrySet()) {
                    var xyz = rotation.getValue().getAsJsonArray();
                    xyz.set(1, new JsonPrimitive(-xyz.get(1).getAsDouble()));
                    xyz.set(2, new JsonPrimitive(-xyz.get(2).getAsDouble()));
                }
            }
            var target = mapping.get(key);
            if (target == null) throw new IOException("Unknown animation bone " + key);
            bones.add(target, bone);
        }
        clip.add("bones", bones);
        clip.addProperty("override_previous_animation", true);
        return clip;
    }

    private static void alignFlight(JsonObject clip) {
        for (var bone : clip.getAsJsonObject("bones").entrySet()) {
            var rotations = bone.getValue().getAsJsonObject().getAsJsonObject("rotation");
            for (var frame : rotations.entrySet()) {
                var value = frame.getValue();
                var xyz = value.isJsonObject() ? value.getAsJsonObject().getAsJsonArray("vector") : value.getAsJsonArray();
                xyz.set(0, new JsonPrimitive(-xyz.get(0).getAsDouble()));
                xyz.set(1, new JsonPrimitive(-xyz.get(1).getAsDouble()));
            }
        }
    }

    private static void resetFlightJoints(JsonObject clip, Map<String, String> names) {
        var bones = clip.getAsJsonObject("bones");
        for (var key : List.of("leftlowerleg", "rightlowerleg", "leftforearm", "rightforearm")) {
            var name = names.get(key);
            if (name == null) continue;
            var joint = new JsonObject();
            var rotation = new JsonArray();
            rotation.add(0);
            rotation.add(0);
            rotation.add(0);
            joint.add("rotation", rotation);
            bones.add(name, joint);
        }
    }

    private static void reverse(JsonObject clip) {
        var duration = clip.get("animation_length").getAsBigDecimal();
        for (var bone : clip.getAsJsonObject("bones").entrySet()) {
            for (var channel : bone.getValue().getAsJsonObject().entrySet()) {
                var frames = channel.getValue().getAsJsonObject().entrySet().stream().toList();
                var reversed = new JsonObject();
                for (var frame : frames.reversed()) {
                    var time = duration.subtract(new BigDecimal(frame.getKey()));
                    reversed.add(time.toPlainString(), frame.getValue());
                }
                channel.setValue(reversed);
            }
        }
    }

    private static final class Controller {
        private final String query;
        private final JsonObject states = new JsonObject();
        private final JsonArray choices = new JsonArray();

        Controller(ResourceLocation signal) {
            query = "ysm.effect_level('" + signal + "')";
            var idle = new JsonObject();
            idle.add("transitions", transition("select", query + " > 0"));
            states.add("default", idle);
            var select = new JsonObject();
            select.add("transitions", choices);
            states.add("select", select);
        }

        void add(int level, String name) {
            var stateName = "pose_" + level;
            choices.add(choice(stateName, query + " == " + level));
            var state = new JsonObject();
            var animations = new JsonArray();
            animations.add(name);
            state.add("animations", animations);
            state.addProperty("blend_transition", 0.08);
            state.add("transitions", transition("default", query + " != " + level));
            states.add(stateName, state);
        }

        private static JsonObject choice(String target, String condition) {
            var transition = new JsonObject();
            transition.addProperty(target, condition);
            return transition;
        }

        private static JsonArray transition(String target, String condition) {
            var result = new JsonArray();
            result.add(choice(target, condition));
            return result;
        }

        JsonObject build() {
            choices.add(choice("default", "1"));
            var controller = new JsonObject();
            controller.add("states", states);
            return controller;
        }
    }
}
