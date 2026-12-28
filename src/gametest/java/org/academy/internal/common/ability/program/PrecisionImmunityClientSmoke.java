package org.academy.internal.common.ability.program;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.darkmatter.DarkmatterModifiers;
import org.academy.api.common.ability.darkmatter.DarkmatterShapingProfile;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.entitycontrol.MentalImmunity;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.spatial.SpatialTransferProtection;
import org.academy.internal.client.ability.mentalout.ModularProgramEditorSession;
import org.academy.internal.client.ability.mentalout.ModularProgramScreen;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.darkmatter.modifier.DarkmatterModifierRuntime;
import org.academy.internal.common.ability.program.registry.*;
import org.academy.internal.common.ability.teleport.program.*;
import org.academy.internal.common.ability.teleport.targeting.TeleportSync;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.item.ItemDataComponents;
import org.jspecify.annotations.NonNull;
import org.lwjgl.glfw.GLFW;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Opt-in integrated-server regression for paid loops and live protection queries. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class PrecisionImmunityClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.precisionImmunitySmoke");
    private static final List<String> CHECKS = new ArrayList<>();
    private static CompletableFuture<Void> pending;
    private static int ticks;
    private static int scene;
    private static int sceneTicks;
    private static boolean finished;
    private static volatile boolean captured;
    private static boolean captureRequested;
    private static volatile Throwable captureFailure;

    private PrecisionImmunityClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post ignored) {
        if (!ENABLED || finished) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null) return;
        try {
            check(client.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString()
                    .equals("precision-immunity-client"), "isolated run directory");
            check(++ticks < 1800, "client smoke deadline");
            if (captureFailure != null) throw new IllegalStateException(captureFailure);
            if (pending == null) {
                client.options.pauseOnLostFocus = false;
                client.getWindow().setWindowed(1600, 900);
                GLFW.glfwRestoreWindow(client.getWindow().handle());
                GLFW.glfwFocusWindow(client.getWindow().handle());
                var server = client.getSingleplayerServer();
                var id = client.player.getUUID();
                pending = CompletableFuture.runAsync(() -> verifyServer(Objects.requireNonNull(server.getPlayerList().getPlayer(id))), server);
                return;
            }
            if (!pending.isDone()) return;
            pending.join();
            if (scene >= 2) {
                finish(client, null);
                return;
            }
            if (sceneTicks++ == 0) {
                var category = scene == 0 ? TeleportProgramNodeCatalog.TELEPORT : PrecisionProgramNodeCatalog.MENTALOUT;
                var filter = scene == 0 ? TeleportProgramNodeIds.FILTER_SPATIAL_IMMUNITY : PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY;
                var entry = AbilityProgramDefinitions.require(category).editorCatalog().entry(filter);
                check(entry != null && entry.visible(), "visible immunity filter");
                check(!Component.translatable(entry.translationKey()).getString().equals(entry.translationKey()), "translated node title");
                check(!Component.translatable("screen.academy.program.port.immune_entities").getString()
                        .equals("screen.academy.program.port.immune_entities"), "translated immunity output");
                var program = displayProgram(category, filter);
                check(AbilityProgramDefinitions.require(category).compile(program, Set.of()).valid(), "valid displayed graph");
                client.gui.setScreen(new ModularProgramScreen(new MemorySession(program)));
                captured = false;
                captureRequested = false;
            }
            if (sceneTicks > 25 && captured) {
                CHECKS.add("rendered_category_filter_" + scene);
                scene++;
                sceneTicks = 0;
            }
        } catch (Throwable failure) {
            finish(client, failure);
        }
    }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post ignored) {
        if (!ENABLED || finished || sceneTicks < 25 || captureRequested) return;
        var client = Minecraft.getInstance();
        if (client.getWindow().getWidth() < 800 || client.getWindow().getHeight() < 600) {
            GLFW.glfwRestoreWindow(client.getWindow().handle());
            return;
        }
        captureRequested = true;
        var name = "immunity-filter-" + scene + ".png";
        Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, _ -> {
            try {
                var png = ByteBuffer.wrap(Files.readAllBytes(client.gameDirectory.toPath().resolve("screenshots").resolve(name)));
                check(png.getInt(16) >= 800 && png.getInt(20) >= 600, "full-size editor screenshot");
                captured = true;
            } catch (Throwable failure) {
                captureFailure = failure;
            }
        });
    }

    private static AbilityProgram displayProgram(Identifier category, Identifier filter) {
        var debug = new JsonObject();
        debug.addProperty("value_type", "boolean");
        debug.addProperty("text", "{value}");
        debug.addProperty("audience", "self");
        var graph = new ProgramGraph(List.of(
                node(0, category.equals(PrecisionProgramNodeCatalog.MENTALOUT)
                        ? PrecisionProgramNodeIds.ON_CAST : BaseAbilityProgramDefinition.entryId(category), new JsonObject()),
                node(1, CommonProgramNodeIds.collection("entity", "empty"), new JsonObject()),
                node(2, filter, new JsonObject()),
                node(3, CommonProgramNodeIds.DEBUG_OUTPUT, debug),
                node(4, CommonProgramNodeIds.STOP, new JsonObject())
        ), List.of(edge(0, "flow", 3, "flow"), edge(1, "values", 2, "entities"),
                edge(2, "result", 3, "value"), edge(3, "flow", 4, "flow")));
        return new AbilityProgram(1, UUID.randomUUID(), "Immunity filter", category, graph,
                new ProgramEditorLayout(Map.of(
                        0, new ProgramEditorLayout.NodePosition(100, 360),
                        1, new ProgramEditorLayout.NodePosition(100, 120),
                        2, new ProgramEditorLayout.NodePosition(440, 120),
                        3, new ProgramEditorLayout.NodePosition(780, 240),
                        4, new ProgramEditorLayout.NodePosition(1120, 360))));
    }

    private static void verifyServer(ServerPlayer localPlayer) {
        try (var caster = CapturedProgramPlayer.create(localPlayer.level(), UUID.randomUUID(),
                "precision-caster", new Vec3(8.5, 200, 8.5))) {
            verifyWithPlayer(caster.player());
        }
    }

    private static void verifyWithPlayer(ServerPlayer player) {
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(8.5, 200, 8.5);
        player.setNoGravity(true);
        player.noPhysics = true;
        var level = player.level();
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.TELEPORT.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerBaseMaxCP(player.getUUID(), 100_000);
        system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        enable(player, Skills.SELF_TELEPORT.get());
        var positions = List.of(new BlockPos(12, 200, 8), new BlockPos(13, 200, 8), new BlockPos(14, 200, 8));
        for (var mode : List.of("place", "item", "collect")) {
            player.getInventory().clearContent();
            for (var pos : positions) {
                level.setBlockAndUpdate(pos, mode.equals("collect") ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(0.1)).forEach(ItemEntity::discard);
            }
            var item = mode.equals("item") ? Items.STICK : Items.STONE;
            if (!mode.equals("collect")) player.getInventory().setItem(0, new ItemStack(item, 6));
            system.setPlayerAvailableCP(player.getUUID(), 20);
            var graph = paidLoop(positions, level.dimension().identifier(), mode.equals("collect") ? "collect" : "place");
            var compiled = AbilityProgramDefinitions.require(TeleportProgramNodeCatalog.TELEPORT)
                    .compile(graph, Set.of(TeleportProgramCapabilities.SELF_TELEPORT));
            check(compiled.valid(), "paid loop compile " + compiled.diagnostics());
            var result = TeleportProgramExecutionBridge.executeServer(compiled.program(), player);
            check(result.vmResult().status() == ProgramVmResult.Status.FAILED && result.vmResult().nodeId() == 6,
                    "third paid transfer must fail at its action " + mode + " " + result.vmResult()
                            + " availableCp=" + system.getPlayerAvailableCP(player.getUUID())
                            + " intensity=" + system.getPlayerCalculationIntensity(player.getUUID()));
            if (mode.equals("place")) {
                check(level.getBlockState(positions.getFirst()).is(Blocks.STONE), "first placed block retained");
                check(level.getBlockState(positions.get(1)).is(Blocks.STONE), "second placed block retained");
                check(level.getBlockState(positions.get(2)).isAir(), "unpaid block absent");
            } else if (mode.equals("collect")) {
                check(level.getBlockState(positions.getFirst()).isAir() && level.getBlockState(positions.get(1)).isAir(), "collected blocks remain removed");
                check(level.getBlockState(positions.get(2)).is(Blocks.STONE), "unpaid collection preserves block");
                check(player.getInventory().countItem(Items.COBBLESTONE) == 2, "collected inventory retained");
            } else {
                check(level.getEntitiesOfClass(ItemEntity.class, new AABB(12, 200, 8, 15, 201, 9)).size() == 2, "two paid item entities retained");
            }
            if (!mode.equals("collect")) check(player.getInventory().getItem(0).getCount() == 4, "two items paid exactly once " + mode);
            CHECKS.add("insufficient_cp_retains_completed_" + mode + "_loop");
        }

        var normal = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        var protectedMob = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        check(normal != null && protectedMob != null, "test mobs created");
        normal.snapTo(10, 200, 12, 0, 0);
        protectedMob.snapTo(11, 200, 12, 0, 0);
        level.addFreshEntity(normal);
        level.addFreshEntity(protectedMob);
        try (var peer = CapturedProgramPlayer.create(level, UUID.randomUUID(), "immunity-peer", new Vec3(12, 200, 12))) {
            var defender = peer.player();
            system.setPlayerAvailableCP(player.getUUID(), 100_000);
            system.setPlayerAbilityCategory(defender.getUUID(), AbilityCategories.ACCELERATOR.get());
            system.setPlayerLevel(defender.getUUID(), 5);
            system.setPlayerBaseMaxCP(defender.getUUID(), 100_000);
            system.setPlayerAvailableCP(defender.getUUID(), 100_000);
            enable(defender, Skills.VECTOR_REFLECTION.get());
            enable(defender, Skills.REFLECTION_FILTER.get());
            PvpSetting.trySetPvpEnabled(player, true);
            PvpSetting.trySetPvpEnabled(defender, true);
            var field = ReflectionFilter.Data.class.getDeclaredField("forcedMovementProtection");
            field.setAccessible(true);
            field.setBoolean(ReflectionFilter.Server.getOrCreateData(defender), true);
            check(VectorReflection.Server.isActive(defender), "real vector reflection active");
            float before = system.getPlayerAvailableCP(defender.getUUID());
            var spatial = filter(TeleportProgramNodeCatalog.TELEPORT, TeleportProgramNodeIds.FILTER_SPATIAL_IMMUNITY,
                    List.of(normal, defender), new ServerTeleportProgramRuntime(player));
            check(spatial.outputs().get("entities").value().equals(List.of(normal)), "spatial filter excludes vector defender");
            check((Boolean) spatial.outputs().get("result").value(), "spatial presence output");
            check(before == system.getPlayerAvailableCP(defender.getUUID()), "spatial query does not charge defender");
            check(!SpatialTransferProtection.isTeleportBlocked(defender, defender), "self movement remains allowed");
            CHECKS.add("vector_reflection_filtered_without_cp_charge");

            var weapon = new ItemStack(Items.STICK);
            weapon.set(ItemDataComponents.DARKMATTER_COATING_PROFILE.get(),
                    DarkmatterShapingProfile.balanced(5, Map.of(DarkmatterModifiers.TELEPORT_SUPPRESSION, 1)));
            DarkmatterModifierRuntime.applyMelee(player, protectedMob, weapon);
            check(DarkmatterModifierRuntime.isTeleportSuppressed(protectedMob), "actual darkmatter suppression applied");
            check(SpatialTransferProtection.isTeleportBlocked(player, protectedMob), "darkmatter suppression blocks transfer query");
            var spatialAfter = filter(TeleportProgramNodeCatalog.TELEPORT, TeleportProgramNodeIds.FILTER_SPATIAL_IMMUNITY,
                    List.of(normal, protectedMob, defender), new ServerTeleportProgramRuntime(player));
            check(spatialAfter.outputs().get("entities").value().equals(List.of(normal)), "spatial filter excludes both defenses");
            var oldPosition = protectedMob.position();
            check(!TeleportSync.teleportInstantly(protectedMob, oldPosition.add(1, 0, 0)), "actual teleport respects suppression");
            check(protectedMob.position().equals(oldPosition), "suppressed target stays in place");
            CHECKS.add("darkmatter_suppression_filtered_and_enforced");
            verifyFilteredLoop(player, TeleportProgramNodeCatalog.TELEPORT,
                    TeleportProgramNodeIds.FILTER_SPATIAL_IMMUNITY, normal, defender);

            MentalImmunity.set(protectedMob, AcademyCraft.academy("precision_smoke"), Component.literal("Protected"), true);
            var mental = filter(PrecisionProgramNodeCatalog.MENTALOUT, PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY,
                    List.of(normal, protectedMob, defender), null);
            check(mental.outputs().get("entities").value().equals(List.of(normal)), "mental filter excludes instance immunity and vector protection");
            verifyFilteredLoop(player, PrecisionProgramNodeCatalog.MENTALOUT,
                    PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY, normal, protectedMob);
            MentalImmunity.suppress(protectedMob);
            var restored = filter(PrecisionProgramNodeCatalog.MENTALOUT, PrecisionProgramNodeIds.FILTER_MENTAL_IMMUNITY,
                    List.of(protectedMob), null);
            check(!(Boolean) restored.outputs().get("result").value(), "mental suppression immediately updates filter");
            CHECKS.add("mental_instance_and_ability_immunity_filter_updates");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        } finally {
            MentalImmunity.restore(protectedMob);
            normal.discard();
            protectedMob.discard();
        }
    }

    private static void verifyFilteredLoop(ServerPlayer player, Identifier category, Identifier filterId,
                                          Object normal, Object protectedTarget) {
        var definition = AbilityProgramDefinitions.require(category);
        var builder = new JsonObject();
        builder.addProperty("inputs", 2);
        var debugEntry = Objects.requireNonNull(definition.editorCatalog().entry(CommonProgramNodeIds.DEBUG_OUTPUT));
        var debug = debugEntry.defaultConfiguration().getAsJsonObject();
        var graph = new ProgramGraph(List.of(
                node(0, category.equals(PrecisionProgramNodeCatalog.MENTALOUT)
                        ? PrecisionProgramNodeIds.ON_CAST : BaseAbilityProgramDefinition.entryId(category), new JsonObject()),
                node(1, CommonProgramNodeIds.DAMAGE_ATTACKER, new JsonObject()),
                node(2, CommonProgramNodeIds.MELEE_TARGET, new JsonObject()),
                node(3, CommonProgramNodeIds.collection("entity", "empty"), builder),
                node(4, filterId, new JsonObject()),
                node(5, CommonProgramNodeIds.collection("entity", "foreach"), new JsonObject()),
                node(6, CommonProgramNodeIds.DEBUG_OUTPUT, debug),
                node(7, CommonProgramNodeIds.STOP, new JsonObject())
        ), List.of(
                edge(0, "flow", 5, "flow"), edge(1, "entity", 3, "value_1"), edge(2, "entity", 3, "value_2"),
                edge(3, "values", 4, "entities"), edge(4, "entities", 5, "values"),
                edge(5, "body", 6, "flow"), edge(5, "value", 6, "value"), edge(5, "done", 7, "flow")
        ));
        var compiled = definition.compile(graph, Set.of());
        check(compiled.valid(), "filtered loop compile " + compiled.diagnostics());
        for (boolean allImmune : List.of(false, true)) {
            var invocation = new ProgramInvocationContext(UUID.randomUUID(), 0, null, null, 0,
                    allImmune ? protectedTarget : normal, null, protectedTarget);
            var transaction = ProgramActionTransaction.sequential();
            var result = new ProgramVm.Session(Objects.requireNonNull(compiled.program())).run(player.level().getGameTime(), 1000,
                    definition.executors(), new ProgramExecutionFrame(transaction,
                            new ServerTeleportProgramRuntime(player), invocation, player.level()::getGameTime));
            check(result.status() == ProgramVmResult.Status.COMPLETED, "filtered loop completes " + category + " " + result);
            check(invocation.runTrace().steps().stream().filter(step -> step.nodeId() == 6).count() == (allImmune ? 0 : 1),
                    "loop processes only unprotected entities " + category);
            check(transaction.commit().successful(), "filtered loop commits");
            transaction.release();
        }
        CHECKS.add("filtered_mixed_and_all_immune_loops_complete_" + category.getPath());
    }

    @SuppressWarnings("unchecked")
    private static ProgramNodeStep filter(Identifier category, Identifier id, List<?> values, Object runtime) {
        var definition = AbilityProgramDefinitions.require(category);
        var type = (ProgramNodeType<Object>)
                Objects.requireNonNull(definition.nodeLookup().find(id));
        var config = type.configurationCodec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        var executor = (ProgramNodeExecutor<Object>)
                Objects.requireNonNull(definition.executors().find(id));
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(),
                new ProgramExecutionFrame(ProgramActionTransaction.sequential(), runtime));
        return executor.execute(context, config, new ProgramInputView(Map.of("entities",
                List.of(new ProgramValue<>(ProgramValueTypes.ENTITY_SET, values)))));
    }

    private static ProgramGraph paidLoop(List<BlockPos> positions, Identifier dimension, String mode) {
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        nodes.add(node(0, BaseAbilityProgramDefinition.entryId(TeleportProgramNodeCatalog.TELEPORT), new JsonObject()));
        for (int index = 0; index < positions.size(); index++) {
            var pos = positions.get(index);
            var config = new JsonObject();
            config.addProperty("dimension", dimension.toString());
            config.addProperty("x", pos.getX());
            config.addProperty("y", pos.getY());
            config.addProperty("z", pos.getZ());
            nodes.add(node(index + 1, CommonProgramNodeIds.BLOCK_POSITION_CONSTANT, config));
            edges.add(edge(index + 1, "position", 4, "value_" + (index + 1)));
        }
        var collection = new JsonObject();
        collection.addProperty("inputs", 3);
        nodes.add(node(4, CommonProgramNodeIds.collection("block_position", "empty"), collection));
        nodes.add(node(5, CommonProgramNodeIds.collection("block_position", "foreach"), new JsonObject()));
        var action = new JsonObject();
        action.addProperty("mode", mode);
        nodes.add(node(6, TeleportProgramNodeIds.BLOCK_ITEM_TELEPORT, action));
        nodes.add(node(7, CommonProgramNodeIds.STOP, new JsonObject()));
        edges.addAll(List.of(edge(0, "flow", 5, "flow"), edge(4, "values", 5, "values"),
                edge(5, "body", 6, "flow"), edge(5, "value", 6, "position"), edge(5, "done", 7, "flow")));
        return new ProgramGraph(nodes, edges);
    }

    private static void enable(ServerPlayer player, Skill skill) {
        var system = AbilitySystemServer.getSystem(player);
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        check(skill.isEnabled(player), "enabled skill " + skill.getKeyString());
    }

    private static ProgramGraph.Node node(int id, Identifier type, JsonObject config) {
        return new ProgramGraph.Node(id, type, 1, config);
    }

    private static ProgramGraph.Edge edge(int from, String output, int to, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
    }

    private static void check(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }

    private static void finish(Minecraft client, Throwable failure) {
        finished = true;
        try {
            Files.writeString(client.gameDirectory.toPath().resolve("precision-immunity-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                            "passed", failure == null, "checks", CHECKS,
                            "error", failure == null ? "" : failure.toString())) + "\n");
        } catch (Exception error) {
            AcademyCraft.LOGGER.error("PRECISION_IMMUNITY_REPORT_FAILED", error);
        }
        if (failure == null) AcademyCraft.LOGGER.info("PRECISION_IMMUNITY_CLIENT_PASSED");
        else AcademyCraft.LOGGER.error("PRECISION_IMMUNITY_CLIENT_FAILED", failure);
        client.stop();
    }

    private record MemorySession(AbilityProgram program) implements ModularProgramEditorSession {
        @Override public @NonNull Component title() { return Component.literal("Precision immunity regression"); }
        @Override public int slotCount() { return 1; }
        @Override public int selectedSlot() { return 0; }
        @Override public long revision() { return 0; }
        @Override public @NonNull AbilityProgram editableProgram(int slot) { return program; }
        @Override public @NonNull AbilityProgram emptyProgram(int slot) { return program; }
        @Override public AbilityProgram restoredProgram(int slot) { return null; }
        @Override public @NonNull Set<Identifier> capabilities() { return Set.of(); }
        @Override public void updateLocalProgram(int slot, @NonNull AbilityProgram value) {}
        @Override public void selectSlot(int slot) {}
        @Override public void saveProgram(int slot, AbilityProgram value, long revision) { throw new IllegalStateException("Read-only smoke editor"); }
        @Override public void closed(@NonNull ModularProgramScreen screen) {}
        @Override public boolean showStarter() { return false; }
    }
}
