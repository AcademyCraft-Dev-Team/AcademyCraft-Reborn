package org.academy.internal.client.validation;

import org.misaka.api.server.network.ServerReceiveContext;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.entity.EntityExecutionHandle;
import org.academy.api.server.entity.EntityExecutionState;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.client.render.entitycut.FrozenExecutionClient;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

/** Finite isolated probe for a 24-kill burst and real frozen vanilla, ModelPart and GeckoLib models. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class FrozenCutBurstClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.frozenCutSmoke");
    private static final List<String> TYPES = List.of("minecraft:cow", "goblintraders:goblin_trader", "terra_entity:herpling");
    private static volatile List<UUID> TARGETS = List.of();
    private static final List<LivingEntity> SERVER_TARGETS = new ArrayList<>();
    private static final Set<UUID> FROZEN = new HashSet<>(), SPLIT = new HashSet<>();
    private static final List<String> PICTURES = new ArrayList<>();
    private static final List<String> CLEANUP_STATES = new ArrayList<>();
    private static int phase, phaseTicks, ticks, frozenCase;
    private static int prismaticPixelChecks;
    private static boolean opened, started, finished, capturePending, burstCaptured, cancellationVerified;
    private static volatile boolean ready;
    private static volatile String failure;
    private static volatile EntityExecutionHandle execution;
    private static Path directory;
    private static long committedBefore;

    private FrozenCutBurstClientSmoke() {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var mc = Minecraft.getInstance();
        try {
            directory = mc.gameDirectory.toPath().toAbsolutePath().normalize();
            check(directory.getFileName().toString().startsWith("entity-cut-smoke"), "Isolated copied smoke world required");
            check(++ticks < 2200 && failure == null, "Frozen cut smoke failed " + failure + " phase=" + phase);
            mc.options.pauseOnLostFocus = false;
            if (mc.level == null || mc.player == null) {
                if (mc.gui.screen() != null && ClientSmokeWarningConfirmer.confirm(mc.gui.screen())) return;
                if (!opened && mc.isGameLoadFinished() && mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen) {
                    check(Files.isRegularFile(directory.resolve("saves/test/level.dat")), "Missing isolated save");
                    opened = true;
                    mc.createWorldOpenFlows().openWorld("test", mc::stop);
                }
                return;
            }
            if (mc.gui.screen() instanceof DeathScreen) {
                if (ticks % 20 == 0) mc.player.connection.send(new ServerboundClientCommandPacket(
                        ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                return;
            }
            if (!started) {
                started = true;
                Files.deleteIfExists(directory.resolve("frozen-cut-burst-smoke.json"));
                Files.deleteIfExists(directory.resolve("frozen-cut-burst-failed.txt"));
                server(FrozenCutBurstClientSmoke::setup);
                return;
            }
            phaseTicks++;
            for (var id : TARGETS) {
                if (EntityCutClient.hasFrozenReplacement(id)) FROZEN.add(id);
                if (EntityCutClient.hasSplitReplacement(id)) SPLIT.add(id);
            }
            if (phase == 0 && ready && phaseTicks > 60) {
                if (TARGETS.stream().anyMatch(id -> mc.level.getEntity(id) == null)) return;
                committedBefore = EntityCutClient.diagnostics().committed();
                // Force native removal ahead of PREPARE for six mixed-model identities.
                for (var id : TARGETS.subList(0, 6)) {
                    var target = Objects.requireNonNull(mc.level.getEntity(id), "Frozen target disappeared");
                    mc.level.removeEntity(target.getId(), Entity.RemovalReason.DISCARDED);
                }
                server(player -> {
                    for (var target : SERVER_TARGETS) {
                        boolean cast = ZeroDimensionPoint.Server.tryCast(player, target.getBoundingBox().getCenter().subtract(player.getEyePosition()));
                        check(cast && target.getHealth() <= 0, "Actual zero-dimension hit missed " + target);
                    }
                });
                next(1);
            } else if (phase == 1) {
                check(phaseTicks < 180, "Missing burst presentations frozen=" + FROZEN.size() + " split=" + SPLIT.size()
                        + " diagnostics=" + EntityCutClient.diagnostics());
                if (!burstCaptured && !FROZEN.isEmpty() && !capturePending) { burstCaptured = true; capture(mc, "burst-frozen"); }
                if (FROZEN.size() != 24 || SPLIT.size() != 24 || capturePending) return;
                check(EntityCutClient.diagnostics().committed() - committedBefore == 24, "Burst did not settle exactly once per target");
                capture(mc, "burst-halves");
                next(2);
            } else if (phase == 2 && !capturePending && phaseTicks > 10) {
                ready = false;
                server(FrozenCutBurstClientSmoke::prepareFrozen);
                next(3);
            } else if (phase == 3 && ready && phaseTicks > 12) {
                server(player -> {
                    execution = CrossingTheAbyss.Server.trySeparate(player, SERVER_TARGETS.getFirst(), 1);
                    check(execution != null, "Abyss skill entry rejected");
                });
                next(4);
            } else if (phase == 4) {
                if (execution == null) return;
                if (FrozenExecutionClient.hasFrozenModel(execution.executionId()) && !capturePending
                        && phaseTicks >= 10 && FrozenExecutionClient.displacement(execution.executionId()).length() >= .8) {
                    check(FrozenExecutionClient.frozenTriangles(execution.executionId()) > 0, "Frozen execution has no real model geometry");
                    var original = mc.level.getEntity(SERVER_TARGETS.getFirst().getUUID());
                    check(original instanceof LivingEntity living && living.isAlive() && !living.isInvisible() && living.getHealth() > 0,
                            "Live body missing during soul separation");
                    if (!cancellationVerified) {
                        server(player -> execution.cancel());
                        next(6);
                    } else {
                        capture(mc, "abyss-soul-separation-" + frozenCase);
                        next(5);
                    }
                } else check(execution.state() == EntityExecutionState.PREPARING, "Execution completed without a rendered frozen model");
            } else if (phase == 6 && execution.state() == EntityExecutionState.CANCELLED) {
                if (FrozenExecutionClient.hasFrozenModel(execution.executionId())) return;
                var target = mc.level.getEntity(SERVER_TARGETS.getFirst().getUUID());
                check(target != null && target.isAlive() && !target.isInvisible(),
                        "Cancelled execution did not restore the ordinary model");
                cancellationVerified = true;
                server(player -> SERVER_TARGETS.getFirst().discard());
                next(2);
            } else if (phase == 5 && !capturePending && execution.receipt().deathSettled()
                    && !execution.receipt().worldReferencesRemain()
                    && (execution.state() == EntityExecutionState.VERIFIED || phaseTicks >= 60)
                    && mc.level.getEntity(SERVER_TARGETS.getFirst().getUUID()) == null) {
                check(!FrozenExecutionClient.hasFrozenModel(execution.executionId()), "Completed execution retained its model mask");
                CLEANUP_STATES.add(TYPES.get(frozenCase) + " " + execution.state());
                if (++frozenCase < TYPES.size()) next(2);
                else {
                    var report = Map.of("passed", true, "burst_targets", 24, "frozen_targets", FROZEN.size(), "split_targets", SPLIT.size(),
                            "frozen_model_types", TYPES, "execution_rendered_frames", FrozenExecutionClient.renderedFrames(), "screenshots", PICTURES,
                            "execution_cleanup_states", CLEANUP_STATES, "cancel_restores_model", cancellationVerified,
                            "prismatic_separated_soul_pixel_checks", prismaticPixelChecks);
                    Files.writeString(directory.resolve("frozen-cut-burst-smoke.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
                    AcademyCraft.LOGGER.info("FROZEN_CUT_BURST_SMOKE_PASSED {}", report);
                    finished = true;
                    mc.stop();
                }
            }
        } catch (Throwable error) {
            finished = true;
            AcademyCraft.LOGGER.error("FROZEN_CUT_BURST_SMOKE_FAILED", error);
            try { Files.writeString(directory.resolve("frozen-cut-burst-failed.txt"), error.toString()); } catch (Exception ignored) {}
            mc.stop();
        }
    }

    private static void setup(ServerPlayer player) {
        var level = player.level();
        try {
            check(level.getServer().getWorldPath(LevelResource.ROOT).toRealPath()
                    .startsWith(directory.resolve("saves").toRealPath()), "Fixture save escaped its isolated directory");
        } catch (IOException failure) { throw new IllegalStateException("Cannot verify isolated fixture save", failure); }
        for (var entity : level.getEntitiesOfClass(Entity.class, new AABB(2038, 198, 2036, 2087, 210, 2067),
                entity -> !(entity instanceof Player))) entity.discard();
        for (var position : BlockPos.betweenClosed(new BlockPos(2038, 200, 2036), new BlockPos(2086, 208, 2066))) {
            level.getChunkAt(position);
            level.setBlock(position, position.getY() == 200 ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
        }
        player.setGameMode(GameType.CREATIVE);
        player.setNoGravity(true);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        aim(player, new Vec3(2048.5, 204, 2038.5), new Vec3(2050, 201.8, 2050));
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.MELTDOWNER.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.addPlayerSkill(player, Skills.ZERO_DIMENSION_POINT.get().getKeyString());
        if (!Skills.ZERO_DIMENSION_POINT.get().isEnabled(player)) system.toggleSkill(player.getUUID(), Skills.ZERO_DIMENSION_POINT.get().getKeyString());
        var data = system.getPlayerData(player.getUUID());
        data.setAcademyMaxCp(20000); data.getCpData().setMaxCP(20000); data.getCpData().setAvailableCP(20000);
        level.dimensionType().defaultClock().ifPresent(clock -> level.getServer().clockManager().setTotalTicks(clock, 6000));
        var identities = new ArrayList<UUID>();
        for (int index = 0; index < 24; index++) {
            var target = spawn(player, TYPES.get(index % TYPES.size()), new Vec3(2041 + index % 6 * 3.8, 201, 2045 + Math.floorDiv(index, 6) * 4.5));
            SERVER_TARGETS.add(target);
            identities.add(target.getUUID());
        }
        TARGETS = List.copyOf(identities);
        ready = true;
    }

    private static void prepareFrozen(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        if (frozenCase == 0) {
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(player.getUUID(), 5);
            system.addPlayerSkill(player, Skills.CROSSING_THE_ABYSS.get().getKeyString());
            var data = system.getPlayerData(player.getUUID());
            data.setAcademyMaxCp(20000);
            data.getCpData().setMaxCP(20000);
            data.getCpData().setAvailableCP(20000);
            if (!CrossingTheAbyss.Server.isActive(player)) {
                var packet = CrossingTheAbyss.TogglePacket.INSTANCE;
                CrossingTheAbyss.Server.handleToggle(packet, new ServerReceiveContext(player.connection));
            }
        }
        SERVER_TARGETS.clear();
        var target = spawn(player, TYPES.get(frozenCase), new Vec3(2080.5, 201, 2048.5));
        SERVER_TARGETS.add(target);
        aim(player, new Vec3(2083, 202, 2043), target.getBoundingBox().getCenter());
        execution = null;
        ready = true;
    }

    private static LivingEntity spawn(ServerPlayer player, String id, Vec3 position) {
        var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(id));
        var target = (Mob) Objects.requireNonNull(type.create(player.level(), EntitySpawnReason.COMMAND), id);
        requireAttribute(target, Attributes.MAX_HEALTH).setBaseValue(40);
        target.setHealth(40);
        target.setNoGravity(true); target.setNoAi(true); target.setPersistenceRequired();
        target.snapTo(position.x, position.y, position.z, 180, 0);
        check(player.level().addFreshEntity(target), "Fixture spawn rejected " + id);
        return target;
    }

    private static void aim(ServerPlayer player, Vec3 position, Vec3 target) {
        var delta = target.subtract(position.add(0, player.getEyeHeight(), 0));
        player.connection.teleport(position.x, position.y, position.z, (float) Math.toDegrees(Math.atan2(-delta.x, delta.z)),
                (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
    }

    private static void capture(Minecraft mc, String name) {
        capturePending = true;
        var file = "frozen-cut-" + name + ".png";
        Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> mc.execute(() -> {
            var path = directory.resolve("screenshots").resolve(file);
            try {
                check(Files.isRegularFile(path), "Missing screenshot " + message.getString());
                if (name.startsWith("abyss-soul-separation-")) {
                    var pixels = ImageIO.read(path.toFile());
                    int magenta = 0;
                    for (int x = pixels.getWidth() / 2 - 220; x < pixels.getWidth() / 2 + 220; x++) {
                        for (int y = pixels.getHeight() / 2 - 140; y < pixels.getHeight() / 2 + 140; y++) {
                            if (Math.abs(x - pixels.getWidth() / 2) < 12 && Math.abs(y - pixels.getHeight() / 2) < 12) continue;
                            int color = pixels.getRGB(x, y);
                            int r = color >> 16 & 255, g = color >> 8 & 255, b = color & 255;
                            if (r > g + 20 && b > g + 20) magenta++;
                        }
                    }
                    check(magenta >= 8, "Frozen model surface did not produce its prismatic pixels " + name);
                    prismaticPixelChecks++;
                }
                PICTURES.add(path.toString());
            } catch (Exception error) { failure = error.toString(); }
            finally { capturePending = false; }
        }));
    }
    private static void next(int value) { phase = value; phaseTicks = 0; }
    private static void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private static void server(Consumer<ServerPlayer> action) {
        var mc = Minecraft.getInstance();
        var server = Objects.requireNonNull(mc.getSingleplayerServer());
        var id = Objects.requireNonNull(mc.player).getUUID();
        server.execute(() -> {
            try { action.accept(Objects.requireNonNull(server.getPlayerList().getPlayer(id))); }
            catch (Throwable error) { failure = error.toString(); AcademyCraft.LOGGER.error("Frozen cut server fixture failed", error); }
        });
    }
}
