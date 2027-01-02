package org.academy.internal.common.sublevel;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.TriState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.AcademyCraft;
import org.academy.api.common.structure.*;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.internal.common.structure.space.NativeStructureBreakDrops;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.academy.internal.common.util.ServerHost;
import org.jspecify.annotations.Nullable;
import java.util.*;
import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

public final class SubLevelInteractionController implements StructureInteractionController {
    private static final long LEASE_TICKS = 10L;
    private static final long PROGRESS_HEARTBEAT_TICKS = 20L;
    private static final double OBSERVER_RANGE_SQUARED = 64.0 * 64.0;
    private static final int MAX_OBSERVERS = 24;

    private final Map<MinecraftServer, ServerSessions> servers = new WeakHashMap<>();
    private long generatedRequestId;

    private static MiningReceipt rejected(long requestId, String detail) {
        return new MiningReceipt(Math.max(0, requestId), 0, null, MiningStatus.REJECTED, 0, -1, detail);
    }

    private static ActionReceipt actionRejected(long requestId, String detail) {
        return new ActionReceipt(Math.max(0, requestId), null, ActionStatus.REJECTED, List.of(), false, false, detail);
    }

    private static Target target(StructureHit hit) {
        return new Target(hit.block(), hit.runtimeId(), hit.geometryRevision());
    }

    private static void requireActor(ServerPlayer actor) {
        Objects.requireNonNull(actor, "actor");
        var server = actor.serverLevel().getServer();
        if (server == null || !server.isSameThread()) {
            throw new IllegalStateException("SubLevel interactions require the owning server thread");
        }
    }

    public boolean restorationBusy(ServerLevel host, StructureRef reference) {
        var state = servers.get(host.getServer());
        if (state == null) return false;
        for (var session : state.active.values()) {
            if (!session.finished && session.host == host && session.reference.equals(reference)
                    && host.getServer().getTickCount() - session.lastHoldTick <= LEASE_TICKS) return true;
        }
        for (var entry : state.menus.entrySet()) {
            var actor = entry.getKey();
            var menu = entry.getValue();
            if (actor.level() == host && actor.containerMenu == menu.menu()
                    && menu.id().value().equals(reference.id())) return true;
        }
        return false;
    }

    public synchronized long nextRequestId() {
        return generatedRequestId = Math.max(generatedRequestId + 1, 1);
    }

