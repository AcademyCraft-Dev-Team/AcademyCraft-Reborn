package org.academy.api.client.render.vfxgraph.nodes;

import org.jspecify.annotations.Nullable;
import java.util.List;
import org.academy.api.client.render.graph.registry.PropertySpec;
import org.academy.api.client.render.graph.type.CurveSampler;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.graph.type.ValueType;
import org.academy.api.client.render.vfxgraph.model.VfxBlock;
import org.academy.api.client.render.vfxgraph.sim.CurveStripBuffer;
import org.academy.api.client.render.vfxgraph.sim.SimNode;
import org.academy.api.common.arc.data.PathFrame;
import org.academy.api.common.arc.data.PropertyType;
import java.util.Optional;

import static org.academy.api.client.render.vfxgraph.nodes.FeatherArrayEmitter.*;

/** Samples current bound paths into flat strips, preserving their surface frames and thickness. */
public final class BoundPathStripEmitter {
    private BoundPathStripEmitter() {}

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
            var paths = source.sample(context.time());
            var widthCurve = context.curve(block.properties().getOrDefault("width_curve", ""));
            var pointsParameter = context.param(maximumPointsParam);
            int pointLimit = pointsParameter != null && pointsParameter.type() == ValueType.INT
                    ? Math.clamp(pointsParameter.asInt(), 2, maximumPoints) : maximumPoints;
            int accepted = 0;
            for (var path : paths) {
                if (accepted >= maximumPaths || context.strips().remainingPoints() < 2) break;
                var data = path.path().generate(Math.clamp(path.resolution(), .1f, 8));
                for (var modifier : path.modifiers()) data = modifier.apply(data, context.time());
                var frames = data.getFrames();
                if (frames.size() < 2 || frames.stream().anyMatch(frame -> !valid(frame))) continue;
                var thickness = data.getProperty(PropertyType.THICKNESS);
                var strip = context.strips().add(Math.min(pointLimit, frames.size()), layer, r, g, b, Math.clamp(a, 0, 1));
                if (strip == null) break;
                for (int i = 0; i < strip.size(); i++) {
                    float u = i / (float) (strip.size() - 1);
                    int at = Math.round(u * (frames.size() - 1));
                    var frame = frames.get(at);
                    float taper = thickness == null ? 1 : thickness.get(at);
                    if (!Float.isFinite(taper)) taper = 0;
                    float profile = widthCurve == null ? 1 : CurveSampler.sample(widthCurve, u);
                    if (!Float.isFinite(profile)) profile = 0;
                    strip.set(i, frame.position(), frame.tangent(), frame.normal(),
                            .5f * width * Math.clamp(taper * profile, 0, 128), u);
                }
                strip.finish();
                accepted++;
            }
        };
    }

    private static boolean valid(@Nullable PathFrame frame) {
        return frame != null && frame.position() != null && frame.tangent() != null && frame.normal() != null
                && frame.position().isFinite() && frame.tangent().isFinite()
                && frame.normal().isFinite() && frame.tangent().lengthSquared() > .000001f;
    }

    private static float[] color(String text) {
        var values = text.split(",");
        var result = new float[]{1, 1, 1, 1};
        try {
            for (int i = 0; i < Math.min(4, values.length); i++) {
                float value = Float.parseFloat(values[i].trim());
                if (Float.isFinite(value)) result[i] = Math.clamp(value, 0, 16);
            }
        } catch (NumberFormatException ignored) { }
        return result;
    }
}
