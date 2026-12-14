package org.academy.internal.common.ability.program;

import org.academy.internal.common.ability.program.compile.CompiledProgram;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.compile.ProgramCompileResult;
import org.academy.internal.common.ability.program.migrate.ProgramGraphMigrations;
import org.academy.internal.common.ability.program.migrate.ProgramStoredGraphRecovery;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.PrecisionProgramNodeCatalog;


import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramActionRejection;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.api.common.ability.program.ProgramDiagnosticCode;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramRunStatus;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.profiler.AcademyProfiler;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.api.server.ability.program.AbilityProgramService;
import org.academy.internal.client.ability.program.AbilityProgramEditorClient;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramExecutionBridge;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramExecutionBridge;
import org.academy.internal.common.ability.aeromanip.program.AeromanipProgramNodeCatalog;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramExecutionBridge;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramNodeCatalog;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramExecutionBridge;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeCatalog;
import org.academy.internal.common.ability.electromaster.program.ServerElectromasterProgramRuntime;
import org.academy.internal.common.ability.level0.skills.OutputControl;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramExecutionBridge;
import org.academy.internal.common.ability.meltdowner.program.MeltdownerProgramNodeCatalog;
import org.academy.internal.common.ability.mentalout.precision.PrecisionOperationRuntime;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.academy.internal.common.ability.mentalout.skills.lv5.PrecisionOperation;
import org.academy.internal.common.ability.teleport.program.TeleportProgramExecutionBridge;
import org.academy.internal.common.ability.teleport.program.TeleportProgramNodeCatalog;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.skilldata.CommonSkillData;
import org.academy.internal.server.world.level.storage.Player;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.*;

