package org.academy.internal.client.render.vfxgraph.wind;

import net.minecraft.util.Mth;
import org.academy.api.client.render.vfxgraph.model.VfxBlock;
import org.academy.api.client.render.vfxgraph.nodes.BlockProps;
import org.academy.api.client.render.vfxgraph.nodes.BlockSim;
import org.academy.api.client.render.vfxgraph.nodes.PortValueSource;
import org.academy.api.client.render.vfxgraph.shape.FirstPersonBodyOcclusion;
import org.academy.api.client.render.vfxgraph.sim.SimNode;
import org.academy.internal.client.render.vfxgraph.arc.ArcSupport;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.VortexAttackPattern;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class VortexJetBlock {
    private VortexJetBlock() {
    }

    static SimNode create(VfxBlock block, PortValueSource ignoredPorts) {
        var properties = block.properties();
        var side = BlockProps.getFloat(properties, "side", 1f) < 0f ? -1f : 1f;
        var root = BlockProps.getFloat(properties, "root_x", 0.18f);
        var length = Math.max(0.1f, BlockProps.getFloat(properties, "length", 5.2f));
        var rise = BlockProps.getFloat(properties, "rise", 3f);
        var back = BlockProps.getFloat(properties, "back", 2.5f);
        var radius = Math.max(0.01f, BlockProps.getFloat(properties, "radius", 0.65f));
        var turns = BlockProps.getFloat(properties, "turns", 5.5f);
        var speed = BlockProps.getFloat(properties, "speed", 8f);
        var phase = BlockProps.getFloat(properties, "phase", 0f);
        var filaments = Math.clamp(BlockProps.getInt(properties, "filaments", 18), 3, 48);
        var segments = Math.clamp(BlockProps.getInt(properties, "segments", 100), 24, 192);
        var flecks = Math.clamp(BlockProps.getInt(properties, "flecks", 24), 0, 96);
        var highlights = Math.clamp(BlockProps.getInt(properties, "highlight_count", 10), 0, 24);
        var highlightSpeed = Math.max(0f, BlockProps.getFloat(properties, "highlight_speed", 0.22f));
        var highlightColor = BlockProps.getColor(properties, "highlight_color");
        var hollow = BlockSim.clamp01(BlockProps.getFloat(properties, "hollow", 0.8f));
        var sweepParam = BlockProps.getString(properties, "sweep_param", "sweep_right");
        var pitchParam = BlockProps.getString(properties, "pitch_param", "pitch_right");
        var color = BlockProps.getColor(properties, "color");
        var group = ArcSupport.newTransientGroup();
        var point = new Vector3f();
        var spine = new Vector3f();
        var surfaceNormal = new Vector3f();
        var rotation = new Quaternionf();
        var shape = new VortexAttackGeometry();
        var bodyOcclusion = new FirstPersonBodyOcclusion();
        return (buf, ctx) -> {
            ctx.arcs().removeGroup(group);
            var radial = Math.max(0f, ctx.paramFloat("radial_scale", 1f));
            var axial = Math.max(0f, ctx.paramFloat("length_scale", 1f));
            var alpha = BlockSim.clamp01(ctx.paramFloat("opacity", 1f));
            var spread = Math.max(0f, ctx.paramFloat("spread_scale", 1f));
            if (radial < 0.001f || axial < 0.001f || alpha < 0.001f) return;
            var time = ctx.paramFloat("vortex_time", ctx.time()) + phase;
            var liveSegments = Math.clamp(Math.round(ctx.paramFloat("vortex_segments", segments)), 24, segments);
            var liveFilaments = Math.clamp(Math.round(ctx.paramFloat("vortex_filaments", filaments)), 3, filaments);
            var liveFlecks = Math.clamp(Math.round(ctx.paramFloat("vortex_flecks", flecks)), 0, flecks);
            var tubeSegments = Math.clamp(Math.round(ctx.paramFloat("vortex_rings", 8)), 3, 8);
            rotation.identity().rotateY(ctx.paramFloat(sweepParam, 0f) * Mth.DEG_TO_RAD)
                    .rotateZ(ctx.paramFloat(pitchParam, 0f) * Mth.DEG_TO_RAD);
            var attackMode = Math.clamp(Math.round(ctx.paramFloat("attack_mode", 0f)), 0, 5);
            var attackProgress = ctx.paramFloat("attack_progress", 1f);
            var clipBody = ctx.paramFloat("first_person_body_clip", 0f) > 0.5f && attackMode == 0;
            if (clipBody) {
                bodyOcclusion.eye.set(ctx.paramVec3("body_clip_eye", 0, 0), ctx.paramVec3("body_clip_eye", 1, 0), ctx.paramVec3("body_clip_eye", 2, 0));
                bodyOcclusion.min.set(ctx.paramVec3("body_clip_min", 0, 0), ctx.paramVec3("body_clip_min", 1, 0), ctx.paramVec3("body_clip_min", 2, 0));
                bodyOcclusion.max.set(ctx.paramVec3("body_clip_max", 0, 0), ctx.paramVec3("body_clip_max", 1, 0), ctx.paramVec3("body_clip_max", 2, 0));
            }
            if (attackProgress < 0f) {
                var duration = VortexAttackPattern.byId(attackMode).durationSeconds();
                attackProgress = (ctx.time() % duration) / duration;
            }
            if (attackMode == 4 && side > 0f || attackMode == 5 && side < 0f) attackMode = 0;
            var branchCount = attackMode == 3 && attackProgress > 0f && attackProgress < 1f ? 2 : 1;
            for (var branch = 0; branch < branchCount; branch++) {
                var targetX = ctx.paramFloat("attack_target_x", 0f);
                var targetY = ctx.paramFloat("attack_target_y", -1.2f);
                var targetZ = ctx.paramFloat("attack_target_z", 12f);
                if (attackMode == 3) {
                    var corner = "attack_corner_" + ((side < 0f ? 0 : 2) + branch);
                    targetX = ctx.paramVec3(corner, 0, side * 6f);
                    targetY = ctx.paramVec3(corner, 1, -1.2f);
                    targetZ = ctx.paramVec3(corner, 2, branch == 0 ? 6f : -6f);
                }
                shape.configure(attackMode, attackProgress, branch,
                        targetX * side - root, targetY, targetZ,
                        length * axial * spread, rise * axial, back * axial,
                        radius * radial, turns, speed, time);
                shape.prepareGrid(liveSegments);
                var branchAlpha = branch == 0 ? 1f : shape.activity();
                if (branchAlpha < 0.001f) continue;
                for (var strand = 0; strand <= liveFilaments; strand++) {
                    var core = strand == 0;
                    var strandPhase = strand * 2.399963f + phase;
                    var orbit = core ? 0f : 0.70f + 0.32f * BlockSim.stableUnit(strand, 3.17f);
                    var arc = ArcSupport.add(ctx.arcs(), group);
                    arc.setMaxTubeSegments(tubeSegments);
                    for (var segment = 0; segment <= liveSegments; segment++) {
                        var u = segment / (float) liveSegments;
                        shape.sample(u, orbit, strandPhase, point);
                        point.x *= side;
                        rotation.transform(point);
                        var localRadius = VortexJetGeometry.radius(u, radius * radial);
                        var width = localRadius * (core ? 0.72f : 0.12f + 0.05f * BlockSim.stableUnit(strand, 6.1f));
                        width *= 0.86f + 0.14f * (float) Math.sin(u * 57f - time * speed + strandPhase);
                        width *= Math.clamp((1f - u) * 28f, 0.015f, 1f) * shape.widthScale(u);
                        var hidden = clipBody && bodyOcclusion.occludes(point, side * root);
                        if (hidden) width = 0f;
                        var run = hidden || VortexJetGeometry.hollow(u, time, strand, hollow) ? segment + 1 : 0;
                        arc.addPoint(point.x + side * root, point.y, point.z, width, 0f, run);
                    }
                    var shade = core ? 0.48f : 0.8f + 1.6f * BlockSim.stableUnit(strand, 8.1f);
                    arc.setColor(color[0] * shade, color[1] * shade, color[2] * shade, color[3] * alpha * branchAlpha);
                    arc.setLifetime(1f);
                    arc.setSeed(branch * 10000L + strand + 1);
                    arc.setNoiseStrength(0f);
                    arc.setDriftSpeed(0f);
                }
                for (var highlight = 0; highlight < highlights; highlight++) {
                    var strand = 1 + (highlight * 7) % filaments;
                    if (strand > liveFilaments) continue;
                    var strandPhase = strand * 2.399963f + phase;
                    var orbit = 0.70f + 0.32f * BlockSim.stableUnit(strand, 3.17f);
                    var start = (BlockSim.stableUnit(highlight, 4.71f) + time * highlightSpeed) % 1f;
                    var pulseLength = 1.04f * (0.045f + 0.035f * BlockSim.stableUnit(highlight, 7.31f));
                    var fade = Math.min(1f, start * 16f) * Math.min(1f, (1f - start) * 14f);
                    var arc = ArcSupport.add(ctx.arcs(), group);
                    arc.setMaxTubeSegments(tubeSegments);
                    for (var j = 0; j <= 12; j++) {
                        var u = Math.min(1f, start + pulseLength * j / 12f);
                        shape.sample(u, orbit, strandPhase, point);
                        var width = VortexJetGeometry.radius(u, radius * radial)
                                * (0.12f + 0.05f * BlockSim.stableUnit(strand, 6.1f));
                        width *= 0.86f + 0.14f * (float) Math.sin(u * 57f - time * speed + strandPhase);
                        width *= Math.clamp((1f - u) * 28f, 0.015f, 1f) * shape.widthScale(u);
                        shape.sample(u, 0f, strandPhase, spine);
                        point.sub(spine, surfaceNormal).normalize();
                        point.fma(width * 0.98f, surfaceNormal);
                        point.x *= side;
                        rotation.transform(point);
                        width = Math.min(width * 0.20f, 0.012f * radial)
                                * (float) Math.sin(Math.PI * j / 12f);
                        var hidden = clipBody && bodyOcclusion.occludes(point, side * root);
                        if (hidden) width = 0f;
                        var run = hidden || VortexJetGeometry.hollow(u, time, strand, hollow) ? j + 1 : 0;
                        arc.addPoint(point.x + side * root, point.y, point.z, width, 0f, run);
                    }
                    arc.setColor(highlightColor[0], highlightColor[1], highlightColor[2],
                            highlightColor[3] * alpha * fade * branchAlpha);
                    arc.setLifetime(1f);
                    arc.setSeed(branch * 10000L + 1000 + highlight);
                    arc.setNoiseStrength(0f);
                    arc.setDriftSpeed(0f);
                }
                for (var fleck = 0; fleck < liveFlecks; fleck++) {
                    var u = (BlockSim.stableUnit(fleck, 2.13f) + time * 0.22f) % 1f;
                    var fade = Math.min(1f, u * 12f) * Math.min(1f, (1f - u) * 12f);
                    var orbit = 1.15f + BlockSim.stableUnit(fleck, 9.31f) * 0.6f;
                    var arc = ArcSupport.add(ctx.arcs(), group);
                    arc.setMaxTubeSegments(tubeSegments);
                    for (var j = 0; j < 3; j++) {
                        var v = Math.min(1f, u + j * 0.006f);
                        shape.sample(v, orbit, fleck * 2.4f, point);
                        point.x *= side;
                        rotation.transform(point);
                        var hidden = clipBody && bodyOcclusion.occludes(point, side * root);
                        arc.addPoint(point.x + side * root, point.y, point.z,
                                hidden ? 0f : (j == 1 ? 0.019f : 0.002f) * radial * fade, 0f, hidden ? j + 1 : 0);
                    }
                    arc.setColor(color[0], color[1], color[2], alpha * fade * 0.8f * branchAlpha);
                    arc.setLifetime(1f);
                    arc.setSeed(branch * 10000L + fleck + 100);
                    arc.setNoiseStrength(0f);
                    arc.setDriftSpeed(0f);
                }
            }
        };
    }
}
