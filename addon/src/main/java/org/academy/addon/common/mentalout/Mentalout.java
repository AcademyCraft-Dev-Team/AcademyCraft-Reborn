package org.academy.addon.common.mentalout;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.addon.client.AddonResources;
import org.academy.addon.client.mentalout.MentaloutRosterClientState;
import org.academy.addon.common.network.MentaloutVisualPacket;
import org.academy.addon.registry.AddonAbilityProfiles;
import org.academy.addon.registry.AddonAttachmentTypes;
import org.academy.api.client.ability.ClientAddonHooks;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.common.ability.AbilityCategory;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;
import java.util.ArrayDeque;
import java.util.Deque;
import static org.academy.AcademyPresentation.PRESENTATION;

public final class Mentalout extends AbilityCategory {
    public Mentalout() {
        super(0.1F, AddonAbilityProfiles.CONTROL_PROFILE);
    }

    @Override
    public ResourceLocation getIcon() {
        return AddonResources.textures.ability.mentalout.icon;
    }

    @Override
    public String getDisplayName() {
        return "Mentalout";
    }

    public static final class Client {
        private Client() {
        }

        public static void init() {
            MentaloutVfxClient.init();
            MentalTargetStarVfx.register();
        }

        @EventBusSubscriber(Dist.CLIENT)
        public static final class MentaloutVfxClient {
            private static final int MAX_ACTIVE = 48;
            private static final int MAX_SPAWNS_PER_TICK = 8;
            private static final ResourceLocation GRAPH_REMOTE_PULSE = AcademyCraft.academy("vfxgraph/mental_remote_pulse");
            private static final ResourceLocation GRAPH_COMMAND_PING = AcademyCraft.academy("vfxgraph/mental_command_ping");
            private static final ResourceLocation GRAPH_PAIN_SUPPRESSION = AcademyCraft.academy("vfxgraph/mental_pain_suppression");
            private static final ResourceLocation GRAPH_MIND_DESTRUCTION = AcademyCraft.academy("vfxgraph/mental_mind_destruction");

            private static final Deque<ActiveEffect> ACTIVE = new ArrayDeque<>();
            private static @Nullable ClientLevel trackedLevel;
            private static long lastSpawnTick = Long.MIN_VALUE;
            private static int spawnsThisTick;

            private MentaloutVfxClient() {
            }

            public static void init() {
                MisakaNetworkClient.NETWORK_MANAGER.register(MentaloutVfxClient.class);
            }

            @SubscribePacket
            public static void onPacket(MentaloutVisualPacket packet) {
                var mc = Minecraft.getInstance();
                if (!mc.isSameThread()) {
                    mc.execute(() -> onPacket(packet));
                    return;
                }
                var level = mc.level;
                if (level != trackedLevel) reset(level);
                if (level == null || !packet.active() || !level.dimension().location().equals(packet.dimension())) return;

                var graphId = switch (packet.kind()) {
                    case REMOTE_PULSE -> GRAPH_REMOTE_PULSE;
                    case COMMAND_PING -> GRAPH_COMMAND_PING;
                    case PAIN_BLOCK -> GRAPH_PAIN_SUPPRESSION;
                    case MIND_DESTRUCTION, STAR_SHATTER -> GRAPH_MIND_DESTRUCTION;
                };

                var pos = new Vector3f((float) packet.position().x, (float) packet.position().y, (float) packet.position().z);
                int followId = switch (packet.kind()) {
                    case PAIN_BLOCK -> packet.actorEntityId();
                    case MIND_DESTRUCTION, STAR_SHATTER -> packet.targetEntityId();
                    default -> -1;
                };
                float yOffset = packet.kind() == MentaloutVisualPacket.Kind.STAR_SHATTER ? 0.38f : 0.0f;

                ACTIVE.removeIf(ActiveEffect::isStopped);
                long now = level.getGameTime();
                if (now != lastSpawnTick) {
                    lastSpawnTick = now;
                    spawnsThisTick = 0;
                }
                if (spawnsThisTick >= MAX_SPAWNS_PER_TICK) return;
                spawnsThisTick++;
                if (ACTIVE.size() >= MAX_ACTIVE) {
                    ACTIVE.removeFirst().stop();
                }
                var effect = VfxGraphManager.INSTANCE.spawn(graphId, pos);
                effect.bindReplaySubject(level.getEntity(followId >= 0 ? followId : packet.actorEntityId()));
                effect.setGameTimeLifetimeSeconds(Math.max(0.35f, packet.durationTicks() / 20.0f));
                effect.setRenderDistance(96);
                effect.setCullingSphere(pos, 4.0f);
                if (followId >= 0) {
                    final var boundLevel = level;
                    effect.bindFrame((active, unused, partialTick) -> {
                        if (Minecraft.getInstance().level != boundLevel) return false;
                        var entity = boundLevel.getEntity(followId);
                        if (entity instanceof LivingEntity living && !living.isRemoved()) {
                            active.bindReplaySubject(living);
                            float ex = (float) Mth.lerp(partialTick, living.xo, living.getX());
                            float ey = (float) Mth.lerp(partialTick, living.yo, living.getY())
                                    + (yOffset > 0 ? living.getBbHeight() + yOffset : living.getBbHeight() * 0.65f);
                            float ez = (float) Mth.lerp(partialTick, living.zo, living.getZ());
                            var tracked = new Vector3f(ex, ey, ez);
                            active.setPosition(tracked);
                            active.setCullingSphere(tracked, 4.0f);
                        }
                        return true;
                    });
                }
                ACTIVE.addLast(effect);
            }

