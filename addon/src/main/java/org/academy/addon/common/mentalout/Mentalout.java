package org.academy.addon.common.mentalout;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import org.academy.addon.client.mentalout.MentaloutRosterClientState;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.client.time.TemporalPresentationClock;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.academy.addon.registry.AddonAbilityProfiles;
import org.academy.addon.client.AddonResources;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.AbilityCategory;

public final class Mentalout extends AbilityCategory {
    public Mentalout() {
        super(0.1F, AddonAbilityProfiles.CONTROL_PROFILE);
    }

    @Override
    public Identifier getIcon() {
        return AddonResources.textures.ability.mentalout.icon;
    }

    @Override
    public String getDisplayName() {
        return "Mentalout";
    }

    public static final class Client {
        private Client() {
        }

        public static final class MentalTargetStarVfx {
            private static final Identifier GRAPH = AcademyCraft.academy("vfxgraph/mental_target_star");
            private static @Nullable ActiveEffect active;

            private MentalTargetStarVfx() {
            }

            public static void register() {
                ClientAddonHooks.registerFrameStart(MentalTargetStarVfx::ensureActive);
                ClientAddonHooks.registerDisconnectCleanup(MentalTargetStarVfx::clear);
            }

            private static void clear() {
                if (active != null) active.stop();
                active = null;
            }

            private static void ensureActive() {
                if (Minecraft.getInstance().level == null || !MentaloutRosterClientState.hasControlledTargets()) {
                    clear();
                    return;
                }
                var manager = VfxGraphManager.INSTANCE;
                if (active != null && !active.isStopped() && manager.activeEffects().contains(active)) return;
                active = manager.spawn(GRAPH, new Vector3f());
                active.setAlwaysVisible(true);
                active.bindFrame(MentalTargetStarVfx::sample);
            }

            private static boolean sample(ActiveEffect effect, GraphCamera camera, float partialTick) {
                var client = Minecraft.getInstance();
                var level = client.level;
                if (level == null) return false;
                var buffer = effect.effect().buffer();
                int count = 0;
                for (var entry : MentaloutRosterClientState.snapshot().entries()) {
                    if (!(level.getEntity(entry.entityId()) instanceof LivingEntity living)
                            || !living.isAlive() || !living.getUUID().equals(entry.targetUuid())) continue;
                    if (living == client.getCameraEntity() && client.options.getCameraType().isFirstPerson()) continue;
                    var position = TemporalEntityPresentation.samplePosition(living, partialTick).toVector3f();
                    float time = (float) (TemporalPresentationClock.sampleEntityTicks(living) / 20.0);
                    float phase = (entry.entityId() & 31) * 0.45f;
                    boolean stupor = entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR);
                    float bob = stupor ? 0 : Mth.sin(time * 2.6f + phase) * 0.045f;
                    position.y += living.getBbHeight() + 0.44f + bob;
                    if (position.distanceSquared(camera.position()) > 96 * 96) continue;
                    float pulse = stupor ? 0.94f : 0.94f + 0.08f * Mth.sin(time * 3.4f + phase);
                    float size = Mth.clamp(0.24f + living.getBbWidth() * 0.14f, 0.28f, 0.56f) * pulse;
                    int base = count++;
                    int glow = count++;
                    while (buffer.count() < count) buffer.spawn();
                    for (int index = base; index <= glow; index++) {
                        buffer.setPosition(index, position.x, position.y, position.z);
                        buffer.setSize(index, size);
                        buffer.setLayer(index, ParticleBuffer.layerByte(index == base ? "twin_star" : "stars"));
                    }
                    if (entry.hasFlag(MentaloutRosterClientState.FLAG_MISIDENTIFICATION)) {
                        float alert = 0.85f + 0.15f * Mth.sin(time * 7.0f + phase);
                        buffer.setColor(base, 1, 0.72f * alert, 0.24f, 0.96f);
                        buffer.setColor(glow, 1, 0.56f, 0.12f, 0.72f * alert);
                    } else if (stupor) {
                        buffer.setColor(base, 1, 0.92f, 0.56f, 0.90f);
                        buffer.setColor(glow, 1, 0.76f, 0.24f, 0.50f);
                    } else if (entry.hasFlag(MentaloutRosterClientState.FLAG_IMPRESSION)) {
                        buffer.setColor(base, 1, 0.94f, 0.58f, 0.96f);
                        buffer.setColor(glow, 1, 0.74f, 0.22f, 0.72f);
                    } else {
                        buffer.setColor(base, 1, 0.89f, 0.46f, 0.95f);
                        buffer.setColor(glow, 1, 0.64f, 0.14f, 0.66f);
                    }
                }
                while (buffer.count() > count) buffer.kill(buffer.count() - 1);
                return true;
            }
        }
    }
}
