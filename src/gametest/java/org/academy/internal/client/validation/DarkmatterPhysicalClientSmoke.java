package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramExecutionBridge;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.internal.common.ability.program.ProgramSharedVariables;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.world.item.DarkmatterBlockItem;
import org.academy.internal.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Measures both placement routes, actual mining progress and TNT-class explosions in a real integrated client. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class DarkmatterPhysicalClientSmoke {
    private static final String RUN = System.getProperty("academy.darkmatterPhysicalProbe");
    private static final boolean FORM_ONLY = Boolean.getBoolean("academy.darkmatterShapingFormOnly");
    private static final boolean REAL = Boolean.getBoolean("academy.realShapingSmoke");
    private static final String EXACT_SAMPLE = "construct_exact_float";
    private static final float LOW_HARDNESS = 2, HIGH_HARDNESS = 18, LOW_BLAST = 0, HIGH_BLAST = 160;
    private static final List<Sample> SAMPLES = new ArrayList<>();
    private static final Map<String, Object> REPORT = new LinkedHashMap<>();
    private static final List<String> FAILURES = new ArrayList<>();
    private static CompletableFuture<?> pending;
    private static int phase, ticks;
    private static boolean stopped;

    private DarkmatterPhysicalClientSmoke() {}

    private record Sample(String name, BlockPos pos, float hardness, float resistance, boolean configured) {}
    private record Reading(float hardness, float contextualBlast, float rayBlast, float miningProgress) {}

    @SubscribeEvent
    private static void tick(ClientTickEvent.Post event) {
        if (RUN == null || stopped) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        try {
            if (++ticks > 400) throw new IllegalStateException("Timed out in phase " + phase);
            if (pending != null) {
                if (!pending.isDone()) return;
                pending.join();
                pending = null;
            }
            if (REAL && phase > 0) {
                if (phase == 1 && client.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.FurnaceScreen) {
                    if (ticks < 240) return;
                    REPORT.put("furnace_screen", client.gui.screen().getClass().getSimpleName());
                    server(client, RealShapingSmoke::openMachine);
                    phase++;
                    ticks = 0;
                } else if (phase == 2 && client.gui.screen() instanceof org.academy.internal.client.gui.screen.OmniCraftingTableScreen) {
                    REPORT.put("machine_screen", client.gui.screen().getClass().getSimpleName());
                    server(client, player -> RealShapingSmoke.breakAndCount(player, REPORT));
                    phase++;
                } else if (phase == 3) finish(client);
                return;
            }
            if (FORM_ONLY && phase > 0) {
                if (phase == 5 && client.gui.screen() == null) {
                    server(client, player -> DarkmatterShapingFormSmoke.verify(player, REPORT));
                    phase++;
                } else if (phase == 6) {
                    finish(client);
                } else if (DarkmatterShapingFormSmoke.advance(client, phase)) {
                    phase++;
                    ticks = 0;
                }
                return;
            }
            switch (phase) {
                case 0 -> {
                    var path = client.gameDirectory.toPath().toAbsolutePath().normalize();
                    require(path.getParent().getFileName().toString().equals("run")
                            && path.getFileName().toString().startsWith("native-darkmatter-physical-"), "Wrong test world");
                    client.options.pauseOnLostFocus = false;
                    client.gui.setScreen(null);
                    if (FORM_ONLY) server(client, DarkmatterShapingFormSmoke::prepare);
                    else server(client, DarkmatterPhysicalClientSmoke::setup);
                    phase++;
                    ticks = 0;
                }
                case 1 -> {
                    if (ticks < 20 || !SAMPLES.stream().allMatch(sample -> client.level.hasChunkAt(sample.pos())
                            && !client.level.getBlockState(sample.pos()).isAir())) return;
                    if (ticks < 150 && SAMPLES.stream().filter(Sample::configured).anyMatch(sample ->
                            !(client.level.getBlockEntity(sample.pos()) instanceof DarkmatterBlockEntity block)
                                    || block.profile().hardness() != sample.hardness())) return;
                    REPORT.put("client", readings(client.level, client.player, "client"));
                    if (net.neoforged.fml.ModList.get().isLoaded("jade")) {
                        var name = DarkmatterJadeSmoke.name(client, SAMPLES.get(8).pos());
                        expect(name.equals(net.minecraft.network.chat.Component.translatable("jade.academy.darkmatter_disguise",
                                Blocks.TNT.getName()).getString()), "Jade title: " + name);
                        REPORT.put("jade_title", name);
                    }
                    server(client, player -> {
                        REPORT.put("server", readings(player.level(), player, "server"));
                        verifyCoverChanges(player, SAMPLES.get(8).pos());
                        dropAndRestore(player, SAMPLES.get(7));
                        explode(player);
                    });
                    phase++;
                    ticks = 0;
                }
                case 2 -> {
                    if (ticks < 20) return;
                    var survivors = new LinkedHashMap<String, Boolean>();
                    for (var sample : SAMPLES) {
                        boolean survives = !client.level.getBlockState(sample.pos()).isAir();
                        survivors.put(sample.name(), survives);
                        expect(survives == (sample.resistance() >= HIGH_BLAST), "Client blast result " + sample.name());
                    }
                    REPORT.put("client_blast_survivors", survivors);
                    finish(client);
                }
            }
        } catch (Throwable failure) {
            FAILURES.add(failure.toString());
            AcademyCraft.LOGGER.error("DARKMATTER_PHYSICAL_FAILED", failure);
            finish(client);
        }
    }

    private static void setup(ServerPlayer player) {
        var level = player.level();
        var original = player.blockPosition();
        var center = new BlockPos(original.getX(), level.getMaxY() - 48, original.getZ());
        level.setBlockAndUpdate(center.below(), Blocks.BEDROCK.defaultBlockState());
        player.connection.teleport(center.getX() + .5, center.getY(), center.getZ() + .5, 0, 0);
        player.setGameMode(GameType.SURVIVAL);
        player.removeAllEffects();
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        var system = AbilitySystemServer.getSystem(player);
        var owner = player.getUUID();
        system.setPlayerAbilityCategory(owner, AbilityCategories.DARKMATTER.get());
        system.setPlayerLevel(owner, 5);
        system.setPlayerStatus(owner, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(owner, 10_000);
        system.setPlayerAvailableCP(owner, 10_000);
        for (var skill : List.of(Skills.DARKMATTER_GENERATION.get(), Skills.DARKMATTER_SHAPING.get())) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(owner, skill.getKeyString());
        }
        if (REAL) {
            RealShapingSmoke.placeAndOpen(player, center, REPORT);
            return;
        }
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 4; col++) {
                var pos = center.offset(-18 + 12 * col, 0, row == 0 ? -8 : 8);
                var sample = new Sample((row == 0 ? "construct_" : "shape_") + col, pos,
                        col < 2 ? LOW_HARDNESS : HIGH_HARDNESS, col % 2 == 0 ? LOW_BLAST : HIGH_BLAST, true);
                SAMPLES.add(sample);
                preparePlacement(player, pos);
                if (row == 0) construct(player, sample);
                else shape(player, sample);
            }
        }
        var exact = new Sample(EXACT_SAMPLE, center.offset(0, 0, -21), 2.00025f, 160.12346f, true);
        SAMPLES.add(exact);
        preparePlacement(player, exact.pos());
        construct(player, exact);
        var glass = center.offset(-12, 0, 21);
        var obsidian = center.offset(12, 0, 21);
        level.setBlockAndUpdate(glass, Blocks.GLASS.defaultBlockState());
        level.setBlockAndUpdate(obsidian, Blocks.OBSIDIAN.defaultBlockState());
        SAMPLES.add(new Sample("glass", glass, .3f, .3f, false));
        SAMPLES.add(new Sample("obsidian", obsidian, 50, 1200, false));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
        REPORT.put("game_mode", player.gameMode.getGameModeForPlayer().getName());
    }

    static void preparePlacement(ServerPlayer player, BlockPos pos) {
        var level = player.level();
        level.getChunkAt(pos);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.below(), Blocks.BEDROCK.defaultBlockState());
        require(AbilitySystemServer.getSystem(player).getDarkmatterResourceManager().debugSetPools(player, 50, 0, 0, 0),
                "Could not supply matter");
    }

    private static void construct(ServerPlayer player, Sample sample) {
        construct(player, sample, null);
    }

    static void constructReal(ServerPlayer player, BlockPos pos, String template) {
        construct(player, new Sample("real", pos, 1, 1, true), template);
    }

    private static void construct(ServerPlayer player, Sample sample, String template) {
        var definition = AbilityProgramDefinitions.require(AcademyCraft.academy("darkmatter"));
        var entry = definition.editorCatalog().entries().stream().filter(node -> node.id().getPath().endsWith("/entry/on_cast"))
                .findFirst().orElseThrow();
        var builder = new JsonObject();
        builder.addProperty("hardness", 1);
        builder.addProperty("explosion_resistance", 1);
        var params = new ArrayList<>(List.of("position", "hardness", "explosion_resistance"));
        var factors = new ArrayList<ProgramFactor>(List.of(new ProgramFactor.Vector(new ProgramVector(sample.pos().getX() + .5,
                        sample.pos().getY() + .5, sample.pos().getZ() + .5)),
                new ProgramFactor.Numeric(sample.hardness()), new ProgramFactor.Numeric(sample.resistance())));
        if (sample.name().equals(EXACT_SAMPLE)) {
            params.addAll(List.of("template", "glint", "jade_disguise"));
            factors.addAll(List.of(new ProgramFactor.Text("minecraft:tnt"), new ProgramFactor.Logical(false),
                    new ProgramFactor.Logical(true)));
        }
        if (template != null) {
            params.addAll(List.of("template", "real_shaping", "glint"));
            factors.addAll(List.of(new ProgramFactor.Text(template), new ProgramFactor.Logical(true), new ProgramFactor.Logical(false)));
        }
        var nodes = new ArrayList<ProgramGraph.Node>();
        var edges = new ArrayList<ProgramGraph.Edge>();
        var action = AcademyCraft.academy("program/core/action/darkmatter_construct");
        nodes.add(new ProgramGraph.Node(0, entry.id(), entry.type().schemaVersion(), entry.defaultConfiguration()));
        nodes.add(new ProgramGraph.Node(1, action, 1, builder));
        edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(0, "flow"), new ProgramGraph.Endpoint(1, "flow")));
        for (int i = 0; i < params.size(); i++) {
            var config = new JsonObject();
            var key = "physical_" + i;
            config.addProperty("name", key);
            ProgramSharedVariables.write(player, definition.category(), key, new ProgramValue<>(ProgramValueTypes.FACTOR, factors.get(i)));
            nodes.add(new ProgramGraph.Node(i + 2, AcademyCraft.academy("program/core/query/factor_shared_variable"), 1, config));
            edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(i + 2, "value"), new ProgramGraph.Endpoint(1, params.get(i))));
        }
        var compiled = definition.compile(new ProgramGraph(nodes, edges), Set.of(Skills.DARKMATTER_SHAPING.get().getKey()));
        require(compiled.valid(), "Could not compile physical construction: " + compiled.diagnostics());
        var execution = DarkmatterProgramExecutionBridge.executeServer(compiled.program(), player);
        require(execution.successful(), "Physical construction failed: " + execution);
    }

    private static void shape(ServerPlayer player, Sample sample) {
        var profile = new DarkmatterBlockProfile(sample.hardness(), sample.resistance(), false);
        shape(player, sample.pos(), profile);
    }

    static void shape(ServerPlayer player, BlockPos pos, DarkmatterBlockProfile profile) {
        require(DarkmatterShaping.Server.createShaped(player, DarkmatterShape.BLOCK, 50, Map.of(), profile),
                "Skill failed to make " + profile);
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (stack.getItem() instanceof DarkmatterBlockItem && DarkmatterBlockItem.profile(stack).equals(profile)) {
                var one = inventory.removeItem(slot, 1);
                place(player, pos, one);
                return;
            }
        }
        throw new IllegalStateException("Missing shaped item " + profile);
    }

    private static void place(ServerPlayer player, BlockPos pos, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(pos), Direction.UP, pos.below(), false);
        require(stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction(),
                "Item refused placement at " + pos.toShortString());
    }

    private static Map<String, Reading> readings(Level level, Player player, String side) {
        var result = new LinkedHashMap<String, Reading>();
        var first = level.getBlockState(SAMPLES.getFirst().pos());
        var calculator = new ExplosionDamageCalculator();
        for (var sample : SAMPLES) {
            var state = level.getBlockState(sample.pos());
            if (sample.configured()) {
                var disguised = sample.name().equals(EXACT_SAMPLE);
                if (!disguised) expect(state == first, side + " shared BlockState " + sample.name());
                expect(level.getHeight(Heightmap.Types.MOTION_BLOCKING, sample.pos().getX(), sample.pos().getZ())
                        == sample.pos().getY() + 1, side + " rain/snow cover " + sample.name());
                expect(state.getBlock() instanceof DarkmatterConfigurableBlock
                                && level.getBlockEntity(sample.pos()) instanceof DarkmatterBlockEntity be
                                && be.profile().behavior().template().isPresent() == disguised && !be.profile().behavior().glint()
                                && be.profile().hardness() == sample.hardness() && be.profile().explosionResistance() == sample.resistance(),
                        side + " profile " + sample.name());
            }
            var reading = new Reading(state.getDestroySpeed(level, sample.pos()), state.getExplosionResistance(level, sample.pos(), null),
                    calculator.getBlockExplosionResistance(null, level, sample.pos(), state, state.getFluidState()).orElseThrow(),
                    state.getDestroyProgress(player, level, sample.pos()));
            result.put(sample.name(), reading);
            expect(Float.compare(reading.hardness(), sample.hardness()) == 0, side + " hardness " + sample.name());
            expect(Float.compare(reading.contextualBlast(), sample.resistance()) == 0, side + " contextual blast " + sample.name());
            expect(Float.compare(reading.rayBlast(), sample.resistance()) == 0, side + " ray blast " + sample.name());
            if (sample.name().equals(EXACT_SAMPLE)) {
                REPORT.put(side + "_exact_float_bits", Map.of("hardness", Float.floatToRawIntBits(reading.hardness()),
                        "contextual_blast", Float.floatToRawIntBits(reading.contextualBlast()),
                        "ray_blast", Float.floatToRawIntBits(reading.rayBlast())));
            }
        }
        for (var route : List.of("shape_", "construct_")) {
            for (int i = 0; i < 2; i++) {
                float easy = result.get(route + i).miningProgress();
                float hard = result.get(route + (i + 2)).miningProgress();
                expect(hard > 0 && Math.abs(easy / hard - HIGH_HARDNESS / LOW_HARDNESS) < .001,
                        side + " mining ratio " + route + i);
            }
        }
        return result;
    }

    private static void dropAndRestore(ServerPlayer player, Sample sample) {
        var level = player.level();
        var state = level.getBlockState(sample.pos());
        var legacy = Objects.requireNonNull(level.getBlockEntity(sample.pos())).saveWithFullMetadata(level.registryAccess());
        legacy.remove("profile");
        legacy.remove("hardness");
        legacy.remove("explosion_resistance");
        require(legacy.contains("hardness_milli") && legacy.contains("explosion_resistance_milli"), "Missing legacy fields");
        if (!(BlockEntity.loadStatic(sample.pos(), state, legacy, level.registryAccess()) instanceof DarkmatterBlockEntity decoded)) {
            throw new IllegalStateException("Could not load legacy darkmatter block entity");
        }
        expect(decoded.profile().hardness() == sample.hardness() && decoded.profile().explosionResistance() == sample.resistance(),
                "Legacy milli-unit profile");
        REPORT.put("legacy_milli_profile", Map.of("hardness", decoded.profile().hardness(),
                "resistance", decoded.profile().explosionResistance()));
        require(player.gameMode.destroyBlock(sample.pos()), "Survival break failed");
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(sample.pos()).inflate(1),
                entity -> entity.getItem().getItem() instanceof DarkmatterBlockItem);
        require(!drops.isEmpty(), "Missing survival drop");
        var entity = drops.getFirst();
        var stack = entity.getItem().copyWithCount(1);
        entity.discard();
        var profile = DarkmatterBlockItem.profile(stack);
        expect(profile.hardness() == sample.hardness() && profile.explosionResistance() == sample.resistance(), "Dropped item profile");
        place(player, sample.pos(), stack);
        var restored = DarkmatterConfigurableBlock.profile(level, sample.pos());
        expect(restored.equals(profile), "Restored profile");
        REPORT.put("survival_drop_replaced", Map.of("hardness", restored.hardness(), "resistance", restored.explosionResistance()));
    }

    private static void verifyCoverChanges(ServerPlayer player, BlockPos pos) {
        var level = player.level();
        var block = (DarkmatterBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
        var saved = block.profile();
        for (var template : List.of("minecraft:torch", "minecraft:stone_slab", "minecraft:tnt")) {
            var passage = template.endsWith(":tnt") ? DarkmatterBlockBehavior.AccessRule.ALL : DarkmatterBlockBehavior.AccessRule.NONE;
            var behavior = new DarkmatterBlockBehavior(Optional.of(net.minecraft.resources.Identifier.parse(template)),
                    1, Optional.empty(), 0, 20, DarkmatterBlockBehavior.Effect.NONE, passage, DarkmatterBlockBehavior.AccessRule.ALL);
            block.setProfile(new DarkmatterBlockProfile(2, 160, false, behavior));
            var height = level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
            expect(height == pos.getY() + (template.endsWith("slab") ? 1 : 0), "Weather cover after changing to " + template);
        }
        block.setProfile(saved);
    }

    private static void explode(ServerPlayer player) {
        var level = player.level();
        var survivors = new LinkedHashMap<String, Boolean>();
        for (var sample : SAMPLES) {
            var at = Vec3.atCenterOf(sample.pos());
            level.explode(null, at.x, at.y, at.z, 4, false, Level.ExplosionInteraction.TNT);
            boolean survives = !level.getBlockState(sample.pos()).isAir();
            survivors.put(sample.name(), survives);
            expect(survives == (sample.resistance() >= HIGH_BLAST), "Server blast result " + sample.name());
        }
        REPORT.put("blast_power", 4);
        REPORT.put("server_blast_survivors", survivors);
    }

    private static void server(Minecraft client, Consumer<ServerPlayer> work) {
        var server = Objects.requireNonNull(client.getSingleplayerServer());
        var owner = Objects.requireNonNull(client.player).getUUID();
        pending = server.submit(() -> work.accept(Objects.requireNonNull(server.getPlayerList().getPlayer(owner))));
    }

    private static void require(boolean condition, String failure) { if (!condition) throw new IllegalStateException(failure); }
    private static void expect(boolean condition, String failure) { if (!condition) FAILURES.add(failure); }

    private static void finish(Minecraft client) {
        stopped = true;
        REPORT.put("run_id", RUN);
        REPORT.put("passed", FAILURES.isEmpty());
        REPORT.put("failures", FAILURES);
        try {
            Files.writeString(client.gameDirectory.toPath().resolve("darkmatter-physical.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(REPORT));
        } catch (java.io.IOException err) {
            AcademyCraft.LOGGER.error("Could not write darkmatter report", err);
        }
        client.stop();
    }
}
