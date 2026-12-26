package org.academy.internal.common.ability.program;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinition;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.entitycontrol.ControlCapability;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureDirectControl;
import org.academy.api.common.structure.StructurePhysicsControl;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureTransactions;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.client.ability.program.ProgramTaskTemplates;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramExecutionBridge;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramExecutionBridge;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramExecutionBridge;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramCapabilities;
import org.academy.internal.common.ability.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramExecutionBridge;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramExecutionBridge;
import org.academy.internal.common.ability.mentalout.precision.PrecisionOperationRuntime;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.ability.mentalout.control.MentaloutControlContext;
import org.academy.internal.common.ability.program.editor.ProgramEditorNodeCatalog.PresentationStatus;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.teleport.program.TeleportProgramExecutionBridge;
import org.academy.internal.common.structure.space.NativeStructureTickets;
import org.academy.internal.common.world.entity.skill.HighSpeedJetNozzle;
import org.academy.internal.common.world.level.block.entity.WirelessNodeBlockEntity;
import org.academy.mixin.common.ServerLevelEntityManagerAccessor;
import org.jspecify.annotations.NonNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Isolated, opt-in real server execution of the seven new editable advanced recipes. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ProgramAdvancedTaskGameTests {
    private ProgramAdvancedTaskGameTests() {}
    private static final Identifier TYPE = AcademyCraft.academy("precision_advanced_tasks_function");
    private static final Identifier DEFERRED_TYPE = AcademyCraft.academy("precision_deferred_feedback_function");

    private static final Identifier OWNED_TYPE = AcademyCraft.academy("precision_owned_structure_move_function");

    private static final Identifier RECHARGE_TYPE = AcademyCraft.academy("precision_low_battery_recharge_function");

    private static final Identifier TELEPORT_DESTINATION_TYPE = AcademyCraft.academy("precision_teleport_destination_function");

    private static final Identifier TEMPLATE_SPIN_TYPE = AcademyCraft.academy("precision_template_spin_function");

    private enum Suite { ADVANCED, DEFERRED, OWNED_STRUCTURE, RECHARGE, TELEPORT_DESTINATION, TEMPLATE_SPIN }

    @SubscribeEvent private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
        event.register(Registries.TEST_INSTANCE_TYPE, DEFERRED_TYPE, () -> DeferredInstance.CODEC);
        event.register(Registries.TEST_INSTANCE_TYPE, OWNED_TYPE, () -> OwnedMovementInstance.CODEC);
        event.register(Registries.TEST_INSTANCE_TYPE, RECHARGE_TYPE, () -> RechargeInstance.CODEC);
        event.register(Registries.TEST_INSTANCE_TYPE, TELEPORT_DESTINATION_TYPE, () -> TeleportDestinationInstance.CODEC);
        event.register(Registries.TEST_INSTANCE_TYPE, TEMPLATE_SPIN_TYPE, () -> TemplateSpinInstance.CODEC);
    }
    @SubscribeEvent private static void registerTests(RegisterGameTestsEvent event) {
        if (!Boolean.getBoolean("academy.precisionAdvancedTasks")) return;
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        var data = new TestData<>(environment, Identifier.withDefaultNamespace("empty"), 600, 0, true,
                Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("precision_advanced_tasks"), new Instance(data));
        event.registerTest(AcademyCraft.academy("precision_deferred_feedback"), new DeferredInstance(data));
        event.registerTest(AcademyCraft.academy("precision_owned_structure_move"), new OwnedMovementInstance(data));
        event.registerTest(AcademyCraft.academy("precision_low_battery_recharge"), new RechargeInstance(data));
        event.registerTest(AcademyCraft.academy("precision_teleport_destination"), new TeleportDestinationInstance(data));
        event.registerTest(AcademyCraft.academy("precision_template_spin"), new TemplateSpinInstance(data));
    }

    private static final class Scenario {
        final GameTestHelper helper;
        final ServerLevel level;
        final Vec3 center;
        final List<ChunkPos> tickets = new ArrayList<>();
        final Set<StructureRef> fixtureStructures = new HashSet<>();
        final Map<BlockPos, BlockState> restored = new LinkedHashMap<>();
        final List<String> checks = new ArrayList<>();
        final List<Map<String, Object>> cases = new ArrayList<>();
        final Map<Identifier, Set<Identifier>> observedFlow = new HashMap<>();
        final Map<UUID, AbilityProgram> programs = new HashMap<>();
        CapturedProgramPlayer peer;
        Mob mentalSubject;
        HighSpeedJetNozzle fixtureNozzle;
        Object lastExecution;
        ProgramActionRejection.Reason lastRejection;
        ProgramInvocationContext lastInvocation;
        boolean finished;
        int readyTicks;
        Suite suite;

        Scenario(GameTestHelper helper) {
            this.helper = helper; level = helper.getLevel();
            center = new Vec3(128.5, level.getMaxY() - 48.5, 128.5);
        }
        void start(Suite suite) { guarded(() -> {
            this.suite = suite;
            check(level.getServer().getPlayerList().getPlayers().isEmpty(), "fixture requires its isolated server");
            var storage = level.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
            for (int x = 7; x <= 9; x++) for (int z = 7; z <= 9; z++) {
                var chunk = new ChunkPos(x, z); tickets.add(chunk);
                storage.addTicket(chunk.pack(), new Ticket(NativeStructureTickets.ACTIVE.get(), NativeStructureTickets.TICKET_LEVEL));
                level.getChunk(x, z);
            }
            awaitReady(suite);
        }); }

        void awaitReady(Suite suite) { helper.runAfterDelay(1, () -> guarded(() -> {
            var entities = ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager();
            if (tickets.stream().anyMatch(chunk -> !entities.areEntitiesLoaded(chunk.pack()))) {
                check(++readyTicks < 120, "fixture chunks did not become entity-ticking"); awaitReady(suite); return;
            }
            if (suite == Suite.OWNED_STRUCTURE) {
                ownedStructureMovement();
                return;
            }
            if (suite == Suite.DEFERRED) {
                deferredArithmeticFeedback();
                return;
            }
            if (suite == Suite.RECHARGE) {
                lowBatteryRecharge();
                return;
            }
            if (suite == Suite.TELEPORT_DESTINATION) {
                teleportDestinationFeedback();
                return;
            }
            if (suite == Suite.TEMPLATE_SPIN) {
                rotateLookedAtStructure(0);
                return;
            }
            verifyLiveTemplates();
            negativeCases(); positiveCases(); mentalNoOpPreservesControl(); sampleAcrossWait();
        })); }

        void rotateLookedAtStructure(int caseIndex) {
            var kind = switch (caseIndex) {
                case 0 -> ProgramTaskTemplates.Kind.ACCELERATOR_ROTATE_STRUCTURE;
                case 1, 2 -> ProgramTaskTemplates.Kind.ELECTROMASTER_ROTATE_STRUCTURE;
                case 3, 4 -> ProgramTaskTemplates.Kind.AEROMANIP_ROTATE_STRUCTURE;
                default -> throw new IllegalArgumentException("Unexpected spin fixture: " + caseIndex);
            };
            open(kind, "template-spin-" + caseIndex);
            var player = peer.player();
            if (caseIndex >= 3) {
                var system = AbilitySystemServer.getSystem(player);
                var air = system.getAeromanipResourceManager();
                air.onPlayerLogin(player);
                system.setPlayerCurrMP(player.getUUID(), air.getCapacity(player));
            }
            var front = sightBlock(4);
            var cells = List.of(front, front.east(), front.east().south());
            for (var cell : cells) {
                set(cell.below(), Blocks.STONE.defaultBlockState());
                set(cell, (caseIndex == 1 ? Blocks.OBSIDIAN : Blocks.IRON_BLOCK).defaultBlockState());
            }
            var skill = switch (kind) {
                case ACCELERATOR_ROTATE_STRUCTURE -> org.academy.internal.common.ability.Skills.KINETIC_THROW.get();
                case ELECTROMASTER_ROTATE_STRUCTURE -> org.academy.internal.common.ability.Skills.MAGNET_MANIPULATION.get();
                case AEROMANIP_ROTATE_STRUCTURE -> org.academy.internal.common.ability.Skills.HIGH_SPEED_JET.get();
                default -> throw new IllegalArgumentException("Not a spin template: " + kind);
            };
            var request = new StructureCaptureRequest(cells, cells.size(), cells.size(), StructureCaptureRequest.ALLOW, true)
                    .withSkillCreation(player.getUUID(), skill.getKey());
            var result = StructureTransactions.capture(level, request);
            check(result.succeeded() || result.pending(), "spin target capture failed: " + result);
            awaitSpinTarget(caseIndex, kind, result.transactionId(), cells, 0);
        }

        void awaitSpinTarget(int caseIndex, ProgramTaskTemplates.Kind kind, UUID capture, List<BlockPos> cells, int elapsed) {
            helper.runAfterDelay(1, () -> guarded(() -> {
                var result = StructureTransactions.poll(level.getServer(), capture).orElseThrow();
                check(result.pending() || result.succeeded(), "spin target capture failed: " + result);
                var target = result.structure().orElse(null);
                if (target != null) fixtureStructures.add(target);
                if (target == null || StructureDynamics.motion(level, target).isEmpty()) {
                    check(elapsed < 100, "spin target did not become physical");
                    awaitSpinTarget(caseIndex, kind, capture, cells, elapsed + 1);
                    return;
                }
                var player = peer.player();
                var program = recipe(kind);
                int slot = 1;
                var book = ProgramBook.empty(10).replaceSlot(slot, program);
                AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID()).setAbilityProgramBook(
                        program.category().toString(), AbilityProgramManager.encodeStoredBook(book));
                var initial = StructureDynamics.motion(level, target).orElseThrow();
                if (caseIndex == 4) {
                    var local = BlockPos.containing(initial.localCenterOfMass());
                    check(org.academy.internal.common.ability.aeromanip.movement.HighSpeedJetStructureService
                            .resolvesSupportCell(level, target, local), "spin nozzle needs a live support cell");
                    fixtureNozzle = new HighSpeedJetNozzle(
                            org.academy.internal.common.world.entity.EntityTypes.HIGH_SPEED_JET_NOZZLE.get(), level);
                    fixtureNozzle.attachToStructure(player.getUUID(), target, local, Direction.DOWN);
                    check(level.addFreshEntity(fixtureNozzle), "could not mount spin nozzle");
                }
                var beforeAxis = initial.pose().localToWorldDirection(new Vec3(1, 0, 0));
                var fixedCenter = initial.pose().localToWorldPoint(initial.localCenterOfMass());
                float cpBefore = cp();
                var request = new AbilityProgramManager.ExecutePacket(program.category(), slot, 1);
                request.setPacketListener(player.connection);
                AbilityProgramManager.Server.execute(request);
                var initialFeedback = drainArithmeticResults();
                if (caseIndex == 1 || caseIndex == 3) {
                    var reason = caseIndex == 1 ? "no_magnetic_participation" : "support_unresolved";
                    int action = program.graph().nodes().stream()
                            .filter(node -> node.type().getPath().endsWith("_center_motion"))
                            .findFirst().orElseThrow().id();
                    check(initialFeedback.size() == 1 && initialFeedback.getFirst().nodeId() == action
                                    && initialFeedback.getFirst().slot() == slot
                                    && initialFeedback.getFirst().revision() == book.revision()
                                    && initialFeedback.getFirst().vmDiagnostic() == (caseIndex == 1
                                    ? ProgramVmDiagnostic.NO_MAGNETIC_PARTICIPATION : ProgramVmDiagnostic.SUPPORT_UNRESOLVED)
                                    && initialFeedback.getFirst().detail().contains(reason)
                                    && cp() == cpBefore && ServerStructureGroupControl.members(player).isEmpty(),
                            "ineligible spin must report " + reason + " without charging or leasing: "
                                    + describeMovementFeedback(initialFeedback));
                    helper.runAfterDelay(3, () -> guarded(() -> {
                        var afterAxis = StructureDynamics.motion(level, target).orElseThrow().pose()
                                .localToWorldDirection(new Vec3(1, 0, 0));
                        check(drainArithmeticResults().isEmpty() && afterAxis.distanceTo(beforeAxis) < .05,
                                "rejected spin emitted another result or rotated the body");
                        cases.add(Map.of("name", program.category().getPath() + "_spin_rejected", "passed", true,
                                "backend", target.backend().toString(), "node", action, "reason", reason));
                        nextSpinCase(caseIndex);
                    }));
                    return;
                }
                check(initialFeedback.size() == 1
                                && initialFeedback.getFirst().type() == AbilityProgramManager.FeedbackType.DEFERRED,
                        "template spin did not enter deferred control: " + describeMovementFeedback(initialFeedback));
                check(cp() < cpBefore, "template spin did not consume CP");
                for (var cell : cells) set(cell.below(), Blocks.AIR.defaultBlockState());
                awaitSpinSettlement(caseIndex, program, target, beforeAxis, fixedCenter, slot, book.revision(), 0);
            }));
        }

        void awaitSpinSettlement(int caseIndex, AbilityProgram program, StructureRef target, Vec3 beforeAxis, Vec3 fixedCenter,
                                 int slot, long revision, int elapsed) {
            var player = peer.player();
            var members = ServerStructureGroupControl.members(player);
            var packets = drainArithmeticResults();
            if (packets.isEmpty()) {
                check(elapsed < 80 && members.size() == 1 && members.getFirst().target().reference().equals(target),
                        "spin lost its selected target or did not settle");
                var state = StructureDynamics.motion(level, target).orElseThrow();
                var center = state.pose().localToWorldPoint(state.localCenterOfMass());
                // Keep the fixture clear of terrain with force through the existing lease; no angular assistance.
                var force = fixedCenter.subtract(center).scale(16).subtract(state.linearVelocity().scale(8))
                        .add(0, 9.81, 0).scale(state.mass());
                check(StructureDirectControl.submit(level, target, player, members.getFirst().controlId(),
                                new StructurePhysicsControl.Force(state.localCenterOfMass(), force)),
                        "spin fixture gravity compensation failed");
                helper.runAfterDelay(1, () -> guarded(() ->
                        awaitSpinSettlement(caseIndex, program, target, beforeAxis, fixedCenter, slot, revision, elapsed + 1)));
                return;
            }
            var last = packets.getFirst();
            check(packets.size() == 1 && last.type() == AbilityProgramManager.FeedbackType.TRACE
                            && last.code() == AbilityProgramManager.ResultCode.OK && last.slot() == slot
                            && last.revision() == revision && members.isEmpty(),
                    "template spin did not settle once and release its lease: " + describeMovementFeedback(packets));
            var state = StructureDynamics.motion(level, target).orElseThrow();
            var afterAxis = state.pose().localToWorldDirection(new Vec3(1, 0, 0));
            double angle = Math.atan2(beforeAxis.cross(afterAxis).y, beforeAxis.dot(afterAxis));
            check(elapsed >= 19 && angle > .45 && angle < 2.65 && Math.abs(afterAxis.y) < .2,
                    "expected measured positive world-Y spin after 20 ticks, got radians=" + angle + ", ticks=" + elapsed);
            observeFlow(program, last.trace());
            cases.add(Map.of("name", program.category().getPath() + "_looked_at_structure_spin", "passed", true,
                    "backend", target.backend().toString(), "structure", target.id().toString(),
                    "rotation_radians", angle, "elapsed_ticks", elapsed, "flow_trace", last.trace()));
            helper.runAfterDelay(3, () -> guarded(() -> {
                check(drainArithmeticResults().isEmpty(), "spin emitted a duplicate terminal result");
                check(fixtureNozzle == null || fixtureNozzle.activeTicks() == 0, "completed spin left the nozzle active");
                checks.add("Unmodified current " + program.category().getPath()
                        + " spin recipe rotated the aimed body about world Y, then settled once and released");
                nextSpinCase(caseIndex);
            }));
        }

        void nextSpinCase(int caseIndex) {
            if (caseIndex == 4) {
                finish();
                return;
            }
            closePeer();
            if (fixtureNozzle != null) { fixtureNozzle.discard(); fixtureNozzle = null; }
            for (var reference : fixtureStructures) StructureTransactions.discard(level.getServer(), reference);
            fixtureStructures.clear();
            clearBlocks();
            helper.runAfterDelay(4, () -> guarded(() -> rotateLookedAtStructure(caseIndex + 1)));
        }

        void teleportDestinationFeedback() {
            collectionRollback();
            teleportDestinationCase(false);
            teleportDestinationCase(true);
            teleportHotbarFeedback();
        }

        void collectionRollback() {
            open(ProgramTaskTemplates.Kind.TELEPORT_CHECKED_FORWARD, "collection-rollback");
            var player = peer.player();
            var inventory = player.getInventory();
            var pos = player.blockPosition().east(2);
            var previous = level.getBlockState(pos);
            try {
                level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
                var chest = (ChestBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
                chest.setItem(0, new ItemStack(Items.DIAMOND, 17));
                chest.setChanged();
                var action = new ServerTeleportProgramRuntime(player).teleportBlockOrItem(
                        new ProgramBlockPosition(level.dimension().identifier(), pos.getX(), pos.getY(), pos.getZ()),
                        0, TeleportProgramNodeCatalog.BlockItemTeleportMode.COLLECT);
                for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                    inventory.setItem(slot, new ItemStack(Items.STONE, 64));
                }
                try {
                    action.apply();
                    throw new AssertionError("Full inventory accepted collection");
                } catch (ProgramActionFailure failure) {
                    if (failure.diagnostic() != ProgramVmDiagnostic.INVENTORY_FULL) throw failure;
                }
                check(level.getBlockEntity(pos) instanceof ChestBlockEntity restored
                        && restored.getItem(0).getCount() == 17, "Failed collection lost chest contents");
                inventory.clearContent();
                var undo = action.apply();
                check(level.getBlockState(pos).isAir() && inventory.countItem(Items.DIAMOND) == 17
                        && inventory.countItem(Items.CHEST) == 1, "Collection lost or duplicated items");
                inventory.setItem(8, new ItemStack(Items.EMERALD));
                try {
                    undo.close();
                    throw new AssertionError("Rollback overwrote a later inventory change");
                } catch (IllegalStateException expected) {
                    check(inventory.getItem(8).is(Items.EMERALD) && level.getBlockState(pos).isAir(),
                            "Rejected rollback changed the inventory or world");
                }
                inventory.setItem(8, ItemStack.EMPTY);
                undo.close();
                undo.close();
                check(inventory.isEmpty() && level.getBlockEntity(pos) instanceof ChestBlockEntity restored
                        && restored.getItem(0).getCount() == 17, "Rollback did not restore the original chest");
            } catch (Exception failure) {
                throw new AssertionError("Collection rollback failed", failure);
            } finally {
                if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) chest.clearContent();
                level.setBlockAndUpdate(pos, previous);
                closePeer();
            }
        }

        void teleportHotbarFeedback() {
            var kind = ProgramTaskTemplates.Kind.TELEPORT_CHECKED_FORWARD;
            open(kind, "teleport-hotbar");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var action = AcademyCraft.academy("program/teleport/action/block_item_teleport");
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var pos = BlockPos.containing(center.add(0, 0, 4));
            var point = Vec3.atCenterOf(pos);
            set(pos, Blocks.AIR.defaultBlockState());
            var inventory = player.getInventory();
            inventory.setSelectedSlot(0);
            inventory.setItem(0, net.minecraft.world.item.ItemStack.EMPTY);
            inventory.setItem(2, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 2));
            inventory.setItem(3, net.minecraft.world.item.ItemStack.EMPTY);
            var book = ProgramBook.empty(10);
            Integer[] wiring = {10, 4, null, 0, 3};
            for (int slot = 0; slot < wiring.length; slot++) {
                var configuration = new JsonObject();
                configuration.addProperty("mode", "place");
                var nodes = new ArrayList<>(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        vectorNode(1, point.x, point.y, point.z),
                        new ProgramGraph.Node(3, action, 1, configuration)));
                var edges = new ArrayList<>(List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                        waitArithmeticEdge(1, "vector", 3, "position")));
                var wiredSlot = wiring[slot];
                if (wiredSlot != null) {
                    nodes.add(waitArithmeticInteger(2, wiredSlot));
                    edges.add(waitArithmeticEdge(2, "value", 3, "slot"));
                }
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                        "Block placement hotbar", category, new ProgramGraph(nodes, edges), ProgramEditorLayout.EMPTY);
                var compiled = definition.compile(program, ProgramTaskTemplates.requiredCapabilities(definition, kind));
                check(compiled.valid(), "block placement fixture did not compile: " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            long revision = book.revision();
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float before = cp();
            var expected = List.of(ProgramVmDiagnostic.TELEPORT_HOTBAR_SLOT_OUT_OF_RANGE,
                    ProgramVmDiagnostic.TELEPORT_HOTBAR_SLOT_EMPTY,
                    ProgramVmDiagnostic.TELEPORT_HOTBAR_SELECTED_EMPTY, ProgramVmDiagnostic.TELEPORT_HOTBAR_SELECTED_EMPTY);
            for (int slot = 0; slot < expected.size(); slot++) {
                var packet = castForResult(player, category, slot, slot + 1, revision);
                check(packet.type() == AbilityProgramManager.FeedbackType.ERROR
                                && packet.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                && packet.nodeId() == 3 && "slot".equals(packet.port()) && packet.vmDiagnostic() == expected.get(slot),
                        "hotbar failure did not identify node #3, port and cause: " + describeMovementFeedback(List.of(packet)));
                check(level.getBlockState(pos).isAir() && inventory.getItem(2).getCount() == 2
                                && inventory.getItem(0).isEmpty() && inventory.getItem(3).isEmpty() && cp() == before,
                        "rejected hotbar input changed world, inventory or CP");
            }
            check(castForResult(player, category, 4, 5, revision).code() == AbilityProgramManager.ResultCode.OK
                            && level.getBlockState(pos).is(Blocks.COBBLESTONE) && inventory.getItem(2).getCount() == 1
                            && inventory.getItem(0).isEmpty() && cp() < before,
                    "explicit slot did not place and consume exactly one cobblestone");
            inventory.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPRUCE_PLANKS, 2));
            for (int slot = 2; slot <= 3; slot++) {
                set(pos, Blocks.AIR.defaultBlockState());
                check(castForResult(player, category, slot, slot + 4, revision).code() == AbilityProgramManager.ResultCode.OK
                                && level.getBlockState(pos).is(Blocks.SPRUCE_PLANKS)
                                && inventory.getItem(0).getCount() == 3 - slot && inventory.getItem(2).getCount() == 1,
                        "omitted or zero selector did not place and consume exactly one from the current slot");
            }
            helper.runAfterDelay(4, () -> guarded(() -> {
                check(drainArithmeticResults().isEmpty(), "hotbar action produced a duplicate result");
                checks.add("Block and Item Teleport place: 10, explicit empty, omitted with empty selection, and zero with empty selection each reported once at #3/slot without CP, inventory, or block changes; explicit 3 placed one cobblestone, omitted and zero each placed one currently selected spruce plank");
                closePeer();
                teleportCollectFeedback();
            }));
        }

        void teleportCollectFeedback() {
            var kind = ProgramTaskTemplates.Kind.TELEPORT_CHECKED_FORWARD;
            open(kind, "teleport-collect");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var action = AcademyCraft.academy("program/teleport/action/block_item_teleport");
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var pos = BlockPos.containing(center.add(0, 2, 4));
            var point = Vec3.atCenterOf(pos);
            set(pos, Blocks.AIR.defaultBlockState());
            var inventory = player.getInventory();
            var dirt = net.minecraft.world.item.Items.DIRT;
            var cobble = net.minecraft.world.item.Items.COBBLESTONE;
            for (int slot = 0; slot < inventory.getNonEquipmentItems().size(); slot++) {
                inventory.setItem(slot, new net.minecraft.world.item.ItemStack(dirt, 64));
            }
            inventory.setSelectedSlot(0);
            inventory.setItem(0, new net.minecraft.world.item.ItemStack(cobble, 63));
            var drop = new net.minecraft.world.entity.item.ItemEntity(level, point.x, point.y, point.z,
                    new net.minecraft.world.item.ItemStack(cobble, 2));
            drop.setNoGravity(true);
            drop.setDeltaMovement(Vec3.ZERO);
            check(level.addFreshEntity(drop), "could not create exact two-item collect fixture");
            var configuration = new JsonObject();
            configuration.addProperty("mode", "collect");
            var graph = new ProgramGraph(List.of(
                    new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                    vectorNode(1, point.x, point.y, point.z),
                    new ProgramGraph.Node(3, action, 1, configuration)),
                    List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                            waitArithmeticEdge(1, "vector", 3, "position")));
            var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                    "Collect fallback", category, graph, ProgramEditorLayout.EMPTY);
            var capabilities = ProgramTaskTemplates.requiredCapabilities(definition, kind);
            var compiled = definition.compile(program, capabilities);
            check(compiled.valid(), "collect fixture did not compile: " + compiled.diagnostics());
            var book = ProgramBook.empty(10).replaceSlot(0, program);
            var revision = book.revision();
            var system = AbilitySystemServer.getSystem(player);
            var data = system.getPlayerData(player.getUUID());
            data.setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float before = cp();
            int occupations = data.getCpOccupations().size();
            try {
                var packet = castForResult(player, category, 0, 1, revision);
                check(cp() == before && data.getCpOccupations().size() == occupations,
                        "rejected collect spent CP " + before + " -> " + cp() + "; occupations " + occupations
                                + " -> " + data.getCpOccupations().size() + "; " + describeMovementFeedback(List.of(packet)));
                check(packet.type() == AbilityProgramManager.FeedbackType.ERROR
                                && packet.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                && packet.nodeId() == 3 && packet.port().isEmpty()
                                && packet.vmDiagnostic() == ProgramVmDiagnostic.INVENTORY_FULL,
                        "inventory rejection was not attributed to the collect node: " + describeMovementFeedback(List.of(packet)));
                check(inventory.getItem(0).getCount() == 63 && drop.isAlive()
                                && drop.getItem().getCount() == 2 && level.getBlockState(pos).isAir(),
                        "collect with space for one inserted partially, lost the drop or changed the target");
                inventory.setItem(0, new net.minecraft.world.item.ItemStack(cobble, 62));

                system.setPlayerAvailableCP(player.getUUID(), 1);
                var noCp = castForResult(player, category, 0, 2, revision);
                check(noCp.type() == AbilityProgramManager.FeedbackType.ERROR && noCp.nodeId() == 3
                                && noCp.vmDiagnostic() == ProgramVmDiagnostic.INSUFFICIENT_CP
                                && cp() == 1 && data.getCpOccupations().size() == occupations
                                && inventory.getItem(0).getCount() == 62 && drop.isAlive() && drop.getItem().getCount() == 2,
                        "CP rejection consumed resources or did not locate the collect node: " + describeMovementFeedback(List.of(noCp)));
                system.setPlayerAvailableCP(player.getUUID(), before);
                var accepted = castForResult(player, category, 0, 3, revision);
                check(accepted.code() == AbilityProgramManager.ResultCode.OK && inventory.getItem(0).getCount() == 64
                                && !drop.isAlive() && cp() < before && data.getCpOccupations().size() == occupations + 1,
                        "collect with space for two did not insert exactly two and charge once");

                set(pos, Blocks.DIRT.defaultBlockState());
                float beforeDirt = cp();
                int beforeDirtOccupations = data.getCpOccupations().size();
                var blockedDirt = castForResult(player, category, 0, 4, revision);
                check(blockedDirt.type() == AbilityProgramManager.FeedbackType.ERROR && blockedDirt.nodeId() == 3
                                && blockedDirt.vmDiagnostic() == ProgramVmDiagnostic.INVENTORY_FULL
                                && level.getBlockState(pos).is(Blocks.DIRT) && inventory.getItem(1).getCount() == 64
                                && cp() == beforeDirt && data.getCpOccupations().size() == beforeDirtOccupations,
                        "failed block collect did not restore the removed dirt or preserve CP");
                inventory.setItem(1, new net.minecraft.world.item.ItemStack(dirt, 63));
                check(castForResult(player, category, 0, 5, revision).code() == AbilityProgramManager.ResultCode.OK
                                && level.getBlockState(pos).isAir() && inventory.getItem(1).getCount() == 64
                                && cp() < beforeDirt && data.getCpOccupations().size() == beforeDirtOccupations + 1,
                        "successful block collect did not remove and transfer one dirt with its own cost");
            } finally {
                if (drop.isAlive()) drop.discard();
            }
            helper.runAfterDelay(4, () -> guarded(() -> {
                check(drainArithmeticResults().isEmpty(), "collect result was emitted again");
                checks.add("Block and Item Teleport collect: two-item drop with one inventory space reports once at #3, no partial merge, drop loss, CP or occupation; two spaces with 1 CP still preserves both items; two spaces with CP merges both exactly once and pays one occupation");
                checks.add("Collect block branch: full inventory restores the dirt block and preserves CP; one free space transfers precisely one dirt and pays one occupation");
                finish();
            }));
        }

        void teleportDestinationCase(boolean fullyBlocked) {
            var kind = ProgramTaskTemplates.Kind.TELEPORT_CHECKED_FORWARD;
            open(kind, fullyBlocked ? "teleport-blocked-neighborhood" : "teleport-fallback");
            var template = recipe(kind);
            var graph = template.graph();
            int branch = graph.nodes().stream().filter(node -> node.type().equals(CommonProgramNodeIds.BRANCH))
                    .findFirst().orElseThrow().id();
            int safety = graph.nodes().stream().filter(node -> node.type().getPath().endsWith("/space_safety"))
                    .findFirst().orElseThrow().id();
            int action = graph.nodes().stream().filter(node -> node.type().getPath().endsWith("/self_teleport"))
                    .findFirst().orElseThrow().id();
            var incoming = graph.edges().stream().filter(edge -> edge.to().nodeId() == branch
                    && edge.to().port().equals("flow")).findFirst().orElseThrow();
            int stopped = graph.edges().stream().filter(edge -> edge.from().nodeId() == branch
                    && edge.from().port().equals("false")).findFirst().orElseThrow().to().nodeId();
            var removed = Set.of(branch, safety, stopped);
            var nodes = graph.nodes().stream().filter(node -> !removed.contains(node.id())).toList();
            var edges = new ArrayList<>(graph.edges().stream().filter(edge -> !removed.contains(edge.from().nodeId())
                    && !removed.contains(edge.to().nodeId())).toList());
            edges.add(new ProgramGraph.Edge(incoming.from(), new ProgramGraph.Endpoint(action, "flow")));
            var program = new AbilityProgram(template.schemaVersion(), template.id(), template.name(), template.category(),
                    new ProgramGraph(nodes, edges), ProgramEditorLayout.EMPTY);
            var player = peer.player();
            var desired = player.position().add(0, 0, 3);
            var target = BlockPos.containing(desired);
            if (fullyBlocked) {
                // Enclose every candidate and its body space, not just the input coordinate.
                for (int x = -2; x <= 2; x++) for (int y = -2; y <= 3; y++) for (int z = -2; z <= 2; z++) {
                    set(target.offset(x, y, z), Blocks.STONE.defaultBlockState());
                }
            } else {
                set(target, Blocks.STONE.defaultBlockState());
                set(target.above(), Blocks.STONE.defaultBlockState());
            }
            var initial = player.position();
            float before = cp();
            int slot = 2;
            var book = ProgramBook.empty(10).replaceSlot(slot, program);
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID()).setAbilityProgramBook(
                    program.category().toString(), AbilityProgramManager.encodeStoredBook(book));
            var request = new AbilityProgramManager.ExecutePacket(program.category(), slot, 1);
            request.setPacketListener(player.connection);
            AbilityProgramManager.Server.execute(request);
            var results = drainArithmeticResults();
            check(results.size() == 1, "expected one teleport cast result: " + describeMovementFeedback(results));
            var feedback = results.getFirst();
            check(feedback.category().equals(program.category().toString()) && feedback.slot() == slot
                            && feedback.revision() == book.revision(),
                    "teleport result lost saved category, slot or revision");
            if (fullyBlocked) {
                check(feedback.type() == AbilityProgramManager.FeedbackType.ERROR
                                && feedback.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                && feedback.vmDiagnostic() == ProgramVmDiagnostic.DESTINATION_UNSAFE
                                && feedback.nodeId() == action,
                        "expected unsafe destination at the self-teleport node: " + describeMovementFeedback(results));
                check(player.position().distanceToSqr(initial) < 1E-8 && cp() == before,
                        "rejected teleport moved the caster or consumed CP");
            } else {
                check(feedback.type() == AbilityProgramManager.FeedbackType.COMPLETED
                                && feedback.code() == AbilityProgramManager.ResultCode.OK
                                && feedback.trace().stream().anyMatch(step -> step.nodeId() == action),
                        "safe neighboring fallback did not complete: " + describeMovementFeedback(results));
                check(player.position().distanceToSqr(desired.add(1, 0, 0)) < 1E-8 && cp() < before,
                        "expected east fallback landing and normal CP cost, got " + player.position());
            }
            observeFlow(program, feedback.trace());
            cases.add(Map.of("name", fullyBlocked ? "teleport_unsafe_destination" : "teleport_safe_fallback",
                    "passed", true, "action_node", action, "destination", player.position().toString(),
                    "diagnostic", feedback.vmDiagnostic().name(), "cp_before", before, "cp_after", cp(),
                    "flow_trace", feedback.trace()));
            checks.add(fullyBlocked ? "Fully blocked neighborhood produced exactly one unsafe-destination result without movement or CP cost"
                    : "Exact destination obstructed; the real cast moved east to the first safe fallback and charged CP");
            closePeer();
            clearBlocks();
        }

        void lowBatteryRecharge() {
            var kind = ProgramTaskTemplates.Kind.ELECTROMASTER_RECHARGE_LOW_BATTERY;
            open(kind, "recharge-half");
            var target = sightBlock(4);
            set(target, org.academy.internal.common.world.level.block.Blocks.WIRELESS_NODE.get().defaultBlockState());
            check(level.getBlockEntity(target) instanceof WirelessNodeBlockEntity,
                    "wireless storage fixture is missing");
            var storage = (WirelessNodeBlockEntity) Objects.requireNonNull(level.getBlockEntity(target));
            int capacity = storage.getMaxEnergyStorage();
            rechargeAt(kind, storage, capacity / 2, false);
            open(kind, "recharge-quarter");
            rechargeAt(kind, storage, capacity / 4, true);
            int settled = storage.getEnergyStored();
            helper.runAfterDelay(12, () -> guarded(() -> {
                check(storage.getEnergyStored() == settled,
                        "factor recharge should transfer once, not repeat on subsequent ticks");
                checks.add("Wireless storage gained exactly 1000 FE at 25%; exactly 50% skipped action and CP");
                finish();
            }));
        }

        void rechargeAt(ProgramTaskTemplates.Kind kind, WirelessNodeBlockEntity storage, int initial, boolean expected) {
            storage.setEnergyStored(initial);
            var player = peer.player();
            var program = recipe(kind);
            int slot = 1;
            var book = ProgramBook.empty(10).replaceSlot(slot, program);
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID())
                    .setAbilityProgramBook(program.category().toString(), AbilityProgramManager.encodeStoredBook(book));
            float cpBefore = cp();
            var request = new AbilityProgramManager.ExecutePacket(program.category(), slot, 1);
            request.setPacketListener(player.connection);
            AbilityProgramManager.Server.execute(request);
            var feedback = drainArithmeticResults();
            check(feedback.size() == 1 && feedback.getFirst().type() == AbilityProgramManager.FeedbackType.COMPLETED
                            && feedback.getFirst().code() == AbilityProgramManager.ResultCode.OK
                            && feedback.getFirst().slot() == slot && feedback.getFirst().revision() == book.revision(),
                    "unexpected low-battery feedback: " + describeMovementFeedback(feedback));
            var trace = feedback.getFirst().trace();
            var action = program.graph().nodes().stream()
                    .filter(node -> node.type().equals(AcademyCraft.academy("program/core/action/factor_current_recharge")))
                    .findFirst().orElseThrow();
            check(trace.stream().anyMatch(step -> step.flowOutput().equals(Boolean.toString(expected)))
                            && trace.stream().anyMatch(step -> step.nodeId() == action.id()) == expected,
                    "unexpected low-battery branch or action reachability: " + trace);
            int actual = storage.getEnergyStored();
            check(actual - initial == (expected ? 1000 : 0),
                    "unexpected transfer from " + initial + " to " + actual);
            float cpAfter = cp();
            check(expected ? cpAfter < cpBefore : cpAfter == cpBefore, "unexpected recharge CP cost");
            observeFlow(program, trace);
            cases.add(Map.of("name", expected ? "recharge_below_threshold" : "recharge_at_threshold",
                    "passed", true, "energy_before", initial, "energy_after", actual,
                    "capacity", storage.getMaxEnergyStorage(), "cp_before", cpBefore, "cp_after", cpAfter,
                    "flow_trace", trace));
            closePeer();
        }

        void verifyLiveTemplates() {
            var failures = new ArrayList<String>();
            for (var kind : ProgramTaskTemplates.Kind.values()) {
                try {
                    recipe(kind);
                } catch (RuntimeException error) {
                    failures.add(kind.name() + ": " + error.getMessage());
                }
            }
            check(failures.isEmpty(), "Live template preflight (" + failures.size()
                    + " failures): " + String.join(" | ", failures));
            checks.add(ProgramTaskTemplates.Kind.values().length + " templates compiled against live definitions");
        }

        void negativeCases() {
            for (var kind : ProgramTaskTemplates.Kind.values()) if (kind.advanced()) {
                if (kind == ProgramTaskTemplates.Kind.AEROMANIP_VORTEX_COMPRESSION
                        || kind == ProgramTaskTemplates.Kind.DARKMATTER_CUT_INTERFERENCE) continue;
                open(kind, "negative-" + kind.name());
                var player = peer.player();
                BlockPos target = sightBlock(4);
                if (kind == ProgramTaskTemplates.Kind.ELECTROMASTER_RECHARGE_LOW_BATTERY) set(target, Blocks.STONE.defaultBlockState());
                if (kind == ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK) set(target, Blocks.DIRT.defaultBlockState());
                if (kind == ProgramTaskTemplates.Kind.MELTDOWNER_LOCKED_MINING) set(sightBlock(20), Blocks.STONE.defaultBlockState());
                if (kind == ProgramTaskTemplates.Kind.TELEPORT_CHECKED_FORWARD) {
                    set(BlockPos.containing(center.add(0, 0, 3)), Blocks.STONE.defaultBlockState());
                    set(BlockPos.containing(center.add(0, 1, 3)), Blocks.STONE.defaultBlockState());
                }
                var before = player.position(); float cp = cp();
                var program = recipe(kind);
                var invocation = invocation(program);
                boolean successful = execute(program, invocation);
                check(successful, kind + " negative path must complete normally");
                assertBranch(invocation, "false");
                if (kind == ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK) {
                    check(level.getBlockState(target).is(Blocks.DIRT), "filtered target was destroyed");
                    int action = disassemblyNode(program);
                    check(invocation.runTrace().steps().stream().noneMatch(step -> step.nodeId() == action),
                            "nonmatching material must bypass disassembly");
                }
                check(player.position().distanceToSqr(before) < 1E-10, "negative path moved the player: " + kind);
                check(cp() == cp, "negative path charged CP: " + kind);
                record(kind.name().toLowerCase(Locale.ROOT) + "_negative", invocation, true);
                checks.add(kind + ": non-matching targets caused no world effect or CP cost");
                closePeer(); clearBlocks();
            }
        }

        void positiveCases() {
            var teleport = ProgramTaskTemplates.Kind.TELEPORT_CHECKED_FORWARD;
            open(teleport, "teleport-positive");
            var program = recipe(teleport); var invocation = invocation(program); float before = cp();
            check(execute(program, invocation), "checked forward teleport must be accepted in clear space");
            assertBranch(invocation, "true");
            check(peer.player().position().distanceToSqr(center.add(0, 0, 3)) < 1E-8, "clear checked teleport did not reach the sampled destination");
            check(cp() < before, "successful teleport must retain actual CP charging");
            record("teleport_positive", invocation, true); checks.add("Clear forward destination teleported through the real transaction and consumed CP");
            closePeer();

            var disassemble = ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK;
            open(disassemble, "disassemble-positive");
            var target = sightBlock(4); set(target, Blocks.STONE.defaultBlockState());
            program = recipe(disassemble); invocation = invocation(program); before = cp();
            check(execute(program, invocation), "matching stone must be disassembled"); assertDisassemblyVisited(program, invocation);
            check(level.getBlockState(target).isAir(), "real disassembly did not destroy its selected stone");
            check(cp() < before, "real disassembly did not charge CP");
            record("darkmatter_positive", invocation, true); checks.add("Matching stone was destroyed by the real Darkmatter action and consumed CP");
            closePeer(); clearBlocks();

            open(disassemble, "disassemble-insufficient-cp"); set(target, Blocks.STONE.defaultBlockState());
            AbilitySystemServer.getSystem(peer.player()).setPlayerAvailableCP(peer.player().getUUID(), 1.0f);
            program = recipe(disassemble); invocation = invocation(program);
            check(!execute(program, invocation), "low CP without overload must reject a matching target"); assertDisassemblyVisited(program, invocation);
            check(level.getBlockState(target).is(Blocks.STONE), "insufficient CP destroyed a block");
            check(cp() == 1.0f, "insufficient CP changed the balance");
            check(lastRejection == ProgramActionRejection.Reason.INSUFFICIENT_CP,
                    "low CP must produce a typed payment rejection: " + lastExecution);
            record("darkmatter_insufficient_cp", invocation, true);
            assertInsufficientCpFeedback(program, target);
            checks.add("Matching target passed the condition but the final skill CP payment reported INSUFFICIENT_CP");
            closePeer(); clearBlocks();
        }


        void assertInsufficientCpFeedback(AbilityProgram program, BlockPos target) {
            int slot = 2;
            int disassembleNode = disassemblyNode(program);
            var player = peer.player();
            var book = ProgramBook.empty(10).replaceSlot(slot, program);
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID()).setAbilityProgramBook(
                    program.category().toString(), AbilityProgramManager.encodeStoredBook(book));

            var request = new AbilityProgramManager.ExecutePacket(program.category(), slot, 1);
            request.setPacketListener(player.connection);
            AbilityProgramManager.Server.execute(request);
            player.connection.getConnection().flushChannel();
            var results = peer.drain().stream().map(CapturedProgramPlayer.Captured::packet)
                    .filter(AbilityProgramManager.ResultPacket.class::isInstance)
                    .map(AbilityProgramManager.ResultPacket.class::cast).toList();
            check(results.size() == 1, "expected one outbound cast result, got " + results.size());
            var feedback = results.getFirst();
            check(feedback.category().equals(program.category().toString())
                            && feedback.slot() == slot && feedback.revision() == book.revision(),
                    "cast feedback lost its category, slot or book revision");
            check(feedback.type() == AbilityProgramManager.FeedbackType.ERROR
                            && feedback.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                            && feedback.vmDiagnostic() == ProgramVmDiagnostic.INSUFFICIENT_CP
                            && feedback.nodeId() == disassembleNode,
                    "cast feedback lost the payment reason or producer node: "
                            + feedback.type() + "/" + feedback.code() + "/" + feedback.vmDiagnostic()
                            + " at #" + feedback.nodeId());
            check(level.getBlockState(target).is(Blocks.STONE) && cp() == 1.0f,
                    "normal cast request must also preserve the block and CP on rejection");
            checks.add("Manual cast sent a decoded outbound CP error for slot " + (slot + 1)
                    + ", disassembly node #" + feedback.nodeId());
        }

        void sampleAcrossWait() {
            var kind = ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK;
            open(kind, "sample-wait");
            var original = sightBlock(4); var next = BlockPos.containing(center.add(-4, peer.player().getEyeHeight(), 0));
            set(original, Blocks.STONE.defaultBlockState()); set(next, Blocks.STONE.defaultBlockState());
            var program = addWaitAfterSample(recipe(kind)); var invocation = invocation(program);
            check(execute(program, invocation), "sampled WAIT graph must schedule");
            var key = new ServerProgramScheduler.SessionKey(peer.player().getUUID(), kind.category(), program.id(), 0);
            check(ServerProgramScheduler.contains(level.getServer(), key), "actual server scheduler did not retain the WAIT graph");
            peer.player().setYRot(90); peer.player().setXRot(0); peer.player().setYHeadRot(90);
            check(new ServerProgramTargetResolver(peer.player(), 32, 128).lookBlockTarget().orElseThrow().x() == next.getX(),
                    "fixture must actually change the live crosshair target");
            helper.runAfterDelay(4, () -> guarded(() -> {
                check(!ServerProgramScheduler.contains(level.getServer(), key), "WAIT graph did not complete on natural server ticks");
                check(level.getBlockState(original).isAir(), "latched target was not used after WAIT");
                check(level.getBlockState(next).is(Blocks.STONE), "WAIT re-queried and destroyed the new crosshair target");
                assertDisassemblyVisited(program, invocation);
                record("sample_wait_crosshair_changed", invocation, true);
                checks.add("Natural WAIT resumed with the original sampled block after the live crosshair moved to another stone");
                closePeer(); clearBlocks(); finish();
            }));
        }

        void ownedStructureMovement() {
            boolean nozzle = Boolean.getBoolean("academy.precisionOwnedNozzleSmoke");
            var kind = nozzle ? ProgramTaskTemplates.Kind.AEROMANIP_GUIDE_WITH_NOZZLES
                    : ProgramTaskTemplates.Kind.ACCELERATOR_GUIDE_OWNED_NEARBY;
            open(kind, nozzle ? "nozzle-structure-movement" : "owned-structure-movement");
            var player = peer.player();
            if (nozzle) {
                var system = AbilitySystemServer.getSystem(player);
                var air = system.getAeromanipResourceManager();
                air.onPlayerLogin(player);
                system.setPlayerCurrMP(player.getUUID(), air.getCapacity(player));
            }
            var ownedPos = BlockPos.containing(center.add(-2, 0, 3));
            var foreignPos = BlockPos.containing(center.add(2, 0, 3));
            for (var pos : List.of(ownedPos, foreignPos)) {
                set(pos.below(), Blocks.STONE.defaultBlockState());
                set(pos, Blocks.IRON_BLOCK.defaultBlockState());
            }
            var skill = (nozzle ? org.academy.internal.common.ability.Skills.HIGH_SPEED_JET.get()
                    : org.academy.internal.common.ability.Skills.KINETIC_THROW.get()).getKey();
            var mine = captureStructure(ownedPos, player.getUUID(), skill);
            var other = captureStructure(foreignPos, UUID.randomUUID(), skill);
            awaitOwnedStructures(kind, mine, other, 0);
        }

        UUID captureStructure(BlockPos pos, UUID owner, Identifier skill) {
            var request = new StructureCaptureRequest(List.of(pos), 1, 1, StructureCaptureRequest.ALLOW, true)
                    .withSkillCreation(owner, skill);
            var result = StructureTransactions.capture(level, request);
            check(result.succeeded() || result.pending(), "structure capture rejected: " + result);
            return result.transactionId();
        }

        void awaitOwnedStructures(ProgramTaskTemplates.Kind kind, UUID mine, UUID other, int elapsed) {
            helper.runAfterDelay(1, () -> guarded(() -> {
                var server = level.getServer();
                var ownResult = StructureTransactions.poll(server, mine).orElseThrow();
                var otherResult = StructureTransactions.poll(server, other).orElseThrow();
                check(ownResult.succeeded() || ownResult.pending(), "owned capture did not complete: " + ownResult);
                check(otherResult.succeeded() || otherResult.pending(), "foreign capture did not complete: " + otherResult);
                if (ownResult.succeeded()) fixtureStructures.add(ownResult.structure().orElseThrow());
                if (otherResult.succeeded()) fixtureStructures.add(otherResult.structure().orElseThrow());
                if (fixtureStructures.size() < 2 || fixtureStructures.stream().anyMatch(ref -> StructureDynamics.motion(level, ref).isEmpty())) {
                    check(elapsed < 100, "physical structures did not become ready");
                    awaitOwnedStructures(kind, mine, other, elapsed + 1);
                    return;
                }
                castOwnedStructureMovement(kind, ownResult.structure().orElseThrow(), otherResult.structure().orElseThrow());
            }));
        }

        void castOwnedStructureMovement(ProgramTaskTemplates.Kind kind, StructureRef mine, StructureRef other) {
            var player = peer.player();
            var program = withMovementReadback(recipe(kind));
            int slot = 1;
            var book = ProgramBook.empty(10).replaceSlot(slot, program);
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID())
                    .setAbilityProgramBook(program.category().toString(), AbilityProgramManager.encodeStoredBook(book));
            ProgramChatHistory.clear(player.getUUID());
            var ownBefore = massCenter(mine);
            var otherBefore = massCenter(other);
            float cpBefore = cp();
            int sequence = 1;
            if (kind == ProgramTaskTemplates.Kind.AEROMANIP_GUIDE_WITH_NOZZLES) {
                var without = new AbilityProgramManager.ExecutePacket(program.category(), slot, sequence++);
                without.setPacketListener(player.connection);
                AbilityProgramManager.Server.execute(without);
                var skipped = drainArithmeticResults();
                check(skipped.size() == 1 && skipped.getFirst().type() == AbilityProgramManager.FeedbackType.COMPLETED
                                && skipped.getFirst().trace().stream().anyMatch(step -> step.flowOutput().equals("false"))
                                && cp() == cpBefore && ProgramChatHistory.read(player.getUUID(), 0) == null,
                        "an owned structure without a nozzle must not move or charge: " + describeMovementFeedback(skipped));
                var local = BlockPos.containing(StructureDynamics.motion(level, mine).orElseThrow().localCenterOfMass());
                fixtureNozzle = new HighSpeedJetNozzle(
                        org.academy.internal.common.world.entity.EntityTypes.HIGH_SPEED_JET_NOZZLE.get(), level);
                fixtureNozzle.attachToStructure(player.getUUID(), mine, local, Direction.DOWN);
                check(level.addFreshEntity(fixtureNozzle), "could not mount the owned test nozzle");
                checks.add("Aeromanip owned structure without a nozzle took the false branch without spending CP");
            }
            var request = new AbilityProgramManager.ExecutePacket(program.category(), slot, sequence);
            request.setPacketListener(player.connection);
            AbilityProgramManager.Server.execute(request);
            var pending = drainArithmeticResults();
            check(pending.size() == 1 && pending.getFirst().type() == AbilityProgramManager.FeedbackType.DEFERRED,
                    "owned group cast did not start: " + describeMovementFeedback(pending));
            awaitOwnedMovement(program, slot, book.revision(), mine, other, ownBefore, otherBefore, cpBefore, 0);
        }

        void awaitOwnedMovement(AbilityProgram program, int slot, long revision, StructureRef mine, StructureRef other,
                                Vec3 ownBefore, Vec3 otherBefore, float cpBefore, int elapsed) {
            helper.runAfterDelay(1, () -> guarded(() -> {
                var terminal = drainArithmeticResults();
                if (terminal.isEmpty()) {
                    check(elapsed < 100, "owned group movement did not settle");
                    awaitOwnedMovement(program, slot, revision, mine, other, ownBefore, otherBefore, cpBefore, elapsed + 1);
                    return;
                }
                check(terminal.size() == 1 && terminal.getFirst().type() == AbilityProgramManager.FeedbackType.TRACE
                                && terminal.getFirst().code() == AbilityProgramManager.ResultCode.OK
                                && terminal.getFirst().slot() == slot && terminal.getFirst().revision() == revision,
                        "owned movement failed: " + describeMovementFeedback(terminal));
                var selected = ProgramChatHistory.read(peer.player().getUUID(), 0);
                check(selected != null && selected.startsWith("owned-move=") && selected.contains(mine.id().toString())
                                && !selected.contains(other.id().toString()),
                        "output must include only the caster's structure: " + selected);
                double mineDz = massCenter(mine).z - ownBefore.z;
                double otherDz = massCenter(other).z - otherBefore.z;
                check(mineDz > .75 && Math.abs(otherDz) < .2 && cp() < cpBefore,
                        "expected physical forward motion only on the owned body, with CP spent: " + mineDz + "/" + otherDz);
                check(fixtureNozzle == null || fixtureNozzle.activeTicks() == 0,
                        "completed movement left the nozzle active");
                cases.add(Map.of("name", program.category().getPath() + "_owned_structure_positive", "passed", true,
                        "category", program.category().toString(), "backend", mine.backend().toString(),
                        "owned_structure", mine.id().toString(), "foreign_structure", other.id().toString(),
                        "owned_forward_displacement", mineDz, "foreign_forward_displacement", otherDz,
                        "chat_result", selected, "flow_trace", terminal.getFirst().trace()));
                checks.add("Real owned " + program.category().getPath()
                        + " group moved; neighboring foreign structure stayed out of selection and did not move");
                finish();
            }));
        }

        static List<String> describeMovementFeedback(List<AbilityProgramManager.ResultPacket> packets) {
            return packets.stream().map(packet -> packet.type() + "/" + packet.code() + "/"
                    + packet.vmDiagnostic() + " #" + packet.nodeId() + " " + packet.port() + " " + packet.detail()).toList();
        }

        Vec3 massCenter(StructureRef ref) {
            var motion = StructureDynamics.motion(level, ref).orElseThrow();
            return motion.pose().localToWorldPoint(motion.localCenterOfMass());
        }

        AbilityProgram withMovementReadback(AbilityProgram program) {
            var actionType = AcademyCraft.academy("program/" + program.category().getPath() + "/action/structure/move_group");
            int action = program.graph().nodes().stream().filter(node -> node.type().equals(actionType)).findFirst().orElseThrow().id();
            var nodes = new ArrayList<>(program.graph().nodes());
            var edges = new ArrayList<>(program.graph().edges());
            int vector = nodes.stream().mapToInt(ProgramGraph.Node::id).max().orElseThrow() + 1;
            int output = vector + 1;
            var displacement = new JsonObject();
            displacement.addProperty("z", 3.0);
            nodes.add(new ProgramGraph.Node(vector, CommonProgramNodeIds.VECTOR_CONSTRUCT, 1, displacement));
            edges.add(waitArithmeticEdge(vector, "vector", action, "displacement"));
            var debug = new JsonObject();
            debug.addProperty("value_type", "structure_list");
            debug.addProperty("text", "owned-move={value}");
            nodes.add(new ProgramGraph.Node(output, CommonProgramNodeIds.DEBUG_OUTPUT, 1, debug));
            var flow = edges.stream().filter(edge -> edge.from().equals(new ProgramGraph.Endpoint(action, "flow"))).findFirst().orElseThrow();
            edges.remove(flow);
            edges.add(waitArithmeticEdge(action, "flow", output, "flow"));
            edges.add(waitArithmeticEdge(action, "structures", output, "value"));
            edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(output, "flow"), flow.to()));
            return new AbilityProgram(program.schemaVersion(), program.id(), program.name(), program.category(),
                    new ProgramGraph(nodes, edges), program.editorLayout());
        }

        void deferredArithmeticFeedback() {
            var kind = ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK;
            open(kind, "deferred-arithmetic-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var arithmetic = new JsonObject();
            arithmetic.addProperty("type", "integer");
            arithmetic.addProperty("operator", "divide");
            var power = arithmetic.deepCopy();
            power.addProperty("operator", "power");
            var output = new JsonObject();
            output.addProperty("value_type", "integer");
            output.addProperty("text", "wait-result={value}");
            int delay = 6;
            var book = ProgramBook.empty(10);
            var slots = List.of(3, 4, 5, 6, 7);
            for (int slot : slots) {
                var graph = new ProgramGraph(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        new ProgramGraph.Node(1, CommonProgramNodeIds.WAIT, 1, new JsonObject()),
                        waitArithmeticInteger(2, delay),
                        new ProgramGraph.Node(3, CommonProgramNodeIds.NUMERIC_ARITHMETIC, 1, slot >= 6 ? power : arithmetic),
                        waitArithmeticInteger(4, slot == 5 ? Integer.MIN_VALUE : slot >= 6 ? 2 : 6),
                        waitArithmeticInteger(5, switch (slot) { case 3 -> 0; case 5, 6 -> -1; case 7 -> 31; default -> 2; }),
                        new ProgramGraph.Node(6, CommonProgramNodeIds.DEBUG_OUTPUT, 1, output)
                ), List.of(waitArithmeticEdge(0, "flow", 1, "flow"),
                        waitArithmeticEdge(2, "value", 1, "ticks"),
                        waitArithmeticEdge(1, "flow", 6, "flow"),
                        waitArithmeticEdge(4, "value", 3, "left"),
                        waitArithmeticEdge(5, "value", 3, "right"),
                        waitArithmeticEdge(3, "result", 6, "value")));
                var program = new AbilityProgram(1, UUID.randomUUID(), "Wait Arithmetic", category, graph, ProgramEditorLayout.EMPTY);
                var compiled = definition.compile(program, Set.of());
                check(compiled.valid(), "deferred arithmetic fixture did not compile: " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            var revision = book.revision();
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            ProgramChatHistory.clear(player.getUUID());
            long castTick = level.getGameTime();
            for (int slot : slots) {
                var request = new AbilityProgramManager.ExecutePacket(category, slot, slot);
                request.setPacketListener(player.connection);
                AbilityProgramManager.Server.execute(request);
            }
            var pending = drainArithmeticResults();
            check(pending.size() == slots.size() && pending.stream().allMatch(packet ->
                            packet.type() == AbilityProgramManager.FeedbackType.DEFERRED
                                    && packet.code() == AbilityProgramManager.ResultCode.OK)
                            && pending.stream().map(AbilityProgramManager.ResultPacket::slot)
                                    .collect(java.util.stream.Collectors.toSet()).equals(Set.copyOf(slots)),
                    "manual casts must initially send only one DEFERRED result per slot");
            helper.runAfterDelay(3, () -> guarded(() -> {
                check(level.getGameTime() - castTick < delay, "fixture pre-resume check missed the delay");
                check(drainArithmeticResults().isEmpty() && ProgramChatHistory.read(player.getUUID(), 0) == null,
                        "an error or output escaped before WAIT completed");
            }));
            helper.runAfterDelay(delay + 2, () -> guarded(() -> {
                var terminal = drainArithmeticResults();
                check(terminal.size() == slots.size() && terminal.stream().allMatch(packet -> packet.revision() == revision
                                && packet.category().equals(category.toString())),
                        "expected one terminal packet per cast with category and revision: "
                                + terminal.stream().map(packet -> packet.slot() + ":" + packet.revision()
                                + ":" + packet.type() + ":" + packet.vmDiagnostic()).toList());
                var failed = terminal.stream().filter(packet -> packet.slot() == 3).findFirst().orElseThrow();
                var success = terminal.stream().filter(packet -> packet.slot() == 4).findFirst().orElseThrow();
                check(failed.type() == AbilityProgramManager.FeedbackType.DEFERRED_ERROR
                                && failed.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                && failed.vmDiagnostic() == ProgramVmDiagnostic.DIVISION_BY_ZERO && failed.nodeId() == 3
                                && "right".equals(failed.port()),
                        "manual deferred error: " + failed.type() + "/" + failed.code()
                                + "/" + failed.vmDiagnostic() + " at #" + failed.nodeId());
                var overflow = terminal.stream().filter(packet -> packet.slot() == 5).findFirst().orElseThrow();
                check(overflow.type() == AbilityProgramManager.FeedbackType.DEFERRED_ERROR
                                && overflow.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                && overflow.vmDiagnostic() == ProgramVmDiagnostic.INTEGER_DIVISION_OVERFLOW
                                && overflow.nodeId() == 3 && "result".equals(overflow.port()),
                        "manual integer overflow: " + describeMovementFeedback(List.of(overflow)));
                for (int slot : List.of(6, 7)) {
                    var failure = terminal.stream().filter(packet -> packet.slot() == slot).findFirst().orElseThrow();
                    check(failure.type() == AbilityProgramManager.FeedbackType.DEFERRED_ERROR
                                    && failure.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED && failure.nodeId() == 3
                                    && failure.vmDiagnostic() == (slot == 6 ? ProgramVmDiagnostic.INTEGER_POWER_NEGATIVE_EXPONENT
                                            : ProgramVmDiagnostic.INTEGER_RESULT_OVERFLOW)
                                    && failure.port().equals(slot == 6 ? "right" : "result"),
                            "manual power failure: " + describeMovementFeedback(List.of(failure)));
                }
                check(success.type() == AbilityProgramManager.FeedbackType.TRACE
                                && success.code() == AbilityProgramManager.ResultCode.OK
                                && "wait-result=3".equals(ProgramChatHistory.read(player.getUUID(), 0))
                                && ProgramChatHistory.read(player.getUUID(), 1) == null,
                        "only the successful graph must output 3 after the wait");
                checks.add("Manual WAIT: no early diagnostic or output, then slot 4 reported division by zero at producer #3; slot 5 output 3, and slot 6 reported integer division overflow at producer #3");
                checks.add("Manual WAIT power failures: slot 7 negative exponent at right and slot 8 integer overflow at result, both once at node #3");
                closePeer();
                mentaloutFailureFeedback();
            }));
        }

        void mentaloutFailureFeedback() {
            var kind = ProgramTaskTemplates.Kind.MENTALOUT_ROSTER_GUARD;
            open(kind, "mentalout-failure-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var arithmetic = new JsonObject();
            arithmetic.addProperty("type", "integer");
            arithmetic.addProperty("operator", "power");
            var output = new JsonObject();
            output.addProperty("value_type", "integer");
            output.addProperty("text", "mental-result={value}");
            var blank = new JsonObject();
            blank.addProperty("value", "");
            var privateChat = new JsonObject();
            privateChat.addProperty("public", false);
            int delay = 8;
            var book = ProgramBook.empty(10);
            for (int slot : List.of(1, 2, 3, 4)) {
                var nodes = new ArrayList<ProgramGraph.Node>();
                var edges = new ArrayList<ProgramGraph.Edge>();
                nodes.add(new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()));
                if (slot != 1) {
                    nodes.add(new ProgramGraph.Node(1, CommonProgramNodeIds.WAIT, 1, new JsonObject()));
                    nodes.add(waitArithmeticInteger(2, delay));
                    edges.addAll(List.of(waitArithmeticEdge(0, "flow", 1, "flow"),
                            waitArithmeticEdge(2, "value", 1, "ticks")));
                }
                if (slot == 3) {
                    // A blank value is valid data and stages a private chat action; commit rejects it.
                    nodes.add(new ProgramGraph.Node(5, CommonProgramNodeIds.TEXT_CONSTANT, 1, blank));
                    nodes.add(new ProgramGraph.Node(6, CommonProgramNodeIds.CHAT_TEXT, 1, privateChat));
                    edges.addAll(List.of(waitArithmeticEdge(1, "flow", 6, "flow"),
                            waitArithmeticEdge(5, "value", 6, "text")));
                } else {
                    nodes.addAll(List.of(new ProgramGraph.Node(3, CommonProgramNodeIds.NUMERIC_ARITHMETIC, 1, arithmetic),
                            waitArithmeticInteger(4, 2), waitArithmeticInteger(5, slot == 4 ? 3 : -1),
                            new ProgramGraph.Node(6, CommonProgramNodeIds.DEBUG_OUTPUT, 1, output)));
                    edges.addAll(List.of(waitArithmeticEdge(slot == 1 ? 0 : 1, "flow", 6, "flow"),
                            waitArithmeticEdge(4, "value", 3, "left"), waitArithmeticEdge(5, "value", 3, "right"),
                            waitArithmeticEdge(3, "result", 6, "value")));
                }
                var graph = new ProgramGraph(nodes, edges);
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(), "Mental Out failure",
                        category, graph, ProgramEditorLayout.EMPTY);
                var compiled = definition.compile(program, Set.of());
                check(compiled.valid(), "Mental Out packet fixture did not compile: " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            long revision = book.revision();
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            ProgramChatHistory.clear(player.getUUID());
            float cpBefore = cp();
            for (int slot : List.of(1, 2, 3, 4)) {
                var request = new AbilityProgramManager.ExecutePacket(category, slot, slot);
                request.setPacketListener(player.connection);
                AbilityProgramManager.Server.execute(request);
            }
            var initial = drainArithmeticResults();
            check(initial.size() == 4 && initial.stream().allMatch(packet ->
                            packet.category().equals(category.toString()) && packet.revision() == revision)
                            && initial.stream().filter(packet -> packet.type() == AbilityProgramManager.FeedbackType.DEFERRED)
                            .map(AbilityProgramManager.ResultPacket::slot).collect(java.util.stream.Collectors.toSet())
                            .equals(Set.of(2, 3, 4)),
                    "Mental Out initial responses: " + describeMovementFeedback(initial));
            var immediate = initial.stream().filter(packet -> packet.slot() == 1).findFirst().orElseThrow();
            checkMentaloutFailure(immediate, AbilityProgramManager.FeedbackType.ERROR, 3,
                    ProgramVmDiagnostic.INTEGER_POWER_NEGATIVE_EXPONENT, "right");
            helper.runAfterDelay(3, () -> guarded(() ->
                    check(drainArithmeticResults().isEmpty() && ProgramChatHistory.read(player.getUUID(), 0) == null,
                            "Mental Out emitted a terminal result before Wait completed")));
            helper.runAfterDelay(delay + 3, () -> guarded(() -> {
                var terminal = drainArithmeticResults();
                check(terminal.size() == 3 && terminal.stream().allMatch(packet ->
                                packet.category().equals(category.toString()) && packet.revision() == revision),
                        "Mental Out terminal results: " + describeMovementFeedback(terminal));
                var delayed = terminal.stream().filter(packet -> packet.slot() == 2).findFirst().orElseThrow();
                checkMentaloutFailure(delayed, AbilityProgramManager.FeedbackType.DEFERRED_ERROR, 3,
                        ProgramVmDiagnostic.INTEGER_POWER_NEGATIVE_EXPONENT, "right");
                var rejected = terminal.stream().filter(packet -> packet.slot() == 3).findFirst().orElseThrow();
                checkMentaloutFailure(rejected, AbilityProgramManager.FeedbackType.DEFERRED_ERROR, 6,
                        ProgramVmDiagnostic.CHAT_TEXT_INVALID, "text");
                var accepted = terminal.stream().filter(packet -> packet.slot() == 4).findFirst().orElseThrow();
                check(accepted.type() == AbilityProgramManager.FeedbackType.TRACE
                                && accepted.code() == AbilityProgramManager.ResultCode.OK
                                && "mental-result=8".equals(ProgramChatHistory.read(player.getUUID(), 0))
                                && ProgramChatHistory.read(player.getUUID(), 1) == null && cp() == cpBefore,
                        "Mental Out successful control or rejection resource invariants failed");
                helper.runAfterDelay(3, () -> guarded(() -> {
                    check(drainArithmeticResults().isEmpty(), "Mental Out emitted a duplicate failure after settlement");
                    checks.add("Mental Out real packets preserved negative exponent #3/right both immediately and after Wait; atomic chat rejection #6/text reported once after Wait, no CP charged and control returned 8");
                    closePeer();
                    mentaloutDestinationFeedback();
                }));
            }));
        }

        void mentaloutDestinationFeedback() {
            var kind = ProgramTaskTemplates.Kind.MENTALOUT_ROSTER_GUARD;
            open(kind, "mentalout-destination-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var capabilities = ProgramTaskTemplates.requiredCapabilities(definition, kind);
            var roster = AcademyCraft.academy("program/factor/mentalout/roster");
            var guard = AcademyCraft.academy("program/mentalout/action/guard_mode");
            var path = AcademyCraft.academy("program/mentalout/action/path_to");
            var shared = AcademyCraft.academy("program/core/query/factor_shared_variable");
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            mentalSubject = Objects.requireNonNull(EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND));
            mentalSubject.snapTo(center.add(0, 0, 3));
            mentalSubject.setNoGravity(true);
            mentalSubject.setPersistenceRequired();
            check(level.addFreshEntity(mentalSubject), "guard subject did not enter the fixture world");
            check(MentaloutControlContext.addTarget(player, mentalSubject) == MentaloutControlContext.ToggleResult.ADDED,
                    "guard subject was not admitted to the real roster");

            var other = Objects.requireNonNull(level.getServer().getLevel(net.minecraft.world.level.Level.NETHER));
            var destination = Objects.requireNonNull(EntityTypes.ARMOR_STAND.create(other, EntitySpawnReason.COMMAND));
            destination.snapTo(center.x, other.getMaxY() - 8, center.z, 0, 0);
            destination.setNoGravity(true);
            var remoteChunk = new ChunkPos(destination.getBlockX() >> 4, destination.getBlockZ() >> 4);
            var manager = ((ServerLevelEntityManagerAccessor) other).academy$getEntityManager();
            var sections = ((org.academy.mixin.common.PersistentEntitySectionManagerAccessor<?>) (Object) manager)
                    .academy$getSectionStorage();
            var section = net.minecraft.core.SectionPos.asLong(destination.blockPosition());
            var previousVisibility = sections.getOrCreateSection(section).getStatus();
            try {
                // This isolated server does not tick an inactive remote dimension. Make only the fixture visible.
                manager.updateChunkStatus(remoteChunk, net.minecraft.world.level.entity.Visibility.TRACKED);
                check(other.addFreshEntity(destination) && other.getEntity(destination.getUUID()) == destination,
                        "cross-dimension destination is not indexed in the fixture world");
                var book = ProgramBook.empty(10);
                var destinations = List.of(
                        new ProgramFactor.Vector(new ProgramVector(center.x, center.y, center.z + 1)),
                        new ProgramFactor.Vector(new ProgramVector(center.x + 65, center.y, center.z)),
                        new ProgramFactor.Entity(destination.getUUID()),
                        new ProgramFactor.Entity(UUID.randomUUID()),
                        ProgramFactor.Empty.INSTANCE);
                for (int slot = 0; slot < destinations.size(); slot++) {
                    var action = slot == 1 ? path : guard;
                    var actionConfig = new JsonObject();
                    actionConfig.addProperty("parameter", 10);
                    var reference = new JsonObject();
                    var variable = "destination_" + slot;
                    reference.addProperty("name", variable);
                    ProgramSharedVariables.write(player, category, variable,
                            new ProgramValue<>(ProgramValueTypes.FACTOR, destinations.get(slot)));
                    var graph = new ProgramGraph(List.of(
                            new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                            new ProgramGraph.Node(1, roster, 1, requireEntry(definition, roster).defaultConfiguration()),
                            new ProgramGraph.Node(2, shared, 1, reference),
                            new ProgramGraph.Node(3, action, 1, actionConfig)),
                            List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                                    waitArithmeticEdge(1, "entities", 3, "subjects"),
                                    waitArithmeticEdge(2, "value", 3, "destination")));
                    var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                            "Mental destination", category, graph, ProgramEditorLayout.EMPTY);
                    var compiled = definition.compile(program, capabilities);
                    check(compiled.valid(), "Mental Out destination graph did not compile: " + compiled.diagnostics());
                    book = book.replaceSlot(slot, program);
                }
                var system = AbilitySystemServer.getSystem(player);
                system.getPlayerData(player.getUUID())
                        .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
                float before = cp();
                float occupied = system.getPlayerOccupiedCP(player.getUUID());
                var failures = List.of(ProgramVmDiagnostic.CONTROL_DESTINATION_OUT_OF_RANGE,
                        ProgramVmDiagnostic.CONTROL_DESTINATION_CROSS_DIMENSION,
                        ProgramVmDiagnostic.CONTROL_DESTINATION_ENTITY_UNAVAILABLE,
                        ProgramVmDiagnostic.CONTROL_DESTINATION_INPUT_INVALID);
                for (int slot = 1; slot <= failures.size(); slot++) {
                    var request = new AbilityProgramManager.ExecutePacket(category, slot, slot);
                    request.setPacketListener(player.connection);
                    AbilityProgramManager.Server.execute(request);
                    var feedback = drainArithmeticResults();
                    check(feedback.size() == 1 && feedback.getFirst().slot() == slot
                                    && feedback.getFirst().revision() == book.revision(),
                            "expected one set of destination feedback for slot " + slot + ": " + describeMovementFeedback(feedback));
                    var packet = feedback.getFirst();
                    checkMentaloutFailure(packet, AbilityProgramManager.FeedbackType.ERROR, 3,
                            failures.get(slot - 1), "destination");
                    if (slot == 1) check("64.0".equals(packet.detail()), "distance limit did not reach the packet");
                }
                check(MentalControlRuntime.inspect(mentalSubject, ControlCapability.GUARD_CONTROL).isEmpty()
                                && MentalControlRuntime.inspect(mentalSubject, ControlCapability.PATH_CONTROL).isEmpty()
                                && cp() == before && system.getPlayerOccupiedCP(player.getUUID()) == occupied,
                        "rejected destinations created a lease or consumed CP");
                var request = new AbilityProgramManager.ExecutePacket(category, 0, 5);
                request.setPacketListener(player.connection);
                AbilityProgramManager.Server.execute(request);
                var success = drainArithmeticResults();
                check(success.size() == 1 && success.getFirst().code() == AbilityProgramManager.ResultCode.OK
                                && MentalControlRuntime.inspect(mentalSubject, ControlCapability.GUARD_CONTROL)
                                    .orElseThrow().controllerId().equals(player.getUUID()),
                        "nearby destination did not create a real guard lease: " + describeMovementFeedback(success));
                checks.add("Mental Out destination #3: 65-block path, cross-dimension guard, missing entity and empty factor each reported once on destination; no CP or lease on rejection; nearby guard created the expected lease");
            } finally {
                destination.discard();
                manager.updateChunkStatus(remoteChunk, previousVisibility);
                ProgramSharedVariables.clear(player, category);
                MentaloutControlContext.releaseController(player.getUUID());
            }
            closePeer();
            mentaloutSightFeedback();
        }

        void mentaloutSightFeedback() {
            if (mentalSubject != null) {
                mentalSubject.discard();
                mentalSubject = null;
            }
            var kind = ProgramTaskTemplates.Kind.MENTALOUT_ROSTER_GUARD;
            open(kind, "mentalout-sight-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var caster = AcademyCraft.academy("program/factor/core/query/caster");
            var roster = AcademyCraft.academy("program/factor/mentalout/roster");
            var sight = AcademyCraft.academy("program/factor/target/sight_position");
            var guard = AcademyCraft.academy("program/mentalout/action/guard_mode");
            var config = new JsonObject();
            config.addProperty("parameter", 10);
            var graph = new ProgramGraph(List.of(
                    new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                    new ProgramGraph.Node(1, caster, 1, requireEntry(definition, caster).defaultConfiguration()),
                    new ProgramGraph.Node(2, roster, 1, requireEntry(definition, roster).defaultConfiguration()),
                    new ProgramGraph.Node(3, sight, 1, requireEntry(definition, sight).defaultConfiguration()),
                    new ProgramGraph.Node(4, guard, 1, config)),
                    List.of(waitArithmeticEdge(0, "flow", 4, "flow"),
                            waitArithmeticEdge(1, "entity", 3, "observer"),
                            waitArithmeticEdge(2, "entities", 4, "subjects"),
                            waitArithmeticEdge(3, "destination", 4, "destination")));
            var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                    "Observer sight", category, graph, ProgramEditorLayout.EMPTY);
            var compiled = definition.compile(program, ProgramTaskTemplates.requiredCapabilities(definition, kind));
            check(compiled.valid(), "sight fixture did not compile: " + compiled.diagnostics());
            var book = ProgramBook.empty(10).replaceSlot(0, program);
            var system = AbilitySystemServer.getSystem(player);
            system.getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            mentalSubject = Objects.requireNonNull(EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND));
            mentalSubject.snapTo(center.add(3, 0, 1));
            mentalSubject.setNoGravity(true);
            mentalSubject.setPersistenceRequired();
            check(level.addFreshEntity(mentalSubject) && MentaloutControlContext.addTarget(player, mentalSubject)
                    == MentaloutControlContext.ToggleResult.ADDED, "sight fixture could not admit guard subject");
            try {
                float before = cp();
                player.setXRot(-90);
                var failed = castForResult(player, category, 0, 1, book.revision());
                checkMentaloutFailure(failed, AbilityProgramManager.FeedbackType.ERROR, 3,
                        ProgramVmDiagnostic.MENTAL_SIGHT_NO_HIT, "observer");
                check(cp() == before && MentalControlRuntime.inspect(mentalSubject, ControlCapability.GUARD_CONTROL).isEmpty(),
                        "skyward sight failure spent CP or activated Guard");
                player.setXRot(0);
                var wall = BlockPos.containing(player.getEyePosition().add(0, 0, 4));
                set(wall, Blocks.STONE.defaultBlockState());
                var accepted = castForResult(player, category, 0, 2, book.revision());
                var lease = MentalControlRuntime.inspect(mentalSubject, ControlCapability.GUARD_CONTROL).orElseThrow(
                        () -> new AssertionError("solid wall did not give a usable sight position: "
                                + describeMovementFeedback(List.of(accepted))));
                var expected = Vec3.atBottomCenterOf(wall.north());
                check(accepted.code() == AbilityProgramManager.ResultCode.OK
                                && lease.directive() instanceof org.academy.api.common.entitycontrol.ControlDirective.Guard directive
                                && directive.destination() instanceof org.academy.api.common.entitycontrol.ControlDestination.Position position
                                && position.value().distanceToSqr(expected) < 1.0e-8 && cp() < before,
                        "wall hit did not send Guard to the exact near-face block: " + lease);
                checks.add("Mental Out Sight Position: open sky reported once at #3/observer without CP or lease; the same graph used the solid wall near-face position as the actual Guard directive");
            } finally {
                MentaloutControlContext.releaseController(player.getUUID());
            }
            closePeer();
            laminarPlaneFeedback();
        }

        void laminarPlaneFeedback() {
            var kind = ProgramTaskTemplates.Kind.AEROMANIP_LAMINAR_CUT;
            open(kind, "laminar-plane-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var capabilities = ProgramTaskTemplates.requiredCapabilities(definition, kind);
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var action = AcademyCraft.academy("program/aeromanip/action/laminar_cut");
            var configuration = requireEntry(definition, action).defaultConfiguration().getAsJsonObject().deepCopy();
            configuration.addProperty("plane_mode", "direction");
            var book = ProgramBook.empty(10);
            for (int slot = 0; slot < 3; slot++) {
                var plane = switch (slot) {
                    case 0 -> vectorNode(2, 1, 0, 0);
                    case 1 -> vectorNode(2, -1, 0, 0);
                    default -> vectorNode(2, 0, 1, 0);
                };
                var graph = new ProgramGraph(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        vectorNode(1, 1, 0, 0), plane, new ProgramGraph.Node(3, action, 1, configuration)),
                        List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                                waitArithmeticEdge(1, "vector", 3, "direction"),
                                waitArithmeticEdge(2, "vector", 3, "plane_direction")));
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                        "Laminar blade plane", category, graph, ProgramEditorLayout.EMPTY);
                var compiled = definition.compile(program, capabilities);
                check(compiled.valid(), "laminar blade plane graph did not compile: " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            var system = AbilitySystemServer.getSystem(player);
            var air = system.getAeromanipResourceManager();
            air.onPlayerLogin(player);
            system.setPlayerCurrMP(player.getUUID(), air.getCapacity(player));
            system.getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float initialAir = air.getCurrent(player);
            float initialCp = cp();
            float initialOccupied = system.getPlayerOccupiedCP(player.getUUID());
            for (int slot = 0; slot < 3; slot++) {
                var request = new AbilityProgramManager.ExecutePacket(category, slot, slot + 1);
                request.setPacketListener(player.connection);
                AbilityProgramManager.Server.execute(request);
                var feedback = drainArithmeticResults();
                check(feedback.size() == 1 && feedback.getFirst().slot() == slot
                                && feedback.getFirst().revision() == book.revision(),
                        "expected one laminar result for slot " + slot + ": " + describeMovementFeedback(feedback));
                var packet = feedback.getFirst();
                if (slot < 2) {
                    check(packet.type() == AbilityProgramManager.FeedbackType.ERROR
                                    && packet.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                    && packet.nodeId() == 3 && packet.vmDiagnostic() == ProgramVmDiagnostic.LAMINAR_PLANE_PARALLEL
                                    && "plane_direction".equals(packet.port()),
                            "wrong laminar diagnostic: " + describeMovementFeedback(feedback));
                    check(cp() == initialCp && air.getCurrent(player) == initialAir
                                    && system.getPlayerOccupiedCP(player.getUUID()) == initialOccupied,
                            "a rejected blade plane spent or occupied resources");
                } else {
                    check(packet.type() == AbilityProgramManager.FeedbackType.COMPLETED
                                    && packet.code() == AbilityProgramManager.ResultCode.OK && air.getCurrent(player) < initialAir,
                            "perpendicular blade plane did not cast and use air: " + describeMovementFeedback(feedback)
                                    + ", air " + initialAir + " -> " + air.getCurrent(player));
                }
            }
            checks.add("Laminar Cut: +X and -X planes rejected against +X attack once at #3/plane_direction; no CP or air cost; +Y plane cast and used air");
            closePeer();
            airflowImpulseRangeFeedback();
        }

        void airflowImpulseRangeFeedback() {
            var kind = ProgramTaskTemplates.Kind.AEROMANIP_LAMINAR_CUT;
            open(kind, "airflow-impulse-range");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var system = AbilitySystemServer.getSystem(player);
            var skill = org.academy.internal.common.ability.Skills.PNEUMATIC_GRASP.get();
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
            check(skill.isEnabled(player), "airflow test skill is not active");
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var impulse = AcademyCraft.academy("program/core/action/factor_airflow_push");
            var sourceConfig = new JsonObject(); sourceConfig.addProperty("name", "impulse_range_target");
            var velocityConfig = new JsonObject(); velocityConfig.addProperty("value", 6.0);
            var powerConfig = new JsonObject(); powerConfig.addProperty("value", 2.0);
            mentalSubject = Objects.requireNonNull(EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND));
            mentalSubject.setNoAi(true);
            mentalSubject.setNoGravity(true);
            mentalSubject.snapTo(player.position().add(0, 0, 32));
            check(level.addFreshEntity(mentalSubject), "could not spawn airflow target");
            var resolver = new ServerProgramTargetResolver(player, 32, 32);
            var eye = player.getEyePosition().add(0, -.25, 4);
            var query = new org.academy.api.common.ability.program.ProgramWorldPosition(
                    level.dimension().identifier(), eye.x, eye.y, eye.z);
            var forwards = new org.academy.api.common.ability.program.ProgramDirection(0, 0, 1);
            check(resolver.entitiesAround(query, 32).contains(mentalSubject)
                            && resolver.raycastEntity(query, forwards, 32).orElse(null) == mentalSubject,
                    "a point 28 blocks from its target must support both general query modes");
            ProgramSharedVariables.write(player, category, "impulse_range_target",
                    new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Entity(mentalSubject.getUUID())));
            var book = ProgramBook.empty(10);
            for (int slot = 0; slot < 2; slot++) {
                var nodes = new ArrayList<>(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        new ProgramGraph.Node(1, AcademyCraft.academy("program/core/query/factor_shared_variable"), 1, sourceConfig),
                        vectorNode(2, 1, 0, 0),
                        new ProgramGraph.Node(3, impulse, 1, requireEntry(definition, impulse).defaultConfiguration()),
                        new ProgramGraph.Node(4, AcademyCraft.academy("program/core/value/float"), 1, velocityConfig)));
                var edges = new ArrayList<>(List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                        waitArithmeticEdge(1, "value", 3, "entity"), waitArithmeticEdge(2, "vector", 3, "direction"),
                        waitArithmeticEdge(4, "value", 3, "velocity")));
                if (slot == 1) {
                    nodes.add(new ProgramGraph.Node(5, AcademyCraft.academy("program/core/value/float"), 1, powerConfig));
                    edges.add(waitArithmeticEdge(5, "value", 3, "power"));
                }
                var graph = new ProgramGraph(nodes, edges);
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                        "Airflow range", category, graph, ProgramEditorLayout.EMPTY);
                var compiled = definition.compile(program, requireType(definition, impulse).scope().requiredCapabilities());
                check(compiled.valid(), "airflow range graph did not compile: " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            system.getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float before = cp();
            var defaultResult = castForResult(player, category, 0, 1, book.revision());
            check(defaultResult.code() == AbilityProgramManager.ResultCode.OK && cp() < before
                            && mentalSubject.getDeltaMovement().x > 0,
                    "default impulse should reach the 32-block category boundary: " + describeMovementFeedback(List.of(defaultResult)));
            var powered = castForResult(player, category, 1, 2, book.revision());
            check(powered.code() == AbilityProgramManager.ResultCode.OK,
                    "power two should share the same 32-block boundary: " + describeMovementFeedback(List.of(powered)));
            mentalSubject.snapTo(player.position().add(0, 0, 33));
            check(!resolver.entitiesAround(query, 32).contains(mentalSubject)
                            && resolver.raycastEntity(query, forwards, 32).isEmpty(),
                    "offset point queries must not select the 33-block target outside the caster sphere");
            before = cp();
            var tooFar = castForResult(player, category, 1, 3, book.revision());
            check(tooFar.vmDiagnostic() == ProgramVmDiagnostic.TARGET_OUT_OF_RANGE && cp() == before,
                    "power two should reject targets beyond 32 blocks: " + describeMovementFeedback(List.of(tooFar)));
            ProgramSharedVariables.remove(player, category, "impulse_range_target");
            checks.add("Airflow Impulse: default and power 2 reach the 32-block boundary; at 33 blocks the cast rejects before payment");
            closePeer();
            rechargeEntityFeedback();
        }

        void rechargeEntityFeedback() {
            var kind = ProgramTaskTemplates.Kind.ELECTROMASTER_RECHARGE_LOW_BATTERY;
            open(kind, "recharge-entity-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            mentalSubject = Objects.requireNonNull(EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND));
            mentalSubject.setNoAi(true);
            mentalSubject.setNoGravity(true);
            mentalSubject.snapTo(center.add(0, 0, 3));
            check(level.addFreshEntity(mentalSubject), "could not spawn recharge target");
            var block = BlockPos.containing(center.add(3, 0, 0));
            set(block, Blocks.STONE.defaultBlockState());
            var entitySource = new JsonObject();
            entitySource.addProperty("name", "recharge_entity");
            ProgramSharedVariables.write(player, category, "recharge_entity",
                    new ProgramValue<>(ProgramValueTypes.FACTOR, new ProgramFactor.Entity(mentalSubject.getUUID())));
            var modern = AcademyCraft.academy("program/core/action/factor_current_recharge");
            var legacy = AcademyCraft.academy("program/electromaster/action/current_recharge");
            var book = ProgramBook.empty(10);
            for (int slot = 0; slot < 3; slot++) {
                boolean blockMode = slot == 2;
                var config = new JsonObject();
                if (slot == 0) config.addProperty("mode", "entity");
                else config.addProperty("target_type", blockMode ? "block" : "entity");
                var source = blockMode ? vectorNode(1, block.getX() + .5, block.getY() + .5, block.getZ() + .5)
                        : new ProgramGraph.Node(1, AcademyCraft.academy("program/core/query/factor_shared_variable"), 1, entitySource);
                var graph = new ProgramGraph(List.of(new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        source, new ProgramGraph.Node(3, slot == 0 ? modern : legacy, 1, config)),
                        List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                                waitArithmeticEdge(1, blockMode ? "vector" : "value", 3, blockMode ? "block" : "entity")));
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                        "Recharge target", category, graph, ProgramEditorLayout.EMPTY);
                var compiled = definition.compile(program, ProgramTaskTemplates.requiredCapabilities(definition, kind));
                check(compiled.valid(), "recharge graph did not compile, slot " + slot + ": " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float before = cp();
            for (int slot = 0; slot < 2; slot++) {
                var failed = castForResult(player, category, slot, slot + 1, book.revision());
                check(failed.type() == AbilityProgramManager.FeedbackType.ERROR
                                && failed.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                && failed.nodeId() == 3 && "entity".equals(failed.port())
                                && failed.vmDiagnostic() == ProgramVmDiagnostic.RECHARGE_ENTITY_NO_STORAGE && cp() == before,
                        "bare recharge target did not produce exact rejection without CP: " + describeMovementFeedback(List.of(failed)));
            }
            var tablet = org.academy.internal.common.world.item.Items.ABILITY_CONTROL_TABLET.get();
            mentalSubject.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(tablet));
            check(tablet.getEnergyStored(mentalSubject.getMainHandItem()) == 0, "test item is not empty");
            var charged = castForResult(player, category, 0, 3, book.revision());
            check(charged.code() == AbilityProgramManager.ResultCode.OK && cp() < before, "equipped target did not start charging");
            var powered = castForResult(player, category, 2, 4, book.revision());
            check(powered.code() == AbilityProgramManager.ResultCode.OK, "legacy non-storage block did not start");
            helper.runAfterDelay(3, () -> guarded(() -> {
                check(tablet.getEnergyStored(mentalSubject.getMainHandItem()) > 0, "accepted recharge did not insert FE");
                check(CurrentRecharge.Server.hasArtificialSignal(level, block), "legacy block fallback did not emit redstone");
            }));
            helper.runAfterDelay(13, () -> guarded(() -> {
                check(!CurrentRecharge.Server.hasArtificialSignal(level, block) && drainArithmeticResults().isEmpty(),
                        "recharge leaked redstone or emitted duplicate feedback");
                ProgramSharedVariables.remove(player, category, "recharge_entity");
                checks.add("Current Recharge: bare entity rejected without CP on modern and legacy #3/entity; equipped tablet received FE; legacy redstone fallback started and expired");
                closePeer();
                beetleCreationFeedback();
            }));
        }

        void beetleCreationFeedback() {
            var kind = ProgramTaskTemplates.Kind.DARKMATTER_FILTERED_BLOCK;
            open(kind, "beetle-creation-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var system = AbilitySystemServer.getSystem(player);
            var skill = org.academy.internal.common.ability.Skills.DARKMATTER_CREATION.get();
            var generation = org.academy.internal.common.ability.Skills.DARKMATTER_GENERATION.get();
            for (var needed : List.of(generation, skill)) {
                system.addPlayerSkill(player, needed.getKeyString());
                if (!needed.isEnabled(player)) system.toggleSkill(player.getUUID(), needed.getKeyString());
                check(needed.isEnabled(player), "fixture could not enable " + needed.getKeyString());
            }
            var data = system.getPlayerData(player.getUUID());
            var creation = (org.academy.internal.common.skilldata.DarkmatterCreationData)
                    data.getSkillDataMap().get(skill.getKeyString());
            var matter = system.getDarkmatterResourceManager();
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var action = AcademyCraft.academy("program/darkmatter/action/create_beetle");
            var config = requireEntry(definition, action).defaultConfiguration();
            var point = center.add(0, 0, 4);
            var graph = new ProgramGraph(List.of(new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                    vectorNode(1, point.x, point.y, point.z), new ProgramGraph.Node(3, action, 1, config)),
                    List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                            waitArithmeticEdge(1, "vector", 3, "position")));
            var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                    "Beetle creation reasons", category, graph, ProgramEditorLayout.EMPTY);
            var compiled = definition.compile(program, Set.of(DarkmatterProgramCapabilities.CREATE_BEETLE));
            check(compiled.valid(), "beetle creation graph did not compile: " + compiled.diagnostics());
            var book = ProgramBook.empty(10).replaceSlot(0, program);
            data.setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            var site = BlockPos.containing(point);
            set(site, Blocks.AIR.defaultBlockState());
            set(site.above(), Blocks.AIR.defaultBlockState());
            var reasons = List.of(ProgramVmDiagnostic.DARKMATTER_BEETLE_MATTER, ProgramVmDiagnostic.DARKMATTER_BEETLE_CP,
                    ProgramVmDiagnostic.DARKMATTER_BEETLE_POSITION);
            for (int i = 0; i < reasons.size(); i++) {
                check(matter.debugSetPools(player, i == 0 ? 0 : matter.getBaseCapacity(player), 0, 0, 0),
                        "could not seed construction matter");
                system.setPlayerAvailableCP(player.getUUID(), i == 1 ? 1 : 100_000);
                if (i == 2) set(site, Blocks.STONE.defaultBlockState());
                float before = matter.getView(player).totalMatter();
                float available = cp();
                float occupied = system.getPlayerOccupiedCP(player.getUUID());
                var failure = castForResult(player, category, 0, i + 1, book.revision());
                check(failure.type() == AbilityProgramManager.FeedbackType.ERROR
                                && failure.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED && failure.nodeId() == 3
                                && failure.vmDiagnostic() == reasons.get(i)
                                && failure.port().equals(i == 2 ? "position" : ""),
                        "incorrect beetle failure for " + reasons.get(i) + ": " + describeMovementFeedback(List.of(failure)));
                check(creation.getSummons().isEmpty() && matter.getView(player).totalMatter() == before
                                && cp() == available && system.getPlayerOccupiedCP(player.getUUID()) == occupied,
                        "rejected beetle changed matter, CP or roster");
            }
            set(site, Blocks.AIR.defaultBlockState());
            float before = matter.getView(player).totalMatter();
            var success = castForResult(player, category, 0, 4, book.revision());
            check(success.code() == AbilityProgramManager.ResultCode.OK && creation.getSummons().size() == 1,
                    "funded free-space beetle failed: " + describeMovementFeedback(List.of(success)));
            var summon = creation.getSummons().getFirst();
            try {
                var creature = level.getEntity(summon.uuid().orElseThrow());
                check(creature instanceof org.academy.internal.common.world.entity.ability.DarkmatterBeetle
                                && creature.position().distanceToSqr(point) < 1e-8,
                        "successful beetle did not spawn at the specified coordinates");
                var matterSpent = before - matter.getView(player).totalMatter();
                var cpReserved = data.getCpOccupations().stream()
                        .filter(entryOccupation -> entryOccupation.isPermanent()
                                && entryOccupation.getSkillId().equals(skill.getKeyString()))
                        .mapToDouble(entryOccupation -> entryOccupation.getAmount()).sum();
                var expectedCp = DarkmatterCreation.RESERVED_CP_PER_BEETLE * system.getPlayerCalculationIntensity(player.getUUID());
                check(Math.abs(matterSpent - summon.investment()) < .001 && Math.abs(cpReserved - expectedCp) < .001,
                        "beetle resource mismatch: matter " + matterSpent + "/" + summon.investment()
                                + ", reserved CP " + cpReserved + "/" + expectedCp);
            } finally {
                DarkmatterCreation.Server.discardProgramCreated(player, summon.uuid().orElseThrow());
            }
            checks.add("Create Beetle: insufficient matter, insufficient available CP and blocked position differ at #3; only blocked position highlights position; no resources lost on failure; exact-position spawn paid blueprint matter and reserved the configured CP");
            closePeer();
            beamAimFeedback();
        }

        void beamAimFeedback() {
            var kind = ProgramTaskTemplates.Kind.MELTDOWNER_LOCKED_MINING;
            open(kind, "beam-aim-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var system = AbilitySystemServer.getSystem(player);
            var beamSkill = org.academy.internal.common.ability.Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get();
            system.addPlayerSkill(player, beamSkill.getKeyString());
            if (!beamSkill.isEnabled(player)) system.toggleSkill(player.getUUID(), beamSkill.getKeyString());
            check(beamSkill.isEnabled(player), "fixture did not enable electron beam");
            var electron = AcademyCraft.academy("program/meltdowner/action/electron_beam");
            var mining = AcademyCraft.academy("program/meltdowner/action/mining_beam");
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var block = BlockPos.containing(center.add(0, 0, 4));
            set(block, Blocks.STONE.defaultBlockState());
            var blockCenter = Vec3.atCenterOf(block);
            var book = ProgramBook.empty(10);
            for (int slot = 0; slot < 5; slot++) {
                var action = slot == 0 || slot == 3 ? electron : mining;
                boolean deferred = slot == 1;
                boolean legacy = slot == 2;
                var config = requireEntry(definition, action).defaultConfiguration().getAsJsonObject().deepCopy();
                config.addProperty("aim_mode", legacy ? "direction" : "target");
                if (action.equals(electron)) config.addProperty("destroy_blocks", false);
                if (slot == 4) config.addProperty("power", 2.0);
                var ends = slot < 3 ? blockCenter : blockCenter.add(36, 0, 0);
                var nodes = new ArrayList<>(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        vectorNode(1, blockCenter.x, blockCenter.y, blockCenter.z),
                        vectorNode(2, ends.x, ends.y, ends.z), new ProgramGraph.Node(3, action, 1, config)));
                var edges = new ArrayList<>(List.of(waitArithmeticEdge(deferred ? 4 : 0, "flow", 3, "flow"),
                        waitArithmeticEdge(1, "vector", 3, "origin"),
                        waitArithmeticEdge(2, "vector", 3, legacy ? "block" : "target_position")));
                if (deferred) {
                    nodes.add(new ProgramGraph.Node(4, CommonProgramNodeIds.WAIT, 1, new JsonObject()));
                    nodes.add(waitArithmeticInteger(5, 8));
                    edges.add(waitArithmeticEdge(0, "flow", 4, "flow"));
                    edges.add(waitArithmeticEdge(5, "value", 4, "ticks"));
                }
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                        "Beam aim points", category, new ProgramGraph(nodes, edges), ProgramEditorLayout.EMPTY);
                var capabilities = requireType(definition, action).scope().requiredCapabilities();
                var compiled = definition.compile(program, capabilities);
                check(compiled.valid(), "beam aim graph " + slot + " did not compile: " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            long revision = book.revision();
            system.getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float before = cp();
            var bounds = new net.minecraft.world.phys.AABB(block).inflate(8);
            var type = org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam.class;
            checkBeamFailure(castForResult(player, category, 0, 1, revision), AbilityProgramManager.FeedbackType.ERROR,
                    "target_position");
            checkBeamFailure(castForResult(player, category, 2, 2, revision), AbilityProgramManager.FeedbackType.ERROR,
                    "block");
            var pending = castForResult(player, category, 1, 3, revision);
            check(pending.type() == AbilityProgramManager.FeedbackType.DEFERRED, "mining did not acknowledge Wait");
            check(cp() == before && level.getEntitiesOfClass(type, bounds).isEmpty(), "invalid beam started or spent CP");
            helper.runAfterDelay(3, () -> guarded(() -> check(drainArithmeticResults().isEmpty()
                    && cp() == before && level.getEntitiesOfClass(type, bounds).isEmpty(), "Wait reported or fired early")));
            helper.runAfterDelay(11, () -> guarded(() -> {
                var results = drainArithmeticResults();
                check(results.size() == 1 && results.getFirst().slot() == 1 && results.getFirst().revision() == revision,
                        "mining Wait did not settle once on the requested slot");
                checkBeamFailure(results.getFirst(), AbilityProgramManager.FeedbackType.DEFERRED_ERROR, "target_position");
                check(cp() == before && level.getEntitiesOfClass(type, bounds).isEmpty() && level.getBlockState(block).is(Blocks.STONE),
                        "rejected mining Wait produced a beam, changed a block or spent CP");
                for (int slot : List.of(3, 4)) {
                    check(castForResult(player, category, slot, slot + 1, revision).code() == AbilityProgramManager.ResultCode.OK
                                    && level.getEntitiesOfClass(type, bounds).size() == slot - 2,
                            "distinct coordinates did not spawn beam for slot " + slot);
                }
                check(cp() < before, "positive beams did not reserve CP");
                level.getEntitiesOfClass(type, bounds).forEach(net.minecraft.world.entity.Entity::discard);
                checks.add("Meltdowner coincident points: electron #3/target_position and legacy mining #3/block rejected immediately; target-position mining reported once after Wait, no beam or CP; target positions beyond 32 blocks spawned both beam types");
                closePeer();
                blockDisplacementFeedback();
            }));
        }

        void blockDisplacementFeedback() {
            var kind = ProgramTaskTemplates.Kind.ACCELERATOR_GUIDE_OWNED_NEARBY;
            open(kind, "block-displacement-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var system = AbilitySystemServer.getSystem(player);
            var skill = org.academy.internal.common.ability.Skills.KINETIC_ENERGY_APPLIED.get();
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
            org.academy.internal.common.world.damagesource.DestroyBlocksSetting.setDestroyBlocksEnabled(player, true);
            check(skill.isEnabled(player), "fixture did not enable kinetic block movement");
            var action = AcademyCraft.academy("program/accelerator/action/displace_target");
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var source = BlockPos.containing(center.add(0, 2, 6));
            var end = source.offset(2, 0, 0);
            var midpoint = source.offset(1, 0, 0);
            var point = Vec3.atCenterOf(source);
            var bounds = new net.minecraft.world.phys.AABB(source).inflate(4);
            var falling = net.minecraft.world.entity.item.FallingBlockEntity.class;
            set(source, Blocks.AIR.defaultBlockState());
            set(midpoint, Blocks.AIR.defaultBlockState());
            set(end, Blocks.AIR.defaultBlockState());
            set(end.below(), Blocks.AIR.defaultBlockState());
            var book = ProgramBook.empty(10);
            for (int slot = 0; slot < 2; slot++) {
                var configuration = new JsonObject();
                configuration.addProperty("strength", 0);
                var graph = new ProgramGraph(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        vectorNode(1, point.x, point.y, point.z),
                        vectorNode(2, slot == 0 ? 1 : 0, 0, 0),
                        new ProgramGraph.Node(3, action, 1, configuration)),
                        List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                                waitArithmeticEdge(1, "vector", 3, "target"),
                                waitArithmeticEdge(2, "vector", 3, "direction")));
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                        "Single block displacement", category, graph, ProgramEditorLayout.EMPTY);
                var compiled = definition.compile(program, requireType(definition, action).scope().requiredCapabilities());
                check(compiled.valid(), "block displacement fixture did not compile: " + compiled.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            long revision = book.revision();
            system.getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float before = cp();

            checkDisplacementFailure(castForResult(player, category, 0, 1, revision),
                    ProgramVmDiagnostic.BLOCK_DISPLACEMENT_SOURCE_AIR, "target");
            check(level.getBlockState(source).isAir() && level.getBlockState(end).isAir(),
                    "empty source altered blocks");

            set(source, Blocks.BEDROCK.defaultBlockState());
            checkDisplacementFailure(castForResult(player, category, 0, 2, revision),
                    ProgramVmDiagnostic.BLOCK_DISPLACEMENT_SOURCE_IMMOVABLE, "target");
            check(level.getBlockState(source).is(Blocks.BEDROCK), "immovable source was changed");

            set(source.below(), Blocks.STONE.defaultBlockState());
            set(source, Blocks.TORCH.defaultBlockState());
            checkDisplacementFailure(castForResult(player, category, 0, 3, revision),
                    ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_UNSUPPORTED, "direction");
            check(level.getBlockState(source).is(Blocks.TORCH) && level.getBlockState(end).isAir(),
                    "unsupported move altered the torch");

            set(source, Blocks.STONE.defaultBlockState());
            set(end, Blocks.COBBLESTONE.defaultBlockState());
            checkDisplacementFailure(castForResult(player, category, 0, 4, revision),
                    ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_OCCUPIED, "direction");
            check(level.getBlockState(end).is(Blocks.COBBLESTONE), "move replaced the obstructing block");
            set(end, Blocks.AIR.defaultBlockState());

            var armorStand = new net.minecraft.world.entity.decoration.ArmorStand(
                    level, end.getX() + 0.5, end.getY(), end.getZ() + 0.5);
            check(level.addFreshEntity(armorStand), "could not add landing obstruction");
            try {
                checkDisplacementFailure(castForResult(player, category, 0, 5, revision),
                        ProgramVmDiagnostic.BLOCK_DISPLACEMENT_DESTINATION_ENTITY, "direction");
            } finally {
                armorStand.discard();
            }
            checkDisplacementFailure(castForResult(player, category, 1, 6, revision),
                    ProgramVmDiagnostic.DISPLACEMENT_DIRECTION_ZERO, "direction");
            check(cp() == before && level.getBlockState(source).is(Blocks.STONE)
                            && level.getBlockState(end).isAir() && level.getEntitiesOfClass(falling, bounds).isEmpty(),
                    "rejected displacement changed blocks, spawned movement or spent CP");

            check(castForResult(player, category, 0, 7, revision).code() == AbilityProgramManager.ResultCode.OK
                            && cp() < before && level.getBlockState(source).isAir()
                            && level.getBlockState(end).isAir() && level.getEntitiesOfClass(falling, bounds).size() == 1,
                    "clear displacement did not start as controlled movement");
            helper.runAfterDelay(48, () -> guarded(() -> {
                check(level.getBlockState(source).isAir() && level.getBlockState(end).is(Blocks.STONE)
                                && level.getEntitiesOfClass(falling, bounds).isEmpty() && drainArithmeticResults().isEmpty(),
                        "accepted displacement did not actually place the source block, or reported again");
                checks.add("Accelerator single-block displacement: missing and immovable origin at #3/target; zero direction, obstructing block/entity and missing support at #3/direction; rejection preserved CP and blocks; clear run landed the stone two blocks away");
                set(end, Blocks.AIR.defaultBlockState());
                set(source, Blocks.STONE.defaultBlockState());
                check(castForResult(player, category, 0, 8, revision).code() == AbilityProgramManager.ResultCode.OK
                                && level.getBlockState(source).isAir() && level.getBlockState(end).isAir(),
                        "late obstruction fixture did not start");
                var moving = level.getEntitiesOfClass(falling, bounds);
                check(moving.size() == 1 && moving.getFirst().isNoGravity(),
                        "late obstruction fixture has no controlled falling block");
                var inFlight = moving.getFirst();
                set(end, Blocks.COBBLESTONE.defaultBlockState());
                helper.runAfterDelay(110, () -> guarded(() -> {
                    check(level.getBlockState(end).is(Blocks.COBBLESTONE)
                                    && !inFlight.isNoGravity() && drainArithmeticResults().isEmpty(),
                            "late obstruction was overwritten, did not release to gravity or reported twice");
                    inFlight.discard();
                    checks.add("Accelerator late obstruction: after a successful launch, the new block was not overwritten; the falling block was released to gravity without a second program result");
                    closePeer();
                    shockwaveRangeFeedback();
                }));
            }));
        }

        void shockwaveRangeFeedback() {
            var kind = ProgramTaskTemplates.Kind.ACCELERATOR_GUIDE_OWNED_NEARBY;
            open(kind, "shockwave-range-feedback");
            var player = peer.player();
            var category = kind.category();
            var definition = AbilityProgramDefinitions.require(category);
            var system = AbilitySystemServer.getSystem(player);
            var skill = org.academy.internal.common.ability.Skills.KINETIC_ENERGY_APPLIED.get();
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
            var entry = definition.editorCatalog().entries().stream()
                    .filter(node -> node.id().getPath().endsWith("entry/on_cast")).findFirst().orElseThrow();
            var action = AcademyCraft.academy("program/accelerator/action/kinetic_shockwave");
            var config = requireEntry(definition, action).defaultConfiguration().getAsJsonObject().deepCopy();
            config.addProperty("destroy_blocks", true);
            config.addProperty("radius", 6);
            var book = ProgramBook.empty(10);
            for (int slot = 0; slot < 2; slot++) {
                var point = player.position().add(0, 0, slot == 0 ? 24 : 25);
                var graph = new ProgramGraph(List.of(
                        new ProgramGraph.Node(0, entry.id(), 1, entry.defaultConfiguration()),
                        vectorNode(1, point.x, point.y, point.z),
                        vectorNode(2, 0, 0, 1), new ProgramGraph.Node(3, action, 1, config)),
                        List.of(waitArithmeticEdge(0, "flow", 3, "flow"),
                                waitArithmeticEdge(1, "vector", 3, "position"),
                                waitArithmeticEdge(2, "vector", 3, "direction")));
                var program = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                        "Shockwave caster boundary", category, graph, ProgramEditorLayout.EMPTY);
                var valid = definition.compile(program, requireType(definition, action).scope().requiredCapabilities());
                check(valid.valid(), "shockwave range fixture did not compile: " + valid.diagnostics());
                book = book.replaceSlot(slot, program);
            }
            var outside = BlockPos.containing(player.position().add(0, 0, 27));
            set(outside, Blocks.STONE.defaultBlockState());
            mentalSubject = Objects.requireNonNull(EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND));
            mentalSubject.setNoAi(true);
            mentalSubject.setNoGravity(true);
            mentalSubject.snapTo(player.position().add(0, 0, 26));
            check(level.addFreshEntity(mentalSubject), "could not spawn shockwave witness");
            system.getPlayerData(player.getUUID())
                    .setAbilityProgramBook(category.toString(), AbilityProgramManager.encodeStoredBook(book));
            float before = cp();
            float health = mentalSubject.getHealth();
            var rejected = castForResult(player, category, 1, 1, book.revision());
            check(rejected.type() == AbilityProgramManager.FeedbackType.ERROR
                            && rejected.vmDiagnostic() == ProgramVmDiagnostic.TARGET_OUT_OF_RANGE
                            && "position".equals(rejected.port())
                            && cp() == before && mentalSubject.getHealth() == health && level.getBlockState(outside).is(Blocks.STONE),
                    "a 25-block center must reject without damage, breaking, or CP");
            var accepted = castForResult(player, category, 0, 2, book.revision());
            check(accepted.code() == AbilityProgramManager.ResultCode.OK && cp() < before
                            && mentalSubject.getHealth() < health,
                    "a legal center at 24 blocks must damage outside the caster radius: " + describeMovementFeedback(List.of(accepted)));
            helper.runAfterDelay(12, () -> guarded(() -> {
                check(level.getBlockState(outside).isAir(), "shockwave did not break the 27-block witness");
                checks.add("Shockwave: center 25 rejected without payment; center 24 damaged a mob at 26 and broke a block at 27");
                finish();
            }));
        }

        private static void checkDisplacementFailure(AbilityProgramManager.ResultPacket packet,
                                                     ProgramVmDiagnostic reason, String port) {
            check(packet.type() == AbilityProgramManager.FeedbackType.ERROR
                            && packet.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                            && packet.nodeId() == 3 && packet.vmDiagnostic() == reason && port.equals(packet.port()),
                    "expected " + reason + " at " + port + "; got " + describeMovementFeedback(List.of(packet)));
        }

        private static void checkBeamFailure(AbilityProgramManager.ResultPacket packet,
                                             AbilityProgramManager.FeedbackType feedback, String port) {
            check(packet.type() == feedback && packet.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                            && packet.nodeId() == 3 && packet.vmDiagnostic() == ProgramVmDiagnostic.BEAM_AIM_POINTS_COINCIDE
                            && port.equals(packet.port()), "incorrect beam aim failure: " + describeMovementFeedback(List.of(packet)));
        }

        private AbilityProgramManager.ResultPacket castForResult(
                ServerPlayer player, Identifier category, int slot, int sequence, long revision
        ) {
            var request = new AbilityProgramManager.ExecutePacket(category, slot, sequence);
            request.setPacketListener(player.connection);
            AbilityProgramManager.Server.execute(request);
            var feedback = drainArithmeticResults();
            check(feedback.size() == 1 && feedback.getFirst().slot() == slot && feedback.getFirst().revision() == revision,
                    "unexpected recharge feedback for slot " + slot + ": " + describeMovementFeedback(feedback));
            return feedback.getFirst();
        }

        private static ProgramGraph.Node vectorNode(int id, double x, double y, double z) {
            var configuration = new JsonObject();
            configuration.addProperty("x", x);
            configuration.addProperty("y", y);
            configuration.addProperty("z", z);
            return new ProgramGraph.Node(id, CommonProgramNodeIds.VECTOR_CONSTRUCT, 1, configuration);
        }

        private static void checkMentaloutFailure(AbilityProgramManager.ResultPacket packet,
                                                   AbilityProgramManager.FeedbackType feedback, int node,
                                                   ProgramVmDiagnostic diagnostic, String port) {
            check(packet.type() == feedback && packet.code() == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                            && packet.nodeId() == node && packet.vmDiagnostic() == diagnostic && port.equals(packet.port()),
                    "Mental Out lost exact failure: " + describeMovementFeedback(List.of(packet)));
        }

        List<AbilityProgramManager.ResultPacket> drainArithmeticResults() {
            peer.player().connection.getConnection().flushChannel();
            return peer.drain().stream().map(CapturedProgramPlayer.Captured::packet)
                    .filter(AbilityProgramManager.ResultPacket.class::isInstance)
                    .map(AbilityProgramManager.ResultPacket.class::cast).toList();
        }

        ProgramGraph.Node waitArithmeticInteger(int id, int value) {
            var configuration = new JsonObject();
            configuration.addProperty("type", "integer");
            configuration.addProperty("value", Integer.toString(value));
            return new ProgramGraph.Node(id, CommonProgramNodeIds.SCALAR_CONSTANT, 1, configuration);
        }

        ProgramGraph.Edge waitArithmeticEdge(int from, String output, int to, String input) {
            return new ProgramGraph.Edge(new ProgramGraph.Endpoint(from, output), new ProgramGraph.Endpoint(to, input));
        }

        void mentalNoOpPreservesControl() {
            var seedKind = ProgramTaskTemplates.Kind.MENTALOUT_MENTAL_STUPOR;
            open(seedKind, "mental-preserve-no-op");
            var player = peer.player(); var system = AbilitySystemServer.getSystem(player);
            mentalSubject = Objects.requireNonNull(EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND));
            mentalSubject.setUUID(UUID.nameUUIDFromBytes("advanced-task-mental-subject".getBytes(StandardCharsets.UTF_8)));
            mentalSubject.snapTo(center.add(0, 0, 4)); mentalSubject.setNoGravity(true); mentalSubject.setPersistenceRequired();
            check(level.addFreshEntity(mentalSubject), "fixture mental subject did not enter the real world");
            check(new ServerProgramTargetResolver(player, 64, 128).lookTarget().orElseThrow() == mentalSubject,
                    "fixture did not actually aim at the living mental subject");
            var seed = recipe(seedKind); var definition = AbilityProgramDefinitions.require(seedKind.category());
            var compiled = definition.compile(seed, ProgramTaskTemplates.requiredCapabilities(definition, seedKind));
            check(compiled.valid(), "real prior mental action did not compile");
            var seedInvocation = invocation(seed);
            var started = PrecisionOperationRuntime.execute(player, 0, Objects.requireNonNull(compiled.program()), false, 1, seedInvocation);
            lastExecution = started; lastInvocation = seedInvocation;
            check(started.state() == PrecisionOperationRuntime.ExecutionState.STARTED,
                    "prior real mental control did not start: " + started);
            var beforeLease = MentalControlRuntime.inspect(mentalSubject, ControlCapability.FREEZE_AI).orElseThrow();
            check(beforeLease.controllerId().equals(player.getUUID()), "real prior lease belongs to another controller");
            check(MentaloutControlContext.subjects(player).isEmpty(), "independent stupor unexpectedly populated the intervention roster");
            float occupied = system.getPlayerOccupiedCP(player.getUUID()), available = cp();
            check(occupied > 0, "prior real mental action must have a measurable CP occupation");

            var noOp = recipe(ProgramTaskTemplates.Kind.MENTALOUT_ROSTER_GUARD); var noOpInvocation = invocation(noOp);
            check(execute(noOp, noOpInvocation), "same-slot explicit false/STOP must complete without replacing the prior control");
            assertBranch(noOpInvocation, "false");
            var afterLease = MentalControlRuntime.inspect(mentalSubject, ControlCapability.FREEZE_AI).orElseThrow();
            check(beforeLease.equals(afterLease), "same-slot no-op replaced, shortened or closed the actual prior lease");
            check(system.getPlayerOccupiedCP(player.getUUID()) == occupied && cp() == available,
                    "same-slot no-op changed existing CP occupation or available CP");
            observeFlow(seed, seedInvocation);
            observeFlow(noOp, noOpInvocation);
            cases.add(Map.of("name", "mental_no_op_preserves_same_slot_control", "passed", true,
                    "seed_execution", started, "execution", lastExecution, "prior_lease", beforeLease,
                    "retained_lease", afterLease, "occupied_cp", occupied, "available_cp", available,
                    "flow_trace", noOpInvocation.runTrace().steps()));
            checks.add("Real same-slot stupor lease and CP occupation survived the empty-roster false/STOP graph unchanged");
            closePeer();
            check(MentalControlRuntime.inspect(mentalSubject, ControlCapability.FREEZE_AI).isEmpty(),
                    "fixture cleanup failed to release the original real mental control");
            mentalSubject.discard(); mentalSubject = null;
        }

        void open(ProgramTaskTemplates.Kind kind, String name) {
            check(peer == null, "fixture peer still owned");
            peer = CapturedProgramPlayer.create(level, UUID.nameUUIDFromBytes(("advanced-task-" + name).getBytes(StandardCharsets.UTF_8)),
                    "task-peer", center);
            var player = peer.player(); player.setGameMode(GameType.SURVIVAL);
            player.noPhysics = true; player.setNoGravity(true); player.setYRot(0); player.setXRot(0); player.setYHeadRot(0);
            var system = AbilitySystemServer.getSystem(player);
            system.setPlayerAbilityCategory(player.getUUID(), category(kind)); system.setPlayerLevel(player.getUUID(), 5);
            system.setPlayerBaseMaxCP(player.getUUID(), 100_000); system.setPlayerAvailableCP(player.getUUID(), 100_000);
            system.setPlayerStatus(player.getUUID(), org.academy.api.common.data.AbilityData.Status.NORMAL);
            for (var capability : ProgramTaskTemplates.requiredCapabilities(AbilityProgramDefinitions.require(kind.category()), kind)) {
                var skill = org.academy.api.common.registries.Registries.SKILLS.get(capability).orElseThrow().value();
                system.addPlayerSkill(player, skill.getKeyString());
                if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
                check(skill.isEnabled(player), "fixture did not really learn/enable " + capability);
            }
            peer.drain();
        }

        AbilityProgram recipe(ProgramTaskTemplates.Kind kind) {
            var definition = AbilityProgramDefinitions.require(kind.category());
            return ProgramTaskTemplates.create(new AbilityProgram(1, UUID.randomUUID(), kind.name(), kind.category(),
                    ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY), definition, ProgramTaskTemplates.requiredCapabilities(definition, kind), kind);
        }
        boolean execute(AbilityProgram program, ProgramInvocationContext invocation) {
            programs.put(program.id(), program);
            lastInvocation = invocation; lastExecution = null; lastRejection = null;
            var definition = AbilityProgramDefinitions.require(program.category());
            var capabilities = new HashSet<Identifier>();
            program.graph().nodes().forEach(node -> capabilities.addAll(requireType(definition, node.type()).scope().requiredCapabilities()));
            var compiled = definition.compile(program, capabilities);
            check(compiled.valid(), "real execution recipe did not compile: " + compiled.diagnostics());
            var player = peer.player();
            return switch (program.category().getPath()) {
                case "accelerator" -> {
                    var result = AcceleratorProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation);
                    lastExecution = executionDetails(result.vmResult(), result.transactionResult()); yield result.successful();
                }
                case "electromaster" -> {
                    var result = ElectromasterProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation);
                    lastExecution = executionDetails(result.vmResult(), result.transactionResult()); yield result.successful();
                }
                case "aeromanip" -> {
                    var result = AeromanipProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation);
                    lastExecution = executionDetails(result.vmResult(), result.transactionResult()); yield result.successful();
                }
                case "teleport" -> {
                    var result = TeleportProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation);
                    lastExecution = executionDetails(result.vmResult(), result.transactionResult()); yield result.successful();
                }
                case "meltdowner" -> {
                    var result = MeltdownerProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation);
                    lastExecution = executionDetails(result.vmResult(), result.transactionResult()); yield result.successful();
                }
                case "darkmatter" -> {
                    var result = DarkmatterProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation);
                    lastExecution = executionDetails(result.vmResult(), result.transactionResult()); yield result.successful();
                }
                case "mentalout" -> {
                    var result = PrecisionOperationRuntime.execute(player, 0, Objects.requireNonNull(compiled.program()), false, 1, invocation);
                    lastExecution = result;
                    yield result.state() == PrecisionOperationRuntime.ExecutionState.COMPLETED;
                }
                default -> throw new IllegalArgumentException("unsupported fixture category");
            };
        }
        static int disassemblyNode(AbilityProgram program) {
            var type = org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramNodeIds.DISASSEMBLE;
            return program.graph().nodes().stream().filter(node -> node.type().equals(type))
                    .findFirst().orElseThrow().id();
        }

        void assertDisassemblyVisited(AbilityProgram program, ProgramInvocationContext invocation) {
            int node = disassemblyNode(program);
            check(invocation.runTrace().steps().stream().anyMatch(step -> step.nodeId() == node),
                    "expected to reach the disassembly node; trace=" + invocation.runTrace().steps());
        }

        void assertBranch(ProgramInvocationContext invocation, String branch) {
            check(invocation.runTrace().steps().stream().anyMatch(step -> step.flowOutput().equals(branch)),
                    "expected actual " + branch + " branch, trace=" + invocation.runTrace().steps());
        }
        void record(String name, ProgramInvocationContext invocation, boolean passed) {
            observeFlow(programs.get(invocation.programId()), invocation);
            cases.add(Map.of("name", name, "passed", passed, "initial_execution_result", lastExecution,
                    "flow_trace", invocation.runTrace().steps()));
        }
        void observeFlow(AbilityProgram program, ProgramInvocationContext invocation) {
            observeFlow(program, invocation.runTrace().steps());
        }
        void observeFlow(AbilityProgram program, List<ProgramRunTrace.Step> steps) {
            var ids = steps.stream().map(ProgramRunTrace.Step::nodeId)
                    .collect(java.util.stream.Collectors.toSet());
            var observed = observedFlow.computeIfAbsent(program.category(), _ -> new HashSet<>());
            program.graph().nodes().stream().filter(node -> ids.contains(node.id())).map(ProgramGraph.Node::type)
                    .forEach(observed::add);
        }

        Map<String, Object> coverage() {
            var result = new TreeMap<String, Object>();
            for (var definition : AbilityProgramDefinitions.all()) {
                var category = definition.category();
                var observed = observedFlow.getOrDefault(category, Set.of());
                var entries = definition.editorCatalog().entries();
                var authorable = new TreeSet<String>();
                var missing = new TreeSet<String>();
                var otherExecutable = new TreeMap<String, Set<String>>();
                var unobserved = new TreeSet<String>();
                for (var entry : entries) {
                    var id = entry.id();
                    var status = entry.presentationStatus();
                    boolean hasExecutor = definition.executors().find(id) != null;
                    if (status == PresentationStatus.AVAILABLE && hasExecutor) {
                        authorable.add(id.toString());
                        if (!observed.contains(id)) unobserved.add(id.toString());
                    } else if (status == PresentationStatus.AVAILABLE && entry.type().role() != ProgramNodeRole.ENTRY) {
                        missing.add(id.toString());
                    } else if (hasExecutor) {
                        otherExecutable.computeIfAbsent(status.name(), _ -> new TreeSet<>()).add(id.toString());
                    }
                }
                result.put(category.toString(), Map.of(
                        "authorable_with_executor", authorable,
                        "available_without_executor_excluding_entries", missing,
                        "non_authorable_with_executor_by_status", otherExecutable,
                        "observed_flow_in_asserted_scenarios", observed.stream().map(Identifier::toString).sorted().toList(),
                        "authorable_not_observed_as_flow_in_this_suite", unobserved));
            }
            return result;
        }

        Map<String, Object> executionDetails(ProgramVmResult vm, Optional<ProgramActionTransaction.Result> transaction) {
            var details = new LinkedHashMap<String, Object>(); details.put("vm", vm);
            details.put("transaction_present", transaction.isPresent());
            transaction.ifPresent(result -> {
                var settled = new LinkedHashMap<String, Object>(); settled.put("successful", result.successful());
                settled.put("state", result.state()); settled.put("phase", result.phase()); settled.put("node_id", result.nodeId());
                settled.put("rollback_failures", result.rollbackFailures());
                var chain = new ArrayList<String>();
                for (var cause = result.cause(); cause != null && chain.size() < 4; cause = cause.getCause()) {
                    chain.add(cause.toString());
                    if (lastRejection == null && cause instanceof ProgramActionRejection rejection) {
                        lastRejection = rejection.reason();
                        settled.put("rejection", lastRejection);
                    }
                }
                settled.put("causes", chain); details.put("transaction", settled);
            });
            return details;
        }
        float cp() { return AbilitySystemServer.getSystem(peer.player()).getPlayerAvailableCP(peer.player().getUUID()); }
        BlockPos sightBlock(int distance) { return BlockPos.containing(center.add(0, peer.player().getEyeHeight(), distance)); }
        void set(BlockPos pos, BlockState state) {
            restored.putIfAbsent(pos.immutable(), level.getBlockState(pos)); level.setBlock(pos, state, 3);
        }
        void clearBlocks() { restored.forEach((pos, state) -> level.setBlock(pos, state, 3)); restored.clear(); }
        void closePeer() {
            if (peer == null) return;
            ServerProgramScheduler.cancelOwner(level.getServer(), peer.player().getUUID());
            PrecisionOperationRuntime.releaseController(peer.player()); peer.close(); peer = null;
        }
        void cleanup() {
            closePeer();
            if (fixtureNozzle != null) { fixtureNozzle.discard(); fixtureNozzle = null; }
            for (var reference : fixtureStructures) StructureTransactions.discard(level.getServer(), reference);
            fixtureStructures.clear();
            clearBlocks();
            if (mentalSubject != null) { mentalSubject.discard(); mentalSubject = null; }
            var storage = level.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
            for (var chunk : tickets) storage.removeTicket(chunk.pack(), new Ticket(NativeStructureTickets.ACTIVE.get(), NativeStructureTickets.TICKET_LEVEL));
            tickets.clear();
        }
        void finish() {
            finished = true; write(true, null); cleanup(); helper.succeed();
        }
        void guarded(Runnable action) {
            if (finished) return;
            try { action.run(); }
            catch (Throwable failure) {
                finished = true; try { write(false, failure); } finally { cleanup(); }
                helper.fail("Advanced editable tasks: " + failure);
            }
        }
        void write(boolean passed, Throwable failure) {
            var report = new LinkedHashMap<String, Object>();
            report.put("passed", passed); report.put("checks", checks); report.put("cases", cases);
            report.put("coverage_scope", "Flow trace only; a data or query node can execute without an observable flow step.");
            report.put("coverage_by_category", coverage());
            report.put("scope", suite == Suite.TEMPLATE_SPIN
                    ? List.of("Real Accelerator factor center-motion template; angular motion and control release")
                    : suite == Suite.TELEPORT_DESTINATION
                    ? List.of("Manual self-teleport cast; exact obstacle with safe fallback versus unsafe neighborhood")
                    : suite == Suite.RECHARGE
                    ? List.of("Manual execute packet; wireless storage energy transfer and CP at/below the threshold")
                    : suite == Suite.OWNED_STRUCTURE
                    ? List.of("Actual cast and physical backend; caster-owned capture and foreign-owned control; explicit forward displacement")
                    : List.of("Actual registered fixture ServerPlayer, production category execution bridges, world queries, transactions and natural WAIT scheduler",
                    "Seven negative branches; real teleport and block disassembly success; CP rejection; edited graph WAIT target snapshot; same-slot real mental lease and CP preservation",
                    "Three structure-control templates exercise empty-selection exits, not positive native/Sable physical group control",
                    "Fixture players/chunks/blocks are isolated; no real user save is touched"));
            if (failure != null) {
                report.put("failure", failure.toString());
                if (lastExecution != null) report.put("last_execution_result", lastExecution);
                if (lastInvocation != null) report.put("last_flow_trace", lastInvocation.runTrace().steps());
            }
            try { Files.writeString(level.getServer().getWorldPath(LevelResource.ROOT).resolve("precision-advanced-tasks.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n"); }
            catch (java.io.IOException io) { throw new IllegalStateException(io); }
        }
    }

    private static ProgramEditorNodeCatalog.Entry requireEntry(AbilityProgramDefinition definition, Identifier id) {
        return Objects.requireNonNull(definition.editorCatalog().entry(id), id::toString);
    }

    private static ProgramNodeType<?> requireType(AbilityProgramDefinition definition, Identifier id) {
        return Objects.requireNonNull(definition.nodeLookup().find(id), id::toString);
    }

    private static ProgramInvocationContext invocation(AbilityProgram program) {
        return new ProgramInvocationContext(program.id(), 0, null, null, 0, null, null, null);
    }
    private static AbilityProgram addWaitAfterSample(AbilityProgram program) {
        var sampleType = AcademyCraft.academy("program/core/state/factor_sample");
        int sample = program.graph().nodes().stream().filter(node -> node.type().equals(sampleType))
                .findFirst().orElseThrow().id();
        var flow = program.graph().edges().stream().filter(edge -> edge.from().equals(new ProgramGraph.Endpoint(sample, "flow")))
                .findFirst().orElseThrow();
        int wait = program.graph().nodes().stream().mapToInt(ProgramGraph.Node::id).max().orElseThrow() + 1;
        var nodes = new ArrayList<>(program.graph().nodes());
        var edges = new ArrayList<>(program.graph().edges());
        var config = new JsonObject(); config.addProperty("type", "integer"); config.addProperty("value", "2");
        nodes.add(new ProgramGraph.Node(wait, CommonProgramNodeIds.WAIT, 1, new JsonObject()));
        nodes.add(new ProgramGraph.Node(wait + 1, CommonProgramNodeIds.SCALAR_CONSTANT, 1, config));
        edges.remove(flow);
        edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(sample, "flow"), new ProgramGraph.Endpoint(wait, "flow")));
        edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(wait, "flow"), flow.to()));
        edges.add(new ProgramGraph.Edge(new ProgramGraph.Endpoint(wait + 1, "value"), new ProgramGraph.Endpoint(wait, "ticks")));
        return new AbilityProgram(program.schemaVersion(), program.id(), program.name(), program.category(), new ProgramGraph(nodes, edges), program.editorLayout());
    }
    private static AbilityCategory category(ProgramTaskTemplates.Kind kind) {
        return switch (kind.category().getPath()) {
            case "accelerator" -> AbilityCategories.ACCELERATOR.get(); case "electromaster" -> AbilityCategories.ELECTROMASTER.get();
            case "aeromanip" -> AbilityCategories.AEROMANIP.get(); case "teleport" -> AbilityCategories.TELEPORT.get();
            case "meltdowner" -> AbilityCategories.MELTDOWNER.get(); case "darkmatter" -> AbilityCategories.DARKMATTER.get();
            case "mentalout" -> AbilityCategories.MENTALOUT.get(); default -> throw new IllegalArgumentException();
        };
    }
    private static void check(boolean value, String detail) { if (!value) throw new AssertionError(detail); }
    private static final class TemplateSpinInstance extends GameTestInstance {
        static final MapCodec<TemplateSpinInstance> CODEC = TestData.CODEC.xmap(TemplateSpinInstance::new, TemplateSpinInstance::info);
        TemplateSpinInstance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { new Scenario(helper).start(Suite.TEMPLATE_SPIN); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Factor template spin"); }
    }

    private static final class TeleportDestinationInstance extends GameTestInstance {
        static final MapCodec<TeleportDestinationInstance> CODEC =
                TestData.CODEC.xmap(TeleportDestinationInstance::new, TeleportDestinationInstance::info);
        TeleportDestinationInstance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { new Scenario(helper).start(Suite.TELEPORT_DESTINATION); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Self-teleport fallback and rejection"); }
    }

    private static final class RechargeInstance extends GameTestInstance {
        static final MapCodec<RechargeInstance> CODEC = TestData.CODEC.xmap(RechargeInstance::new, RechargeInstance::info);
        RechargeInstance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { new Scenario(helper).start(Suite.RECHARGE); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Low-battery recharge transfer and threshold"); }
    }

    private static final class OwnedMovementInstance extends GameTestInstance {
        static final MapCodec<OwnedMovementInstance> CODEC = TestData.CODEC.xmap(OwnedMovementInstance::new, OwnedMovementInstance::info);
        OwnedMovementInstance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { new Scenario(helper).start(Suite.OWNED_STRUCTURE); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Owned structure group movement"); }
    }

    private static final class DeferredInstance extends GameTestInstance {
        static final MapCodec<DeferredInstance> CODEC = TestData.CODEC.xmap(DeferredInstance::new, DeferredInstance::info);
        DeferredInstance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { new Scenario(helper).start(Suite.DEFERRED); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Manual delayed precision error feedback"); }
    }

    private static final class Instance extends GameTestInstance {
        static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { new Scenario(helper).start(Suite.ADVANCED); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Seven editable advanced ability tasks and real target snapshots"); }
    }
}
