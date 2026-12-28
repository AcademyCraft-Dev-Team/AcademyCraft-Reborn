package org.academy.internal.client.validation;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.structure.*;
import org.academy.api.common.structure.upgrade.*;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeCatalog;
import org.academy.internal.common.ability.aeromanip.program.ServerAeromanipProgramRuntime;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.academy.internal.common.structure.upgrade.damage.DamageDomain;
import org.academy.internal.common.sublevel.SubLevelId;
import org.academy.internal.common.sublevel.SubLevelServer;
import org.academy.internal.common.sublevel.SubLevelStructureRefs;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.joml.Quaterniond;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Real content, protected writes and the actual precision runtime in isolated client worlds. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class StructureCutDamageSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("academy.structureCutDamageSmoke");
    private static final List<String> CASES = List.of("instant", "half_cobweb", "half_stone", "half_ore", "full_stone",
            "full_iron", "full_ore", "full_bedrock", "fire", "cancel_fire", "rotated_stone", "rotated_partial_gap", "rotated_partial_hit", "hollow", "cancel", "replace",
            "loot", "reentry", "locked", "simulate", "no_drops", "mixed_width", "half_chest",
            "shared_cast", "program_vertical", "program_horizontal", "disabled", "change_budget", "entity_blocked", "entity_clear",
            "half_wood", "full_wood", "full_shovel", "full_hoe", "full_cobweb", "full_untagged", "full_chest",
            "half_upgraded_ore", "full_restricted_ore");
    private static final List<Map<String, Object>> RESULTS = new ArrayList<>();
    private static final BlockPos CELL = BlockPos.ZERO.above();
    private static volatile boolean ready, done, failed, closing;
    private static Path directory;
    private static ServerPlayer player;
    private static BlockPos seed;
    private static UUID capture, lock;
    private static StructureRef reference;
    private static StructureHandle handle;
    private static DamageDomain domain;
    private static Vec3 center, start, end, right;
    private static Item dropTool;
    private static int scenario, phase, ticks, age, breaks, loot;
    private static String name() { return CASES.get(scenario); }
    private static AeromanipChargeTier tier() {
        return name().equals("instant") || name().startsWith("entity") ? AeromanipChargeTier.INSTANT
                : name().startsWith("half") ? AeromanipChargeTier.HALF : AeromanipChargeTier.FULL;
    }
    private static StructureDamage.ActiveActor authority() {
        return new StructureDamage.ActiveActor(new StructureOperation.ActorContext(player.level(), player));
    }
    private static StructureCutDamage.Request request() {
        return new StructureCutDamage.Request(start, end, right, name().contains("gap") || name().equals("hollow") ? .15 : 4,
                name().contains("gap") ? .05 : .55,
                (state, view, pos) -> LaminarCutter.Server.canCutBlock(3, state, view, pos),
                name().equals("no_drops") ? StructureDamage.DropPolicy.NO_DROPS : StructureDamage.DropPolicy.EXISTING_SKILL_RULES,
                name().equals("simulate"));
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if (!ENABLED || !ready || done || failed || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        try {
            check(++age < 4000, "fixture deadline"); ticks++;
            if (player == null) {
                player = event.getServer().getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL); player.setNoGravity(true);
                var system = AbilitySystemServer.getSystem(player);
                system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.AEROMANIP.get());
                system.setPlayerLevel(player.getUUID(), 5);
                system.addPlayerSkill(player, Skills.LAMINAR_CUTTER.get().getKeyString());
                system.setPlayerSkillProficiency(player.getUUID(), Skills.LAMINAR_CUTTER.get(), 3000);
                if (!Skills.LAMINAR_CUTTER.get().isEnabled(player)) system.toggleSkill(player.getUUID(), Skills.LAMINAR_CUTTER.get().getKeyString());
                system.setPlayerBaseMaxCP(player.getUUID(), 100000);
                system.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
                system.getAeromanipResourceManager().onPlayerLogin(player);
            }
            player.setDeltaMovement(Vec3.ZERO); player.resetFallDistance();
            if (phase == 0) {
                seed = new BlockPos(140 + scenario * 24, 210, 220);
                player.connection.teleport(seed.getX() - 5, seed.getY(), seed.getZ(), 0, 0);
                for (var pos : BlockPos.betweenClosed(seed.offset(-8,-8,-8), seed.offset(8,8,8))) {
                    player.level().getChunkAt(pos); player.level().setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                }
                phase = 1; ticks = 0; return;
            }
            if (phase == 1) {
                if (ticks < 25) return;
                player.level().setBlock(seed, Blocks.IRON_BLOCK.defaultBlockState(), 2);
                player.level().setBlock(seed.above(), Blocks.IRON_BLOCK.defaultBlockState(), 2);
                var cells = new ArrayList<>(List.of(seed, seed.above()));
                if (name().equals("hollow")) {
                    cells.add(seed.above().south(2));
                    player.level().setBlock(seed.above().south(2), Blocks.IRON_BLOCK.defaultBlockState(), 2);
                }
                var result = StructureTransactions.capture(player.level(), new StructureCaptureRequest(
                        cells, 16, 8, StructureCaptureRequest.ALLOW, true));
                check(result.succeeded() || result.pending(), "capture rejected: " + result);
                capture = result.transactionId(); phase = 2; ticks = 0; return;
            }
            var result = StructureTransactions.poll(event.getServer(), capture).orElseThrow();
            if (result.pending()) return;
            check(result.succeeded(), "capture failed: " + result);
            // The setup chunk tickets can expire while capture finishes. The damage service never loads terrain.
            ChunkPos.rangeClosed(ChunkPos.containing(seed.offset(-16, 0, -16)),
                    ChunkPos.containing(seed.offset(name().startsWith("program") ? 36 : 16, 0, 16)))
                    .forEach(chunk -> player.level().getChunk(chunk.x(), chunk.z()));
            reference = result.structure().orElseThrow();
            handle = StructureSpaces.resolve(event.getServer(), reference).orElseThrow();
            center = handle.pose().localToWorldPoint(new Vec3(.5,1.5,.5));
            domain = StructureBackendRouter.damageDomains(player.level(), new AABB(center, center).inflate(5), 32).stream()
                    .filter(candidate -> candidate.handle().reference().equals(reference)).findFirst().orElseThrow();
            var state = name().endsWith("_cobweb") ? Blocks.COBWEB.defaultBlockState()
                    : name().equals("full_iron") ? Blocks.IRON_BLOCK.defaultBlockState()
                    : name().endsWith("_ore") ? Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState()
                    : name().endsWith("_wood") ? Blocks.SPRUCE_PLANKS.defaultBlockState()
                    : name().equals("full_shovel") ? Blocks.SNOW_BLOCK.defaultBlockState()
                    : name().equals("full_hoe") ? Blocks.HAY_BLOCK.defaultBlockState()
                    : name().equals("full_untagged") ? Blocks.DRAGON_EGG.defaultBlockState()
                    : name().equals("full_bedrock") ? Blocks.BEDROCK.defaultBlockState()
                    : name().contains("fire") ? Blocks.FIRE.defaultBlockState()
                    : name().contains("partial") ? Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 5)
                    : name().endsWith("_chest") ? Blocks.CHEST.defaultBlockState() : Blocks.STONE.defaultBlockState();
            domain.storage().setBlock(domain.position(BlockPos.ZERO), Blocks.BEDROCK.defaultBlockState(), 2);
            domain.storage().setBlock(domain.position(CELL), state, 2); domain.changed(); domain.flush();
            if (name().equals("hollow")) {
                domain.storage().setBlock(domain.position(CELL.south(2)), Blocks.STONE.defaultBlockState(), 2);
                domain.changed(); domain.flush();
            }
            if (name().contains("partial")) check(LaminarCutter.Server.canCutBlock(3, state,
                    domain.storage(), domain.position(CELL)), "partial-shape fixture must be cuttable");
            if (name().endsWith("_chest")) {
                if (!(domain.storage().getBlockEntity(domain.position(CELL)) instanceof Container container)) {
                    throw new IllegalStateException("Missing fixture chest");
                }
                container.setItem(0, new ItemStack(Items.DIAMOND, 19));
            }
            if (name().startsWith("rotated")) rotate();
            center = handle.pose().localToWorldPoint(new Vec3(.5,1.5,.5));
            var a = new Vec3(-2, name().contains("gap") ? 1.85 : 1.5,
                    name().equals("hollow") ? 1.5 : name().equals("entity_clear") ? 2.5 : .5);
            var b = a.add(5,0,0);
            start = handle.pose().localToWorldPoint(a); end = handle.pose().localToWorldPoint(b);
            right = handle.pose().localToWorldDirection(new Vec3(0,0,1));
            breaks = loot = 0;
            dropTool = null;
            if (name().equals("locked")) {
                lock = UUID.randomUUID(); PayloadIsolation.lock(domain.storage(), List.of(domain.position(CELL)), lock);
            }
            if (name().equals("mixed_width")) {
                player.level().setBlock(seed.offset(0,1,4), Blocks.STONE.defaultBlockState(), 2);
                player.level().setBlock(seed.offset(0,3,0), Blocks.STONE.defaultBlockState(), 2);
            }
            if (name().equals("full_ore")) {
                player.level().setBlockAndUpdate(seed.offset(0, 1, 3), Blocks.ANCIENT_DEBRIS.defaultBlockState());
            }
            if (name().endsWith("_wood")) {
                player.level().setBlockAndUpdate(seed.offset(0, 1, 3), Blocks.OAK_LOG.defaultBlockState());
            }
            if (name().startsWith("program")) {
                player.level().setBlock(seed.offset(0,4,0), Blocks.STONE.defaultBlockState(), 2);
                player.level().setBlock(seed.offset(0,1,3), Blocks.STONE.defaultBlockState(), 2);
                right = name().endsWith("vertical") ? new Vec3(0,1,0) : new Vec3(0,0,1);
            }
            DestroyBlocksSetting.setDestroyBlocksEnabled(player, !name().equals("disabled"));
            if (name().equals("change_budget")) { checkBudget(); finish(); return; }
            if (name().startsWith("entity")) {
                var pig = EntityTypes.PIG.create(player.level(), EntitySpawnReason.COMMAND);
                check(pig != null, "test target creation failed");
                pig.setNoAi(true); pig.setNoGravity(true);
                pig.setPos(end.x, end.y - pig.getBbHeight() * .5, end.z);
                check(player.level().addFreshEntity(pig), "test target spawn failed");
                float health = pig.getHealth();
                try { cast(); check((pig.getHealth() < health) == name().equals("entity_clear"), "structure entity occlusion mismatch"); }
                finally { pig.discard(); }
            } else if (name().endsWith("_ore")) {
                var settings = event.getServer().getAcademyCraftServer().getAbilityConfig()
                        .ensureSkill("aeromanip", "laminar_cutter").advanced;
                int half = settings.halfChargeMiningLevel, full = settings.miningLevel;
                try {
                    if (name().equals("half_upgraded_ore")) settings.halfChargeMiningLevel = 2;
                    if (name().equals("full_restricted_ore")) settings.miningLevel = 1;
                    cast();
                } finally {
                    settings.halfChargeMiningLevel = half;
                    settings.miningLevel = full;
                }
            } else if (name().startsWith("program") || name().startsWith("half_") || Set.of("shared_cast", "disabled", "instant",
                    "full_wood", "full_shovel", "full_hoe", "full_cobweb", "full_untagged", "full_chest").contains(name())) cast();
            else {
                var trace = StructureDamages.service().cut(authority(), request());
                var expected = switch (name()) {
                    case "locked" -> StructureOperation.Status.BLOCKED;
                    case "cancel", "cancel_fire", "replace" -> StructureOperation.Status.DENIED;
                    default -> StructureOperation.Status.COMPLETED;
                };
                check(trace.status() == expected, "cut result: " + trace);
            }
            verify(); finish();
        } catch (Throwable failure) {
            failed = true; AcademyCraft.LOGGER.error("STRUCTURE_CUT_SMOKE_FAILED {}", name(), failure); write(failure.toString());
        }
    }

    private static void cast() throws Exception {
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAvailableCP(player.getUUID(), 100000);
        system.setPlayerCurrMP(player.getUUID(), system.getAeromanipResourceManager().getCapacity(player));
        var direction = end.subtract(start).normalize();
        if (name().startsWith("program")) {
            var action = new ServerAeromanipProgramRuntime(player).laminarCut(
                    new ProgramWorldPosition(player.level().dimension().identifier(), start.x, start.y, start.z),
                    new ProgramDirection(direction.x, direction.y, direction.z), 1, tier(), 1,
                    new ProgramDirection(right.x, right.y, right.z), AeromanipProgramNodeCatalog.BladePlaneMode.DIRECTION);
            action.validate(); action.apply();
        } else check(LaminarCutter.Server.tryProgramCast(player, start, direction, 5, 1, 0, tier(), right), "shared skill rejected");
    }

    private static void verify() {
        boolean preserved = Set.of("instant", "half_ore", "full_restricted_ore", "full_bedrock", "rotated_partial_gap", "hollow",
                "cancel", "cancel_fire", "replace", "locked", "simulate", "disabled", "entity_blocked", "entity_clear").contains(name());
        check(domain.storage().getBlockState(domain.position(CELL)).isAir() != preserved, "unexpected target state");
        check(domain.storage().getBlockState(domain.position(BlockPos.ZERO)).is(Blocks.BEDROCK), "bedrock support was cut");
        if (name().equals("replace")) check(domain.storage().getBlockState(domain.position(CELL)).is(Blocks.GOLD_BLOCK), "callback replacement destroyed");
        if (name().equals("hollow")) check(domain.storage().getBlockState(domain.position(CELL.south(2))).is(Blocks.STONE), "hollow far side cut");
        var items = player.level().getEntitiesOfClass(ItemEntity.class, new AABB(center, center).inflate(8));
        var expectedTool = switch (name()) {
            case "full_ore" -> Items.NETHERITE_PICKAXE;
            case "half_wood", "full_wood" -> Items.NETHERITE_AXE;
            case "full_shovel" -> Items.NETHERITE_SHOVEL;
            case "full_hoe" -> Items.NETHERITE_HOE;
            case "full_cobweb" -> Items.NETHERITE_SWORD;
            default -> null;
        };
        if (expectedTool != null) check(dropTool == expectedTool, "expected " + expectedTool + " for drops, got " + dropTool);
        if (preserved || name().equals("no_drops") || name().equals("fire")) check(items.isEmpty(), "unexpected drops");
        if (name().equals("loot")) check(items.stream().filter(e -> e.getItem().is(Items.EMERALD))
                .mapToInt(e -> e.getItem().getCount()).sum() == 2, "event output lost or duplicated");
        if (name().endsWith("_stone") || name().equals("shared_cast")) {
            check(items.stream().filter(e -> e.getItem().is(Items.COBBLESTONE)).mapToInt(e -> e.getItem().getCount()).sum() == 1, "stone drop conservation");
        }
        if (name().equals("full_ore")) {
            check(player.level().getBlockState(seed.offset(0, 1, 3)).isAir(), "host ancient debris survived");
            check(items.stream().filter(e -> e.getItem().is(Items.DIAMOND))
                    .mapToInt(e -> e.getItem().getCount()).sum() == 1, "projected diamond ore did not drop exactly one diamond");
            check(items.stream().filter(e -> e.getItem().is(Items.ANCIENT_DEBRIS))
                    .mapToInt(e -> e.getItem().getCount()).sum() == 1, "host ancient debris did not drop exactly one block");
        }
        if (name().endsWith("_wood")) {
            check(player.level().getBlockState(seed.offset(0, 1, 3)).isAir(), "host log survived");
            for (var item : List.of(Items.OAK_LOG, Items.SPRUCE_PLANKS)) {
                check(items.stream().filter(e -> e.getItem().is(item)).mapToInt(e -> e.getItem().getCount()).sum() == 1,
                        "expected exactly one drop for " + item);
            }
        }
        if (name().equals("simulate")) check(breaks == 0 && loot == 0, "simulation emitted events");
        if (name().endsWith("_chest")) {
            check(items.stream().filter(e -> e.getItem().is(Items.CHEST))
                    .mapToInt(e -> e.getItem().getCount()).sum() == 1, "chest drop lost or duplicated");
            check(items.stream().filter(e -> e.getItem().is(Items.DIAMOND))
                    .mapToInt(e -> e.getItem().getCount()).sum() == 19, "chest inventory lost or duplicated");
        }
        if (name().equals("mixed_width")) {
            check(player.level().getBlockState(seed.offset(0,1,4)).isAir(), "width edge missed");
            check(player.level().getBlockState(seed.offset(0,3,0)).is(Blocks.STONE), "thickness inflated");
        }
        if (name().startsWith("program")) {
            check(player.level().getBlockState(seed.offset(0,4,0)).isAir() == name().endsWith("vertical"), "program vertical plane mismatch");
            check(player.level().getBlockState(seed.offset(0,1,3)).isAir() == name().endsWith("horizontal"), "program horizontal plane mismatch");
        }
    }

    private static void checkBudget() {
        for (var pos : BlockPos.betweenClosed(seed.offset(-5,-5,-5), seed.offset(5,5,5))) {
            if (!pos.equals(seed) && !pos.equals(seed.above())) player.level().setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
        }
        start = Vec3.atCenterOf(seed.west(6)); end = Vec3.atCenterOf(seed.east(6)); right = new Vec3(0,0,1);
        var wide = new StructureCutDamage.Request(start,end,right,5.5,5.5, request().materials(),StructureDamage.DropPolicy.NO_DROPS,false);
        var trace = StructureDamages.service().cut(authority(),wide);
        check(trace.status() == StructureOperation.Status.BLOCKED && trace.receipt().broken() == 1024, "cut mutation budget: " + trace);
        // A cut and a beam share the player's remaining 2,048-write tick allowance.
        var again = StructureDamages.service().cut(authority(),wide);
        check(again.receipt().broken() == 306, "remaining volume was lost: " + again);
        for (var pos : BlockPos.betweenClosed(seed.offset(-5,-5,-5), seed.offset(5,5,5))) {
            if (!pos.equals(seed) && !pos.equals(seed.above())) player.level().setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
        }
        var beam = StructureDamages.service().path(authority(),new StructurePathDamage.Request(start,end,5.5f,3,
                StructureDamage.DropPolicy.NO_DROPS,false,false,false,false,false,null));
        check(beam.status() == StructureOperation.Status.BLOCKED && beam.receipt().broken() == 718, "cut/path tick budget bypass: " + beam);
    }

    private static void rotate() {
        var rotation = new Quaterniond().rotateXYZ(.3,.7,.2);
        if (SubLevelStructureRefs.isSubLevel(reference)) {
            check(SubLevelServer.runtime(player.level()).orElseThrow()
                    .rotateTo(new SubLevelId(reference.id()),new StructurePose(Vec3.ZERO,rotation)), "rotation failed");
        } else throw new UnsupportedOperationException("Sable fixture rotation lives in academy-sable-compat");
    }
    @SubscribeEvent public static void breaking(BreakBlockEvent event) {
        if (!ENABLED || phase != 2 || domain == null || StructureContexts.current().isEmpty()) return;
        breaks++;
        check(event.getLevel() == player.level() && Vec3.atCenterOf(event.getPos()).distanceTo(center) < 8, "private protection address");
        if (name().equals("cancel") || name().equals("cancel_fire")) event.setCanceled(true);
        if (name().equals("replace")) domain.storage().setBlock(domain.position(CELL), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
        if (name().equals("reentry")) check(StructureDamages.service().cut(authority(),request()).status()
                == StructureOperation.Status.CONFLICT, "reentrant cut accepted");
    }
    @SubscribeEvent public static void drops(BlockDropsEvent event) {
        if (!ENABLED || phase != 2 || domain == null || StructureContexts.current().isEmpty()) return;
        loot++;
        dropTool = event.getTool().getItem();
        if (name().equals("loot")) event.getDrops().getFirst().setItem(new ItemStack(Items.EMERALD,2));
    }
    private static void finish() {
        RESULTS.add(Map.of("case",name(),"passed",true,"backend",reference.backend().toString(),"break_events",breaks,"loot_events",loot));
        AcademyCraft.LOGGER.info("STRUCTURE_CUT_SMOKE_PASS {}",name());
        if (lock != null) PayloadIsolation.release(player.level().getServer(),lock);
        lock=null; domain=null; handle=null; reference=null; scenario++; phase=0; ticks=0;
        if (scenario == CASES.size()) { done=true; write(""); }
    }
    private static void write(String failure) {
        try { Files.writeString(directory.resolve("structure-cut-damage-result.json"),new GsonBuilder().setPrettyPrinting().create()
                .toJson(Map.of("passed",!failed,"failure",failure,"cases",RESULTS,"ticks",age))); }
        catch (Exception error) { AcademyCraft.LOGGER.error("Cut report failed",error); }
    }
    @SubscribeEvent public static void client(ClientTickEvent.Post ignored) {
        if (!ENABLED || closing) return;
        var minecraft=Minecraft.getInstance();
        if (done || failed) { closing=true; minecraft.stop(); return; }
        if (minecraft.player==null || minecraft.level==null) return;
        if (minecraft.gui.screen() instanceof PauseScreen) minecraft.gui.setScreen(null);
        directory=minecraft.gameDirectory.toPath().toAbsolutePath().normalize();
        check(directory.getFileName().toString().startsWith("native-sublevel-direct-smoke"),"isolated world required");
        if (!ready) GLFW.glfwIconifyWindow(minecraft.getWindow().handle()); ready=true;
    }
    private static void check(boolean condition,String message) { if (!condition) throw new IllegalStateException(message); }
}
