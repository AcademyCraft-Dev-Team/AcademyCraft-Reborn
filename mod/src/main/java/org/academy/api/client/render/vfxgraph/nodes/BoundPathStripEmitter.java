package org.academy.api.client.render.vfxgraph.nodes;

import org.academy.api.client.render.graph.registry.PropertySpec;
import org.academy.api.client.render.graph.type.CurveSampler;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.graph.type.ValueType;
import org.academy.api.client.render.vfxgraph.curve.CurveBuffer;
import org.academy.api.client.render.vfxgraph.curve.CurveEmission;
import org.academy.api.client.render.vfxgraph.model.VfxBlock;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.academy.api.client.render.vfxgraph.sim.SimNode;
import org.joml.Vector3f;

import java.util.List;
import java.util.Optional;

import static org.academy.api.client.render.vfxgraph.nodes.FeatherArrayEmitter.*;

public final class BoundPathStripEmitter {
    private BoundPathStripEmitter() {
    }

    public static List<PropertySpec> properties() {
        return List.of(new PropertySpec("source", "source", ValueType.STRING, Value.string("paths"), Optional.empty()),
                new PropertySpec("layer", "layer", ValueType.STRING, Value.string("blade"), Optional.empty()),
                number("width", .35f), number("opacity", 1),
                number("max_paths", 8), number("max_points", 96), text("max_points_param"), text("width_curve"),
                text("width_param"), text("opacity_param"), text("color_param"),
                new PropertySpec("color", "color", ValueType.COLOR, Value.color(1, 1, 1, 1), Optional.empty()));
    }

    public static SimNode create(VfxBlock block) {
        String sourceName = block.properties().getOrDefault("source", "paths");
        if (sourceName.isBlank()) sourceName = "paths";
        String sourceId = sourceName;
        String layer = block.properties().getOrDefault("layer", "blade").trim();
        String widthParam = block.properties().getOrDefault("width_param", "");
        String opacityParam = block.properties().getOrDefault("opacity_param", "");
        String colorParam = block.properties().getOrDefault("color_param", "");
        String maximumPointsParam = block.properties().getOrDefault("max_points_param", "");
        int maximumPaths = Math.clamp((int) property(block, "max_paths", 8), 1, CurveStripBuffer.MAX_STRIPS);
        int maximumPoints = Math.clamp((int) property(block, "max_points", 96), 2, CurveStripBuffer.MAX_POINTS_PER_STRIP);
        float[] color = color(block.properties().getOrDefault("color", "1,1,1,1"));
        var paths = new CurveBuffer();
        var point = new Vector3f();
        var tangent = new Vector3f();
        var normal = new Vector3f();
        return (particles, context) -> {
            var source = context.arcSource(sourceId);
            if (source == null) return;
            float width = Math.clamp(context.paramFloat(widthParam, property(block, "width", .35f)), 0, 128);
            float opacity = Math.clamp(context.paramFloat(opacityParam, property(block, "opacity", 1)), 0, 1);
            if (!Float.isFinite(width) || !Float.isFinite(opacity) || width <= 0 || opacity <= 0) return;
            float r = Math.clamp(context.paramColor(colorParam, 0, color[0]), 0, 16);
            float g = Math.clamp(context.paramColor(colorParam, 1, color[1]), 0, 16);
            float b = Math.clamp(context.paramColor(colorParam, 2, color[2]), 0, 16);
            float a = context.paramColor(colorParam, 3, color[3]) * opacity;
            if (!Float.isFinite(r + g + b + a) || a <= 0) return;

            var widthCurve = context.curve(block.properties().getOrDefault("width_curve", ""));
            var pointsParameter = context.param(maximumPointsParam);
            int pointLimit = pointsParameter != null && pointsParameter.type() == ValueType.INT
                    ? Math.clamp(pointsParameter.asInt(), 2, maximumPoints) : maximumPoints;
            paths.clear();
            source.emit(new CurveEmission(paths, 0, maximumPaths, pointLimit, layer), context.time());
            for (int pathIndex = 0; pathIndex < paths.count(); pathIndex++) {
                var path = paths.arc(pathIndex);
                if (path.size() < 2) continue;
                var strip = particles.strips().add(Math.min(pointLimit, path.size()), layer, r, g, b, Math.clamp(a, 0, 1));
                if (strip == null) break;
                for (int i = 0; i < strip.size(); i++) {
                    float u = i / (float) (strip.size() - 1);
                    int at = Math.round(u * (path.size() - 1));
                    int before = Math.max(0, at - 1);
                    int after = Math.min(path.size() - 1, at + 1);
                    point.set(path.x(at), path.y(at), path.z(at));
                    tangent.set(path.x(after), path.y(after), path.z(after)).sub(path.x(before), path.y(before), path.z(before));
                    if (tangent.lengthSquared() < 0.000001f) tangent.set(0, 0, 1);
                    tangent.normalize();
                    if (path.hasNormals()) {
                        normal.set(path.nx(at), path.ny(at), path.nz(at));
                    } else {
                        normal.set(tangent).cross(0, 1, 0);
                        if (normal.lengthSquared() < 0.000001f) normal.set(tangent).cross(1, 0, 0);
                    }
                    if (!normal.isFinite() || normal.lengthSquared() < 0.000001f) {
                        normal.set(tangent).cross(0, 1, 0);
                        if (normal.lengthSquared() < 0.000001f) normal.set(tangent).cross(1, 0, 0);
                    }
                    float profile = widthCurve == null ? 1 : CurveSampler.sample(widthCurve, u);
                    float taper = path.width(at) * profile;
                    strip.set(i, point, tangent, normal.normalize(),
                            Float.isFinite(taper) ? .5f * width * Math.clamp(taper, 0, 128) : 0, u);
                }
                strip.finish();
            }
        };
    }

    private static float[] color(String text) {
        var values = text.split(",");
        var result = new float[]{1, 1, 1, 1};
        try {
            for (int i = 0; i < Math.min(4, values.length); i++) {
                float value = Float.parseFloat(values[i].trim());
                if (Float.isFinite(value)) result[i] = Math.clamp(value, 0, 16);
            }
        } catch (NumberFormatException ignored) {
        }
        return result;
    }
}