            @SubscribeEvent
            public static void onClientTick(ClientTickEvent.Post event) {
                var level = Minecraft.getInstance().level;
                if (level != trackedLevel) {
                    reset(level);
                    return;
                }
                ACTIVE.removeIf(ActiveEffect::isStopped);
            }

            @SubscribeEvent
            public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
                reset(null);
            }

            private static void reset(@Nullable ClientLevel next) {
                for (var effect : ACTIVE) effect.stop();
                ACTIVE.clear();
                trackedLevel = next;
                lastSpawnTick = Long.MIN_VALUE;
                spawnsThisTick = 0;
            }
        }

        public static final class MentalTargetStarVfx {
            private static final ResourceLocation GRAPH = AcademyCraft.academy("vfxgraph/mental_target_star");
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

            private static int coordinatedTarget() {
                var player = Minecraft.getInstance().player;
                return player == null ? -1 : player.getExistingData(AddonAttachmentTypes.COORDINATED_TARGET.get()).orElse(-1);
            }

            private static void placeStar(ParticleBuffer buffer, int base, float x, float y, float z, float size) {
                while (buffer.count() < base + 2) buffer.spawn();
                for (int index = base; index < base + 2; index++) {
                    buffer.setPosition(index, x, y, z);
                    buffer.setSize(index, size);
                    buffer.setLayer(index, ParticleBuffer.layerByte(index == base ? "twin_star" : "stars"));
                }
            }

            private static void ensureActive() {
                if (Minecraft.getInstance().level == null
                        || !MentaloutRosterClientState.hasControlledTargets() && coordinatedTarget() < 0) {
                    clear();
                    return;
                }
                var manager = VfxGraphManager.INSTANCE;
                if (active != null && !active.isStopped()) return;
                active = manager.spawn(GRAPH, new Vector3f());
                active.setAlwaysVisible(true);
                active.bindFrame(MentalTargetStarVfx::sample);
            }

            private static boolean sample(ActiveEffect effect, GraphCamera camera, float partialTick) {
                var client = Minecraft.getInstance();
                var level = client.level;
                if (level == null) return false;
                var buffer = effect.buffer();
                int count = 0;
                var targetId = coordinatedTarget();
                if (targetId >= 0 && buffer.count() + buffer.remainingSpawns() >= 4
                        && level.getEntity(targetId) instanceof LivingEntity linked && linked.isAlive()
                        && (linked != client.getCameraEntity() || !client.options.getCameraType().isFirstPerson())) {
                    var center = PRESENTATION.samplePosition(linked, partialTick).toVector3f();
                    center.y += linked.getBbHeight() * 0.72f;
                    var radius = linked.getBbWidth() * 0.5f + 0.18f;
                    var phase = (float) (PRESENTATION.sampleEntityTicks(linked) * 0.095);
                    for (int side = -1; side <= 1; side += 2) {
                        float x = center.x + side * radius * Mth.cos(phase);
                        float z = center.z + side * radius * Mth.sin(phase);
                        float y = center.y + side * 0.12f * Mth.sin(phase * 2);
                        int base = count++;
                        int glow = count++;
                        placeStar(buffer, base, x, y, z, 0.19f);
                        buffer.setColor(base, 1, 0.95f, 0.64f, 1);
                        buffer.setColor(glow, 1, 0.70f, 0.13f, 0.82f);
                    }
                }
                for (var entry : MentaloutRosterClientState.snapshot().entries()) {
                    if (!(level.getEntity(entry.entityId()) instanceof LivingEntity living)
                            || !living.isAlive() || !living.getUUID().equals(entry.targetUuid())) continue;
                    if (living == client.getCameraEntity() && client.options.getCameraType().isFirstPerson()) continue;
                    var position = PRESENTATION.samplePosition(living, partialTick).toVector3f();
                    float time = (float) (PRESENTATION.sampleEntityTicks(living) / 20.0);
                    float phase = (entry.entityId() & 31) * 0.45f;
                    boolean stupor = entry.hasFlag(MentaloutRosterClientState.FLAG_STUPOR);
                    float bob = stupor ? 0 : Mth.sin(time * 2.6f + phase) * 0.045f;
                    position.y += living.getBbHeight() + 0.44f + bob;
                    if (position.distanceSquared(camera.position()) > 96 * 96) continue;
                    float pulse = stupor ? 0.94f : 0.94f + 0.08f * Mth.sin(time * 3.4f + phase);
                    float size = Mth.clamp(0.24f + living.getBbWidth() * 0.14f, 0.28f, 0.56f) * pulse;
                    if (count + 2 > buffer.count() + buffer.remainingSpawns()) break;
                    int base = count++;
                    int glow = count++;
                    placeStar(buffer, base, position.x, position.y, position.z, size);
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
