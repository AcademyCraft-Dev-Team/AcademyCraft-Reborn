package org.academy.validation;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.animal.cow.Cow;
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
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.client.animation.SkillCastAnimationClient;
import org.academy.internal.client.render.vfx.RailgunChargeVfxClient;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.common.ability.electromaster.skills.lv4.Railgun;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.SkillCastPosePacket;

import java.util.Set;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class TemporalRewindSmoke {
    private enum Phase {
        START, SPAWN, RECORD, EFFECTS, EXPIRE, REWIND, HOLD, RESUME, CLOSE,
        SURVIVAL, SELF_RECORD, SELF_REWIND, SELF_RELEASE, DONE
    }

    private static final VfxGraphManager GRAPHS = VfxGraphManager.INSTANCE;
    private static final int END_TICK = 8;

    // Only the integrated server reads these objects. Publish progress, not mutable world state.
    private static Cow subject;
    private static TemporalTimeline timeline;
    private static ServerPlayer self;
    private static volatile Vec3 origin, serverPosition;
    private static volatile int subjectId = -1;
    private static volatile boolean paused;
    private static volatile Throwable failure;

    private static Phase phase = Phase.START;
    private static boolean opened;
    private static int startupTicks, ticks;
    private static Particle flame, outside;
    private static ActiveEffect effect;
    private static long born, stopped;
    private static boolean graphRendered, flameReplayed, graphReplayed;
    private static double previousTime = -1, previousX;
    private static float previousAge;
    private static int backwards, heldTicks, playerAge;
    private static Particle owned, unowned;
    private static boolean ownedReplayed;
    private static long castStart, castStop;
    private static boolean castVisible, castReplayed;
    private static float previousElapsed;
    private static int reverseCastFrames;
    private static int releasedTicks;

    private TemporalRewindSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (phase == Phase.DONE) return;
        var client = Minecraft.getInstance();
        try {
            if (failure != null) throw new IllegalStateException("Integrated server failed", failure);
            var server = client.getSingleplayerServer();
            if (client.player == null || client.level == null || server == null) {
                openWorld(client);
                return;
            }
            client.options.pauseOnLostFocus = false;
            if (++ticks > 1200) throw new IllegalStateException("Smoke timed out");
            if (phase == Phase.START) {
                if (ticks < 60 || client.gui.screen() != null || client.gui.overlay() != null
                        || !GRAPHS.isInitialized()) return;
                phase = Phase.SPAWN;
                var id = client.player.getUUID();
                execute(server, () -> spawn(server.getPlayerList().getPlayer(id)));
                return;
            }
            if (phase == Phase.CLOSE || phase == Phase.SURVIVAL || phase == Phase.SELF_RECORD
                    || phase == Phase.SELF_REWIND || phase == Phase.SELF_RELEASE) {
                sampleSelf(client, server);
                return;
            }
            if (!(client.level.getEntity(subjectId) instanceof Cow actor)) return;
            if (phase == Phase.SPAWN) {
                phase = Phase.RECORD;
                execute(server, () -> timeline = TemporalApi.get(server).record(TemporalScope.sphere(
                        subject.level().dimension(), subject.position().add(3, -7, -5), 24), 200));
                return;
            }
            sample(client, server, actor);
        } catch (Throwable error) {
            AcademyCraft.LOGGER.error("TEMPORAL_REWIND_SMOKE_FAILED phase={} ticks={} time={} backwards={} "
                            + "held={} flame={} graph={} screen={}", phase, ticks, previousTime, backwards,
                    heldTicks, flameReplayed, graphReplayed, client.gui.screen(), error);
            phase = Phase.DONE;
            client.stop();
        }
    }

    private static void sampleSelf(Minecraft client, MinecraftServer server) {
        var player = client.player;
        var track = TemporalReplayClient.track(player);
        switch (phase) {
            case CLOSE -> {
                if (TemporalReplayClient.active()) return;
                phase = Phase.SURVIVAL;
                client.options.setCameraType(CameraType.FIRST_PERSON);
                var id = player.getUUID();
                execute(server, () -> {
                    self = server.getPlayerList().getPlayer(id);
                    self.setGameMode(GameType.SURVIVAL);
                    self.setNoGravity(true);
                });
            }
            case SURVIVAL -> {
                if (player.gameMode() != GameType.SURVIVAL || !player.isNoGravity()) return;
                phase = Phase.SELF_RECORD;
                execute(server, () -> {
                    origin = self.position().add(0, 18, 0);
                    self.connection.teleport(new PositionMoveRotation(origin, Vec3.ZERO,
                            self.getYRot(), self.getXRot()), Set.of());
                    command(server, "record entity @s");
                });
            }
            case SELF_RECORD -> {
                if (track == null || track.tick() < 12) return;
                if (track.spatial()) throw new IllegalStateException("Expected a single-entity track");
                if (owned == null) {
                    TemporalParticleHistory.emit(player, () -> owned = flame(client, player, 0));
                    unowned = flame(client, player, 0);
                    castStart = track.tick();
                    player.setData(AttachmentTypes.RAILGUN_DATA, new Railgun.Data(true, true, 12, false, false));
                    RailgunChargeVfxClient.register();
                    RailgunChargeVfxClient.tick(null);
                    SkillCastAnimationClient.onPacket(new SkillCastPosePacket(player.level().dimension().identifier(),
                            player.getId(), SkillCastPoseId.ELECTRO_COIN_CHARGE,
                            (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_LOOPING
                                    | SkillCastPosePacket.FLAG_CHARGING), 80, 0, 0.6F));
                    execute(server, () -> self.teleportTo(origin.x + 5, origin.y, origin.z));
                    return;
                }
                if (castStop == 0) {
                    if (track.tick() < castStart + 16 || !castVisible) return;
                    castStop = track.tick();
                    player.removeData(AttachmentTypes.RAILGUN_DATA);
                    RailgunChargeVfxClient.tick(null);
                    SkillCastAnimationClient.onPacket(new SkillCastPosePacket(player.level().dimension().identifier(),
                            player.getId(), SkillCastPoseId.NONE, (byte) 0, 0, 0));
                    return;
                }
                if (track.tick() < castStop + 8 || SkillCastAnimationClient.sampleFirstPerson(player) != null
                        || GRAPHS.activeEffects().stream().anyMatch(e -> e.assetKey().endsWith("railgun_charge"))) return;
                if (owned.isAlive() || unowned.isAlive() || player.getX() < origin.x + 4.9
                        || serverPosition.x < origin.x + 4.9) return;
                phase = Phase.SELF_REWIND;
                execute(server, () -> command(server, "rewind 200 0.5"));
            }
            case SELF_REWIND -> {
                if (track == null || !track.playing()) return;
                if (unowned.isAlive()) throw new IllegalStateException("Unowned particle was resurrected");
                if (owned.isAlive()) ownedReplayed = true;
                if (track.time(1) != 0) return;
                if (!ownedReplayed || owned.isAlive()) throw new IllegalStateException("Missing owned particle replay");
                if (!castReplayed || reverseCastFrames < 2 || SkillCastAnimationClient.sampleFirstPerson(player) != null) {
                    throw new IllegalStateException("Missing historical cast or hand effect: " + reverseCastFrames);
                }
                requireOrigin(client);
                phase = Phase.SELF_RELEASE;
                playerAge = player.tickCount;
                execute(server, () -> command(server, "close"));
            }
            case SELF_RELEASE -> {
                if (TemporalReplayClient.active()) return;
                requireOrigin(client);
                if (++releasedTicks < 20) return;
                if (player.tickCount <= playerAge) throw new IllegalStateException("Player remained frozen after close");
                phase = Phase.DONE;
                AcademyCraft.LOGGER.info("TEMPORAL_REWIND_SMOKE_PASSED backwards={} held={} flame={} graph={} "
                                + "owned={} selfReleased={} castFrames={} handGraph={}", backwards, heldTicks,
                        flameReplayed, graphReplayed, ownedReplayed, releasedTicks, reverseCastFrames, castReplayed);
                client.stop();
            }
            default -> throw new IllegalStateException("Unexpected self phase");
        }
    }

    private static void requireOrigin(Minecraft client) {
        if (!client.options.getCameraType().isFirstPerson() || client.getCameraEntity() != client.player
                || client.player.position().distanceToSqr(origin) > 0.01 || serverPosition.distanceToSqr(origin) > 0.01) {
            throw new IllegalStateException("Player mismatch: origin=" + origin + " server=" + serverPosition
                    + " client=" + client.player.position());
        }
    }

    private static void command(MinecraftServer server, String action) {
        var source = self.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS);
        try {
            if (server.getCommands().getDispatcher().execute("academy debug tick timeline " + action, source) <= 0) {
                throw new IllegalStateException("Timeline command rejected: " + action);
            }
        } catch (CommandSyntaxException error) {
            throw new IllegalStateException("Invalid timeline command: " + action, error);
        }
    }

    private static void sample(Minecraft client, MinecraftServer server, Entity actor) {
        var track = TemporalReplayClient.track(actor);
        if (track == null) {
            if (phase == Phase.RECORD && !TemporalReplayClient.active()) return;
            throw new IllegalStateException("Missing subject track");
        }
        var player = client.player;
        if (TemporalReplayClient.track(player.getX(), player.getY(), player.getZ()) != track
                || player.gameMode() != GameType.CREATIVE || !TemporalReplayClient.immune(player)
                || TemporalReplayClient.track(player) != null) {
            throw new IllegalStateException("In-sphere creative player is not immune");
        }
        var frame = client.getEntityRenderDispatcher().extractEntity(actor, 0.5F);
        switch (phase) {
            case RECORD -> {
                if (track.tick() < 24) return;
                born = track.tick();
                flame = flame(client, actor, 0);
                outside = flame(client, actor, 40);
                effect = GRAPHS.spawnFollow(AcademyCraft.academy("vfxgraph/minimal_burst"), actor);
                effect.setAlwaysVisible(true);
                phase = Phase.EFFECTS;
            }
            case EFFECTS -> {
                if (track.tick() < born + 10 || !graphRendered) return;
                GRAPHS.stop(effect);
                stopped = track.tick();
                phase = Phase.EXPIRE;
            }
            case EXPIRE -> {
                if (track.tick() < stopped + 12 || flame.isAlive() || outside.isAlive()
                        || GRAPHS.activeEffects().contains(effect)) return;
                phase = Phase.REWIND;
                execute(server, () -> {
                    int available = timeline.availableTicks();
                    if (available >= TemporalTimeline.MAX_TICKS || timeline.rewind(available - END_TICK, 0.5) <= 0) {
                        throw new IllegalStateException("Recording did not fit within the history window");
                    }
                });
            }
            case REWIND -> {
                if (!track.playing()) return;
                double time = track.time(1);
                if (outside.isAlive()) throw new IllegalStateException("Outside particle was resurrected");
                if (time >= born && time <= stopped + 2 && flame.isAlive()) flameReplayed = true;
                if (time < previousTime && frame.x < previousX - 0.001 && frame.ageInTicks < previousAge) {
                    backwards++;
                }
                previousTime = time;
                previousX = frame.x;
                previousAge = frame.ageInTicks;
                if (!paused || time != END_TICK) return;
                if (backwards < 3 || !flameReplayed || !graphReplayed) {
                    throw new IllegalStateException("Missing reverse motion, animation, particle or graph submission");
                }
                playerAge = player.tickCount;
                phase = Phase.HOLD;
            }
            case HOLD -> {
                if (!paused || !track.playing() || track.time(1) != END_TICK || frame.x != previousX
                        || frame.ageInTicks != previousAge || flame.isAlive() || outside.isAlive()) {
                    throw new IllegalStateException("Automatic hold lost its final frame");
                }
                if (++heldTicks < 10) return;
                if (player.tickCount <= playerAge) throw new IllegalStateException("Creative player tick stopped");
                phase = Phase.RESUME;
                execute(server, () -> timeline.resume());
            }
            case RESUME -> {
                if (track.playing() || frame.x <= previousX + 0.1 || frame.ageInTicks <= previousAge + 1) return;
                phase = Phase.CLOSE;
                execute(server, () -> {
                    timeline.close();
                    subject.discard();
                });
            }
            default -> throw new IllegalStateException("Unexpected sampling phase");
        }
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (phase == Phase.SELF_RECORD || phase == Phase.SELF_REWIND) {
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            var pose = SkillCastAnimationClient.sampleFirstPerson(player);
            if (pose == null || pose.pose() != SkillCastPoseId.ELECTRO_COIN_CHARGE) return;
            if (phase == Phase.SELF_RECORD) {
                if (GRAPHS.activeEffects().stream().anyMatch(e -> e.assetKey().endsWith("railgun_charge")
                        && e.renderVisible())) castVisible = true;
            } else {
                if (pose.elapsedSeconds() < previousElapsed) reverseCastFrames++;
                previousElapsed = pose.elapsedSeconds();
                if (GRAPHS.replayedEffectCount() > 0) castReplayed = true;
            }
            return;
        }
        if (phase == Phase.EFFECTS && effect.effect().buffer().count() > 0) graphRendered = true;
        if (phase != Phase.REWIND || GRAPHS.replayedEffectCount() == 0) return;
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(subjectId) instanceof Cow actor)) return;
        var track = TemporalReplayClient.track(actor);
        if (track != null && track.playing() && track.tick() >= born - 1 && track.tick() <= stopped + 1) {
            graphReplayed = true;
        }
    }

    private static Particle flame(Minecraft client, Entity actor, int offset) {
        var particle = client.particleEngine.createParticle(ParticleTypes.FLAME,
                actor.getX() + offset, actor.getY(), actor.getZ(), 0, 0, 0);
        if (particle == null) throw new IllegalStateException("Could not create flame particle");
        particle.setLifetime(8);
        return particle;
    }

    private static void execute(MinecraftServer server, Runnable action) {
        server.execute(() -> {
            try {
                action.run();
            } catch (Throwable error) {
                failure = error;
            }
        });
    }

    private static void spawn(ServerPlayer player) {
        subject = new Cow(EntityTypes.COW, player.level());
        subject.setNoAi(true);
        subject.setNoGravity(true);
        subject.setPersistenceRequired();
        subject.setPos(player.position().add(-3, 15, 5));
        if (!player.level().addFreshEntity(subject)) throw new IllegalStateException("Could not spawn subject");
        subjectId = subject.getId();
    }

    @SubscribeEvent
    public static void move(ServerTickEvent.Pre event) {
        if (self != null) {
            serverPosition = self.position();
            return;
        }
        if (timeline == null) return;
        paused = timeline.mode() == TemporalTimeline.Mode.PAUSED;
        if (timeline.mode() == TemporalTimeline.Mode.RECORDING) {
            subject.setPos(subject.position().add(0.1, 0, 0));
        }
    }

    private static void openWorld(Minecraft client) {
        if (++startupTicks > 1800) throw new IllegalStateException("World did not load");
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
            client.createWorldOpenFlows().createFreshLevel("rewind-" + System.currentTimeMillis(),
                    new LevelSettings("Temporal rewind smoke", GameType.CREATIVE,
                            new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
                            true, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(20261130L, false, false), WorldPresets::createNormalWorldDimensions, screen);
        }
    }
}
