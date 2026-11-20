package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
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
import org.academy.api.client.input.InputSystem;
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
import org.lwjgl.glfw.GLFW;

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
    private static final BlockPos FIRST_CORNER = new BlockPos(2048, 200, 2045);
    private static final BlockPos SECOND_CORNER = FIRST_CORNER.east();
    private static final List<String> PASSED = new ArrayList<>();
    private static final List<String> PICTURES = new ArrayList<>();
    private static Path directory;
    private static boolean opened, started, finished, capturePending;
    private static int ticks, stage, caseIndex, stageTicks, scene;
    private static int readyTicks;
    private static UUID lastOperation, selectedOperation;
    private static volatile String failure;
    private static volatile boolean ready, verified;
    private static volatile Settings settings;
    private static volatile Point expected;
    private static LivingEntity subject;
    private static ZeroDimensionProgramProbe programProbe;
    private static Entity decoy;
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
            if (!started) {
                started = true;
                Files.deleteIfExists(directory.resolve("zero-transfer-smoke-" + mc.options.languageCode + ".json"));
                Files.deleteIfExists(directory.resolve("zero-transfer-smoke-failed.txt"));
                server(ZeroDimensionMigrationClientSmoke::setup);
                return;
            }
            stageTicks++;
            if (stage == 0) {
                if (!ready || stageTicks < 60) return;
                ready = false;
                server(ZeroDimensionMigrationClientSmoke::prepareCase);
                next(1);
            } else if (stage == 1) {
                if (!ready) return;
                mc.gui.setScreen(null);
                // An interrupted previous run can leave one or both block corners in the saved profile.
                var action = caseIndex == 0 ? Action.CLEAR_CORNERS : Action.SAVE;
                ZeroDimensionTransferClient.send(new Command(action, settings, "", -1, null, null));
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
                    if (session.id().equals(selectedOperation) || capturePending) return;
                    if (stageTicks < 6) return;
                    var candidate = session.candidates().stream().filter(value -> value.id().equals(subject.getUUID())).findFirst().orElseThrow();
                    require(mc.gui.screen() instanceof ZeroDimensionTransferScreen, "Candidate selection did not open its panel");
                    var screen = (ZeroDimensionTransferScreen) mc.gui.screen();
                    String view = "candidates-" + caseIndex;
                    if (!hasPicture(view)) { capture(mc, view); return; }
                    click(screen, buttonNamed(screen, candidate.name()));
                    selectedOperation = session.id();
                    return;
                }
                if (session.status() != SpatialTransferOperations.Status.READY) return;
                expected = session.destination();
                lastOperation = session.id();
                if (mc.gui.screen() instanceof ZeroDimensionTransferScreen screen) {
                    press(screen, "commit");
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
                panelStep(mc, screen);
            } else if (stage == 7 && mc.gui.screen() == null && stageTicks >= 2) {
                require(ZeroDimensionTransferClient.picking(), "World-pick mode was lost before input");
                if (scene == 7) {
                    for (int action : List.of(GLFW.GLFW_PRESS, GLFW.GLFW_RELEASE)) {
                        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new org.academy.api.client.input.KeyInputEvent(
                                GLFW.GLFW_KEY_ESCAPE, 0, action, 0));
                    }
                    PASSED.add("world_pick_escape_returns_to_draft");
                } else {
                    require(mc.isWindowActive(), "World-pick confirmation requires client focus");
                    if (scene == 20 || scene == 21) {
                        var block = scene == 20 ? FIRST_CORNER : SECOND_CORNER;
                        var delta = Vec3.atBottomCenterOf(block.above()).subtract(mc.player.getEyePosition());
                        mc.player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
                        var eye = mc.player.getEyePosition();
                        var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye,
                                eye.add(mc.player.getLookAngle().scale(32)), net.minecraft.world.level.ClipContext.Block.OUTLINE,
                                net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
                        require(hit.getBlockPos().equals(block), "Client reticle hit " + hit.getBlockPos() + " instead of " + block);
                        AcademyCraft.LOGGER.info("ZERO_UI_CORNER_AIM expected={} eye={} yaw={} pitch={} hit={}", block, eye,
                                mc.player.getYRot(), mc.player.getXRot(), hit.getLocation());
                    }
                    for (int action : List.of(GLFW.GLFW_PRESS, GLFW.GLFW_RELEASE)) {
                        require(InputSystem.triggerPrimaryBindingForSkill(Skills.ZERO_DIMENSION_POINT.get(),
                                new InputSystem.BindingContext(InputSystem.InputType.KEYBOARD, GLFW.GLFW_KEY_V, action, 0)),
                                "Skill binding did not accept world-pick confirmation");
                    }
                }
                require(mc.gui.screen() instanceof ZeroDimensionTransferScreen, "World pick did not return to the panel");
                next(6);
            } else if (stage == 10 && !capturePending && stageTicks > 10) {
                require(mc.gui.screen() == null && ZeroDimensionTransferClient.state().settings().mode() == Mode.CUT,
                        "Equipping cut did not save the mode and return to play");
                PASSED.add("equip_cut_returns_to_play");
                ZeroDimensionProgramProbe.checkEditor();
                verified = false;
                server(player -> programProbe = ZeroDimensionProgramProbe.start(player, HOME));
                next(26);
            } else if (stage == 26) {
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
        var controls = screen.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast)
                .filter(control -> control.visible).toList();
        for (int i = 0; i < controls.size(); i++) {
            var widget = controls.get(i);
            require(widget.getX() >= 0 && widget.getY() >= 0 && widget.getRight() <= screen.width && widget.getBottom() <= screen.height,
                    "Visible control outside screen " + widget.getMessage().getString());
            for (var other : controls.subList(0, i)) {
                boolean overlap = widget.getX() < other.getRight() && other.getX() < widget.getRight()
                        && widget.getY() < other.getBottom() && other.getY() < widget.getBottom();
                require(!overlap, "Control hit areas overlap: " + widget.getMessage().getString() + " / " + other.getMessage().getString());
            }
        }
    }

    private static void panelStep(Minecraft mc, ZeroDimensionTransferScreen screen) {
        switch (scene) {
            case 0 -> {
                PASSED.add("layout_" + screen.width + "x" + screen.height);
                capture(mc, "send");
            }
            case 1 -> {
                var input = field(screen, "x");
                String before = input.getValue();
                input.setValue("invalid");
                press(screen, "prepare");
                require(!ZeroDimensionTransferClient.active() && input.active && input.getValue().equals("invalid"),
                        "Invalid coordinate left the editable panel");
                input.setValue(before);
                PASSED.add("invalid_coordinate_stays_editable");
                press(screen, "mode.cut");
            }
            case 2 -> {
                require(screen.children().stream().noneMatch(EditBox.class::isInstance), "Cut mode still exposes migration inputs");
                capture(mc, "cut");
            }
            case 3 -> { press(screen, "mode.fetch"); press(screen, "target.blocks"); }
            case 4 -> {
                press(screen, "dimensions");
                click(screen, buttonNamed(screen, "minecraft:the_nether"));
                require(field(screen, "dimension").getValue().equals("minecraft:the_nether"), "Dimension choice not applied");
                var x = field(screen, "x");
                click(screen, x);
                x.setValue("2093.25");
                press(screen, "page.selection");
            }
            case 5 -> capture(mc, "block-options");
            case 6 -> {
                press(screen, "back");
                require(field(screen, "x").getValue().equals("2093.25"), "Navigating discarded the address draft");
                PASSED.add("navigate_preserves_coordinate_draft");
                press(screen, "record_aim");
                next(7);
            }
            case 7 -> {
                require(field(screen, "x").getValue().equals("2093.25"), "World pick cancellation discarded the draft");
                press(screen, "record_aim");
                next(7);
            }
            case 8 -> {
                var settings = ZeroDimensionTransferClient.state().settings();
                require(settings.mode() == Mode.FETCH && settings.target() == Target.BLOCKS
                        && settings.remote().dimension().equals("minecraft:overworld") && settings.remote().x() != 2093.25
                        && Double.parseDouble(field(screen, "x").getValue()) == settings.remote().x(),
                        "Confirmed world pick did not apply the server address to the draft");
                PASSED.add("world_pick_confirm_returns_to_draft");
                press(screen, "page.marks");
            }
            case 9 -> capture(mc, "bookmarks");
            case 10 -> {
                var mark = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(button -> button.getMessage().getString().startsWith("Home 6")).findFirst().orElseThrow();
                click(screen, mark);
            }
            case 11 -> {
                var state = ZeroDimensionTransferClient.state().settings();
                require(state.mode() == Mode.FETCH && state.target() == Target.BLOCKS && state.remote().x() == HOME.x + 5,
                        "Loading a bookmark discarded the operation or failed to update the address");
                PASSED.add("one_click_bookmark_preserves_operation");
                press(screen, "mode.send");
                press(screen, "target.self");
                press(screen, "prepare");
            }
            case 12 -> {
                var state = ZeroDimensionTransferClient.state();
                require(stageTicks < 300, "Preparation did not reach READY: " + state.message());
                if (state.session() == null || state.session().status() != SpatialTransferOperations.Status.READY) return;
                // The framebuffer can still hold the last charging frame when READY first arrives.
                if (++readyTicks < 4) return;
                require(buttonNamed(screen, translated("commit")).active, "Ready plan has no confirmation control");
                capture(mc, "ready");
            }
            case 13 -> press(screen, "cancel");
            case 14 -> {
                require(!ZeroDimensionTransferClient.active(), "Panel cancellation retained a live plan");
                PASSED.add("prepare_review_cancel");
                mc.options.guiScale().set(4);
                mc.resizeGui();
            }
            case 15 -> {
                PASSED.add("compact_layout_" + screen.width + "x" + screen.height);
                capture(mc, "compact");
            }
            case 16 -> press(screen, "page.consent");
            case 17 -> capture(mc, "compact-consent");
            case 18 -> {
                pressWithKeyboard(screen, "back");
                press(screen, "target.blocks");
                press(screen, "page.selection");
            }
            case 19 -> {
                press(screen, "pick_first");
                next(7);
            }
            case 20 -> {
                var first = ZeroDimensionTransferClient.state().settings().first();
                require(first != null && first.block().equals(FIRST_CORNER), "First corner was not the confirmed world block: " + first);
                press(screen, "pick_second");
                next(7);
            }
            case 21 -> {
                var settings = ZeroDimensionTransferClient.state().settings();
                require(settings.first() != null && settings.first().block().equals(FIRST_CORNER)
                                && settings.second() != null && settings.second().block().equals(SECOND_CORNER),
                        "Server recorded different corners from the client reticle: " + settings);
                server(player -> ZeroDimensionProgramProbe.checkSelectedCorners(player, FIRST_CORNER, SECOND_CORNER));
                capture(mc, "block-corners");
            }
            case 22 -> press(screen, "clear_selection");
            case 23 -> {
                var settings = ZeroDimensionTransferClient.state().settings();
                require(settings.first() == null && settings.second() == null, "Clearing the selection retained a corner");
                PASSED.add("aim_two_corners_return_and_clear");
                press(screen, "back");
                press(screen, "page.marks");
            }
            case 24 -> {
                var name = field(screen, "mark_name");
                click(screen, name);
                var lastMark = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(button -> button.getMessage().getString().startsWith("Home 8")).findFirst().orElseThrow();
                require(!lastMark.visible, "Compact list should initially place the last bookmark below the viewport");
                for (int step = 0; step < 8 && !lastMark.visible; step++) {
                    screen.mouseScrolled(screen.width / 2.0, screen.height / 2.0, 0, -1);
                }
                require(lastMark.visible && !name.visible && screen.getFocused() != name, "Scrolling did not expose the last bookmark and release input focus");
                click(screen, lastMark);
            }
            case 25 -> {
                var settings = ZeroDimensionTransferClient.state().settings();
                require(settings.remote().x() == HOME.x + 7 && settings.mode() == Mode.SEND && settings.target() == Target.BLOCKS,
                        "Compact last bookmark did not load into the active block transfer");
                PASSED.add("compact_scroll_and_load_eighth_bookmark");
                press(screen, "mode.cut");
                pressWithKeyboard(screen, "equip");
                PASSED.add("compact_keyboard_navigation");
                next(10);
            }
        }
        scene++;
        stageTicks = 0;
    }

    private static EditBox field(ZeroDimensionTransferScreen screen, String key) {
        String label = translated(key);
        return screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(input -> input.getMessage().getString().equals(label)).findFirst().orElseThrow();
    }

    private static String translated(String key) {
        return Component.translatable("screen.academy.zero_transfer." + key).getString();
    }

    private static void press(ZeroDimensionTransferScreen screen, String key) {
        click(screen, buttonNamed(screen, translated(key)));
    }

    private static Button buttonNamed(ZeroDimensionTransferScreen screen, String name) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getMessage().getString().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing control " + name + " at stage " + stage + "/" + scene));
    }

    private static void click(ZeroDimensionTransferScreen screen, AbstractWidget widget) {
        // Locate off-screen rows using the same scroll input a player would use.
        for (int step = 0; !widget.visible && step < 96; step++) {
            screen.mouseScrolled(screen.width / 2.0, screen.height / 2.0, 0, step < 32 ? 1 : -1);
        }
        require(widget.visible && widget.active, "Unreachable control " + widget.getMessage().getString());
        var event = new MouseButtonEvent(widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0,
                new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
        require(screen.mouseClicked(event, false), "Control did not accept mouse click " + widget.getMessage().getString());
        screen.mouseReleased(event);
    }

    private static void pressWithKeyboard(ZeroDimensionTransferScreen screen, String key) {
        var button = buttonNamed(screen, translated(key));
        for (int step = 0; screen.getFocused() != button && step <= screen.children().size() + 1; step++) {
            screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_TAB, 0, 0));
        }
        require(button.active && button.visible && screen.getFocused() == button, "Tab did not reach " + key);
        require(screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ENTER, 0, 0)), "Enter did not activate " + key);
    }

    private static boolean hasPicture(String view) {
        return PICTURES.stream().anyMatch(path -> path.endsWith("-" + view + ".png"));
    }

    private static void capture(Minecraft mc, String view) {
        capturePending = true;
        var name = "zero-transfer-" + mc.options.languageCode + "-" + view + ".png";
        var path = directory.resolve("screenshots").resolve(name);
        try { Files.deleteIfExists(path); }
        catch (java.io.IOException error) { throw new IllegalStateException("Cannot replace fixture screenshot " + path, error); }
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, message -> {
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