/**
 * Server-authoritative program books and execution gateway for every programmable category.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class AbilityProgramManager {
    public static final int SLOT_COUNT = 10;
    private static final int MAX_AUTOMATIC_RUNS_PER_PLAYER_TICK = 4;
    private static final long FAILED_LOOP_RETRY_TICKS = 100L;
    private static final int MAX_CATEGORY_LENGTH = 128;
    private static final int MAX_BOOK_BASE64_LENGTH =
            (ProgramBookCodec.MAX_BOOK_ENCODED_BYTES + 2) / 3 * 4;
    private static final Map<UUID, Long> LAST_EXECUTION_SEQUENCE = new HashMap<>();
    private static final Map<LoopExecutionKey, Long> LOOP_EXECUTION_COUNTS = new HashMap<>();
    private static final Map<LoopExecutionKey, Long> LAST_TRACE_TICK = new HashMap<>();
    private static final Map<LoopExecutionKey, Long> FAILED_LOOP_RETRY_AT = new HashMap<>();
    private static final Map<UUID, AutomaticRunBudget> AUTOMATIC_RUN_BUDGETS = new HashMap<>();
    private static final Set<UUID> ACTIVE_BLOCK_EVENTS = new HashSet<>();
    private static final Map<UUID, Integer> NEXT_AUTOMATIC_SLOT = new HashMap<>();
    private static final ProgramStoredBookCache STORED_BOOKS = new ProgramStoredBookCache();
    private static final Map<Identifier, CategoryExecutionAdapter> EXECUTION_ADAPTERS = Map.of(
            AcceleratorProgramNodeCatalog.ACCELERATOR,
            AbilityProgramManager::executeAccelerator,
            AeromanipProgramNodeCatalog.AEROMANIP,
            AbilityProgramManager::executeAeromanip,
            DarkmatterProgramNodeCatalog.DARKMATTER,
            AbilityProgramManager::executeDarkmatter,
            ElectromasterProgramNodeCatalog.ELECTROMASTER,
            AbilityProgramManager::executeElectromaster,
            MeltdownerProgramNodeCatalog.MELTDOWNER,
            AbilityProgramManager::executeMeltdowner,
            PrecisionProgramNodeCatalog.MENTALOUT,
            AbilityProgramManager::executeMentalout,
            TeleportProgramNodeCatalog.TELEPORT,
            AbilityProgramManager::executeTeleport
    );
    private static boolean serverInitialized;

    private AbilityProgramManager() {
    }

    public static synchronized void initServer() {
        if (serverInitialized) return;
        serverInitialized = true;
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static boolean isSupportedCategory(@Nullable Identifier category) {
        return category != null
                && !category.equals(AcademyCraft.academy(AbilityCategoryNames.LEVEL0))
                && AbilityProgramDefinitions.find(category) != null;
    }

    static boolean compatibleExtensionFingerprint(
            Identifier category,
            @Nullable String remoteFingerprint
    ) {
        var definition = AbilityProgramDefinitions.find(category);
        return definition != null
                && definition.extensionFingerprint().equals(remoteFingerprint);
    }

    static boolean validBook(Identifier category, @Nullable ProgramBook book) {
        if (book == null
                || book.schemaVersion() != ProgramBook.CURRENT_SCHEMA_VERSION
                || book.slots().size() != SLOT_COUNT) {
            return false;
        }
        return book.packages().values().stream().allMatch(item -> item.program().category().equals(category))
                && book.slots().stream().allMatch(slot -> slot.empty()
                || slot.program().schemaVersion() == AbilityProgram.CURRENT_SCHEMA_VERSION
                && slot.program().category().equals(category));
    }

    static ProgramBook decodeStoredBook(Identifier category, @Nullable String encoded) {
        if (encoded == null || encoded.isBlank() || encoded.length() > MAX_BOOK_BASE64_LENGTH) {
            return ProgramBook.empty(SLOT_COUNT);
        }
        try {
            var decoded = STORED_BOOKS.decode(encoded, () -> {
                byte[] bytes;
                try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.BASE64)) {
                    bytes = Base64.getDecoder().decode(encoded);
                }
                try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.BOOK_CODEC)) {
                    return ProgramBookCodec.decode(bytes);
                }
            });
            if (decoded.valid()) {
                var book = decoded.book();
                if (book.schemaVersion() == ProgramBook.CURRENT_SCHEMA_VERSION
                        && book.slots().size() > 0
                        && book.slots().size() <= SLOT_COUNT
                        && book.packages().values().stream().allMatch(item -> item.program().category().equals(category))
                        && book.slots().stream().allMatch(slot -> slot.empty()
                        || slot.program().schemaVersion() == AbilityProgram.CURRENT_SCHEMA_VERSION
                        && slot.program().category().equals(category))) {
                    var definition = AbilityProgramDefinitions.find(category);
                    try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.BOOK_MIGRATE)) {
                        return (definition == null ? book
                                : ProgramGraphMigrations.migrateBook(
                                book, category, definition.nodeLookup())).resize(SLOT_COUNT);
                    }
                }
            }
        } catch (IllegalArgumentException ignored) {
            // A corrupt category book is isolated and replaced when the player next saves it.
        }
        return ProgramBook.empty(SLOT_COUNT);
    }

    static String encodeStoredBook(ProgramBook book) {
        return Base64.getEncoder().encodeToString(ProgramBookCodec.encode(book));
    }

    static ProgramStoredBookCache.Stats storedBookCacheStats() { return STORED_BOOKS.stats(); }

    public static Set<Identifier> learnedCapabilities(@Nullable Player playerData) {
        if (playerData == null) return Set.of();
        var capabilities = new HashSet<Identifier>();
        for (var skillId : playerData.getSkillDataMap().keySet()) {
            var parsed = Identifier.tryParse(skillId);
            if (parsed != null) capabilities.add(parsed);
        }
        return Set.copyOf(capabilities);
    }

    public static void executeTriggered(
            ServerPlayer player,
            ProgramTriggers.Type trigger,
            CommonProgramNodeCatalog.MovementCondition movement
    ) {
        if (trigger == ProgramTriggers.Type.OWNED_PROJECTILE
                && AbilityProgramTriggerRuntime.currentLaunch(player).isEmpty()) return;
        try (var observation = ProgramAutomaticMetrics.dispatch(player.getUUID(), trigger)) {
            if (!unlocked(player)) { ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.LOCKED); return; }
            var currentCategory = AbilitySystemServer.getSystem(player)
                    .getPlayerAbilityCategory(player.getUUID());
            if (currentCategory == null || !isSupportedCategory(currentCategory.getKey())) {
                ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.CATEGORY_UNAVAILABLE); return;
            }
            var category = currentCategory.getKey();
            var playerData = AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID());
            if (playerData == null) { ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.DATA_UNAVAILABLE); return; }
            ProgramBook current;
            try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.BOOK)) {
                current = book(playerData, category, player.getUUID());
            }
            var definition = AbilityProgramDefinitions.require(category);
            var adapter = executionAdapter(category);
            if (adapter == null) return;
            var gameTime = player.level().getGameTime();
            Set<Identifier> capabilities;
            try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.CAPABILITIES)) {
                capabilities = learnedCapabilities(playerData);
            }
            var playerId = player.getUUID();
            var firstSlot = NEXT_AUTOMATIC_SLOT.getOrDefault(playerId, 0);
            for (var offset = 0; offset < SLOT_COUNT; offset++) {
                var slot = (firstSlot + offset) % SLOT_COUNT;
                ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.SLOT_EXAMINED);
                var program = current.slot(slot).program();
                if (program == null) continue;
                // Health matching latches its threshold, so do not consume that edge when no run can start.
                if (trigger == ProgramTriggers.Type.HEALTH
                        && !automaticRunBudgetAvailable(playerId, gameTime)) continue;
                boolean matches;
                try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.MATCH)) {
                    matches = switch (trigger) {
                        case HEALTH -> ProgramTriggers.matchesHealth(program, player, category, slot);
                        case SKILL -> {
                            var activeSkill = AbilityProgramTriggerRuntime.currentTriggerSkill(playerId);
                            yield activeSkill != null && ProgramTriggers.matchesSkill(program, activeSkill);
                        }
                        default -> ProgramTriggers.matches(program, trigger, movement, gameTime);
                    };
                }
                if (matches && trigger == ProgramTriggers.Type.CHAT) {
                    matches = ProgramTriggers.matchesChat(program,
                            AbilityProgramTriggerRuntime.currentChatMessage(playerId),
                            playerId.equals(AbilityProgramTriggerRuntime.currentChatSender(playerId)));
                }
                if (!matches) continue;
                ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.MATCHED);
                var sessionKey = new ServerProgramScheduler.SessionKey(
                        player.getUUID(), category, program.id(), slot);
                boolean alreadyRunning;
                try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.SESSION_LOOKUP)) {
                    alreadyRunning = ServerProgramScheduler.contains(player.level().getServer(), sessionKey);
                }
                if (alreadyRunning) {
                    ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.ALREADY_RUNNING); continue;
                }
                ProgramCompileResult compiled;
                try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.COMPILE)) {
                    AcademyProfiler.incrementCounter("program.trigger.compile_candidates");
                    compiled = definition.compile(program, capabilities);
                }
                var executionSlot = slot;
                if (!compiled.valid()) { ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.COMPILE_INVALID); continue; }
                var loopKey = new LoopExecutionKey(player.getUUID(), category, slot, program.id());
                if (trigger == ProgramTriggers.Type.LOOP
                        && gameTime < FAILED_LOOP_RETRY_AT.getOrDefault(loopKey, Long.MIN_VALUE)) {
                    ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.FAILED_RETRY_WAIT); continue;
                }
                if (!consumeAutomaticRunBudget(playerId, gameTime)) {
                    AcademyProfiler.incrementCounter("program.trigger.budget_rejected_after_compile");
                    ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.BUDGET_REJECTED);
                    continue;
                }
                NEXT_AUTOMATIC_SLOT.put(playerId, (slot + 1) % SLOT_COUNT);
                var loopIndex = trigger == ProgramTriggers.Type.LOOP
                        ? LOOP_EXECUTION_COUNTS.getOrDefault(loopKey, 0L) : 0L;
                var invocation = AbilityProgramTriggerRuntime.invocation(
                        player, program.id(), slot, trigger, movement, loopIndex);
                invocation.bindPackages(category, current.packages(), capabilities);
                ProgramRunObservations.begin(player, category, slot, program.id(), current.revision(), invocation);
                ExecutionOutcome outcome;
                ProgramAutomaticMetrics.count(ProgramAutomaticMetrics.Counter.ADMISSION_ATTEMPT);
                try (var ignored = ProgramAutomaticMetrics.stage(ProgramAutomaticMetrics.Stage.EXECUTE)) {
                    outcome = OutputControl.callWithoutOutputAdjustment(() -> adapter.execute(
                            compiled.program(), player, ProgramTriggers.costMultiplier(program),
                            executionSlot, invocation));
                }
                ProgramAutomaticMetrics.count(!outcome.successful()
                        ? ProgramAutomaticMetrics.Counter.EXECUTION_REJECTED
                        : outcome.deferred() ? ProgramAutomaticMetrics.Counter.ACCEPTED_DEFERRED
                        : ProgramAutomaticMetrics.Counter.ACCEPTED_IMMEDIATE);
                if (!outcome.successful()) ProgramRunObservations.rejected(invocation, outcome.nodeId(),
                        outcome.vmDiagnostic(), outcome.port(), outcome.detail());
                if (outcome.deferred()) {
                    var finalSlot = slot;
                    invocation.onRunComplete(result -> {
                        sendRunTrace(player, category, finalSlot, current.revision(), invocation, result);
                        if (result.status() == ProgramVmResult.Status.COMPLETED && invocation.loopStopRequested()) {
                            deactivateCompletedLoop(player, category, finalSlot, program);
                        }
                    });
                }
                if (!invocation.runTrace().steps().isEmpty()) {
                    var previousTraceTick = LAST_TRACE_TICK.getOrDefault(loopKey, Long.MIN_VALUE);
                    var traceInterval = trigger == ProgramTriggers.Type.LOOP
                            || trigger == ProgramTriggers.Type.HEALTH ? 100 : 20;
                    if (!outcome.successful() || previousTraceTick == Long.MIN_VALUE
                            || gameTime - previousTraceTick >= traceInterval || previousTraceTick > gameTime) {
                        LAST_TRACE_TICK.put(loopKey, gameTime);
                    ProgramNetworkMetrics.send(player, new ResultPacket(category.toString(), slot,
                                FeedbackType.TRACE, current.revision(),
                                outcome.successful() ? ResultCode.OK : ResultCode.EXECUTION_FAILED,
                                null, outcome.nodeId(), outcome.vmDiagnostic(), outcome.port(),
                                outcome.detail(), invocation.runTrace().steps(), invocation.runTrace().truncated()));
                    }
                }
                if (trigger == ProgramTriggers.Type.LOOP && outcome.successful()) {
                    if (!outcome.deferred() && invocation.loopStopRequested()) {
                        deactivateCompletedLoop(player, category, slot, program);
                        return;
                    }
                    FAILED_LOOP_RETRY_AT.remove(loopKey);
                    LOOP_EXECUTION_COUNTS.put(
                            loopKey,
                            loopIndex == Long.MAX_VALUE ? Long.MAX_VALUE : loopIndex + 1L
                    );
                } else if (trigger == ProgramTriggers.Type.LOOP && !outcome.successful()) {
                    FAILED_LOOP_RETRY_AT.put(loopKey, gameTime + FAILED_LOOP_RETRY_TICKS);
                }
            }
        }
    }

    private static void deactivateCompletedLoop(ServerPlayer player, Identifier category, int slot, AbilityProgram original) {
        if (!ownsCategory(player, category)) return;
        var data = AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID());
        var current = book(data, category, player.getUUID());
        if (!original.equals(current.slot(slot).program())) return;
        ProgramTriggers.disableActiveLoop(original).ifPresent(toggle -> {
            var changed = current.replaceSlot(slot, toggle.program());
            var key = new LoopExecutionKey(player.getUUID(), category, slot, original.id());
            LOOP_EXECUTION_COUNTS.remove(key);
            FAILED_LOOP_RETRY_AT.remove(key);
            store(data, category, changed);
            sync(player, category, changed);
        });
    }

    private static boolean consumeAutomaticRunBudget(UUID playerId, long gameTime) {
        if (!automaticRunBudgetAvailable(playerId, gameTime)) return false;
        AUTOMATIC_RUN_BUDGETS.get(playerId).remaining--;
        return true;
    }

    private static boolean automaticRunBudgetAvailable(UUID playerId, long gameTime) {
        var budget = AUTOMATIC_RUN_BUDGETS.computeIfAbsent(playerId, ignored -> new AutomaticRunBudget());
        if (budget.tick != gameTime) {
            budget.tick = gameTime;
            budget.remaining = MAX_AUTOMATIC_RUNS_PER_PLAYER_TICK;
        }
        return budget.remaining > 0;
    }

    private static void sendRunTrace(
            ServerPlayer player, Identifier category, int slot, long revision,
            ProgramInvocationContext invocation, ProgramVmResult result
    ) {
        sendRunTrace(player, category, slot, revision, invocation, result, false);
    }

    private static void sendRunTrace(
            ServerPlayer player, Identifier category, int slot, long revision,
            ProgramInvocationContext invocation, ProgramVmResult result, boolean manual
    ) {
        var type = manual && result.status() == ProgramVmResult.Status.FAILED && !invocation.errorsSilenced()
                ? FeedbackType.DEFERRED_ERROR : FeedbackType.TRACE;
        ProgramNetworkMetrics.send(player, new ResultPacket(category.toString(), slot,
                type, revision,
                result.status() == ProgramVmResult.Status.FAILED
                        ? ResultCode.EXECUTION_FAILED : ResultCode.OK,
                null, result.nodeId(), result.diagnostic(), result.port(), result.detail(),
                invocation.runTrace().steps(), invocation.runTrace().truncated()));
    }

    public static void clear() {
        ProgramRunObservations.clearAll();
        STORED_BOOKS.clear();
        LAST_EXECUTION_SEQUENCE.clear();
        LOOP_EXECUTION_COUNTS.clear();
        LAST_TRACE_TICK.clear();
        FAILED_LOOP_RETRY_AT.clear();
        AUTOMATIC_RUN_BUDGETS.clear();
        NEXT_AUTOMATIC_SLOT.clear();
        ProgramChatHistory.clear();
        ProgramChatActions.clear();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_EXECUTION_SEQUENCE.remove(event.getEntity().getUUID());
        LOOP_EXECUTION_COUNTS.keySet().removeIf(
                key -> key.ownerId().equals(event.getEntity().getUUID()));
        LAST_TRACE_TICK.keySet().removeIf(
                key -> key.ownerId().equals(event.getEntity().getUUID()));
        FAILED_LOOP_RETRY_AT.keySet().removeIf(
                key -> key.ownerId().equals(event.getEntity().getUUID()));
        AUTOMATIC_RUN_BUDGETS.remove(event.getEntity().getUUID());
        NEXT_AUTOMATIC_SLOT.remove(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer player) {
            ProgramRunObservations.invalidate(player);
            ServerProgramScheduler.cancelOwner(player.level().getServer(), player.getUUID());
            ServerElectromasterProgramRuntime.releaseControlled(player);
        }
    }

    @SubscribeEvent
    public static void flushRunStatus(ServerTickEvent.Post event) {
        ProgramRunObservations.flush(event.getServer(), (player, status) ->
                ProgramNetworkMetrics.send(player, new RunStatusPacket(status)));
    }

    private static ProgramBook book(Player playerData, Identifier category, UUID ownerId) {
        var current = decodeStoredBook(
                category, playerData.getAbilityProgramBook(category.toString()));
        var definition = AbilityProgramDefinitions.find(category);
        if (definition != null) {
            var recovered = ProgramStoredGraphRecovery.book(current, definition.nodeLookup());
            if (recovered != current) {
                current = new ProgramBook(recovered.schemaVersion(), recovered.revision() + 1,
                        recovered.selectedSlot(), recovered.slots(), recovered.packages());
                store(playerData, category, current);
            }
        }
        if (!category.equals(PrecisionProgramNodeCatalog.MENTALOUT)) {
            return current;
        }

        var skills = playerData.getMutableSkillDataMap();
        var legacyKey = AcademyCraft.academy("precision_operation").toString();
        var replacementKey = AcademyCraft.academy("wide_area_interference").toString();
        var raw = skills.get(replacementKey);
        if (!(raw instanceof PrecisionOperation.Data)) raw = skills.get(legacyKey);
        if (!(raw instanceof PrecisionOperation.Data legacy)) return current;

        var migrated = empty(current)
                ? legacy.programBook(ownerId).resize(SLOT_COUNT)
                : current;
        var replacement = new CommonSkillData();
        replacement.setProficiency(legacy.getProficiency());
        replacement.setEnabled(legacy.isEnabled());
        var existing = skills.get(replacementKey);
        if (existing != null && existing != legacy) {
            replacement.setProficiency(Math.max(
                    replacement.getProficiency(), existing.getProficiency()));
            replacement.setEnabled(replacement.isEnabled() || existing.isEnabled());
        }
        skills.remove(legacyKey);
        skills.put(replacementKey, replacement);
        playerData.markDirty();
        if (empty(current)) store(playerData, category, migrated);
        return migrated;
    }

    private static boolean empty(ProgramBook book) {
        return book.revision() == 0L && book.packages().isEmpty()
                && book.slots().stream().allMatch(ProgramBook.Slot::empty);
    }

    private static void store(Player playerData, Identifier category, ProgramBook book) {
        playerData.setAbilityProgramBook(category.toString(), encodeStoredBook(book));
    }

    private static @Nullable Identifier parseCategory(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > MAX_CATEGORY_LENGTH) return null;
        return Identifier.tryParse(raw);
    }

    private static void requireAddonThread(ServerPlayer player, int slot) {
        Objects.requireNonNull(player);
        if (!player.level().getServer().isSameThread()) throw new IllegalStateException("Program API requires server thread");
        if (slot < 0 || slot >= SLOT_COUNT) throw new IllegalArgumentException("Program slot is out of range");
    }

    private static AbilityProgramService.Result addonRejected(String reason) {
        return new AbilityProgramService.Result(
                AbilityProgramService.Status.REJECTED, -1, reason, List.of());
    }

    private static boolean addonAllowed(ServerPlayer player, AbilityProgram program) {
        return player.isAlive() && !player.isSpectator() && !player.hasDisconnected()
                && unlocked(player) && isSupportedCategory(program.category()) && ownsCategory(player, program.category());
    }

    public static AbilityProgramService.Result saveForAddon(
            ServerPlayer player, int slot, AbilityProgram program) {
        requireAddonThread(player, slot);
        Objects.requireNonNull(program);
        if (!addonAllowed(player, program)) return addonRejected("Category is unavailable or precision operations are locked");
        var data = AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID());
        var compiled = AbilityProgramDefinitions.require(program.category()).compile(program, learnedCapabilities(data));
        if (!compiled.valid()) return new AbilityProgramService.Result(
                AbilityProgramService.Status.REJECTED, -1, "Invalid program", compiled.diagnostics());
        var current = book(data, program.category(), player.getUUID());
        var previous = current.slot(slot).program();
        if (previous != null) ServerProgramScheduler.cancel(player.level().getServer(),
                new ServerProgramScheduler.SessionKey(player.getUUID(), program.category(), previous.id(), slot));
        var changed = current.replaceSlot(slot, program).select(slot);
        store(data, program.category(), changed);
        sync(player, program.category(), changed);
        return new AbilityProgramService.Result(
                AbilityProgramService.Status.COMPLETED, -1, "", List.of());
    }

    public static ProgramBook bookForAddon(ServerPlayer player) {
        requireAddonThread(player, 0);
        var system = AbilitySystemServer.getSystem(player);
        var category = system.getPlayerAbilityCategory(player.getUUID()).getKey();
        if (!isSupportedCategory(category) || !unlocked(player)) throw new IllegalStateException("Precision operations are unavailable");
        return book(system.getPlayerData(player.getUUID()), category, player.getUUID());
    }

    public static void cancelForAddon(ServerPlayer player, int slot, UUID programId) {
        requireAddonThread(player, slot);
        var category = AbilitySystemServer.getSystem(player).getPlayerAbilityCategory(player.getUUID()).getKey();
        ServerProgramScheduler.cancel(player.level().getServer(),
                new ServerProgramScheduler.SessionKey(player.getUUID(), category, programId, slot));
    }

    public static AbilityProgramService.Result executeForAddon(
            ServerPlayer player, int slot, AbilityProgram program) {
        requireAddonThread(player, slot);
        Objects.requireNonNull(program);
        if (!addonAllowed(player, program)) return addonRejected("Category is unavailable or precision operations are locked");
        var data = AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID());
        var compiled = AbilityProgramDefinitions.require(program.category()).compile(program, learnedCapabilities(data));
        if (!compiled.valid()) return new AbilityProgramService.Result(
                AbilityProgramService.Status.REJECTED, -1, "Invalid program", compiled.diagnostics());
        if (!ProgramTriggers.acceptsManualExecution(compiled.program())) return addonRejected("Entry requires an automatic trigger");
        if (ServerProgramScheduler.contains(player.level().getServer(),
                new ServerProgramScheduler.SessionKey(player.getUUID(), program.category(), program.id(), slot))) {
            return addonRejected("Program is already running");
        }
        var adapter = executionAdapter(program.category());
        var invocation = new ProgramInvocationContext(program.id(), slot, null, null, 0, null, null, null);
        var saved = book(data, program.category(), player.getUUID());
        invocation.bindPackages(program.category(), saved.packages(), learnedCapabilities(data));
        // Add-ons may execute an unsaved graph with the same UUID. Never label that as the saved revision.
        if (program.equals(saved.slot(slot).program()))
            ProgramRunObservations.begin(player, program.category(), slot, program.id(), saved.revision(), invocation);
        var result = OutputControl.callWithoutOutputAdjustment(() -> adapter.execute(compiled.program(), player, 1, slot, invocation));
        if (!result.successful()) ProgramRunObservations.rejected(invocation, result.nodeId(),
                result.vmDiagnostic(), result.port(), result.detail());
        var status = !result.successful ? AbilityProgramService.Status.FAILED
                : result.deferred ? AbilityProgramService.Status.DEFERRED
                : AbilityProgramService.Status.COMPLETED;
        return new AbilityProgramService.Result(
                status, result.nodeId, result.vmDiagnostic.name(), List.of());
    }

    public static void executeDarkmatterEvent(ServerPlayer owner, String name, DarkmatterBlocks.Event event) {
        var category = DarkmatterProgramNodeCatalog.DARKMATTER;
        if (!ownsCategory(owner, category) || !unlocked(owner)) return;
        var data = AbilitySystemServer.getSystem(owner).getPlayerData(owner.getUUID());
        var library = book(data, category, owner.getUUID()).packages();
        var behavior = library.get(name);
        if (behavior == null) return;
        var level = owner.level();
        var keyText = event.dimension() + "/" + event.position().asLong();
        var key = UUID.nameUUIDFromBytes(keyText.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (ServerProgramScheduler.contains(level.getServer(),
                new ServerProgramScheduler.SessionKey(owner.getUUID(), category, key, 0))
                || !ACTIVE_BLOCK_EVENTS.add(owner.getUUID())) return;
        try {
            var arguments = new LinkedHashMap<String, ProgramValue<?>>();
            int entityIndex = 0;
            int factorIndex = 0;
            var position = event.position();
            for (var port : behavior.inputs()) {
                var type = port.type();
                ProgramValue<?> value = null;
                if (type.equals(ProgramValueTypes.BLOCK_POSITION)) {
                    value = new ProgramValue<>(type, new ProgramBlockPosition(event.dimension(),
                            position.getX(), position.getY(), position.getZ()));
                } else if (type.equals(ProgramValueTypes.WORLD_POSITION)) {
                    value = new ProgramValue<>(type, new ProgramWorldPosition(event.dimension(),
                            position.getX() + .5, position.getY() + .5, position.getZ() + .5));
                } else if (type.equals(ProgramValueTypes.VECTOR)) {
                    value = new ProgramValue<>(type, new ProgramVector(
                            position.getX() + .5, position.getY() + .5, position.getZ() + .5));
                } else if (type.equals(ProgramValueTypes.TEXT)) {
                    value = new ProgramValue<>(type, event.trigger().name().toLowerCase(Locale.ROOT));
                } else if (type.equals(ProgramValueTypes.ENTITY_REFERENCE) || type.equals(ProgramValueTypes.LIVING_ENTITY_REFERENCE)) {
                    var uuid = entityIndex++ == 0 ? event.actor() : event.hit();
                    var entity = uuid == null ? null : level.getEntity(uuid);
                    if (entity != null && event.contains(entity)
                            && (type.equals(ProgramValueTypes.ENTITY_REFERENCE) || entity instanceof net.minecraft.world.entity.LivingEntity)) {
                        value = new ProgramValue<>(type, entity);
                    }
                } else if (type.equals(ProgramValueTypes.FACTOR)) {
                    var index = factorIndex++;
                    var uuid = index == 1 ? event.actor() : event.hit();
                    var entity = uuid == null ? null : level.getEntity(uuid);
                    var factor = index == 0
                            ? new ProgramFactor.Vector(new ProgramVector(position.getX() + .5, position.getY() + .5, position.getZ() + .5))
                            : entity != null && event.contains(entity) ? new ProgramFactor.Entity(uuid) : ProgramFactor.Empty.INSTANCE;
                    value = new ProgramValue<>(type, factor);
                }
                if (value == null && port.required()) return;
                if (value != null) arguments.put(port.name(), value);
            }
            if (!consumeAutomaticRunBudget(owner.getUUID(), level.getGameTime())) return;
            var capabilities = learnedCapabilities(data);
            var compiled = AbilityProgramDefinitions.require(category).compile(behavior.program(), capabilities);
            if (!compiled.valid()) return;
            var invocation = new ProgramInvocationContext(key, 0, null, null, 0, null, null, null);
            invocation.bindPackages(category, library, capabilities);
            invocation.bindBlockEvent(event, arguments);
            OutputControl.callWithoutOutputAdjustment(() -> executeDarkmatter(compiled.program(), owner, 1, 0, invocation));
        } finally {
            ACTIVE_BLOCK_EVENTS.remove(owner.getUUID());
        }
    }

    public static boolean admitBlockEffect(ServerPlayer owner, long gameTime) {
        return ownsCategory(owner, DarkmatterProgramNodeCatalog.DARKMATTER)
                && consumeAutomaticRunBudget(owner.getUUID(), gameTime);
    }

    private static boolean ownsCategory(ServerPlayer player, Identifier category) {
        var current = AbilitySystemServer.getSystem(player)
                .getPlayerAbilityCategory(player.getUUID());
        return current != null && current.getKey().equals(category);
    }

    private static boolean unlocked(ServerPlayer player) {
        return AbilitySystemServer.getSystem(player).getPlayerLevel(player.getUUID()) >= 5;
    }

    private static boolean acceptSequence(ServerPlayer player, long sequence) {
        if (sequence < 0) return false;
        var previous = LAST_EXECUTION_SEQUENCE.get(player.getUUID());
        if (previous != null && sequence <= previous) return false;
        LAST_EXECUTION_SEQUENCE.put(player.getUUID(), sequence);
        return true;
    }

    private static void sync(ServerPlayer player, Identifier category, ProgramBook book) {
        ProgramRunObservations.invalidate(player);
        ProgramNetworkMetrics.send(player, new SyncPacket(
                category.toString(),
                AbilityProgramDefinitions.require(category).extensionFingerprint(),
                ProgramBookCodec.encode(book),
                AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID()).isProgramStarterDismissed()
        ));
    }

    private static ExecutionOutcome executeAccelerator(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = AcceleratorProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static ExecutionOutcome executeAeromanip(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = AeromanipProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static ExecutionOutcome executeDarkmatter(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = DarkmatterProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static CategoryExecutionAdapter executionAdapter(Identifier category) {
        var builtin = EXECUTION_ADAPTERS.get(category);
        if (builtin != null) return builtin;
        return AbilityProgramDefinitions.find(category) == null ? null : (program, player, costMultiplier, slot, invocation) -> {
            var definition = AbilityProgramDefinitions.require(category);
            var transaction = ProgramActionTransaction.sequential();
            var targets = new ServerProgramTargetResolver(player, definition.category(),
                    ProgramFactor.Collection.MAX_MEMBERS);
            var frame = new ProgramExecutionFrame(transaction, targets, invocation, player.level()::getGameTime);
            var execution = ServerProgramExecution.execute(program, player, category, 16384,
                    definition.executors(), frame, transaction, invocation);
            if (execution.accepted()) return ExecutionOutcome.success(
                    execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
            return failureOutcome(execution.vmResult(), execution.transactionResult());
        };
    }

    private static ExecutionOutcome executeElectromaster(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = ElectromasterProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static ExecutionOutcome executeTeleport(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = TeleportProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static ExecutionOutcome executeMeltdowner(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = MeltdownerProgramExecutionBridge.executeServer(
                program, player, costMultiplier, invocation);
        if (execution.successful()) return ExecutionOutcome.success(
                execution.vmResult().status() != ProgramVmResult.Status.COMPLETED);
        return failureOutcome(execution.vmResult(), execution.transactionResult());
    }

    private static ExecutionOutcome failureOutcome(
            ProgramVmResult vmResult,
            Optional<ProgramActionTransaction.Result> transactionResult
    ) {
        var failure = vmResult.status() != ProgramVmResult.Status.FAILED && transactionResult.isPresent()
                ? settlementFailure(transactionResult.get()) : vmResult;
        return new ExecutionOutcome(
                false,
                false,
                failure.nodeId(), failure.diagnostic(), failure.port(), failure.detail()
        );
    }

    private static ExecutionOutcome executeMentalout(
            CompiledProgram program,
            ServerPlayer player,
            float costMultiplier,
            int slot,
            ProgramInvocationContext invocation
    ) {
        var execution = PrecisionOperationRuntime.execute(
                player, slot, program, false, costMultiplier, invocation);
        if (execution.state() != PrecisionOperationRuntime.ExecutionState.FAILED) {
            return ExecutionOutcome.success(ServerProgramScheduler.contains(
                    player.level().getServer(),
                    new ServerProgramScheduler.SessionKey(
                            player.getUUID(),
                            PrecisionProgramNodeCatalog.MENTALOUT,
                            invocation.programId(),
                            invocation.slot()
                    )
            ));
        }
        var failure = execution.vmFailure();
        if (failure != null) {
            return new ExecutionOutcome(false, false, failure.nodeId(), failure.diagnostic(),
                    failure.port(), failure.detail());
        }
        return new ExecutionOutcome(
                false,
                false,
                execution.nodeId(),
                precisionDiagnostic(execution.diagnostic()),
                null,
                null
        );
    }

    public static ProgramVmDiagnostic precisionDiagnostic(PrecisionGraph.Diagnostic diagnostic) {
        return switch (diagnostic) {
            case OK -> ProgramVmDiagnostic.NONE;
            case INSUFFICIENT_CP -> ProgramVmDiagnostic.INSUFFICIENT_CP;
            case SKILL_UNAVAILABLE -> ProgramVmDiagnostic.SKILL_UNAVAILABLE;
            case PROTECTED_TARGET -> ProgramVmDiagnostic.TARGET_PROTECTED;
            case UNSUPPORTED_TARGET -> ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED;
            case TARGET_UNAVAILABLE -> ProgramVmDiagnostic.TARGET_INVALID;
            case NO_EFFECTIVE_TARGET, MISSING_INPUT -> ProgramVmDiagnostic.MISSING_INPUT_VALUE;
            case INVALID_DIRECTION -> ProgramVmDiagnostic.INVALID_DIRECTION;
            case ADAPTER_ERROR -> ProgramVmDiagnostic.EXECUTOR_ERROR;
            case CONTROL_RESISTANCE, NO_SIGHT_TARGET, NO_EFFECTIVE_SUBJECTS,
                 UNREACHABLE_DESTINATION, PROFICIENCY_REQUIRED, TARGET_LIMIT, CLIENT_TIMEOUT,
                 PLANNING_BUDGET_EXHAUSTED, UNSUPPORTED_MOVEMENT_MODE,
                 DIVISION_BY_ZERO, NON_FINITE_RESULT -> ProgramVmDiagnostic.valueOf(diagnostic.name());
            default -> ProgramVmDiagnostic.ACTION_REJECTED;
        };
    }

    public static ProgramVmResult settlementFailure(ProgramActionTransaction.Result transaction) {
        String detail = "commit_failed";
        String port = null;
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (var cause = transaction.cause(); cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof ProgramActionFailure failure) {
                detail = failure.detail().isBlank() ? null : failure.detail();
                port = failure.port();
                break;
            }
            if (cause instanceof ProgramActionRejection) {
                detail = null;
                break;
            }
        }
        return new ProgramVmResult(ProgramVmResult.Status.FAILED, transaction.nodeId(),
                actionDiagnostic(transaction.cause()), port, detail);
    }

    static ProgramVmDiagnostic actionDiagnostic(@Nullable Throwable cause) {
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (var current = cause; current != null && seen.add(current); current = current.getCause()) {
            if (current instanceof ProgramActionFailure failure) return failure.diagnostic();
            if (current instanceof ProgramActionRejection rejection) {
                return switch (rejection.reason()) {
                    case PREPARING -> ProgramVmDiagnostic.ACTION_PREPARING;
                    case STALE_BINDING -> ProgramVmDiagnostic.ACTION_BINDING_STALE;
                    case CONFLICTING_INPUTS -> ProgramVmDiagnostic.ACTION_INPUT_CONFLICT;
                    case INVALID_INPUT -> ProgramVmDiagnostic.ACTION_INPUT_INVALID;
                    case TARGET_UNREACHABLE -> ProgramVmDiagnostic.ACTION_TARGET_UNREACHABLE;
                    case ACTION_BUSY -> ProgramVmDiagnostic.ACTION_BUSY;
                    case NATIVE_CAST_REJECTED -> ProgramVmDiagnostic.NATIVE_CAST_REJECTED;
                    case UNAVAILABLE -> ProgramVmDiagnostic.ACTION_UNAVAILABLE;
                    case INSUFFICIENT_CP -> ProgramVmDiagnostic.INSUFFICIENT_CP;
                };
            }
        }
        var message = failureMessage(cause);
        if (message.contains("zero")) return ProgramVmDiagnostic.DIVISION_BY_ZERO;
        if (message.contains("not finite")) return ProgramVmDiagnostic.NON_FINITE_RESULT;
        if (message.contains("insufficient cp")) return ProgramVmDiagnostic.INSUFFICIENT_CP;
        if (message.contains("skill is unavailable")) return ProgramVmDiagnostic.SKILL_UNAVAILABLE;
        if (containsAny(message,
                "block destruction is disabled",
                "block operations are disabled")) {
            return ProgramVmDiagnostic.BLOCK_BREAK_DISABLED;
        }
        if (message.contains("outside program range")) {
            return ProgramVmDiagnostic.TARGET_OUT_OF_RANGE;
        }
        if (containsAny(message, "query range is outside the allowed limit",
                "query origin is outside the allowed area", "query center is out of range")) {
            return ProgramVmDiagnostic.QUERY_OUT_OF_RANGE;
        }
        if (message.contains("invalid query radius")) return ProgramVmDiagnostic.QUERY_RADIUS_INVALID;
        if (containsAny(message,
                "exceeds its power limit",
                "exceeds its strength limit")) {
            return ProgramVmDiagnostic.POWER_LIMIT;
        }
        if (containsAny(message,
                "in another dimension",
                "dimension is unavailable",
                "not loaded",
                "outside loaded world bounds",
                "outside the world border",
                "not loaded or in bounds")) {
            return ProgramVmDiagnostic.WORLD_UNAVAILABLE;
        }
        if (containsAny(message,
                "friendly-fire policy protects",
                "is protected",
                "is not editable")) {
            return ProgramVmDiagnostic.TARGET_PROTECTED;
        }
        if (containsAny(message,
                "block destruction",
                "cannot be broken",
                "cannot be displaced",
                "cannot disassemble this block",
                "unable to break")) {
            return ProgramVmDiagnostic.BLOCK_UNBREAKABLE;
        }
        if (containsAny(message,
                "destination is occupied",
                "occupies the block destination",
                "destination cannot be replaced",
                "unable to clear",
                "unable to place",
                "cannot survive at destination",
                "cannot survive at target")) {
            return ProgramVmDiagnostic.DESTINATION_BLOCKED;
        }
        if (containsAny(message,
                "destination is unsafe",
                "destination is not safe")) {
            return ProgramVmDiagnostic.DESTINATION_UNSAFE;
        }
        if (containsAny(message,
                "inventory cannot hold",
                "inventory is full")) {
            return ProgramVmDiagnostic.INVENTORY_FULL;
        }
        if (message.contains("direction") && containsAny(message,
                "invalid",
                "non-vertical",
                "is required")) {
            return ProgramVmDiagnostic.INVALID_DIRECTION;
        }
        if (message.contains("unable to spawn")) return ProgramVmDiagnostic.SPAWN_FAILED;
        if (containsAny(message,
                "target rejected forced movement",
                "entity rejected forced teleportation",
                "entity rejected forced airflow movement",
                "atomic jet target rejected movement",
                "target rejected magnetic movement")) {
            return ProgramVmDiagnostic.TARGET_MOVEMENT_PROTECTED;
        }
        if (containsAny(message,
                "not magnetic",
                "not magnetically movable",
                "not supported",
                "cannot support a temporary jet nozzle")) {
            return ProgramVmDiagnostic.TARGET_TYPE_UNSUPPORTED;
        }
        if (containsAny(message,
                "rejected forced",
                "target rejected",
                "entity displacement was rejected",
                "rejected damage")) {
            return ProgramVmDiagnostic.TARGET_REJECTED;
        }
        if (containsAny(message,
                "target is invalid",
                "target block is invalid",
                "entity cannot be",
                "cannot support",
                "cannot be pushed",
                "cannot be teleported",
                "cannot be disassembled")) {
            return ProgramVmDiagnostic.TARGET_INVALID;
        }
        if (containsAny(message,
                "was rejected",
                "cast was rejected",
                "creation was rejected",
                "no permitted force",
                "slot is empty",
                "empty item stack",
                "source equals destination",
                "source and destination are equal")) {
            return ProgramVmDiagnostic.ACTION_CONDITION_FAILED;
        }
        return ProgramVmDiagnostic.ACTION_REJECTED;
    }

    private static String failureMessage(@Nullable Throwable cause) {
        var result = new StringBuilder();
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (var current = cause; current != null && seen.add(current); current = current.getCause()) {
            if (current.getMessage() == null || current.getMessage().isBlank()) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(current.getMessage().toLowerCase(Locale.ROOT));
        }
        return result.toString();
    }

    private static boolean containsAny(String value, String... candidates) {
        for (var candidate : candidates) {
            if (value.contains(candidate)) return true;
        }
        return false;
    }

    private static void writeBytes(ByteBuf buf, byte[] bytes, int maximum) {
        if (bytes == null || bytes.length > maximum) {
            throw new EncoderException("Ability program payload exceeds its limit");
        }
        ByteBufCodecs.VAR_INT.encode(buf, bytes.length);
        buf.writeBytes(bytes);
    }

    private static byte[] readBytes(ByteBuf buf, int maximum) {
        var length = ByteBufCodecs.VAR_INT.decode(buf);
        if (length < 0 || length > maximum || length > buf.readableBytes()) {
            throw new DecoderException("Invalid ability program length");
        }
        var bytes = new byte[length];
        buf.readBytes(bytes);
        return bytes;
    }

    private static FeedbackType feedbackType(int ordinal) {
        var values = FeedbackType.values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : FeedbackType.ERROR;
    }

    private static ResultCode resultCode(int ordinal) {
        var values = ResultCode.values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : ResultCode.INVALID_PROGRAM;
    }

    private static @Nullable ProgramDiagnosticCode programDiagnostic(int ordinal) {
        var values = ProgramDiagnosticCode.values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
    }

    private static ProgramVmDiagnostic vmDiagnostic(int ordinal) {
        var values = ProgramVmDiagnostic.values();
        return ordinal >= 0 && ordinal < values.length
                ? values[ordinal] : ProgramVmDiagnostic.NONE;
    }

    public enum FeedbackType {
        SAVE,
        IMPORT,
        COMPLETED,
        ERROR,
        LOOP_ENABLED,
        LOOP_DISABLED,
        DEFERRED,
        TRACE,
        DEFERRED_ERROR,
        PACKAGE_SAVE
    }

    public enum ResultCode {
        OK,
        INVALID_CATEGORY,
        REVISION_CONFLICT,
        TOO_LARGE,
        INVALID_PROGRAM,
        EMPTY_PROGRAM,
        EXECUTION_UNSUPPORTED,
        EXECUTION_FAILED
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void observe(ObserveRunPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (packet.target == null) {
                ProgramRunObservations.unsubscribe(player, packet.token);
                return;
            }
            var target = packet.target;
            if (!unlocked(player) || !player.isAlive() || player.isSpectator()
                    || !isSupportedCategory(target.category()) || !ownsCategory(player, target.category())
                    || !player.level().dimension().identifier().equals(target.dimension())) return;
            var data = AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID());
            var current = book(data, target.category(), player.getUUID());
            var program = current.slot(target.slot()).program();
            if (program == null || current.revision() != target.bookRevision()
                    || !program.id().equals(target.programId())) return;
            ProgramRunObservations.subscribe(player, packet.token, target);
        }

        @SubscribePacket
        public static void dismissStarter(DismissStarterPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!unlocked(player)) return;
            AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID()).dismissProgramStarter();
        }

        @SubscribePacket
        public static void request(RequestPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!unlocked(player)) return;
            var category = parseCategory(packet.category);
            if (!isSupportedCategory(category) || !ownsCategory(player, category)) return;
            var data = AbilitySystemServer.getSystem(player).getPlayerData(player.getUUID());
            sync(player, category, book(data, category, player.getUUID()));
        }

        @SubscribePacket
        public static void importBook(ImportPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!unlocked(player)) return;
            var category = parseCategory(packet.category);
            if (!isSupportedCategory(category) || !ownsCategory(player, category)) {
                result(player, packet.category, 0, FeedbackType.ERROR, 0L,
                        ResultCode.INVALID_CATEGORY, null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            var playerData = AbilitySystemServer.getSystem(player)
                    .getPlayerData(player.getUUID());
            var current = book(playerData, category, player.getUUID());
            if (packet.expectedRevision != current.revision() || !empty(current)) {
                result(player, packet.category, current.selectedSlot(), FeedbackType.ERROR,
                        current.revision(), ResultCode.REVISION_CONFLICT,
                        null, -1, ProgramVmDiagnostic.NONE);
                sync(player, category, current);
                return;
            }
            var decoded = ProgramBookCodec.decode(packet.book);
            if (!decoded.valid() || !validBook(category, decoded.book())) {
                result(player, packet.category, 0, FeedbackType.ERROR,
                        current.revision(),
                        decoded.diagnostic() == ProgramBookCodec.Diagnostic.TOO_LARGE
                                ? ResultCode.TOO_LARGE : ResultCode.INVALID_PROGRAM,
                        null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            var capabilities = learnedCapabilities(playerData);
            var definition = AbilityProgramDefinitions.require(category);
            var lookup = definition.nodeLookup();
            var migrated = ProgramStoredGraphRecovery.book(
                    ProgramGraphMigrations.migrateBook(decoded.book(), category, lookup), lookup);
            if (!ProgramPackageValidation.valid(migrated.packages(), definition, capabilities)) {
                result(player, packet.category, migrated.selectedSlot(), FeedbackType.ERROR, current.revision(),
                        ResultCode.INVALID_PROGRAM, ProgramDiagnosticCode.INVALID_CONFIGURATION, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            for (var slot = 0; slot < SLOT_COUNT; slot++) {
                var program = migrated.slot(slot).program();
                if (program == null) continue;
                var compiled = definition.compile(program, capabilities);
                if (!compiled.valid()) {
                    var diagnostic = compiled.diagnostics().getFirst();
                    result(player, packet.category, slot, FeedbackType.ERROR,
                            current.revision(), ResultCode.INVALID_PROGRAM,
                            diagnostic.code(), diagnostic.nodeId(), ProgramVmDiagnostic.NONE, diagnostic.port());
                    return;
                }
            }
            var imported = new ProgramBook(
                    ProgramBook.CURRENT_SCHEMA_VERSION,
                    current.revision() + 1L,
                    migrated.selectedSlot(),
                    migrated.slots(), migrated.packages()
            );
            for (var slot = 0; slot < current.slots().size(); slot++) {
                var previousProgram = current.slot(slot).program();
                if (previousProgram == null) continue;
                LOOP_EXECUTION_COUNTS.remove(new LoopExecutionKey(
                        player.getUUID(), category, slot, previousProgram.id()));
                ServerProgramScheduler.cancel(
                        player.level().getServer(),
                        new ServerProgramScheduler.SessionKey(
                                player.getUUID(), category, previousProgram.id(), slot)
                );
            }
            store(playerData, category, imported);
            result(player, packet.category, imported.selectedSlot(), FeedbackType.IMPORT,
                    imported.revision(), ResultCode.OK, null, -1, ProgramVmDiagnostic.NONE);
            sync(player, category, imported);
        }

        @SubscribePacket
        public static void save(SavePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var libraryOnly = packet.slot == SavePacket.PACKAGE_LIBRARY;
            if (!unlocked(player) && !libraryOnly) return;
            var category = parseCategory(packet.category);
            if (!isSupportedCategory(category) || !ownsCategory(player, category) || !unlocked(player)) {
                result(player, packet.category, packet.slot, libraryOnly ? FeedbackType.PACKAGE_SAVE : FeedbackType.ERROR, 0L,
                        ResultCode.INVALID_CATEGORY, null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            var playerData = AbilitySystemServer.getSystem(player)
                    .getPlayerData(player.getUUID());
            var current = book(playerData, category, player.getUUID());
            if (libraryOnly) {
                saveLibrary(player, playerData, category, current, packet);
                return;
            }
            if (packet.slot < 0 || packet.slot >= SLOT_COUNT
                    || packet.expectedRevision != current.revision()) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR,
                        current.revision(), ResultCode.REVISION_CONFLICT,
                        null, -1, ProgramVmDiagnostic.NONE);
                sync(player, category, current);
                return;
            }
            var packageEdit = ProgramBookCodec.isPackageEdit(packet.program)
                    ? ProgramBookCodec.decode(packet.program) : null;
            if (packageEdit != null && (!packageEdit.valid() || packageEdit.book().slots().size() != 1
                    || packageEdit.book().packages().values().stream()
                            .anyMatch(item -> !item.program().category().equals(category)))) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR, current.revision(),
                        ResultCode.INVALID_PROGRAM, null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            var decoded = packageEdit == null ? ProgramBookCodec.decodeProgram(packet.program)
                    : new ProgramBookCodec.ProgramDecodeResult(packageEdit.book().slot(0).program(),
                            ProgramBookCodec.Diagnostic.OK);
            if (!decoded.valid()) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR,
                        current.revision(),
                        decoded.diagnostic() == ProgramBookCodec.Diagnostic.TOO_LARGE
                                ? ResultCode.TOO_LARGE : ResultCode.INVALID_PROGRAM,
                        null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            var program = decoded.program();
            if (program != null) {
                if (!program.category().equals(category)) {
                    result(player, packet.category, packet.slot, FeedbackType.ERROR,
                            current.revision(), ResultCode.INVALID_CATEGORY,
                            ProgramDiagnosticCode.CATEGORY_MISMATCH, -1,
                            ProgramVmDiagnostic.NONE);
                    return;
                }
                var definition = AbilityProgramDefinitions.require(category);
                program = ProgramGraphMigrations.migrate(program, definition.nodeLookup()).program();
                var compiled = definition.compile(
                        program, learnedCapabilities(playerData));
                if (!compiled.valid()) {
                    var diagnostic = compiled.diagnostics().getFirst();
                    result(player, packet.category, packet.slot, FeedbackType.ERROR,
                            current.revision(), ResultCode.INVALID_PROGRAM,
                            diagnostic.code(), diagnostic.nodeId(), ProgramVmDiagnostic.NONE, diagnostic.port());
                    return;
                }
            }
            var changed = current.replaceSlot(packet.slot, program).select(packet.slot);
            if (packageEdit != null) {
                var packages = packageEdit.book().packages();
                var definition = AbilityProgramDefinitions.require(category);
                var capabilities = learnedCapabilities(playerData);
                if (!ProgramPackageValidation.valid(packages, definition, capabilities)) {
                    result(player, packet.category, packet.slot, FeedbackType.ERROR, current.revision(),
                            ResultCode.INVALID_PROGRAM, ProgramDiagnosticCode.INVALID_CONFIGURATION, -1, ProgramVmDiagnostic.NONE);
                    return;
                }
                changed = new ProgramBook(changed.schemaVersion(), changed.revision(), changed.selectedSlot(),
                        changed.slots(), packages);
            }
            final byte[] encoded;
            try {
                encoded = ProgramBookCodec.encode(changed);
            } catch (IllegalArgumentException oversized) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR, current.revision(),
                        ResultCode.TOO_LARGE, null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            cancelReplacedPrograms(player, category, packet.slot, current, changed, packageEdit != null);
            playerData.setAbilityProgramBook(category.toString(), Base64.getEncoder().encodeToString(encoded));
            result(player, packet.category, packet.slot, FeedbackType.SAVE,
                    changed.revision(), ResultCode.OK, null, -1, ProgramVmDiagnostic.NONE);
            sync(player, category, changed);
        }

        private static void saveLibrary(ServerPlayer player, Player playerData, Identifier category,
                                        ProgramBook current, SavePacket packet) {
            var resultCode = ResultCode.REVISION_CONFLICT;
            var stored = current;
            if (packet.expectedRevision == current.revision()) {
                var decoded = ProgramBookCodec.decodePackageLibrary(packet.program);
                resultCode = ResultCode.INVALID_PROGRAM;
                if (decoded.valid() && ProgramPackageValidation.valid(decoded.book().packages(),
                        AbilityProgramDefinitions.require(category), learnedCapabilities(playerData))) {
                    var changed = current.withPackages(decoded.book().packages());
                    try {
                        if (changed != current) store(playerData, category, changed);
                        stored = changed;
                        resultCode = ResultCode.OK;
                    } catch (IllegalArgumentException oversized) {
                        resultCode = ResultCode.TOO_LARGE;
                    }
                }
            }
            result(player, packet.category, SavePacket.PACKAGE_LIBRARY, FeedbackType.PACKAGE_SAVE,
                    stored.revision(), resultCode, null, -1, ProgramVmDiagnostic.NONE);
            sync(player, category, stored);
        }

        private static void cancelReplacedPrograms(ServerPlayer player, Identifier category, int editedSlot,
                                                   ProgramBook current, ProgramBook changed, boolean libraryChanged) {
            var playerId = player.getUUID();
            for (int slot = 0; slot < current.slots().size(); slot++) {
                if (!libraryChanged && slot != editedSlot) continue;
                var old = current.slot(slot).program();
                if (old == null) continue;
                var loopKey = new LoopExecutionKey(playerId, category, slot, old.id());
                LOOP_EXECUTION_COUNTS.remove(loopKey);
                LAST_TRACE_TICK.remove(loopKey);
                FAILED_LOOP_RETRY_AT.remove(loopKey);
                ServerProgramScheduler.cancel(player.level().getServer(),
                        new ServerProgramScheduler.SessionKey(playerId, category, old.id(), slot));
            }
            var replacement = changed.slot(editedSlot).program();
            if (replacement != null) {
                var loopKey = new LoopExecutionKey(playerId, category, editedSlot, replacement.id());
                LOOP_EXECUTION_COUNTS.remove(loopKey);
                LAST_TRACE_TICK.remove(loopKey);
                FAILED_LOOP_RETRY_AT.remove(loopKey);
            }
        }

        @SubscribePacket
        public static void updateKeys(ProgramKeyState.InputPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (player.isAlive() && !player.isSpectator() && unlocked(player)) {
                ProgramKeyState.accept(player, packet.keys());
            }
        }

        @SubscribePacket
        public static void execute(ExecutePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!unlocked(player)) return;
            var category = parseCategory(packet.category);
            if (!isSupportedCategory(category) || !ownsCategory(player, category)) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR, 0L,
                        ResultCode.INVALID_CATEGORY, null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            if (packet.slot < 0 || packet.slot >= SLOT_COUNT
                    || !acceptSequence(player, packet.sequence)) return;
            var playerData = AbilitySystemServer.getSystem(player)
                    .getPlayerData(player.getUUID());
            var current = book(playerData, category, player.getUUID());
            var program = current.slot(packet.slot).program();
            if (program == null || program.graph().nodes().isEmpty()) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR,
                        current.revision(), ResultCode.EMPTY_PROGRAM,
                        ProgramDiagnosticCode.EMPTY_PROGRAM, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            var compiled = AbilityProgramDefinitions.require(category).compile(
                    program, learnedCapabilities(playerData));
            if (!compiled.valid()) {
                var diagnostic = compiled.diagnostics().getFirst();
                result(player, packet.category, packet.slot, FeedbackType.ERROR,
                        current.revision(), ResultCode.INVALID_PROGRAM,
                        diagnostic.code(), diagnostic.nodeId(), ProgramVmDiagnostic.NONE, diagnostic.port());
                return;
            }
            var loopToggle = ProgramTriggers.toggleLoop(program).orElse(null);
            if (loopToggle != null) {
                LOOP_EXECUTION_COUNTS.remove(new LoopExecutionKey(
                        player.getUUID(), category, packet.slot, program.id()));
                ServerProgramScheduler.cancel(
                        player.level().getServer(),
                        new ServerProgramScheduler.SessionKey(
                                player.getUUID(), category, program.id(), packet.slot)
                );
                var changed = current.replaceSlot(packet.slot, loopToggle.program())
                        .select(packet.slot);
                store(playerData, category, changed);
                result(
                        player,
                        packet.category,
                        packet.slot,
                        loopToggle.enabled()
                                ? FeedbackType.LOOP_ENABLED : FeedbackType.LOOP_DISABLED,
                        changed.revision(),
                        ResultCode.OK,
                        null,
                        -1,
                        ProgramVmDiagnostic.NONE
                );
                sync(player, category, changed);
                return;
            }
            if (!ProgramTriggers.acceptsManualExecution(compiled.program())) return;
            if (ServerProgramScheduler.contains(
                    player.level().getServer(),
                    new ServerProgramScheduler.SessionKey(
                            player.getUUID(), category, program.id(), packet.slot)
            )) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR,
                        current.revision(), ResultCode.EXECUTION_FAILED,
                        null, -1, ProgramVmDiagnostic.ALREADY_RUNNING);
                return;
            }
            var adapter = executionAdapter(category);
            if (adapter == null) {
                result(player, packet.category, packet.slot, FeedbackType.ERROR,
                        current.revision(), ResultCode.EXECUTION_UNSUPPORTED,
                        null, -1, ProgramVmDiagnostic.NONE);
                return;
            }
            var invocation = new ProgramInvocationContext(
                    program.id(), packet.slot, null, null, 0L,
                    null, null, null);
            invocation.bindPackages(category, current.packages(), learnedCapabilities(playerData));
            ProgramRunObservations.begin(player, category, packet.slot, program.id(), current.revision(), invocation);
            var outcome = OutputControl.callWithoutOutputAdjustment(
                    () -> adapter.execute(
                            compiled.program(),
                            player,
                            1.0f,
                            packet.slot,
                            invocation
                    ));
            if (!outcome.successful()) ProgramRunObservations.rejected(invocation, outcome.nodeId(),
                    outcome.vmDiagnostic(), outcome.port(), outcome.detail());
            if (outcome.deferred()) {
                invocation.onSettled(result -> sendRunTrace(player, category, packet.slot,
                        current.revision(), invocation, result, true));
            }
            result(player, packet.category, packet.slot,
                    outcome.successful
                            ? outcome.deferred ? FeedbackType.DEFERRED : FeedbackType.COMPLETED
                            : invocation.errorsSilenced() ? FeedbackType.TRACE : FeedbackType.ERROR,
                    current.revision(),
                    outcome.successful ? ResultCode.OK : ResultCode.EXECUTION_FAILED,
                    null, outcome.nodeId, outcome.vmDiagnostic, outcome.port(), outcome.detail(),
                    invocation.runTrace().steps(), invocation.runTrace().truncated());
        }

        private static void result(
                ServerPlayer player,
                String category,
                int slot,
                FeedbackType type,
                long revision,
                ResultCode code,
                @Nullable ProgramDiagnosticCode diagnostic,
                int nodeId,
                ProgramVmDiagnostic vmDiagnostic
        ) {
            result(player, category, slot, type, revision, code, diagnostic, nodeId,
                    vmDiagnostic, null, null);
        }

        private static void result(
                ServerPlayer player, String category, int slot, FeedbackType type,
                long revision, ResultCode code, @Nullable ProgramDiagnosticCode diagnostic,
                int nodeId, ProgramVmDiagnostic vmDiagnostic, @Nullable String port
        ) {
            result(player, category, slot, type, revision, code, diagnostic, nodeId,
                    vmDiagnostic, port, null);
        }

        private static void result(
                ServerPlayer player, String category, int slot, FeedbackType type,
                long revision, ResultCode code, @Nullable ProgramDiagnosticCode diagnostic,
                int nodeId, ProgramVmDiagnostic vmDiagnostic, @Nullable String port,
                @Nullable String detail
        ) {
            result(player, category, slot, type, revision, code, diagnostic, nodeId,
                    vmDiagnostic, port, detail, List.of(), false);
        }

        private static void result(
                ServerPlayer player, String category, int slot, FeedbackType type,
                long revision, ResultCode code, @Nullable ProgramDiagnosticCode diagnostic,
                int nodeId, ProgramVmDiagnostic vmDiagnostic, @Nullable String port,
                @Nullable String detail, List<ProgramRunTrace.Step> trace, boolean traceTruncated
        ) {
            ProgramNetworkMetrics.send(player, new ResultPacket(
                    category,
                    Mth.clamp(slot, 0, SLOT_COUNT - 1),
                    type,
                    Math.max(0L, revision),
                    code,
                    diagnostic,
                    nodeId,
                    vmDiagnostic, port, detail, trace, traceTruncated
            ));
        }
    }

    public static final class Client {
        private Client() {
        }

        @SubscribePacket
        public static void runStatus(RunStatusPacket packet) {
            AbilityProgramEditorClient.handleRunStatus(packet.status);
        }

        @SubscribePacket
        public static void sync(SyncPacket packet) {
            var category = parseCategory(packet.category);
            if (category == null) return;
            if (!compatibleExtensionFingerprint(category, packet.extensionFingerprint)) {
                AbilityProgramEditorClient.handleExtensionMismatch(category);
                return;
            }
            AbilityProgramEditorClient.handleSync(category, packet.book, packet.starterDismissed);
        }

        @SubscribePacket
        public static void result(ResultPacket packet) {
            var category = parseCategory(packet.category);
            if (category == null) return;
            AbilityProgramEditorClient.handleResult(
                    category,
                    packet.slot,
                    packet.type,
                    packet.revision,
                    packet.code,
                    packet.diagnostic,
                    packet.nodeId,
                    packet.vmDiagnostic, packet.port, packet.detail,
                    packet.trace, packet.traceTruncated
            );
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ObserveRunPacket extends Packet<ServerGamePacketListenerImpl, ObserveRunPacket> {
        public static final StreamCodec<ByteBuf, ObserveRunPacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.OBSERVE_RUN, StreamCodec.of((buffer, packet) -> {
                    ProgramRunStatusCodec.writeUuid(buffer, packet.token);
                    buffer.writeBoolean(packet.target != null);
                    if (packet.target != null) ProgramRunStatusCodec.writeTarget(buffer, packet.target);
                }, buffer -> new ObserveRunPacket(ProgramRunStatusCodec.readUuid(buffer),
                        buffer.readBoolean() ? ProgramRunStatusCodec.readTarget(buffer) : null)));
        private final UUID token;
        private final ProgramRunStatus.@Nullable Target target;

        public ObserveRunPacket(UUID token, ProgramRunStatus.@Nullable Target target) {
            this.token = Objects.requireNonNull(token); this.target = target;
        }
        @Override public PacketType<ServerGamePacketListenerImpl, ObserveRunPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_OBSERVE_RUN.get();
        }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class RunStatusPacket extends Packet<ClientPacketListener, RunStatusPacket> {
        public static final StreamCodec<ByteBuf, RunStatusPacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.RUN_STATUS, ProgramRunStatusCodec.CODEC.map(RunStatusPacket::new, packet -> packet.status));
        private final ProgramRunStatus status;
        public RunStatusPacket(ProgramRunStatus status) { this.status = Objects.requireNonNull(status); }
        public ProgramRunStatus status() { return status; }
        @Override public PacketType<ClientPacketListener, RunStatusPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_RUN_STATUS.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class DismissStarterPacket extends Packet<ServerGamePacketListenerImpl, DismissStarterPacket> {
        public static final StreamCodec<ByteBuf, DismissStarterPacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.DISMISS_STARTER, StreamCodec.of(
                (buf, packet) -> {}, buf -> new DismissStarterPacket()));

        @Override
        public PacketType<ServerGamePacketListenerImpl, DismissStarterPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_DISMISS_STARTER.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class RequestPacket extends Packet<ServerGamePacketListenerImpl, RequestPacket> {
        public static final StreamCodec<ByteBuf, RequestPacket> CODEC =
                ProgramNetworkMetrics.instrument(ProgramNetworkMetrics.Kind.REQUEST,
                        ByteBufCodecs.STRING_UTF8.map(RequestPacket::new, packet -> packet.category));
        private final String category;

        public RequestPacket(Identifier category) {
            this(Objects.requireNonNull(category, "category").toString());
        }

        private RequestPacket(String category) {
            this.category = category == null ? "" : category;
        }

        String category() {
            return category;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, RequestPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_REQUEST.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ImportPacket extends Packet<ServerGamePacketListenerImpl, ImportPacket> {
        public static final StreamCodec<ByteBuf, ImportPacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.IMPORT, StreamCodec.of(
                (buf, packet) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.category);
                    buf.writeLong(packet.expectedRevision);
                    writeBytes(buf, packet.book, ProgramBookCodec.MAX_BOOK_ENCODED_BYTES);
                },
                buf -> new ImportPacket(
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        buf.readLong(),
                        readBytes(buf, ProgramBookCodec.MAX_BOOK_ENCODED_BYTES)
                )
        ));
        private final String category;
        private final long expectedRevision;
        private final byte[] book;

        public ImportPacket(Identifier category, long expectedRevision, byte[] book) {
            this(Objects.requireNonNull(category, "category").toString(), expectedRevision, book);
        }

        private ImportPacket(String category, long expectedRevision, byte[] book) {
            this.category = category == null ? "" : category;
            this.expectedRevision = expectedRevision;
            this.book = book == null ? new byte[0] : book.clone();
        }

        String category() {
            return category;
        }

        long expectedRevision() {
            return expectedRevision;
        }

        byte[] book() {
            return book.clone();
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ImportPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_IMPORT.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class SavePacket extends Packet<ServerGamePacketListenerImpl, SavePacket> {
        public static final int PACKAGE_LIBRARY = -1;
        public static final StreamCodec<ByteBuf, SavePacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.SAVE, StreamCodec.of(
                (buf, packet) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.category);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.slot);
                    buf.writeLong(packet.expectedRevision);
                    writeBytes(buf, packet.program, ProgramBookCodec.isPackageEdit(packet.program)
                            ? ProgramBookCodec.MAX_BOOK_ENCODED_BYTES : ProgramBookCodec.MAX_PROGRAM_ENCODED_BYTES);
                },
                buf -> new SavePacket(
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        buf.readLong(),
                        readSaveBytes(buf)
                )
        ));
        private final String category;
        private final int slot;
        private final long expectedRevision;
        private final byte[] program;

        private static byte[] readSaveBytes(ByteBuf buf) {
            var bytes = readBytes(buf, ProgramBookCodec.MAX_BOOK_ENCODED_BYTES);
            if (bytes.length > ProgramBookCodec.MAX_PROGRAM_ENCODED_BYTES
                    && !ProgramBookCodec.isPackageEdit(bytes)) {
                throw new io.netty.handler.codec.DecoderException("Program exceeds packet limit");
            }
            return bytes;
        }

        public SavePacket(
                Identifier category,
                int slot,
                long expectedRevision,
                byte[] program
        ) {
            this(Objects.requireNonNull(category, "category").toString(),
                    slot, expectedRevision, program);
        }

        private SavePacket(String category, int slot, long expectedRevision, byte[] program) {
            this.category = category == null ? "" : category;
            this.slot = slot;
            this.expectedRevision = expectedRevision;
            this.program = program == null ? new byte[0] : program.clone();
        }

        String category() {
            return category;
        }

        int slot() {
            return slot;
        }

        long expectedRevision() {
            return expectedRevision;
        }

        byte[] program() {
            return program.clone();
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, SavePacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_SAVE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ExecutePacket extends Packet<ServerGamePacketListenerImpl, ExecutePacket> {
        public static final StreamCodec<ByteBuf, ExecutePacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.EXECUTE, StreamCodec.of(
                (buf, packet) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.category);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.slot);
                    buf.writeLong(packet.sequence);
                },
                buf -> new ExecutePacket(
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        buf.readLong()
                )
        ));
        private final String category;
        private final int slot;
        private final long sequence;

        public ExecutePacket(Identifier category, int slot, long sequence) {
            this(Objects.requireNonNull(category, "category").toString(), slot, sequence);
        }

        private ExecutePacket(String category, int slot, long sequence) {
            this.category = category == null ? "" : category;
            this.slot = slot;
            this.sequence = sequence;
        }

        String category() {
            return category;
        }

        int slot() {
            return slot;
        }

        long sequence() {
            return sequence;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ExecutePacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_EXECUTE.get();
        }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class SyncPacket extends Packet<ClientPacketListener, SyncPacket> {
        public static final StreamCodec<ByteBuf, SyncPacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.SYNC, StreamCodec.of(
                (buf, packet) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.category);
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.extensionFingerprint);
                    writeBytes(buf, packet.book, ProgramBookCodec.MAX_BOOK_ENCODED_BYTES);
                    buf.writeBoolean(packet.starterDismissed);
                },
                buf -> new SyncPacket(
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        readBytes(buf, ProgramBookCodec.MAX_BOOK_ENCODED_BYTES),
                        buf.readBoolean()
                )
        ));
        private final String category;
        private final String extensionFingerprint;
        private final byte[] book;
        private final boolean starterDismissed;

        public SyncPacket(String category, byte[] book) {
            this(category, book, false);
        }

        public SyncPacket(String category, byte[] book, boolean starterDismissed) {
            this(category, fingerprintFor(category), book, starterDismissed);
        }

        private SyncPacket(String category, String extensionFingerprint, byte[] book, boolean starterDismissed) {
            this.category = category == null ? "" : category;
            this.extensionFingerprint = extensionFingerprint == null
                    ? "" : extensionFingerprint;
            this.book = book == null ? new byte[0] : book.clone();
            this.starterDismissed = starterDismissed;
        }

        boolean starterDismissed() {
            return starterDismissed;
        }

        String category() {
            return category;
        }

        String extensionFingerprint() {
            return extensionFingerprint;
        }

        byte[] book() {
            return book.clone();
        }

        @Override
        public PacketType<ClientPacketListener, SyncPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_SYNC.get();
        }

        private static String fingerprintFor(@Nullable String rawCategory) {
            var category = rawCategory == null ? null : Identifier.tryParse(rawCategory);
            var definition = category == null ? null : AbilityProgramDefinitions.find(category);
            return definition == null ? "" : definition.extensionFingerprint();
        }
    }

    @PacketTarget(ThreadType.CLIENT)
    public static final class ResultPacket extends Packet<ClientPacketListener, ResultPacket> {
        public static final StreamCodec<ByteBuf, ResultPacket> CODEC = ProgramNetworkMetrics.instrument(
                ProgramNetworkMetrics.Kind.RESULT, StreamCodec.of(
                (buf, packet) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.category);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.slot);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.type.ordinal());
                    buf.writeLong(packet.revision);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.code.ordinal());
                    ByteBufCodecs.VAR_INT.encode(buf,
                            packet.diagnostic == null ? -1 : packet.diagnostic.ordinal());
                    ByteBufCodecs.VAR_INT.encode(buf, packet.nodeId);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.vmDiagnostic.ordinal());
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.port);
                    ByteBufCodecs.STRING_UTF8.encode(buf, packet.detail);
                    ByteBufCodecs.VAR_INT.encode(buf, packet.trace.size());
                    for (var step : packet.trace) {
                        ByteBufCodecs.VAR_INT.encode(buf, step.nodeId());
                        ByteBufCodecs.STRING_UTF8.encode(buf, step.flowOutput());
                        ByteBufCodecs.STRING_UTF8.encode(buf, step.detail());
                    }
                    buf.writeBoolean(packet.traceTruncated);
                },
                buf -> {
                    var category = ByteBufCodecs.STRING_UTF8.decode(buf);
                    var slot = ByteBufCodecs.VAR_INT.decode(buf);
                    var type = feedbackType(ByteBufCodecs.VAR_INT.decode(buf));
                    var revision = buf.readLong();
                    var code = resultCode(ByteBufCodecs.VAR_INT.decode(buf));
                    var diagnostic = programDiagnostic(ByteBufCodecs.VAR_INT.decode(buf));
                    var nodeId = ByteBufCodecs.VAR_INT.decode(buf);
                    var vmDiagnostic = AbilityProgramManager.vmDiagnostic(ByteBufCodecs.VAR_INT.decode(buf));
                    var port = ByteBufCodecs.STRING_UTF8.decode(buf);
                    var detail = ByteBufCodecs.STRING_UTF8.decode(buf);
                    var count = ByteBufCodecs.VAR_INT.decode(buf);
                    if (count < 0 || count > ProgramRunTrace.MAX_STEPS) {
                        throw new DecoderException("Invalid program trace length");
                    }
                    var trace = new ArrayList<ProgramRunTrace.Step>(count);
                    for (var index = 0; index < count; index++) {
                        trace.add(new ProgramRunTrace.Step(ByteBufCodecs.VAR_INT.decode(buf),
                                ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf)));
                    }
                    return new ResultPacket(category, slot, type, revision, code,
                            diagnostic, nodeId, vmDiagnostic, port, detail, trace, buf.readBoolean());
                }
        ));
        private final String category;
        private final int slot;
        private final FeedbackType type;
        private final long revision;
        private final ResultCode code;
        private final @Nullable ProgramDiagnosticCode diagnostic;
        private final int nodeId;
        private final ProgramVmDiagnostic vmDiagnostic;
        private final String port;
        private final String detail;
        private final List<ProgramRunTrace.Step> trace;
        private final boolean traceTruncated;

        public ResultPacket(
                String category,
                int slot,
                FeedbackType type,
                long revision,
                ResultCode code,
                @Nullable ProgramDiagnosticCode diagnostic,
                int nodeId,
                ProgramVmDiagnostic vmDiagnostic
        ) {
            this(category, slot, type, revision, code, diagnostic, nodeId, vmDiagnostic, null, null);
        }

        public ResultPacket(
                String category, int slot, FeedbackType type, long revision, ResultCode code,
                @Nullable ProgramDiagnosticCode diagnostic, int nodeId,
                ProgramVmDiagnostic vmDiagnostic, @Nullable String port
        ) {
            this(category, slot, type, revision, code, diagnostic, nodeId,
                    vmDiagnostic, port, null);
        }

        public ResultPacket(
                String category, int slot, FeedbackType type, long revision, ResultCode code,
                @Nullable ProgramDiagnosticCode diagnostic, int nodeId,
                ProgramVmDiagnostic vmDiagnostic, @Nullable String port, @Nullable String detail
        ) {
            this(category, slot, type, revision, code, diagnostic, nodeId,
                    vmDiagnostic, port, detail, List.of(), false);
        }

        public ResultPacket(
                String category, int slot, FeedbackType type, long revision, ResultCode code,
                @Nullable ProgramDiagnosticCode diagnostic, int nodeId,
                ProgramVmDiagnostic vmDiagnostic, @Nullable String port, @Nullable String detail,
                List<ProgramRunTrace.Step> trace, boolean traceTruncated
        ) {
            this.port = port == null ? "" : port;
            this.detail = detail == null ? "" : detail;
            this.category = category == null ? "" : category;
            this.slot = slot;
            this.type = type == null ? FeedbackType.ERROR : type;
            this.revision = Math.max(0L, revision);
            this.code = code == null ? ResultCode.INVALID_PROGRAM : code;
            this.diagnostic = diagnostic;
            this.nodeId = nodeId;
            this.vmDiagnostic = vmDiagnostic == null
                    ? ProgramVmDiagnostic.NONE : vmDiagnostic;
            this.trace = List.copyOf(trace.subList(0, Math.min(trace.size(), ProgramRunTrace.MAX_STEPS)));
            this.traceTruncated = traceTruncated || trace.size() > ProgramRunTrace.MAX_STEPS;
        }

        String category() {
            return category;
        }

        int slot() {
            return slot;
        }

        FeedbackType type() {
            return type;
        }

        long revision() {
            return revision;
        }

        ResultCode code() {
            return code;
        }

        @Nullable ProgramDiagnosticCode diagnostic() {
            return diagnostic;
        }

        int nodeId() {
            return nodeId;
        }

        String port() {
            return port;
        }

        String detail() {
            return detail;
        }

        ProgramVmDiagnostic vmDiagnostic() {
            return vmDiagnostic;
        }

        List<ProgramRunTrace.Step> trace() {
            return trace;
        }

        boolean traceTruncated() {
            return traceTruncated;
        }

        @Override
        public PacketType<ClientPacketListener, ResultPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_RESULT.get();
        }
    }

    @FunctionalInterface
    private interface CategoryExecutionAdapter {
        ExecutionOutcome execute(
                CompiledProgram program,
                ServerPlayer player,
                float costMultiplier,
                int slot,
                ProgramInvocationContext invocation
        );
    }

    private record LoopExecutionKey(
            UUID ownerId,
            Identifier category,
            int slot,
            UUID programId
    ) {
    }

    private static final class AutomaticRunBudget {
        private long tick = Long.MIN_VALUE;
        private int remaining;
    }

    private record ExecutionOutcome(
            boolean successful,
            boolean deferred,
            int nodeId,
            ProgramVmDiagnostic vmDiagnostic,
            @Nullable String port,
            @Nullable String detail
    ) {
        private static ExecutionOutcome success(boolean deferred) {
            return new ExecutionOutcome(true, deferred, -1, ProgramVmDiagnostic.NONE, null, null);
        }
    }
}
