package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.protection.MisakaVitalState;
import org.academy.mixin.client.MisakaClientEntityManagerAccess;
import org.academy.mixin.client.MisakaClientLevelStorageAccess;
import org.academy.mixin.client.MisakaClientLookupAccess;
import org.academy.mixin.common.EntityStateAccessor;
import org.academy.mixin.common.LivingEntityDamageInvoker;
import org.academy.mixin.common.LivingHealthDataAccessor;
import org.academy.mixin.common.MisakaEntityLifecycleAccess;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Opt-in graphics and actual integrated-network checks in an isolated save only. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class MisakaProtectionClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.misakaProtectionSmoke");
    private static final List<String> PASSED = new ArrayList<>();
    private static int total, phase, ticks;
    private static boolean finished;
    private static volatile MisakaSisterEntity serverSister;
    private static volatile UUID identity;
    private static volatile int serial;
    private static volatile boolean chunkUnloaded;

    private MisakaProtectionClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!ENABLED || finished) return;
        var mc = Minecraft.getInstance();
        try {
            require(++total < 3600, "client smoke deadline");
            require(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .startsWith("misaka-protection"), "isolated game directory required");
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
            mc.options.pauseOnLostFocus = false;
            if (phase == 0 && mc.gui.screen() != null) return;
            ticks++;
            if (phase == 0) {
                if (ticks == 1) {
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    mc.getTutorial().setStep(TutorialSteps.NONE);
                    server(player -> {
                        player.setGameMode(GameType.CREATIVE);
                        player.setNoGravity(true);
                        var level = player.level();
                        for (var pos : BlockPos.betweenClosed(new BlockPos(2040, 200, 2040), new BlockPos(2056, 204, 2056))) {
                            level.setBlock(pos, pos.getY() == 200 ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
                        }
                        player.teleportTo(level, 2048.5, 201, 2043.5, Set.of(), 0, 8, false);
                    });
                }
                // Let the teleport's player tickets reach entity-ticking status before spawning.
                if (ticks < 80) return;
                server(player -> {
                    var level = player.level();
                    var sister = EntityTypes.MISAKA_SISTER.get().create(level, EntitySpawnReason.COMMAND);
                    require(sister != null, "sister factory");
                    sister.snapTo(2048.5, 201, 2048.5, 180, 0);
                    sister.setNoAi(true);
                    require(level.addFreshEntity(sister), "sister admission");
                    serverSister = sister;
                    identity = sister.getUUID();
                    serial = sister.getSerial();
                });
                next();
            } else if (phase == 1 && ticks >= 60) {
                var sister = clientSister();
                if (sister == null && ticks < 300) return;
                require(sister != null && sister.getHealth() == 20 && sister.getMaxHealth() == 20,
                        "authenticated spawn and health: " + (sister == null ? "client entity absent" :
                                "health=" + sister.getHealth() + ", maximum=" + sister.getMaxHealth()));
                require(sister.getSerial() == serial, "authenticated roster identity");
                sister.discard();
                sister.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                Objects.requireNonNull(mc.getConnection(), "Client disconnected")
                        .handleRemoveEntities(new ClientboundRemoveEntitiesPacket(sister.getId()));
                sister.getEntityData().set(LivingHealthDataAccessor.academy$healthAccessor(), 1.0f);
                sister.getEntityData().set(MisakaSisterEntity.serialDataAccessor(), serial + 1);
                require(sister.getSerial() == serial, "forged client serial cannot replace the accepted identity");
                var storage = (MisakaClientLevelStorageAccess) mc.level;
                var manager = (MisakaClientEntityManagerAccess) storage.academy$sisterEntityStorage();
                var lookup = (MisakaClientLookupAccess) manager.academy$sisterLookup();
                lookup.academy$sisterById().remove(sister.getId());
                lookup.academy$sisterByUuid().values().remove(sister);
                storage.academy$sisterTickingEntities().remove(sister);
                ((MisakaEntityLifecycleAccess) sister).academy$getLifecycleCallback().onRemove(Entity.RemovalReason.DISCARDED);
                ((LivingEntityDamageInvoker) sister).academy$setDead(true);
                sister.deathTime = 100;
                ((EntityStateAccessor) sister).academy$setRemovalReason(Entity.RemovalReason.KILLED);
                require(clientSister() == sister && !sister.isRemoved() && sister.getHealth() == 20,
                        "client forged removal/data writes are denied");
                require(sister.isAlive() && !sister.isDeadOrDying(), "client corrupted death mirrors cannot change life queries");
                MisakaVitalState.maintain(sister);
                require(!((LivingEntityDamageInvoker) sister).academy$isDead() && sister.deathTime == 0,
                        "client death mirrors are restored");
                PASSED.add("authenticated_spawn_and_forged_client_mutations");
                screenshot("standing");
                server(player -> {
                    require(player.level().getEntity(identity) == serverSister && !serverSister.isRemoved(),
                            "server fixture remains loaded before damage: removed=" + serverSister.isRemoved());
                    serverSister.invulnerableTime = 0;
                    require(serverSister.hurtServer(player.level(), serverSister.damageSources().generic(), 100), "accepted lethal hit");
                    require(serverSister.getHealth() == 1 && serverSister.isIncapacitated(), "server downed");
                });
                next();
            } else if (phase == 2 && ticks >= 35) {
                var sister = clientSister();
                require(sister != null && sister.getHealth() == 1 && sister.isIncapacitated()
                        && sister.isAlive() && !sister.isDeadOrDying(), "client downed state");
                screenshot("downed");
                PASSED.add("downed_state_and_render");
                server(player -> {
                    var server = player.level().getServer();
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "academy misaka recover " + serial);
                    require(serverSister.getHealth() == 10 && !serverSister.isIncapacitated(), "command recovery");
                });
                next();
            } else if (phase == 3 && ticks >= 35) {
                var sister = clientSister();
                require(sister != null && sister.getHealth() == 10 && !sister.isIncapacitated(), "client recovery");
                screenshot("recovered");
                PASSED.add("recovery_sync");
                server(player -> {
                    var previous = serverSister;
                    var nether = player.level().getServer().getLevel(Level.NETHER);
                    require(nether != null, "nether fixture");
                    nether.setChunkForced(0, 0, true);
                    nether.getChunkAt(new BlockPos(0, 200, 0));
                    var moved = previous.teleport(new TeleportTransition(nether, new Vec3(0.5, 200, 0.5), Vec3.ZERO,
                            180, 0, TeleportTransition.DO_NOTHING));
                    require(moved instanceof MisakaSisterEntity && moved != previous && previous.isRemoved(),
                            "cross-dimension instance handoff: moved=" + moved + ", same=" + (moved == previous)
                                    + ", removed=" + previous.isRemoved() + ", reason=" + previous.getRemovalReason());
                    require(player.level().getEntity(identity) == null, "old dimension relinquishes identity");
                    serverSister = (MisakaSisterEntity) moved;
                    serverSister.setNoGravity(true);
                    require(serverSister.getUUID().equals(identity) && serverSister.getHealth() == 10, "transferred identity and health");
                });
                next();
            } else if (phase == 4 && ticks >= 45) {
                require(clientSister() == null, "authorized cross-dimension untracking");
                server(player -> {
                    require(!serverSister.isRemoved(), "destination fixture remains loaded before return transfer");
                    require(serverSister.getHealth() == 10, "destination fixture remains unharmed before return transfer");
                    var destination = (ServerLevel) serverSister.level();
                    var moved = serverSister.teleport(new TeleportTransition(player.level(), new Vec3(2048.5, 201, 2048.5),
                            Vec3.ZERO, 180, 0, TeleportTransition.DO_NOTHING));
                    require(moved instanceof MisakaSisterEntity, "return transfer");
                    serverSister = (MisakaSisterEntity) moved;
                    destination.setChunkForced(0, 0, false);
                });
                next();
            } else if (phase == 5 && ticks >= 60) {
                var sister = clientSister();
                if (sister == null && ticks < 300) return;
                require(sister != null && sister.getHealth() == 10, "new tracking generation after transfer");
                PASSED.add("dimension_transfer_and_retracking");
                server(player -> player.teleportTo(player.level(), 4096.5, 100, 4096.5, Set.of(), 0, 0, false));
                next();
            } else if (phase == 6 && ticks >= 160) {
                require(clientSister() == null, "legitimate out-of-range tracking end");
                server(player -> chunkUnloaded = serverSister.isRemoved()
                        && serverSister.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK);
                if (!chunkUnloaded && ticks < 700) return;
                require(chunkUnloaded, "actual server chunk unload completed");
                PASSED.add("out_of_range_untracking");
                server(player -> player.teleportTo(player.level(), 2048.5, 201, 2043.5, Set.of(), 0, 8, false));
                next();
            } else if (phase == 7 && ticks >= 120) {
                var sister = clientSister();
                if (sister == null && ticks < 400) return;
                require(sister != null && sister.getHealth() == 10 && sister.getSerial() == serial, "return/reload retains life and identity");
                long count = 0;
                for (var entity : mc.level.entitiesForRendering()) if (entity.getUUID().equals(identity)) count++;
                require(count == 1, "no duplicate client instance");
                server(player -> {
                    var loaded = player.level().getEntity(identity);
                    require(loaded instanceof MisakaSisterEntity && loaded != serverSister,
                            "chunk reload creates exactly one fresh server instance");
                    serverSister = (MisakaSisterEntity) loaded;
                    require(serverSister.getHealth() == 10 && serverSister.getSerial() == serial,
                            "chunk reload retains accepted life and identity");
                });
                PASSED.add("chunk_unload_and_reload_without_duplicate");
                screenshot("returned");
                finish(null);
            }
        } catch (Throwable failure) {
            AcademyCraft.LOGGER.error("Misaka protection client smoke failed at phase {}", phase, failure);
            finish(failure);
        }
    }

    private static MisakaSisterEntity clientSister() {
        var level = Minecraft.getInstance().level;
        if (level == null || identity == null) return null;
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof MisakaSisterEntity sister && identity.equals(entity.getUUID())) return sister;
        }
        return null;
    }

    private static void server(Consumer<ServerPlayer> operation) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        require(server != null, "integrated server");
        server.submit(() -> operation.accept(server.getPlayerList().getPlayers().getFirst())).join();
    }

    private static Path output() { return Path.of(System.getProperty("academy.misakaProtectionOutput")); }
    private static void next() { phase++; ticks = 0; }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }

    private static void screenshot(String name) {
        Screenshot.takeScreenshot(Minecraft.getInstance().gameRenderer.mainRenderTarget(), image -> {
            try (image) { Files.createDirectories(output()); image.writeToFile(output().resolve(name + ".png")); }
            catch (Exception failure) { AcademyCraft.LOGGER.error("Misaka screenshot failed", failure); }
        });
    }

    private static void finish(Throwable failure) {
        if (finished) return;
        finished = true;
        try {
            Files.createDirectories(output());
            Files.writeString(output().resolve("result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(
                    Map.of("passed", failure == null, "phase", phase, "checks", PASSED,
                            "failure", failure == null ? "" : failure.toString())));
        } catch (Exception writeFailure) { AcademyCraft.LOGGER.error("Misaka result write failed", writeFailure); }
        Minecraft.getInstance().stop();
    }
}
