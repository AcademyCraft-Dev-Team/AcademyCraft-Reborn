package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.api.common.ability.program.*;
import org.academy.internal.client.gui.screen.OmniCraftingTableScreen;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramExecutionBridge;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.internal.common.ability.program.PrecisionWorkModesSmoke;
import org.academy.internal.common.ability.program.ProgramSharedVariables;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.world.item.DarkmatterBlockItem;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class RealShapingClientSmoke {
    private static final String RUN = System.getProperty("academy.realShapingRun");
    private static final Map<String, Object> REPORT = new LinkedHashMap<>();
    private static CompletableFuture<?> pending;
    private static int phase, ticks;
    private static boolean done;

    @SubscribeEvent
    private static void tick(ClientTickEvent.Post event) {
        if (RUN == null || done) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        try {
            if (++ticks > 800) throw new IllegalStateException("Timed out in phase " + phase + " with " + client.gui.screen());
            if (pending != null) {
                if (!pending.isDone()) return;
                pending.join();
                pending = null;
            }
            if (phase == 0) {
                client.options.pauseOnLostFocus = false;
                if (ticks < 60 || client.gui.screen() instanceof net.minecraft.client.gui.screens.LevelLoadingScreen) return;
                client.gui.setScreen(null);
                server(client, player -> {
                    var level = player.level();
                    var center = new BlockPos(player.getBlockX(), level.getMaxY() - 48, player.getBlockZ());
                    level.setBlockAndUpdate(center.below(), Blocks.BEDROCK.defaultBlockState());
                    player.connection.teleport(center.getX() + .5, center.getY(), center.getZ() + .5, 0, 0);
                    player.setGameMode(GameType.SURVIVAL);
                    PrecisionWorkModesSmoke.prepareShaping(player);
                    RealShapingSmoke.placeAndOpen(player, center, REPORT);
                });
            } else if (phase == 1 && client.gui.screen() instanceof FurnaceScreen screen) {
                if (!screen.getMenu().getSlot(2).hasItem()) return;
                REPORT.put("furnace_screen", screen.getClass().getSimpleName());
                server(client, RealShapingSmoke::openMachine);
            } else if (phase == 2 && client.gui.screen() instanceof OmniCraftingTableScreen screen) {
                REPORT.put("machine_screen", screen.getClass().getSimpleName());
                server(client, player -> RealShapingSmoke.breakAndCount(player, REPORT));
            } else if (phase == 3) {
                finish(client, null);
                return;
            } else return;
            phase++;
            ticks = 0;
        } catch (Throwable error) {
            AcademyCraft.LOGGER.error("Real shaping regression failed", error);
            finish(client, error);
        }
    }

    private static void server(Minecraft client, Consumer<ServerPlayer> work) {
        var server = Objects.requireNonNull(client.getSingleplayerServer());
        var id = Objects.requireNonNull(client.player).getUUID();
        pending = server.submit(() -> work.accept(Objects.requireNonNull(server.getPlayerList().getPlayer(id))));
    }

    static void construct(ServerPlayer player, BlockPos pos, String template) {
        var definition = AbilityProgramDefinitions.require(AcademyCraft.academy("darkmatter"));
        var entry = definition.editorCatalog().entries().stream().filter(node -> node.id().getPath().endsWith("/entry/on_cast"))
                .findFirst().orElseThrow();
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        nodes.add(new ProgramGraph.Node(0, entry.id(), entry.type().schemaVersion(), entry.defaultConfiguration()));
        nodes.add(new ProgramGraph.Node(1, AcademyCraft.academy("program/core/action/darkmatter_construct"), 1, new JsonObject()));
        edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(0, "flow"), new ProgramGraph.Endpoint(1, "flow")));
        Map<String, ProgramFactor> inputs = Map.of("position", new ProgramFactor.Vector(new ProgramVector(
                pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5)), "template", new ProgramFactor.Text(template),
                "real_shaping", new ProgramFactor.Logical(true));
        inputs.forEach((port, factor) -> {
            var config = new JsonObject();
            var key = "real_shape_" + port;
            config.addProperty("name", key);
            ProgramSharedVariables.write(player, definition.category(), key, new ProgramValue<>(ProgramValueTypes.FACTOR, factor));
            var id = nodes.size();
            nodes.add(new ProgramGraph.Node(id, AcademyCraft.academy("program/core/query/factor_shared_variable"), 1, config));
            edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(id, "value"), new ProgramGraph.Endpoint(1, port)));
        });
        var compiled = definition.compile(new ProgramGraph(nodes, edges), Set.of(Skills.DARKMATTER_SHAPING.get().getKey()));
        if (!compiled.valid()) throw new IllegalStateException("Construction graph: " + compiled.diagnostics());
        var result = DarkmatterProgramExecutionBridge.executeServer(compiled.program(), player);
        if (!result.successful()) throw new IllegalStateException("Construction failed: " + result);
    }

    static void shape(ServerPlayer player, BlockPos pos, DarkmatterBlockProfile profile) {
        if (!DarkmatterShaping.Server.createShaped(player, DarkmatterShape.BLOCK, 50, Map.of(), profile))
            throw new IllegalStateException("Skill failed to create " + profile);
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!(stack.getItem() instanceof DarkmatterBlockItem) || !DarkmatterBlockItem.profile(stack).equals(profile)) continue;
            var one = inventory.removeItem(slot, 1);
            player.setItemInHand(InteractionHand.MAIN_HAND, one);
            var hit = new BlockHitResult(Vec3.atBottomCenterOf(pos), Direction.UP, pos.below(), false);
            if (!one.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction())
                throw new IllegalStateException("Skill block refused placement");
            return;
        }
        throw new IllegalStateException("Missing shaped item");
    }

    private static void finish(Minecraft client, Throwable failure) {
        done = true;
        REPORT.put("run_id", RUN);
        REPORT.put("passed", failure == null);
        if (failure != null) REPORT.put("failure", failure.toString());
        try {
            Files.writeString(client.gameDirectory.toPath().resolve("real-shaping.json"), new GsonBuilder().setPrettyPrinting().create().toJson(REPORT));
        } catch (java.io.IOException error) {
            AcademyCraft.LOGGER.error("Could not write real shaping report", error);
        } finally {
            client.stop();
        }
    }
}
