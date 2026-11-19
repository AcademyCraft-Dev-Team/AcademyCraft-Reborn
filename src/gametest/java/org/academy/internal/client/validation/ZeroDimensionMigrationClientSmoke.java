package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.spatial.SpatialTransferOperations;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.client.ability.meltdowner.ZeroDimensionTransferClient;
import org.academy.internal.client.ability.meltdowner.ZeroDimensionTransferScreen;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.academy.internal.common.ability.teleport.chunk.ChunkTicketLeaseManager;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.misaka.MisakaNetworkClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferData.*;
import static org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets.*;

/** Opt-in real skill-network, mod-model, player and instrument-panel acceptance in an isolated save. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class ZeroDimensionMigrationClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.zeroTransferSmoke");
    private static final Vec3 HOME = new Vec3(2048.5, 201, 2042.5);
    private static final Point REMOTE = new Point("minecraft:the_nether", 2080.5, 201, 2048.5);
    private static final BlockPos CHEST = new BlockPos(2048, 201, 2047);
    private static final List<String> PASSED = new ArrayList<>();
    private static final List<String> PICTURES = new ArrayList<>();
    private static Path directory;
    private static boolean opened, started, finished, capturePending;
    private static int ticks, stage, caseIndex, stageTicks, scene;
    private static UUID lastOperation;
    private static volatile String failure;
    private static volatile boolean ready, verified;
    private static volatile Settings settings;
    private static volatile Point expected;
    private static LivingEntity subject;
    private static Entity decoy;
    private static ZeroDimensionProgramProbe programProbe;
    private static VitalSuppressionLease lease;
    private static VitalSuppressionLease permanent;

    private ZeroDimensionMigrationClientSmoke() {}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        var mc = Minecraft.getInstance();
        try {
            directory = mc.gameDirectory.toPath().toAbsolutePath().normalize();
            require(directory.getFileName().toString().startsWith("entity-cut-smoke"), "Isolated smoke directory required");
            require(++ticks < 4000 && failure == null, "Smoke failed or timed out " + failure + " stage=" + stage + " case=" + caseIndex);
            mc.options.pauseOnLostFocus = false;
            if (mc.level == null || mc.player == null) {
                if (mc.gui.screen() != null && ClientSmokeWarningConfirmer.confirm(mc.gui.screen())) return;
                if (!opened && mc.isGameLoadFinished() && mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen) {
                    require(Files.isRegularFile(directory.resolve("saves/test/level.dat")), "Isolated test save required");
                    opened = true;
                    mc.createWorldOpenFlows().openWorld("test", mc::stop);
                }
                return;
            }
            if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.DeathScreen) {
                if (ticks % 20 == 0) mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundClientCommandPacket(
                        net.minecraft.network.protocol.game.ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                return;
            }
            if (!started) { started = true; server(ZeroDimensionMigrationClientSmoke::setup); return; }
            stageTicks++;
            if (stage == 0) {
                if (!ready || stageTicks < 60) return;
                ready = false;
                server(ZeroDimensionMigrationClientSmoke::prepareCase);
                next(1);
            } else if (stage == 1) {
                if (!ready) return;
                mc.gui.setScreen(null);
                ZeroDimensionTransferClient.send(new Command(Action.SAVE, settings, "", -1, null, null));
                next(2);
            } else if (stage == 2) {
                var state = ZeroDimensionTransferClient.state();
                if (state == null || !state.enabled() || !state.settings().equals(settings) || stageTicks < 5) return;
                MisakaNetworkClient.send(ZeroDimensionPoint.UsePacket.INSTANCE);
                next(3);
            } else if (stage == 3) {
                var state = ZeroDimensionTransferClient.state();
                if (state == null || state.session() == null || state.session().id().equals(lastOperation)) return;
                var session = state.session();
                require(session.status() != SpatialTransferOperations.Status.FAILED && session.status() != SpatialTransferOperations.Status.CANCELLED,
                        "Skill rejected case " + caseIndex + " " + session.detail());
                if (session.status() == SpatialTransferOperations.Status.SELECTING) {
                    var candidate = session.candidates().stream().filter(value -> value.id().equals(subject.getUUID())).findFirst().orElseThrow();
                    require(mc.gui.screen() instanceof ZeroDimensionTransferScreen, "Candidate selection did not open its panel");
                    var screen = (ZeroDimensionTransferScreen) mc.gui.screen();
                    var button = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                            .filter(value -> value.getMessage().getString().equals(candidate.name())).findFirst().orElseThrow();
                    button.onPress(new InputWithModifiers() { public int input() { return 257; } public int modifiers() { return 0; } });
                    return;
                }
                if (session.status() != SpatialTransferOperations.Status.READY) return;
                expected = session.destination();
                lastOperation = session.id();
                if (mc.gui.screen() instanceof ZeroDimensionTransferScreen screen) {
                    press(screen, "screen.academy.zero_transfer.commit");
                    PASSED.add("explicit_remote_candidate_selection_" + caseIndex);
                } else ZeroDimensionTransferClient.release();
                next(4);
            } else if (stage == 4) {
                var state = ZeroDimensionTransferClient.state();
                if (state == null || state.session() == null || !state.session().id().equals(lastOperation)) return;
                require(state.session().status() != SpatialTransferOperations.Status.FAILED
                        && state.session().status() != SpatialTransferOperations.Status.RECOVERY_REQUIRED, "Commit failed " + state.session().detail());
                if (state.session().status() != SpatialTransferOperations.Status.TRANSFERRED || stageTicks < 10) return;
                verified = false;
                server(ZeroDimensionMigrationClientSmoke::verifyCase);
                next(5);
            } else if (stage == 5) {
                if (!verified || stageTicks < 8) return;
                require(mc.getEntityRenderDispatcher().getRenderer(mc.getEntityRenderDispatcher().extractEntity(mc.player, 1)) != null,
                        "Player renderer unavailable after migration");
                if (++caseIndex < 10) { ready = false; server(ZeroDimensionMigrationClientSmoke::prepareCase); next(1); }
                else { verified = false; server(ZeroDimensionMigrationClientSmoke::beginRespawn); next(11); }
            } else if (stage == 11) {
                if (mc.player.getHealth() <= 0 || stageTicks < 20) return;
                server(player -> {
                    require(player != subject && !lease.isActive() && !VitalSuppressionService.isSuppressed(player),
                            "Respawn retained a migrated player's suppression");
                    player.heal(100);
                    require(player.getHealth() >= player.getMaxHealth() - .01, "Respawn could not restore health");
                    aim(player, HOME, HOME.add(0, 1, 5));
                    PASSED.add("migrated_player_respawn_clears_suppression");
                    verified = true;
                });
                next(12);
            } else if (stage == 12) {
                if (!verified || stageTicks < 10) return;
                require(mc.getEntityRenderDispatcher().getRenderer(mc.getEntityRenderDispatcher().extractEntity(mc.player, 1)) != null,
                        "Respawn player renderer unavailable");
                mc.options.guiScale().set(2);
                mc.resizeGui();
                for (int index = 0; index < 8; index++) {
                    var point = new Point("minecraft:overworld", HOME.x + index, HOME.y, HOME.z);
                    ZeroDimensionTransferClient.send(new Command(Action.SAVE_MARK, settings.remote(point), "Home " + (index + 1), index, null, null));
                }
                next(14);
            } else if (stage == 14) {
                var state = ZeroDimensionTransferClient.state();
                if (state == null || state.marks().size() != 8 || stageTicks < 5) return;
                ZeroDimensionTransferClient.send(new Command(Action.LOAD_MARK, null, "", 3, null, null));
                next(15);
            } else if (stage == 15) {
                var state = ZeroDimensionTransferClient.state();
                if (state == null || state.settings().remote().x() != HOME.x + 3 || stageTicks < 5) return;
                PASSED.add("eight_coordinate_slots_roundtrip");
                ZeroDimensionTransferClient.open();
                next(6);
            } else if (stage == 6) {
                if (!(mc.gui.screen() instanceof ZeroDimensionTransferScreen screen) || stageTicks < 10 || capturePending) return;
                verifyPanel(screen);
                capture(mc, "address");
                next(7);
            } else if (stage == 7) {
                if (capturePending || stageTicks < 5) return;
                var screen = (ZeroDimensionTransferScreen) mc.gui.screen();
                String[] pages = {"page.selection", "page.marks", "page.consent", "page.targets"};
                if (scene < pages.length) {
                    press(screen, "screen.academy.zero_transfer." + pages[scene]);
                    scene++;
                    next(8);
                } else {
                    press((ZeroDimensionTransferScreen) mc.gui.screen(), "screen.academy.zero_transfer.page.address");
                    mc.options.guiScale().set(4);
                    mc.resizeGui();
                    next(9);
                }
            } else if (stage == 8) {
                if (stageTicks < 10 || capturePending) return;
                verifyPanel((ZeroDimensionTransferScreen) mc.gui.screen());
                capture(mc, "page-" + scene);
                next(7);
            } else if (stage == 9) {
                if (stageTicks < 10 || capturePending) return;
                verifyPanel((ZeroDimensionTransferScreen) mc.gui.screen());
                capture(mc, "scale-4");
                next(10);
            } else if (stage == 10 && !capturePending && stageTicks > 10) {
                verifyScrolling((ZeroDimensionTransferScreen) mc.gui.screen());
                ZeroDimensionTransferClient.send(new Command(Action.LOAD_MARK, null, "", 7, null, null));
                mc.gui.setScreen(null);
                next(26);
            } else if (stage == 26) {
                var state = ZeroDimensionTransferClient.state();
                if (state == null || state.settings().remote().x() != HOME.x + 7 || stageTicks < 5) return;
                ZeroDimensionProgramProbe.checkEditor();
                verified = false;
                server(player -> programProbe = ZeroDimensionProgramProbe.start(player, HOME));
                next(27);
            } else if (stage == 27) {
                require(stageTicks < 400, "Precision program did not settle");
                if (!verified) {
                    if (stageTicks % 10 == 0) server(player -> {
                        if (!verified) verified = programProbe.settled(player);
                    });
                    return;
                }
                PASSED.add("editor_graph_migrates_entity_to_saved_address_moves_two_blocks_and_cuts");
                long vfxFrames = org.academy.internal.client.render.vfx.ZeroDimensionCutVfx.sampledFrames();
                require(vfxFrames > 0, "Transfer endpoints did not submit their green cut VFX");
                var report = java.util.Map.of("passed", true, "language", mc.options.languageCode, "cases", PASSED,
                        "screenshots", PICTURES, "green_cut_rendered_frames", vfxFrames);
                Files.writeString(directory.resolve("zero-transfer-smoke-" + mc.options.languageCode + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
                AcademyCraft.LOGGER.info("ZERO_TRANSFER_CLIENT_SMOKE_PASSED {}", PASSED);
                finished = true;
                mc.stop();
            }
        } catch (Throwable error) {
            finished = true;
            failure = error.toString();
            AcademyCraft.LOGGER.error("ZERO_TRANSFER_CLIENT_SMOKE_FAILED", error);
            try { Files.writeString(directory.resolve("zero-transfer-smoke-failed.txt"), failure); }
            catch (Exception ignored) {}
            mc.stop();
        }
    }

    private static void setup(ServerPlayer player) throws Exception {
        require(player.level().getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toRealPath()
                .startsWith(directory.resolve("saves").toRealPath()), "World escaped isolated directory");
        for (var world : List.of(player.level().getServer().overworld(), player.level().getServer().getLevel(Level.NETHER))) {
            for (var position : BlockPos.betweenClosed(new BlockPos(2038, 200, 2038), new BlockPos(2088, 207, 2058))) {
                world.getChunkAt(position);
                world.setBlock(position, position.getY() == 200 ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
            }
            for (var entity : world.getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(2038, 200, 2038, 2089, 208, 2059),
                    entity -> !(entity instanceof net.minecraft.world.entity.player.Player))) entity.discard();
        }
        player.setGameMode(GameType.CREATIVE);
        player.setNoGravity(true);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        aim(player, HOME, new Vec3(2048.5, 202, 2047.5));
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.MELTDOWNER.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.addPlayerSkill(player, Skills.ZERO_DIMENSION_POINT.get().getKeyString());
        if (!Skills.ZERO_DIMENSION_POINT.get().isEnabled(player)) system.toggleSkill(player.getUUID(), Skills.ZERO_DIMENSION_POINT.get().getKeyString());
        var data = system.getPlayerData(player.getUUID());
        data.setAcademyMaxCp(5000);
        data.getCpData().setMaxCP(5000);
        data.getCpData().setAvailableCP(5000);
        player.level().getServer().setWeatherParameters(6000, 0, false, false);
        player.level().dimensionType().defaultClock().ifPresent(clock -> player.level().getServer().clockManager()
                .setTotalTicks(clock, Boolean.getBoolean("academy.zeroTransferSmoke.dark") ? 18000 : 6000));
        var remote = player.level().getServer().getLevel(Level.NETHER);
        ChunkTicketLeaseManager.acquireSpatialAndLoad(remote, "zero_transfer_fixture",
                new ChunkLeapRegion(remote.dimension(), 129, 127, 2, 2));
        ready = true;
    }

    private static void prepareCase(ServerPlayer player) {
        var remoteLevel = player.level().getServer().getLevel(Level.NETHER);
        if (caseIndex == 0) {
            for (int x = 129; x <= 130; x++) for (int z = 127; z <= 128; z++) {
                require(remoteLevel.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(x, z)), "Fixture cleanup endpoint not loaded");
            }
            for (var entity : remoteLevel.getEntitiesOfClass(LivingEntity.class,
                    new net.minecraft.world.phys.AABB(2076, 199, 2044, 2085, 208, 2053))) entity.discard();
            ChunkTicketLeaseManager.release("zero_transfer_fixture");
        }
        boolean fetch = caseIndex % 2 == 1 && caseIndex < 8;
        var target = caseIndex < 6 ? Target.ENTITY : caseIndex < 8 ? Target.BLOCKS : Target.SELF;
        if (caseIndex < 6 && !fetch) {
            var id = List.of("minecraft:cow", "goblintraders:goblin_trader", "terra_entity:herpling").get(caseIndex / 2);
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(id));
            subject = (LivingEntity) type.create(player.level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            require(subject != null, "Cannot spawn " + id);
            subject.setPos(2048.5, 201, 2047.5);
            subject.setNoGravity(true);
            if (subject instanceof Mob mob) { mob.setNoAi(true); mob.setPersistenceRequired(); }
            subject.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
            subject.setHealth(35);
            player.level().addFreshEntity(subject);
            permanent = VitalSuppressionService.acquireExpected(subject, AcademyCraft.academy("zero_transfer_permanent"),
                    VitalSuppressionService.UNTIL_RELEASED, 33);
            lease = VitalSuppressionService.acquireExpected(subject, AcademyCraft.academy("zero_transfer_smoke"), 1200, 31);
            aim(player, HOME, subject.getBoundingBox().getCenter());
        } else if (caseIndex == 6) {
            player.level().setBlockAndUpdate(CHEST, Blocks.CHEST.defaultBlockState());
            ((ChestBlockEntity) player.level().getBlockEntity(CHEST)).setItem(0, new ItemStack(Items.DIAMOND, 7));
            aim(player, HOME, Vec3.atCenterOf(CHEST));
        } else if (caseIndex == 8) {
            subject = player;
            lease = VitalSuppressionService.acquireExpected(player, AcademyCraft.academy("zero_transfer_player"), 1200, 12);
        }
        if (caseIndex == 1) {
            ChunkTicketLeaseManager.acquireSpatial(remoteLevel, "zero_transfer_fixture", new ChunkLeapRegion(remoteLevel.dimension(), 129, 127, 2, 2));
            var cow = net.minecraft.world.entity.EntityTypes.COW.create(remoteLevel, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            cow.setPos(REMOTE.address().position().add(1, 0, 0));
            cow.setNoAi(true); cow.setNoGravity(true); cow.setPersistenceRequired();
            cow.setCustomName(Component.literal("Decoy"));
            remoteLevel.addFreshEntity(cow);
            decoy = cow;
        }
        Point remote = caseIndex == 9 ? new Point("minecraft:overworld", HOME.x, HOME.y, HOME.z) : REMOTE;
        settings = new Settings(fetch ? Mode.FETCH : Mode.SEND, target, remote, 1, 1, 1, 0, 3, 0, 0, null, null);
        ready = true;
    }

    private static void verifyCase(ServerPlayer player) {
        var world = player.level().getServer().getLevel(expected.address().dimension());
        if (caseIndex < 6 || caseIndex >= 8) {
            var current = (LivingEntity) org.academy.internal.common.ability.teleport.targeting.TeleportEntityLookup.near(
                    world, subject.getUUID(), expected.address().position());
            if (current == null && caseIndex < 6 && caseIndex % 2 == 0
                    && org.academy.internal.server.entity.EntityVitalTransferRuntime.retainedOnUnload(lease.subject())) {
                current = (LivingEntity) lease.subject();
                PASSED.add("remote_unload_retains_leases_" + caseIndex);
            }
            require(current != null && current.position().distanceToSqr(expected.address().position()) < .05,
                    "Entity did not reach " + expected + ", current=" + current + ", leaseSubject=" + lease.subject());
            require(lease.isActive() && lease.subject() == current && current.getHealth() <= (caseIndex >= 8 ? 12 : 31) + .01,
                    "Migration suppression active=" + lease.isActive() + ", owner=" + lease.subject() + ", current=" + current
                            + ", health=" + current.getHealth() + ", same=" + (lease.subject() == current));
            subject = current;
            if (caseIndex < 6) require(permanent.isActive() && permanent.subject() == current, "Permanent source lost during migration/reload");
            if (caseIndex < 6 && caseIndex % 2 == 1) {
                lease.close();
                current.heal(100);
                require(current.getHealth() <= 33.01, "Closing timed source released permanent suppression");
                permanent.close();
                subject.discard();
            }
            if (caseIndex == 1) { decoy.discard(); ChunkTicketLeaseManager.release("zero_transfer_fixture"); }
        } else {
            var chest = world.getBlockEntity(expected.block());
            require(chest instanceof ChestBlockEntity container && container.getItem(0).getCount() == 7, "Container inventory was not transferred");
            if (caseIndex == 7) world.setBlockAndUpdate(expected.block(), Blocks.AIR.defaultBlockState());
        }
        PASSED.add("case_" + caseIndex);
        verified = true;
    }

    private static void beginRespawn(ServerPlayer player) {
        subject = player;
        player.setGameMode(GameType.SURVIVAL);
        player.hurtServer(player.level(), player.damageSources().genericKill(), Float.MAX_VALUE);
        require(!player.isAlive(), "Respawn fixture did not kill its migrated subject");
    }

    private static void aim(ServerPlayer player, Vec3 position, Vec3 target) {
        var delta = target.subtract(position.add(0, player.getEyeHeight(), 0));
        player.connection.teleport(position.x, position.y, position.z, (float) Math.toDegrees(Math.atan2(-delta.x, delta.z)),
                (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
        player.setDeltaMovement(Vec3.ZERO);
    }

    private static void verifyPanel(ZeroDimensionTransferScreen screen) {
        for (var child : screen.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget && widget.visible) {
                require(widget.getX() >= 0 && widget.getY() >= 0 && widget.getRight() <= screen.width && widget.getBottom() <= screen.height,
                        "Visible control outside screen " + widget.getMessage().getString());
            }
        }
        if (scene == 0) {
            var field = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).skip(1).findFirst().orElseThrow();
            var before = field.getValue();
            field.setValue("invalid");
            press(screen, "screen.academy.zero_transfer.cycle_dimension");
            field.setValue(before);
        }
        PASSED.add("panel_" + scene + "_scale_" + Minecraft.getInstance().options.guiScale().get());
    }

    private static void verifyScrolling(ZeroDimensionTransferScreen screen) {
        press(screen, "screen.academy.zero_transfer.page.marks");
        var field = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(value -> value.visible).findFirst().orElseThrow();
        screen.setFocused(field);
        field.setFocused(true);
        for (int index = 0; index < 5; index++) screen.mouseScrolled(screen.width / 2.0, screen.height / 2.0, 0, -1);
        require(!field.visible && !field.active && !field.isFocused() && screen.getFocused() != field,
                "Hidden field retained keyboard focus");
        PASSED.add("scroll_hides_and_unfocuses_fields");
    }

    private static void press(ZeroDimensionTransferScreen screen, String key) {
        String text = Component.translatable(key).getString();
        var button = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(value -> value.getMessage().getString().equals(text)).findFirst().orElseThrow();
        button.onPress(new InputWithModifiers() { public int input() { return 257; } public int modifiers() { return 0; } });
    }

    private static void capture(Minecraft mc, String view) {
        capturePending = true;
        var name = "zero-transfer-" + mc.options.languageCode + "-" + view + ".png";
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, message -> {
            var path = directory.resolve("screenshots").resolve(name);
            mc.execute(() -> {
                if (!Files.isRegularFile(path)) failure = "Missing screenshot " + message.getString();
                else PICTURES.add(path.toString());
                capturePending = false;
            });
        });
    }

    private static void next(int value) { stage = value; stageTicks = 0; }
    private static void require(boolean accepted, String message) { if (!accepted) throw new IllegalStateException(message); }
    private static void server(CheckedAction action) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.execute(() -> {
            try { action.accept(server.getPlayerList().getPlayer(id)); }
            catch (Throwable error) { failure = error.toString(); AcademyCraft.LOGGER.error("Migration fixture failed", error); }
        });
    }
    @FunctionalInterface private interface CheckedAction { void accept(ServerPlayer player) throws Exception; }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void observeProgramCut(org.academy.api.server.damage.LivingDamageIntentEvent event) {
        if (ENABLED && !event.getEntity().level().isClientSide() && programProbe != null) programProbe.observeCut(event);
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void observeLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (ENABLED && !event.getLevel().isClientSide() && lease != null && lease.subject() != null
                && event.getEntity().getUUID().equals(lease.subject().getUUID())) {
            AcademyCraft.LOGGER.info("ZERO_TRANSFER_LEAVE reason={} retained={} active={} owner={}", event.getEntity().getRemovalReason(),
                    org.academy.internal.server.entity.EntityVitalTransferRuntime.retainedOnUnload(event.getEntity()), lease.isActive(), lease.subject());
        }
    }
}