    @Override
    public MiningReceipt mine(ServerPlayer actor, @Nullable MiningRequest request) {
        requireActor(actor);
        if (request == null || request.requestId() <= 0) {
            return rejected(0, "invalid_request");
        }
        var server = actor.serverLevel().getServer();
        var state = servers(server);
        var current = state.active.get(actor);
        if (request.action() == MiningAction.ABORT) {
            if (current == null || current.requestId != request.requestId()) {
                return new MiningReceipt(request.requestId(), 0, null, MiningStatus.ABORTED, 0, -1, "no_session");
            }
            var edit = new SubLevelEdit(current.runtime, current.subLevel, actor, current.observation, InteractionHand.MAIN_HAND);
            edit.call(() -> CommonHooks.onLeftClickBlock(actor, edit.plotHit().getBlockPos(), current.observation.localFace(),
                    ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK));
            edit.finish(true);
            end(current, MiningStatus.ABORTED, null);
            return terminalReceipt(current, MiningStatus.ABORTED);
        }
        if (request.action() == MiningAction.CONTINUE) {
            if (current == null || current.requestId != request.requestId()) {
                return new MiningReceipt(request.requestId(), 0, null, MiningStatus.ABORTED, 0, -1, "no_session");
            }
            var next = request.observation();
            if (current.mustStop(actor) || next != null && (!next.block().equals(current.observation.block())
                    || !next.runtimeId().equals(current.runtimeId)
                    || next.geometryRevision() != current.observation.geometryRevision())) {
                end(current, MiningStatus.ABORTED, null);
                return terminalReceipt(current, MiningStatus.ABORTED);
            }
            current.hold(server.getTickCount());
            if (request.observation() != null) current.observation = request.observation();
            return receipt(current, current.progress > 0 ? MiningStatus.PROGRESS : MiningStatus.STARTED,
                    current.stage);
        }
        long highest = state.highest.getOrDefault(actor, 0L);
        if (request.requestId() <= highest) {
            return new MiningReceipt(request.requestId(), 0, null, MiningStatus.REJECTED, 0, -1, "stale_request");
        }
        state.highest.put(actor, request.requestId());
        if (current != null) end(current, MiningStatus.ABORTED, null);
        if (SubLevelMiningRules.menuUnavailable(actor)) {
            return new MiningReceipt(request.requestId(), 0, null, MiningStatus.REJECTED, 0, -1, "actor_busy");
        }
        var hit = validateTarget(actor, request.observation());
        if (hit == null) {
            return new MiningReceipt(request.requestId(), 0, null, MiningStatus.REJECTED, 0, -1, "target_invalid");
        }
        var runtime = SubLevelServer.runtime(actor.serverLevel()).orElse(null);
        var id = SubLevelStructureRefs.id(hit.block().structure()).orElse(null);
        var subLevel = runtime == null || id == null ? null : runtime.get(id).orElse(null);
        StructureHandle handle = SubLevelQueries.resolveForInteraction(server, hit.block().structure()).orElse(null);
        if (runtime == null || subLevel == null || handle == null) {
            return new MiningReceipt(request.requestId(), 0, null, MiningStatus.REJECTED, 0, -1, "structure_unavailable");
        }
        var plot = subLevel.plot();
        var local = hit.block().localPosition();
        var plotPosition = runtime.storage().worldPosition(plot, local);
        var blockEntity = runtime.storage().blockEntity(plot, local);
        var blockState = runtime.storage().blockState(plot, local);
        if (!SubLevelMiningRules.canMine(actor, runtime.storage().level(), plotPosition, blockState, blockEntity)) {
            return new MiningReceipt(request.requestId(), 0, null, MiningStatus.REJECTED, 0, -1, "not_mineable");
        }
        StructureBlockData before;
        try {
            before = handle.world().read(local);
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            return new MiningReceipt(request.requestId(), 0, null, MiningStatus.REJECTED, 0, -1, "content_unavailable");
        }
        boolean[] allowed = {true};
        StructureContexts.run(handle, context -> {
            var event = new StructureMiningEvent(actor, hit, context, StructureMiningEvent.Phase.START,
                    before, actor.getMainHandItem());
            if (NeoForge.EVENT_BUS.post(event).isCanceled()) allowed[0] = false;
        });
        if (!allowed[0]) {
            return new MiningReceipt(request.requestId(), 0, null, MiningStatus.REJECTED, 0, -1, "protection");
        }
        var edit = new SubLevelEdit(runtime, subLevel, actor, hit, InteractionHand.MAIN_HAND);
        boolean started = StructureContexts.call(handle, context -> edit.call(() -> {
            var click = CommonHooks.onLeftClickBlock(actor, plotPosition, hit.localFace(),
                    ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            if (click.isCanceled() || click.getUseItem().isFalse()) return false;
            if (!actor.getAbilities().instabuild) {
                var level = runtime.storage().level();
                EnchantmentHelper.onHitBlock(level, actor.getMainHandItem(), actor, actor, EquipmentSlot.MAINHAND,
                        Vec3.atCenterOf(plotPosition), blockState, item -> actor.onEquippedItemBroken(item, EquipmentSlot.MAINHAND));
                if (click.getUseBlock() != TriState.FALSE) blockState.attack(level, plotPosition, actor);
            }
            return true;
        }));
        edit.finish(started);
        if (!started || runtime.storage().blockState(plot, local) != blockState
                || subLevel.geometryRevision() != hit.geometryRevision())
            return rejected(request.requestId(), "attack_changed");
        var session = new Session(actor, runtime, subLevel, hit, request.requestId(), before, blockEntity,
                actor.getMainHandItem(), actor.getInventory().selected,
                actor.gameMode.getGameModeForPlayer(), server.getTickCount());
        state.active.put(actor, session);
        if (actor.getAbilities().instabuild) {
            session.progress = 1.0;
            var terminal = finishMining(session, hit);
            end(session, terminal.status(), null);
            return terminal;
        }
        return receipt(session, MiningStatus.STARTED, 0);
    }

    @Override
    public void tick(MinecraftServer server, Feedback feedback) {
        Objects.requireNonNull(server, "server");
        if (!server.isSameThread()) throw new IllegalStateException("SubLevel interactions require the server thread");
        var state = servers.get(server);
        if (state == null) return;
        state.menus.entrySet().removeIf(entry -> entry.getKey().containerMenu != entry.getValue().menu());
        if (state.active.isEmpty()) return;
        long now = server.getTickCount();
        for (var session : new ArrayList<>(state.active.values())) {
            var actor = session.actor;
            if (actor.hasDisconnected() || actor.isRemoved() || !actor.isAlive()
                    || actor.level() != session.host || actor.containerMenu != actor.inventoryMenu
                    || actor.isUsingItem() || !actor.connection.isAcceptingMessages()) {
                end(session, MiningStatus.ABORTED, feedback);
                continue;
            }
            if (now - session.lastHoldTick > LEASE_TICKS) {
                end(session, MiningStatus.ABORTED, feedback);
                continue;
            }
            if (!SubLevelMiningRules.sameTool(actor.getMainHandItem(), session.tool)
                    || actor.getInventory().selected != session.slot
                    || actor.gameMode.getGameModeForPlayer() != session.gameType) {
                end(session, MiningStatus.ABORTED, feedback);
                continue;
            }
            var validated = validateTarget(actor, session.observation);
            var runtime = SubLevelServer.runtime(session.host).orElse(null);
            if (validated == null || runtime == null || session.mismatches(actor, validated, runtime)) {
                end(session, MiningStatus.ABORTED, feedback);
                continue;
            }
            session.observation = validated;
            var plotPosition = runtime.storage().worldPosition(session.subLevel.plot(), session.local);
            var blockState = runtime.storage().blockState(session.subLevel.plot(), session.local);
            float delta = blockState.getDestroyProgress(actor, runtime.storage().level(), plotPosition);
            if (Float.isNaN(delta) || delta < 0) {
                end(session, MiningStatus.ABORTED, feedback);
                continue;
            }
            session.progressTicks++;
            double previousProgress = session.progress;
            session.progress = Math.min(1.0, (float) session.progress + delta);
            int stage = Math.min(9, (int) (session.progress * 10.0));
            boolean changed = stage != session.stage;
            session.stage = stage;
            if (session.progress >= 1.0) {
                var terminal = finishMining(session, validated);
                end(session, terminal.status(), feedback);
            } else if (changed || now - session.lastPublished >= PROGRESS_HEARTBEAT_TICKS) {
                publish(session, session.progress > previousProgress ? MiningStatus.PROGRESS : MiningStatus.STARTED,
                        feedback);
            }
        }
    }

    @Override
    public ActionReceipt place(ServerPlayer actor, @Nullable ActionRequest request) {
        if (request == null || !(actor.getItemInHand(request.hand()).getItem() instanceof BlockItem))
            return actionRejected(request == null ? 0 : request.requestId(), "not_a_block");
        return use(actor, request);
    }

    @Override
    public ActionReceipt use(ServerPlayer actor, @Nullable ActionRequest request) {
        requireActor(actor);
        if (request == null) return actionRejected(0, "invalid_request");
        long sequence = request.requestId();
        if (SubLevelMiningRules.menuUnavailable(actor) || SubLevelInteractionSpace.current() != null)
            return actionRejected(sequence, "actor_busy");
        var hit = validateTarget(actor, request.observation());
        if (hit == null) return actionRejected(sequence, "target_invalid");
        var runtime = SubLevelServer.runtime(actor.serverLevel()).orElseThrow();
        var id = SubLevelStructureRefs.id(hit.block().structure()).orElseThrow();
        var body = runtime.get(id).orElseThrow();
        var storage = runtime.storage();
        var level = storage.level();
        var local = hit.block().localPosition();
        var hand = request.hand();
        var stack = actor.getItemInHand(hand);
        if (!stack.isItemEnabled(level.enabledFeatures()) || level.captureBlockSnapshots
                || level.restoringBlockSnapshots || !level.capturedBlockSnapshots.isEmpty())
            return actionRejected(sequence, "unavailable");
        if (!PlotLayout.spacious(body.plot()) && stack.getItem() instanceof BlockItem
                && !runtime.prepareEdit(id, local, 0, 0)) return actionRejected(sequence, "migration_failed");
        var handle = new SubLevelStructureHandle(body, storage, hit.block().structure().dimension());
        var edit = new SubLevelEdit(runtime, body, actor, hit, hand);
        var plotHit = edit.plotHit();
        actor.resetLastActionTime();
        InteractionResult result;
        try {
            result = StructureContexts.call(handle, context -> edit.call(() -> {
                return actor.gameMode.useItemOn(actor, level, stack, hand, plotHit);
            }));
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.error("SubLevel interaction failed for {}", hit.block(), failure);
            result = InteractionResult.FAIL;
        } finally {
            level.captureBlockSnapshots = false;
            level.restoringBlockSnapshots = false;
            level.capturedBlockSnapshots.clear();
        }
        var changed = edit.finish(result.consumesAction());
        if (result == InteractionResult.FAIL) return actionRejected(sequence, "use_failed");
        if (!result.consumesAction())
            return new ActionReceipt(sequence, target(hit), ActionStatus.PASS, changed, false, false, "pass");
        rememberMenu(actor, id, local);
        if (result.shouldSwing()) actor.swing(hand);
        return new ActionReceipt(sequence, target(hit), ActionStatus.APPLIED, changed,
                result.shouldSwing(), false, "used");
    }

    public void pick(ServerPlayer actor, StructureHit observation, boolean includeData) {
        requireActor(actor);
        if (SubLevelMiningRules.menuUnavailable(actor)) return;
        var hit = validateTarget(actor, observation);
        if (hit == null) return;
        var runtime = SubLevelServer.runtime(actor.serverLevel()).orElseThrow();
        var body = runtime.get(new SubLevelId(hit.block().structure().id())).orElseThrow();
        var storage = runtime.storage();
        var position = storage.worldPosition(body.plot(), hit.block().localPosition());
        var level = storage.level();
        var state = level.getBlockState(position);
        boolean copy = includeData && actor.hasInfiniteMaterials();
        var offset = position.subtract(hit.block().localPosition());
        var target = new BlockHitResult(hit.localPoint().add(Vec3.atLowerCornerOf(offset)), hit.localFace(),
                position, hit.inside());
        var stack = state.getCloneItemStack(target, level, position, actor);
        if (stack.isEmpty()) return;
        var entity = copy ? level.getBlockEntity(position) : null;
        if (entity != null) {
            var tag = entity.saveCustomAndMetadata(level.registryAccess());
            entity.removeComponentsFromTag(tag);
            BlockItem.setBlockEntityData(stack, entity.getType(), tag);
            stack.applyComponents(entity.collectComponents());
        }
        var inventory = actor.getInventory();
        if (actor.hasInfiniteMaterials()) {
            inventory.setPickedItem(stack);
        } else {
            int slot = inventory.findSlotMatchingItem(stack);
            if (slot < 0) return;
            if (Inventory.isHotbarSlot(slot)) inventory.selected = slot;
            else inventory.pickSlot(slot);
        }
        actor.inventoryMenu.broadcastChanges();
        actor.connection.send(new ClientboundSetCarriedItemPacket(inventory.selected));
    }

    Map<SubLevelId, Set<BlockPos>> openChests(SubLevelRuntime runtime) {
        var sessions = servers.get(runtime.host().getServer());
        if (sessions == null) return Map.of();
        var opened = new HashMap<SubLevelId, Set<BlockPos>>();
        for (var player : runtime.host().players()) {
            var open = sessions.menus.get(player);
            if (open == null || player.containerMenu != open.menu() || !(open.menu() instanceof ChestMenu)
                    || runtime.get(open.id()).isEmpty()) continue;
            if (org.academy.internal.common.structure.space.NativeStructureView.isSingleChestState(
                    runtime.view(open.id()).getBlockState(open.local()))) {
                opened.computeIfAbsent(open.id(), ignored -> new HashSet<>()).add(open.local());
            }
        }
        opened.replaceAll((id, positions) -> Set.copyOf(positions));
        return opened;
    }

    public List<ServerPlayer> viewers(ServerLevel level, BlockPos position) {
        var sessions = servers.get(level.getServer());
        if (sessions == null || sessions.menus.isEmpty()) return List.of();
        var viewers = new ArrayList<ServerPlayer>();
        for (var entry : sessions.menus.entrySet()) {
            var open = entry.getValue();
            var actor = entry.getKey();
            if (actor.containerMenu == open.menu && open.position().distManhattan(position) <= 1
                    && !actor.isSpectator() && menuRange(actor, position, 4).orElse(false)) viewers.add(actor);
        }
        return viewers;
    }

    public Optional<Boolean> menuRange(ServerPlayer actor, BlockPos position, double buffer) {
        if (actor.containerMenu == actor.inventoryMenu || !actor.level().getServer().isSameThread())
            return Optional.empty();
        var sessions = servers.get(actor.level().getServer());
        var open = sessions == null ? null : sessions.menus.get(actor);
        if (open == null || open.menu() != actor.containerMenu || open.position().distManhattan(position) > 1)
            return Optional.empty();
        var runtime = SubLevelServer.runtime(actor.serverLevel()).orElse(null);
        var body = runtime == null ? null : runtime.get(open.id()).orElse(null);
        if (body == null || !SubLevelServer.published(body) || PayloadIsolation.denied(runtime.storage().level(), position))
            return Optional.of(false);
        var local = open.local().offset(position.subtract(open.position()));
        var eye = body.pose().worldToLocalPoint(actor.getEyePosition());
        double reach = actor.blockInteractionRange() + buffer;
        return Optional.of(new AABB(local).distanceToSqr(eye) < reach * reach);
    }

    @Override
    public void cancelActor(@Nullable ServerPlayer actor, CancelReason reason, Feedback feedback) {
        if (actor == null) return;
        var server = actor.serverLevel().getServer();
        var state = servers.get(server);
        if (state == null) return;
        var session = state.active.get(actor);
        if (session != null) end(session, MiningStatus.ABORTED, feedback);
        closeMenu(actor, state);

        state.highest.remove(actor);
        state.menus.remove(actor);
    }

    @Override
    public void cancelStructure(@Nullable MinecraftServer server, @Nullable StructureRef reference, UUID runtimeId,
                                CancelReason reason, Feedback feedback) {
        if (server == null || reference == null) return;
        var state = servers.get(server);
        if (state == null) return;
        for (var session : new ArrayList<>(state.active.values())) {
            if (session.reference.equals(reference) && session.runtimeId.equals(runtimeId)) {
                end(session, MiningStatus.ABORTED, feedback);
            }
        }
        SubLevelStructureRefs.id(reference).ifPresent(id -> closeMenusFor(server, id, null));
    }

    @Override
    public void close(@Nullable MinecraftServer server, Feedback feedback) {
        if (server == null) return;
        var state = servers.remove(server);
        if (state == null) return;
        for (var session : new ArrayList<>(state.active.values())) {
            end(session, MiningStatus.ABORTED, feedback);
        }
        for (var actor : List.copyOf(state.menus.keySet())) {
            if (!actor.hasDisconnected()) closeMenu(actor, state);
        }
        state.active.clear();
        state.highest.clear();
        state.menus.clear();
    }

    private MiningReceipt finishMining(Session session, StructureHit validated) {
        var actor = session.actor;
        var runtime = session.runtime;
        var storage = runtime.storage();
        var body = session.subLevel;
        var position = storage.worldPosition(body.plot(), session.local);
        var level = storage.level();
        var handle = SubLevelQueries.resolve(session.server, session.reference).orElse(null);
        if (handle == null || level.getBlockState(position) != session.before.state())
            return terminalReceipt(session, MiningStatus.REJECTED);
        var edit = new SubLevelEdit(runtime, body, actor, validated, InteractionHand.MAIN_HAND);
        boolean completed = false;
        try {
            completed = StructureContexts.call(handle, context -> edit.call(() -> {
                if (!actor.getAbilities().instabuild && session.progressTicks > 1
                        && CommonHooks.onLeftClickBlock(actor, position, validated.localFace(),
                        ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK).isCanceled()) return false;
                var event = new StructureMiningEvent(actor, validated, context, StructureMiningEvent.Phase.FINISH,
                        session.before, actor.getMainHandItem());
                if (NeoForge.EVENT_BUS.post(event).isCanceled() || session.mustStop(actor)
                        || level.getBlockState(position) != session.before.state()
                        || body.geometryRevision() != validated.geometryRevision()) return false;
                return destroyBlock(session, validated, position);
            }));
        } catch (RuntimeException failure) {
            AcademyCraft.LOGGER.error("SubLevel mining commit failed for {} at {}", session.reference, session.local, failure);
        }
        if (level.getBlockState(position) != session.before.state())
            closeMenusFor(session.server, body.id(), session.local);
        edit.finish(completed);
        actor.inventoryMenu.broadcastChanges();
        return terminalReceipt(session, completed ? MiningStatus.COMPLETED : MiningStatus.REJECTED);
    }

    private boolean destroyBlock(Session session, StructureHit hit, BlockPos position) {
        var storage = session.runtime.storage();
        var level = storage.level();
        var origin = storage.worldPosition(session.subLevel.plot(), BlockPos.ZERO);
        var bounds = session.subLevel.localBounds().move(origin.getX(), 0, origin.getZ()).inflate(2);
        var drops = NativeStructureBreakDrops.open(session.host, level, hit, session.before,
                session.blockEntity, origin, bounds);
        try (drops) {
            var actor = session.actor;
            if (!actor.gameMode.destroyBlock(position) || level.getBlockState(position) == session.before.state())
                return false;
            SubLevelDetachedContents.dropIfMassless(session.runtime, session.subLevel, actor);
            drops.publish();
            return true;
        } catch (RuntimeException | Error failure) {
            SubLevelMiningRecovery.retain(session.server, drops, failure);
            throw failure;
        }
    }

    private @Nullable StructureHit validateTarget(@Nullable ServerPlayer actor, @Nullable StructureHit observation) {
        if (actor == null || observation == null) return null;
        if (ServerHost.isOffServerThread(actor.serverLevel())) return null;
        var host = actor.serverLevel();
        var reference = observation.block().structure();
        if (!SubLevelStructureRefs.isSubLevel(reference)
                || !reference.dimension().equals(host.dimension().location())) return null;
        var runtime = SubLevelServer.runtime(host).orElse(null);
        var id = SubLevelStructureRefs.id(reference).orElse(null);
        var subLevel = runtime == null || id == null ? null : runtime.get(id).orElse(null);
        var activation = id == null ? null : SubLevelActivationRegistry.find(id).orElse(null);
        if (runtime == null || subLevel == null || activation == null
                || !activation.runtimeId().equals(observation.runtimeId())
                || activation.generation() != reference.generation()
                || subLevel.geometryRevision() != observation.geometryRevision()
                || !SubLevelServer.published(subLevel)) {
            return null;
        }
        var local = observation.block().localPosition();
        if (!subLevel.localBounds().contains(local.getX() + 0.5, local.getY() + 0.5, local.getZ() + 0.5)) return null;
        var state = runtime.storage().blockState(subLevel.plot(), local);
        if (state.isAir()) return null;
        var pose = subLevel.pose();
        var localPoint = observation.localPoint();
        if (!new AABB(local).inflate(0.75).contains(localPoint)) return null;
        var worldPoint = pose.localToWorldPoint(localPoint);
        var eye = actor.getEyePosition();
        double reach = actor.blockInteractionRange() + 0.5;
        if (!Double.isFinite(reach) || reach <= 0 || eye.distanceToSqr(worldPoint) > reach * reach) return null;
        var position = runtime.storage().worldPosition(subLevel.plot(), local);
        if (SubLevelEdit.hostDenies(actor, pose, local) || PayloadIsolation.denied(runtime.storage().level(), position)
                || !runtime.storage().level().mayInteract(actor, position)) return null;
        var end = worldPoint.add(worldPoint.subtract(eye).normalize().scale(0.002));
        var actual = SubLevelQueries.raycast(host, eye, end, ClipContext.Block.OUTLINE, CollisionContext.of(actor)).orElse(null);
        if (actual == null || !actual.block().equals(observation.block()) || !actual.runtimeId().equals(observation.runtimeId())
                || actual.localFace() != observation.localFace() || actual.localPoint().distanceToSqr(localPoint) > 1.0 / 4096)
            return null;
        return actual;
    }

    private void publish(Session session, MiningStatus status, @Nullable Feedback feedback) {
        long sequence = session.nextSequence();
        var receipt = new MiningReceipt(session.requestId, sequence, session.target(), status,
                (float) Math.clamp(session.progress, 0.0, 1.0), status == MiningStatus.PROGRESS
                || status == MiningStatus.STARTED ? session.stage : -1, session.detail);
        if (feedback == null) {
            for (var observer : session.observers) {
                if (observer.level() == session.host)
                    SubLevelServer.publishMining(observer, session.actor.getUUID(), receipt);
            }
            session.observers.clear();
            return;
        }
        session.lastPublished = session.server.getTickCount();
        var recipients = recipients(session);
        for (var recipient : recipients) feedback.mining(recipient, session.actor.getUUID(), receipt);
        if (status != MiningStatus.STARTED && status != MiningStatus.PROGRESS) session.observers.clear();
    }

    private Set<ServerPlayer> recipients(Session session) {
        var result = Collections.newSetFromMap(new IdentityHashMap<ServerPlayer, Boolean>());
        result.add(session.actor);
        var center = session.subLevel.pose().localToWorldPoint(Vec3.atCenterOf(session.local));
        int count = 0;
        for (var player : session.host.players()) {
            if (!ServerPlayerUtil.isOnline(player)) continue;
            if (player == session.actor) continue;
            if (count >= MAX_OBSERVERS) break;
            if (player.position().distanceToSqr(center) <= OBSERVER_RANGE_SQUARED) {
                session.observers.add(player);
                result.add(player);
                count++;
            }
        }
        for (var observer : session.observers) {
            if (result.size() > MAX_OBSERVERS) break;
            if (SubLevelMiningRules.acceptsMessages(observer)
                    && observer.level() == session.host) {
                result.add(observer);
            }
        }
        return result;
    }

    private void end(Session session, MiningStatus status, @Nullable Feedback feedback) {
        var state = servers.get(session.server);
        if (state == null || state.active.get(session.actor) != session) return;
        state.active.remove(session.actor);
        session.finished = true;
        session.detail = status.name().toLowerCase(Locale.ROOT);
        publish(session, status, feedback);
        closeMenu(session.actor, state);
    }

    private void closeMenusFor(MinecraftServer server, SubLevelId id, @Nullable BlockPos local) {
        var state = servers.get(server);
        if (state == null) return;
        for (var entry : new ArrayList<>(state.menus.entrySet())) {
            var open = entry.getValue();
            if (!open.id().equals(id) || local != null && !open.local().equals(local)) continue;
            state.menus.remove(entry.getKey());
            if (entry.getKey().containerMenu == open.menu()) entry.getKey().closeContainer();
        }
    }

    private void rememberMenu(ServerPlayer actor, SubLevelId id, BlockPos local) {
        var state = servers(actor.serverLevel().getServer());
        if (actor.containerMenu == actor.inventoryMenu) {
            state.menus.remove(actor);
            return;
        }
        var runtime = SubLevelServer.runtime(actor.serverLevel()).orElseThrow();
        var body = runtime.get(id).orElseThrow();
        state.menus.put(actor, new OpenMenu(id, local, runtime.storage().worldPosition(body.plot(), local), actor.containerMenu));
    }

    private void closeMenu(ServerPlayer actor, ServerSessions state) {
        var open = state.menus.remove(actor);
        if (open == null) return;
        if (actor.containerMenu == open.menu && actor.containerMenu != actor.inventoryMenu) actor.closeContainer();
    }

    private MiningReceipt receipt(Session session, MiningStatus status, int stage) {
        return new MiningReceipt(session.requestId, session.nextSequence(), session.target(), status,
                (float) Math.clamp(session.progress, 0.0, 1.0), stage, session.detail);
    }

    private MiningReceipt terminalReceipt(Session session, MiningStatus status) {
        return new MiningReceipt(session.requestId, session.nextSequence(), session.target(), status,
                (float) Math.clamp(session.progress, 0.0, 1.0), -1, status.name().toLowerCase(Locale.ROOT));
    }

    private ServerSessions servers(MinecraftServer server) {
        return servers.computeIfAbsent(server, ignored -> new ServerSessions());
    }

    private static final class ServerSessions {
        private final Map<ServerPlayer, Session> active = new IdentityHashMap<>();
        private final Map<ServerPlayer, Long> highest = new IdentityHashMap<>();
        private final Map<ServerPlayer, OpenMenu> menus = new IdentityHashMap<>();
    }

    private record OpenMenu(SubLevelId id, BlockPos local, BlockPos position, AbstractContainerMenu menu) {
    }

    private static final class Session {
        private final ServerPlayer actor;
        private final MinecraftServer server;
        private final ServerLevel host;
        private final SubLevelRuntime runtime;
        private final SubLevel subLevel;
        private final StructureRef reference;
        private final UUID runtimeId;
        private final BlockPos local;
        private final long requestId;
        private final StructureBlockData before;
        private final @Nullable BlockEntity blockEntity;
        private final ItemStack tool;
        private final int slot;
        private final GameType gameType;
        private final Set<ServerPlayer> observers = Collections.newSetFromMap(new IdentityHashMap<>());
        private StructureHit observation;
        private int progressTicks;
        private double progress;
        private int stage;
        private long lastHoldTick;
        private long lastPublished;
        private long sequence;
        private boolean finished;
        private String detail = "";

        private Session(ServerPlayer actor, SubLevelRuntime runtime, SubLevel subLevel, StructureHit observation,
                        long requestId, StructureBlockData before, @Nullable BlockEntity blockEntity,
                        ItemStack tool, int slot, GameType gameType, long now) {
            this.actor = actor;
            this.server = actor.serverLevel().getServer();
            this.host = actor.serverLevel();
            this.runtime = runtime;
            this.subLevel = subLevel;
            this.reference = observation.block().structure();
            this.runtimeId = observation.runtimeId();
            this.local = observation.block().localPosition();
            this.requestId = requestId;
            this.before = before;
            this.blockEntity = blockEntity;
            this.tool = tool.copy();
            this.slot = slot;
            this.gameType = gameType;
            this.observation = observation;
            this.lastHoldTick = now;
            this.lastPublished = now;
        }

        private void hold(long tick) {
            lastHoldTick = tick;
        }

        private long nextSequence() {
            return ++sequence;
        }

        private Target target() {
            return new Target(new SpaceBlockRef(reference, local), runtimeId, observation.geometryRevision());
        }

        private boolean mustStop(ServerPlayer actor) {
            if (finished || actor != this.actor || actor.level() != host || actor.isRemoved() || actor.hasDisconnected()
                    || actor.containerMenu != actor.inventoryMenu || actor.isUsingItem()
                    || actor.gameMode.getGameModeForPlayer() != gameType
                    || actor.getInventory().selected != slot
                    || !SubLevelMiningRules.sameTool(actor.getMainHandItem(), tool)) {
                return true;
            }
            var entry = SubLevelServer.runtime(host).orElse(null);
            if (entry == null) return true;
            var storage = entry.storage();
            var plotPosition = storage.worldPosition(subLevel.plot(), local);
            var plotLevel = storage.level();
            if (!hasChunkAt(plotLevel, plotPosition)) return true;
            var state = storage.blockState(subLevel.plot(), local);
            var entity = storage.blockEntity(subLevel.plot(), local);
            return entity != blockEntity
                    || !SubLevelMiningRules.canMine(actor, plotLevel, plotPosition, state, entity);
        }

        private boolean mismatches(ServerPlayer actor, StructureHit validated, SubLevelRuntime current) {
            if (current != runtime || !validated.block().localPosition().equals(local)
                    || !validated.block().equals(observation.block())
                    || !validated.runtimeId().equals(observation.runtimeId())
                    || !validated.block().structure().equals(reference)) return true;
            var storage = current.storage();
            var plotPosition = storage.worldPosition(subLevel.plot(), local);
            var entity = storage.blockEntity(subLevel.plot(), local);
            var state = storage.blockState(subLevel.plot(), local);
            return state != before.state() || entity != blockEntity
                    || !SubLevelMiningRules.canMine(actor, storage.level(), plotPosition, state, entity);
        }
    }
}
