package org.academy.api.client.render.vfxgraph.arc;

import org.academy.api.common.arc.ArcPath;

import java.util.List;
import org.academy.api.common.arc.data.PathData;

/**
 * Supplies procedural paths in effect-local coordinates to an electric_paths graph block.
 * Called on the simulation/render thread. Return an empty list when temporarily inactive.
 * Paths carry geometry, modifiers and branches; the graph controls width, palette and material.
 */
@FunctionalInterface
public interface EffectArcSource {
    List<ArcPath> sample(float timeSeconds);

    default Iterable<PathData> sampleStrips(float timeSeconds) {
        var arcs = sample(timeSeconds);
        return () -> arcs.stream().map(arc -> {
            var data = arc.path().generate(Math.clamp(arc.resolution(), .1f, 8));
            for (var modifier : arc.modifiers()) data = modifier.apply(data, timeSeconds);
            return data;
        }).iterator();
    }

    @FunctionalInterface
    interface Strips extends EffectArcSource {
        @Override
        default List<ArcPath> sample(float timeSeconds) {
            return List.of();
        }

        @Override
        List<PathData> sampleStrips(float timeSeconds);
    }
}
