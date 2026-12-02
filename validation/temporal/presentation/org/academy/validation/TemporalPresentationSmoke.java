package org.academy.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalFieldLease;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.client.time.TemporalSpatialPresentation;
import org.academy.internal.client.time.TemporalSpatialPresentation.ParticleClock;
import org.academy.internal.common.network.TemporalVisualFields;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalPresentationSmoke {
    private static final boolean TENSURA = Boolean.getBoolean("academy.temporalTensuraSmoke");
    private static final double[] PICKUP_RATES = {1.0D, 0.25D, 2.0D};
    private static final List<String> PICKUP_FAILURES = new ArrayList<>();
    private static final TemporalPlayerPresentationSmoke PLAYER = new TemporalPlayerPresentationSmoke();
    private static final TemporalPlasmaPresentationSmoke PLASMA = new TemporalPlasmaPresentationSmoke();
    private static final TemporalProjectileVfxSmoke PROJECTILE_VFX = new TemporalProjectileVfxSmoke();
    private static volatile ItemEntity serverItem;
    private static volatile Entity projectile;
    private static volatile Vec3 projectileStart;
    private static volatile String serverFailure;
    private static volatile Vec3 stop;
    private static TemporalFieldLease lease;
    private static int clientTicks;
    private static int frozenFrames;
    private static int scaledFrames;
    private static int phase;
    private static float frozenAge;
    private static boolean opened;
    private static int startupTicks;
    private static volatile List<Entity> pickupEntities;
    private static int pickupRateIndex;
    private static int pickupStartTick = -1;
    private static boolean pickupRequested;

    private TemporalPresentationSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        if (client.player == null || client.level == null || server == null) {
            if (client.gui.screen() instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen screen) {
                screen.onClose();
            }
            if (client.gui.screen() instanceof net.neoforged.neoforge.client.gui.LoadingErrorScreen warning) {
                for (var widget : warning.children()) {
                    if (widget instanceof net.minecraft.client.gui.components.Button button
                            && button.getMessage().getString().equals("Proceed to main menu")) {
                        button.onPress(new net.minecraft.client.input.MouseButtonEvent(0, 0,
                                new net.minecraft.client.input.MouseButtonInfo(0, 0)));
                        break;
                    }
                }
            }
            if (!opened && client.isGameLoadFinished() && client.gui.overlay() == null
                    && client.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen screen) {
                opened = true;
                client.createWorldOpenFlows().createFreshLevel("presentation-" + System.currentTimeMillis(),
                        new LevelSettings("Temporal presentation smoke", GameType.CREATIVE,
                                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
                                true, WorldDataConfiguration.DEFAULT),
                        new WorldOptions(20261130L, false, false), WorldPresets::createNormalWorldDimensions, screen);
            }
            if (++startupTicks == 900) {
                AcademyCraft.LOGGER.error("TEMPORAL_PRESENTATION_SMOKE_FAILED world did not load, screen={}",
                        client.gui.screen() == null ? null : client.gui.screen().getClass().getName());
                client.stop();
            }
            return;
        }
        client.options.pauseOnLostFocus = false;
        try {
            if (serverFailure != null) throw new IllegalStateException(serverFailure);
            if (++clientTicks > 720) {
                throw new IllegalStateException("Presentation smoke timed out at phase " + phase + ", plasma stage " + PLASMA.stage());
            }
            if (clientTicks < 40) return;
            if (phase == 0) {
                phase++;
                var playerId = client.player.getUUID();
                server.execute(() -> spawn(server.getPlayerList().getPlayer(playerId)));
                return;
            }
            if (phase == 7) {
                checkPickups(client, server);
                return;
            }
            if (phase == 8) {
                PLAYER.tick(client, server);
                return;
            }
            if (phase == 9) {
                if (PLASMA.tick(client, server)) {
                    phase++;
                }
                return;
            }
            if (phase == 10) {
                PROJECTILE_VFX.tick(client, server);
                return;
            }
            var item = serverItem;
            if (item == null || !(client.level.getEntity(item.getId()) instanceof ItemEntity tracked)) return;
            if (phase == 1) {
                phase++;
                server.execute(() -> {
                    item.move(MoverType.SELF, new Vec3(8, 0, 0));
                    stop = item.position();
                });
                return;
            }
            if (stop == null) return;
            var dispatcher = client.getEntityRenderDispatcher();
            var first = dispatcher.extractEntity(tracked, 0.0F);
            var second = dispatcher.extractEntity(tracked, 0.8F);
            if (phase == 2 && first.partialTick == 1.0F) {
                if (first.x != stop.x || first.y != stop.y || first.z != stop.z
                        || second.x != first.x || second.y != first.y || second.z != first.z
                        || first.ageInTicks != second.ageInTicks) {
                    throw new IllegalStateException("Frozen motion or animation changed with render interpolation");
                }
                if (frozenFrames == 0) frozenAge = first.ageInTicks;
                if (first.ageInTicks != frozenAge) throw new IllegalStateException("Frozen age advanced");
                if (++frozenFrames == 6) {
                    var inside = client.particleEngine.createParticle(ParticleTypes.FLAME, stop.x + 1.5D, stop.y, stop.z, 0, 0, 0);
                    var outside = client.particleEngine.createParticle(ParticleTypes.FLAME, stop.x - 2, stop.y, stop.z, 0, 0, 0);
                    if (!(inside instanceof ParticleClock frozen) || !(outside instanceof ParticleClock moving)
                            || frozen.academy$particleTicks() != 0 || frozen.academy$particlePhase(0.4F) != 1.0F
                            || moving.academy$particleTicks() != 1 || moving.academy$particlePhase(0.4F) != 0.4F) {
                        throw new IllegalStateException("Spatial freeze leaked across the particle boundary");
                    }
                    phase++;
                    server.execute(() -> lease.close());
                }
            } else if (phase == 3 && first.partialTick == 0.0F && first.ageInTicks > frozenAge) {
                phase++;
                server.execute(() -> setItemRate(item, 0.25D));
            } else if (phase == 4 && Math.abs(second.partialTick - first.partialTick - 0.2F) < 1.0E-4F) {
                if (++scaledFrames == 3) {
                    phase++;
                    server.execute(() -> setItemRate(item, 2.0D));
                }
            } else if (phase == 5 && Math.abs(second.ageInTicks - first.ageInTicks - 1.6F) < 1.0E-4F) {
                if (TENSURA) {
                    phase++;
                    var playerId = client.player.getUUID();
                    server.execute(() -> {
                        lease.close();
                        spawnProjectile(server.getPlayerList().getPlayer(playerId));
                    });
                } else {
                    phase = 7;
                    var playerId = client.player.getUUID();
                    server.execute(() -> {
                        lease.close();
                        item.discard();
                        spawnPickups(server.getPlayerList().getPlayer(playerId), PICKUP_RATES[0]);
                    });
                }
            } else if (phase == 6 && projectile != null) {
                var trackedProjectile = client.level.getEntity(projectile.getId());
                if (trackedProjectile == null) return;
                var sample = dispatcher.extractEntity(trackedProjectile, 0.0F);
                if (sample.partialTick != 1.0F) return;
                if (Math.abs(sample.x - projectileStart.x - 2.5D) > 1.0E-5D) {
                    throw new IllegalStateException("Tensura projectile missed the time field boundary");
                }
                if (dispatcher.extractEntity(trackedProjectile, 0.75F).ageInTicks != sample.ageInTicks) {
                    throw new IllegalStateException("Tensura projectile animation advanced during freeze");
                }
                phase++;
                server.execute(() -> {
                    lease.close();
                    item.discard();
                    projectile.discard();
                });
                AcademyCraft.LOGGER.info("TEMPORAL_TENSURA_SMOKE_PASSED entity={} position={}", projectile.getType(), sample.x);
                client.stop();
            }
        } catch (RuntimeException failure) {
            fail(client, failure);
        }
    }

    @SubscribeEvent
    public static void renderHand(RenderHandEvent event) {
        if (phase == 8) PLAYER.renderHand(event);
    }

    @SubscribeEvent
    public static void renderAuditedPreview(LevelRenderEvent event) {
        if (phase != 8) return;
        var client = Minecraft.getInstance();
        try {
            PLAYER.renderAuditedPreview(client, event);
        } catch (RuntimeException failure) {
            fail(client, failure);
        }
    }

    @SubscribeEvent
    public static void beforeFrame(RenderFrameEvent.Pre event) {
        if (phase == 8) PLAYER.prepareAttachedEffects(Minecraft.getInstance());
    }

    @SubscribeEvent
    public static void renderFrame(RenderFrameEvent.Post event) {
        var client = Minecraft.getInstance();
        try {
            if (phase == 8 && PLAYER.renderFrame(client, event.getPartialTick())) phase++;
            if (phase == 10 && PROJECTILE_VFX.render(client, event.getPartialTick().getGameTimeDeltaPartialTick(false))) {
                phase++;
                AcademyCraft.LOGGER.info("TEMPORAL_PRESENTATION_SMOKE_PASSED position={} frames={} scaledFrames={}",
                        stop, frozenFrames, scaledFrames);
                client.stop();
            }
        } catch (RuntimeException failure) {
            fail(client, failure);
        }
    }

    private static void fail(Minecraft client, RuntimeException failure) {
        if (phase == 8) {
            client.options.keyUp.setDown(false);
            client.options.keyDown.setDown(false);
        }
        phase = -1;
        AcademyCraft.LOGGER.error("TEMPORAL_PRESENTATION_SMOKE_FAILED", failure);
        client.stop();
    }

    private static void checkPickups(Minecraft client, MinecraftServer server) {
        var entities = pickupEntities;
        if (entities == null) return;
        var level = client.level;
        var playerId = client.player.getUUID();
        double rate = PICKUP_RATES[pickupRateIndex];
        if (!pickupRequested) {
            for (var entity : entities) {
                var tracked = level.getEntity(entity.getId());
                if (tracked == null || TemporalSpatialPresentation.scale(level, TemporalVisualFields.PARTICLE,
                        tracked.getX(), tracked.getY(), tracked.getZ()) != rate) return;
            }
            pickupRequested = true;
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                for (var entity : entities) {
                    entity.playerTouch(player);
                    if (!entity.isRemoved()) serverFailure = "Pickup failed for " + entity.getType();
                }
            });
            return;
        }

        int pickupParticles = pickupParticleCount(client);
        if (pickupStartTick < 0) {
            if (pickupParticles == 0) return;
            pickupStartTick = clientTicks;
        }
        int elapsed = clientTicks - pickupStartTick;
        int expected = elapsed < 3 ? entities.size() : 0;
        if (pickupParticles != expected) {
            PICKUP_FAILURES.add(rate + "x tick " + elapsed + ": expected " + expected + ", got " + pickupParticles);
        }
        if (elapsed < 3 || pickupParticles != 0) return;
        for (var entity : entities) {
            if (level.getEntity(entity.getId()) != null) {
                throw new IllegalStateException("Picked up entity still tracked: " + entity.getType());
            }
        }
        AcademyCraft.LOGGER.info("TEMPORAL_PICKUP_SMOKE rate={} tracked entities removed; pickup animations checked", rate);
        pickupEntities = null;
        pickupStartTick = -1;
        pickupRequested = false;
        int next = ++pickupRateIndex;
        server.execute(() -> {
            if (lease != null) lease.close();
            if (next < PICKUP_RATES.length) spawnPickups(server.getPlayerList().getPlayer(playerId), PICKUP_RATES[next]);
        });
        if (next == PICKUP_RATES.length) {
            if (!PICKUP_FAILURES.isEmpty()) throw new IllegalStateException(String.join(", ", PICKUP_FAILURES));
            phase++;
        }
    }

    private static int pickupParticleCount(Minecraft client) {
        String[] counts = client.particleEngine.countParticles().split(" ");
        for (int i = 0; i + 1 < counts.length; i += 2) {
            if (counts[i].equals(ParticleRenderType.ITEM_PICKUP.shorthand())) return Integer.parseInt(counts[i + 1]);
        }
        return 0;
    }

    private static void spawnPickups(ServerPlayer player, double rate) {
        var level = player.level();
        var pos = player.position().add(0, 5, 0);
        var item = new ItemEntity(level, pos.x, pos.y, pos.z, new ItemStack(Items.DIAMOND), 0, 0, 0);
        item.setNoPickUpDelay();
        var orb = new ExperienceOrb(level, pos.x + 1, pos.y, pos.z, 1);
        var arrow = new Arrow(level, pos.x - 1, pos.y, pos.z, new ItemStack(Items.ARROW), null);
        arrow.pickup = AbstractArrow.Pickup.ALLOWED;
        arrow.setNoPhysics(true);
        var entities = List.<Entity>of(item, orb, arrow);
        for (var entity : entities) {
            entity.setNoGravity(true);
            if (!level.addFreshEntity(entity)) {
                serverFailure = "Couldn't spawn pickup entity " + entity.getType();
                return;
            }
        }
        lease = rate == 1.0D ? null : TemporalApi.get(item).acquireField(new TemporalField(
                TemporalScope.sphere(level.dimension(), pos, 4.0D), Set.of(TemporalChannel.ENTITY),
                rate, TemporalPauseSource.EXTERNAL_COMPATIBILITY));
        pickupEntities = entities;
    }

    private static void setItemRate(ItemEntity item, double scale) {
        lease.close();
        lease = TemporalApi.get(item).acquireField(new TemporalField(
                TemporalScope.entities(Set.of(item.getUUID())), Set.of(TemporalChannel.ENTITY),
                scale, TemporalPauseSource.EXTERNAL_COMPATIBILITY));
    }

    private static void spawn(ServerPlayer player) {
        var level = player.level();
        var pos = player.position().add(-4, 5, 0);
        var item = new ItemEntity(level, pos.x, pos.y, pos.z, new ItemStack(Items.DIAMOND), 0, 0, 0);
        item.setNoGravity(true);
        item.setNeverPickUp();
        level.addFreshEntity(item);
        lease = TemporalApi.get(item).acquireField(new TemporalField(
                TemporalScope.sphere(level.dimension(), pos.add(4, 0, 0), 1.5D),
                Set.of(TemporalChannel.ENTITY), 0.0D, TemporalPauseSource.EXTERNAL_COMPATIBILITY));
        serverItem = item;
    }

    private static void spawnProjectile(ServerPlayer player) {
        try {
            var level = player.level();
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("tensura", "aura_bullet"));
            var shot = type == null ? null : type.create(level, EntitySpawnReason.COMMAND);
            if (!(shot instanceof net.minecraft.world.entity.projectile.Projectile weapon)) {
                throw new IllegalStateException("Tensura aura bullet type is missing");
            }
            var pos = player.position().add(-4, 7, 0);
            projectileStart = pos;
            weapon.setPos(pos);
            weapon.setOwner(player);
            weapon.setNoGravity(true);
            weapon.setDeltaMovement(8, 0, 0);
            lease = TemporalApi.get(weapon).acquireField(new TemporalField(
                    TemporalScope.sphere(level.dimension(), pos.add(4, 0, 0), 1.5D),
                    Set.of(TemporalChannel.ENTITY), 0.0D, TemporalPauseSource.EXTERNAL_COMPATIBILITY));
            if (!level.addFreshEntity(weapon)) throw new IllegalStateException("Tensura aura bullet could not spawn");
            projectile = weapon;
        } catch (RuntimeException failure) {
            serverFailure = failure.toString();
        }
    }
}
