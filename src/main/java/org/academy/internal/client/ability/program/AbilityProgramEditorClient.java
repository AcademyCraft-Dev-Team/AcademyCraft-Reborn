package org.academy.internal.client.ability.program;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.gson.TypeHandler;
import org.academy.internal.client.ability.mentalout.ModularProgramEditorSession;
import org.academy.internal.client.ability.mentalout.ModularProgramScreen;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.program.*;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.editor.ProgramEditorDocument;
import org.academy.internal.common.ability.program.migrate.ProgramGraphMigrations;
import org.academy.internal.common.ability.program.migrate.ProgramStoredGraphRecovery;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.gui.AcademyTextStyle;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.misaka.MisakaNetworkClient;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

/**
 * Shared precision-operation entry and category program cache for every ability category.
 */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class AbilityProgramEditorClient {
    public static final String CONFIG_KEY = "ability_program_editor";
    public static final String KEY_NAME_OPEN = "ability_program_editor_open";
    public static final String KEY_NAME_SLOT_PREFIX = "ability_program_slot_";
    public static final int SLOT_COUNT = AbilityProgramManager.SLOT_COUNT;
    private static final Map<String, State> STATES = new HashMap<>();

    private static final BitSet sentKeys = new BitSet();
    private static final BitSet sampledKeys = new BitSet();
    private static Config config = new Config();
    private static @Nullable ModularProgramScreen screen;
    private static @Nullable Session activeSession;
    private static long executionSequence;
    private static boolean networkHandlersInitialized;
    // Connection-scoped cache; the preference itself belongs to the world's player data.
    private static @Nullable Boolean starterDismissed;
    private static final Identifier KEY_DOWN_NODE = AcademyCraft.academy("program/core/logic/key_down");
    private static @Nullable ProgramBook keySamplingBook;
    private static boolean keySamplingRequired;
    private static int keyRefreshTicks;
    private static Vec3 sentSightOffset = Vec3.ZERO;
    private static int sightTick = -1;

    private AbilityProgramEditorClient() {
    }

    public static void init() {
        initNetworkHandlers();
        AcademyCraftConfig.registerTypeHandler(CONFIG_KEY, Config.Action.INSTANCE);
        config = AcademyCraftClient.Config.INSTANCE.getConfig(CONFIG_KEY);
        var openKey = config.getKeyBindingMigratingDefaults(
                KEY_NAME_OPEN, defaultOpenKey(), legacyDefaultOpenKey());
        AcademyCraftClient.Config.INSTANCE.setConfig(CONFIG_KEY, config);
        AcademyCraftClient.Config.INSTANCE.save();
        InputSystem.addScreenKeyBinding(
                KEY_NAME_OPEN,
                openKey,
                context -> {
                    if (context.action() == InputConstants.PRESS && !ReflectionFilter.Client.hasPriorityForOpenInput(context)) {
                        openEditor();
                    }
                }
        );
        var slotKeys = new int[]{
                InputConstants.KEY_1,
                InputConstants.KEY_2,
                InputConstants.KEY_3,
                InputConstants.KEY_4,
                InputConstants.KEY_5,
                InputConstants.KEY_6,
                InputConstants.KEY_7,
                InputConstants.KEY_8,
                InputConstants.KEY_9,
                InputConstants.KEY_0
        };
        for (var slot = 0; slot < SLOT_COUNT; slot++) {
            var selectedSlot = slot;
            var keyName = KEY_NAME_SLOT_PREFIX + (slot + 1);
            InputSystem.addKeyBinding(
                    keyName,
                    config.getKeyBinding(keyName, defaultExecuteKey(slotKeys[slot])),
                    context -> {
                        if (context.action() == InputConstants.PRESS) execute(selectedSlot);
                    }
            );
        }
    }

    private static void initNetworkHandlers() {
        if (networkHandlersInitialized) return;
        networkHandlersInitialized = true;
        MisakaNetworkClient.NETWORK_MANAGER.register(AbilityProgramManager.Client.class);
    }

    public static void openEditor() {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        var category = AbilitySystemClient.category;
        if (player == null
                || !player.isAlive()
                || player.isSpectator()
                || minecraft.gui.screen() != null
                || !isSupportedCategory(category)) {
            return;
        }
        if (AbilitySystemClient.getLevel().getLevelCode() < 5) return;
        var state = state(player.getUUID(), category.getKey());
        activeSession = new Session(category, state);
        screen = new ModularProgramScreen(activeSession);
        minecraft.gui.setScreen(screen);
        ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.RequestPacket(category.getKey()));
    }

    public static boolean isSupportedCategory(@Nullable AbilityCategory category) {
        return category != null && isSupportedCategoryId(category.getKey());
    }

    public static boolean isSupportedCategoryId(@Nullable Identifier category) {
        return category != null
                && !category.equals(AcademyCraft.academy(AbilityCategoryNames.LEVEL0))
                && AbilityProgramDefinitions.find(category) != null;
    }

    public static boolean canUsePrecisionOperation() {
        return Minecraft.getInstance().player != null
                && AbilitySystemClient.getLevel().getLevelCode() >= 5
                && isSupportedCategory(AbilitySystemClient.category);
    }

    @SubscribeEvent
    public static void sampleSight(RenderFrameEvent.Post ignored) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || player.getPose() != Pose.SWIMMING) {
            sentSightOffset = Vec3.ZERO;
            sightTick = -1;
            return;
        }
        if (player.tickCount == sightTick || !canUsePrecisionOperation()) return;
        var camera = client.gameRenderer.mainCamera();
        var offset = Vec3.ZERO;
        if (camera.isInitialized() && !camera.isDetached() && camera.entity() == player
                && client.options.getCameraType().isFirstPerson()) {
            var partial = camera.getCameraEntityPartialTicks(client.getDeltaTracker());
            var shift = camera.position().subtract(player.getEyePosition(partial));
            if (ProgramSight.validOffset(shift) && shift.lengthSqr() >= 1.0e-6) offset = shift;
        }
        if (offset.distanceToSqr(sentSightOffset) < 1.0e-6
                && (offset == Vec3.ZERO || player.tickCount - sightTick < 3)) return;
        MisakaNetworkClient.send(new ProgramSight.OffsetPacket(offset));
        sentSightOffset = offset;
        sightTick = player.tickCount;
    }

    @SubscribeEvent
    public static void tickProgramKeys(ClientTickEvent.Post ignored) {
        var client = Minecraft.getInstance();
        if (client.player == null || !canUsePrecisionOperation()) {
            keySamplingBook = null;
            keySamplingRequired = false;
            keyRefreshTicks = 0;
            sentKeys.clear();
            return;
        }
        var category = AbilitySystemClient.category;
        var cache = STATES.get(client.player.getUUID() + "|" + category.getKey());
        var book = cache == null ? null : cache.saved;
        if (book != keySamplingBook) {
            keySamplingBook = book;
            keySamplingRequired = book != null && (book.slots().stream().map(ProgramBook.Slot::program)
                    .filter(Objects::nonNull).anyMatch(AbilityProgramEditorClient::usesKeyFeedback)
                    || book.packages().values().stream().map(ProgramPackage::program)
                    .anyMatch(AbilityProgramEditorClient::usesKeyFeedback));
        }
        if (!keySamplingRequired && sentKeys.isEmpty()) return;
        var down = sampledKeys;
        down.clear();
        if (keySamplingRequired && client.isWindowActive() && client.gui.screen() == null && client.gui.overlay() == null) {
            for (int key = GLFW.GLFW_KEY_SPACE; key <= ProgramKeyState.LAST_KEY; key++) {
                if (InputConstants.isKeyDown(client.getWindow(), key)) down.set(key);
            }
        }
        if (!down.equals(sentKeys) || !down.isEmpty() && ++keyRefreshTicks >= 25) {
            MisakaNetworkClient.send(new ProgramKeyState.InputPacket(down.toByteArray()));
            sentKeys.clear();
            sentKeys.or(down);
            keyRefreshTicks = 0;
        }
    }

    private static boolean usesKeyFeedback(AbilityProgram program) {
        return program.graph().nodes().stream().anyMatch(node -> node.type().equals(KEY_DOWN_NODE));
    }

    public static InputSystem.KeyCombination defaultOpenKey() {
        return InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_BACKSLASH,
                InputConstants.PRESS,
                0
        );
    }

    static InputSystem.KeyCombination legacyDefaultOpenKey() {
        return InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                GLFW.GLFW_KEY_EQUAL,
                InputConstants.PRESS,
                0
        );
    }

    public static InputSystem.KeyCombination defaultExecuteKey(int key) {
        return InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                key,
                InputConstants.PRESS,
                InputConstants.MOD_ALT
        );
    }

    public static void executeSelected() {
        var player = Minecraft.getInstance().player;
        var category = AbilitySystemClient.category;
        if (player == null || !isSupportedCategory(category)) return;
        var state = state(player.getUUID(), category.getKey());
        execute(state.saved.selectedSlot());
    }

    public static void execute(int slot) {
        var minecraft = Minecraft.getInstance();
        var category = AbilitySystemClient.category;
        if (minecraft.player == null
                || minecraft.gui.screen() != null
                || !isSupportedCategory(category)) {
            return;
        }
        if (AbilitySystemClient.getLevel().getLevelCode() < 5) return;
        var state = state(minecraft.player.getUUID(), category.getKey());
        if (!state.extensionCompatible) {
            notify("message.academy.program.editor.extension_mismatch", ChatFormatting.RED);
            return;
        }
        ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ExecutePacket(
                category.getKey(),
                Math.clamp(slot, 0, SLOT_COUNT - 1),
                executionSequence++
        ));
    }

    static boolean validBook(Identifier category, @Nullable ProgramBook book) {
        if (book == null
                || book.schemaVersion() != ProgramBook.CURRENT_SCHEMA_VERSION
                || book.slots().size() != SLOT_COUNT) {
            return false;
        }
        return book.hasCompatiblePrograms(category);
    }

    private static boolean emptyBook(ProgramBook book) {
        return book.revision() == 0L && book.packages().isEmpty()
                && book.slots().stream().allMatch(ProgramBook.Slot::empty);
    }

    static boolean shouldImportCachedBook(ProgramBook server, ProgramBook cached) {
        return emptyBook(server)
                && cached != null
                && (!cached.packages().isEmpty() || cached.slots().stream().anyMatch(slot -> !slot.empty()));
    }

    static ProgramBook decodeBook(Identifier category, @Nullable String encoded) {
        if (encoded == null || encoded.isBlank()) return ProgramBook.empty(SLOT_COUNT);
        try {
            var book = ProgramBookCodec.decode(Base64.getDecoder().decode(encoded)).bookIfValid();
            if (book != null && book.schemaVersion() == ProgramBook.CURRENT_SCHEMA_VERSION
                    && !book.slots().isEmpty()
                    && book.slots().size() <= SLOT_COUNT
                    && book.hasCompatiblePrograms(category)) {
                var definition = AbilityProgramDefinitions.find(category);
                if (definition != null) {
                    var lookup = definition.nodeLookup();
                    book = ProgramStoredGraphRecovery.book(ProgramGraphMigrations.migrateBook(book, category, lookup), lookup);
                }
                return book.resize(SLOT_COUNT);
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid local configuration is isolated to this category and replaced with an empty book.
        }
        return ProgramBook.empty(SLOT_COUNT);
    }

    private static State state(UUID playerId, Identifier category) {
        var key = storageKey(playerId, category);
        return STATES.computeIfAbsent(key, ignored -> {
            var draftKey = draftStorageKey(playerId, category);
            var cached = draftKey == null ? null : config.programBooks.get(draftKey);
            var book = decodeBook(category, cached == null ? config.programBooks.get(key) : cached);
            if (cached == null && !book.packages().isEmpty()) {
                book = new ProgramBook(book.schemaVersion(), book.revision(), book.selectedSlot(), book.slots());
            }
            var encodedDrafts = draftKey == null ? List.<String>of()
                    : config.programDrafts.getOrDefault(draftKey, List.of());
            var state = new State(key, draftKey, category, book, encodedDrafts);
            if (draftKey != null) state.packageDraft = ProgramPackageDraft.decode(
                    config.packageDrafts.getOrDefault(draftKey, List.of()), category);
            return state;
        });
    }

    private static @Nullable String draftStorageKey(UUID playerId, Identifier category) {
        var client = Minecraft.getInstance();
        var integrated = client.getSingleplayerServer();
        if (integrated != null) {
            return draftStorageKey(playerId, category, "world:" + integrated.getWorldPath(LevelResource.ROOT)
                    .toAbsolutePath().normalize());
        }
        var remote = client.getCurrentServer();
        return remote == null ? null : draftStorageKey(playerId, category, "server:" + remote.ip);
    }

    static String draftStorageKey(UUID playerId, Identifier category, String world) {
        return storageKey(playerId, category) + "|" + UUID.nameUUIDFromBytes(world.getBytes(StandardCharsets.UTF_8));
    }

    private static @Nullable AbilityProgram decodeDraft(Identifier category, String encoded) {
        if (encoded.isEmpty() || encoded.length() > ((ProgramBookCodec.MAX_BOOK_ENCODED_BYTES + 2) / 3) * 4) return null;
        try {
            var book = ProgramBookCodec.decode(Base64.getDecoder().decode(encoded)).bookIfValid();
            if (book != null && book.schemaVersion() == ProgramBook.CURRENT_SCHEMA_VERSION
                    && book.slots().size() == 1) {
                var draft = book.slot(0).program();
                if (draft != null && draft.schemaVersion() == AbilityProgram.CURRENT_SCHEMA_VERSION
                        && draft.category().equals(category)) {
                    var definition = AbilityProgramDefinitions.find(category);
                    if (definition == null) return draft;
                    var lookup = definition.nodeLookup();
                    return ProgramStoredGraphRecovery.draft(ProgramGraphMigrations.migrate(draft, lookup).program(), lookup);
                }
            }
        } catch (IllegalArgumentException ignored) {
            // A malformed local draft must not affect any other slot.
        }
        return null;
    }

    static String storageKey(UUID playerId, Identifier category) {
        return playerId + "|" + category;
    }

    private static Set<Identifier> learnedCapabilities() {
        return AbilitySystemClient.LEARNED_SKILLS.stream()
                .filter(Objects::nonNull)
                .map(Skill::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static AbilityProgram emptyProgram(UUID playerId, Identifier category, int slot) {
        slot = Math.clamp(slot, 0, SLOT_COUNT - 1);
        var id = UUID.nameUUIDFromBytes((
                "academy:ability_program:" + playerId + ":" + category + ":" + slot
        ).getBytes(StandardCharsets.UTF_8));
        return new AbilityProgram(
                AbilityProgram.CURRENT_SCHEMA_VERSION,
                id,
                category.getPath() + " " + (slot + 1),
                category,
                ProgramGraph.EMPTY,
                ProgramEditorLayout.EMPTY
        );
    }

    private static void persist(State state) {
        var books = new LinkedHashMap<>(config.programBooks);
        if (state.draftKey != null) {
            books.put(state.draftKey, Base64.getEncoder().encodeToString(ProgramBookCodec.encode(state.saved)));
        }
        var slots = new ProgramBook(state.saved.schemaVersion(), state.saved.revision(),
                state.saved.selectedSlot(), state.saved.slots());
        books.put(state.storageKey, Base64.getEncoder().encodeToString(
                ProgramBookCodec.encode(slots)));
        config.programBooks = books;
        saveConfig();
    }

    private static void persistDrafts(State state) {
        if (state.draftKey == null) return;
        var previous = config.programDrafts.getOrDefault(state.draftKey, List.of());
        var encoded = state.encodeDrafts(previous, slot -> notify(
                "message.academy.program.editor.draft_too_large", ChatFormatting.RED, slot + 1));
        if (encoded.equals(previous)) return;
        var drafts = new LinkedHashMap<>(config.programDrafts);
        if (encoded.isEmpty()) drafts.remove(state.draftKey);
        else drafts.put(state.draftKey, encoded);
        config.programDrafts = drafts;
        saveConfig();
    }

    private static void saveConfig() {
        AcademyCraftClient.Config.INSTANCE.setConfig(CONFIG_KEY, config);
        AcademyCraftClient.Config.INSTANCE.save();
    }

    private static void persistPackageDraft(State state) {
        if (state.draftKey == null) return;
        if (state.packageDraft == null && !config.packageDrafts.containsKey(state.draftKey)) return;
        var drafts = new LinkedHashMap<>(config.packageDrafts);
        if (state.packageDraft == null) drafts.remove(state.draftKey);
        else drafts.put(state.draftKey, state.packageDraft.encode());
        config.packageDrafts = drafts;
        saveConfig();
    }

    private static void sendPendingWrites(Identifier category, State state) {
        if (!state.serverSynchronized || !state.extensionCompatible || state.writingLibrary || state.writingSlot >= 0) return;
        var draft = state.packageDraft;
        if (draft != null) {
            try {
                var payload = ProgramBookCodec.encodePackageEdit(null, draft.target());
                state.packageDraft = new ProgramPackageDraft(draft.base(), draft.target(), draft.target());
                persistPackageDraft(state);
                state.writingLibrary = true;
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.SavePacket(category,
                        AbilityProgramManager.SavePacket.PACKAGE_LIBRARY, state.saved.revision(), payload));
                return;
            } catch (IllegalArgumentException invalid) {
                discardPackageDraft(category, state, AbilityProgramManager.ResultCode.TOO_LARGE);
            }
        }
        if (state.slotSaves.isEmpty()) return;
        var next = state.slotSaves.pollFirstEntry();
        state.writingSlot = next.getKey();
        ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.SavePacket(category,
                state.writingSlot, state.saved.revision(), next.getValue()));
    }

    private static void discardPackageDraft(Identifier category, State state, AbilityProgramManager.ResultCode code) {
        state.packageDraft = null;
        persistPackageDraft(state);
        var key = switch (code) {
            case REVISION_CONFLICT -> "package_conflict";
            case TOO_LARGE -> "too_large";
            default -> "package_save_failed";
        };
        notify("message.academy.program.editor." + key, ChatFormatting.RED);
        updatePackageView(category, state);
    }

    private static void updatePackageView(Identifier category, State state) {
        if (activeSession != null && activeSession.category.getKey().equals(category)
                && screen != null && Minecraft.getInstance().gui.screen() == screen) {
            screen.applyPackageLibrary(state.packages());
        }
    }

    private static boolean matchesCategory(@Nullable AbilityCategory current, Identifier category) {
        return current != null && current.getKey().equals(category);
    }

    public static void handleSync(Identifier category, byte[] encoded, boolean dismissedStarter) {
        try (var scope = ProgramNetworkMetrics.begin(ProgramNetworkMetrics.Kind.SYNC,
                ProgramNetworkMetrics.Phase.CLIENT_SYNC_APPLY)) {
            handleSyncInternal(category, encoded, dismissedStarter);
            scope.succeeded(0);
        }
    }

    private static void handleSyncInternal(Identifier category, byte[] encoded, boolean dismissedStarter) {
        if (!isSupportedCategoryId(category)) return;
        var book = ProgramBookCodec.decode(encoded).bookIfValid();
        if (!validBook(category, book)) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        if (activeSession != null && activeSession.category.getKey().equals(category)) activeSession.stopObserving();
        // A reply sent before the dismiss click must not restore the prompt.
        starterDismissed = Boolean.TRUE.equals(starterDismissed) || dismissedStarter;
        var state = state(player.getUUID(), category);
        state.extensionCompatible = true;
        if (!state.serverSynchronized
                && shouldImportCachedBook(book, state.saved)) {
            if (!state.importPending) {
                state.importPending = true;
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ImportPacket(
                        category, book.revision(), ProgramBookCodec.encode(state.saved)));
            }
            return;
        }
        var selected = Math.clamp(state.saved.selectedSlot(), 0, SLOT_COUNT - 1);
        var packageResult = state.packageResult;
        state.install(book.select(selected));
        state.serverSynchronized = true;
        state.importPending = false;
        if (packageResult != null) {
            state.packageResult = null;
            state.writingLibrary = false;
        }
        if (state.slotWriteAcknowledged) {
            state.slotWriteAcknowledged = false;
            state.writingSlot = -1;
        }
        if (!state.writingLibrary && state.packageDraft != null) {
            if (packageResult != null && packageResult != AbilityProgramManager.ResultCode.OK
                    && packageResult != AbilityProgramManager.ResultCode.REVISION_CONFLICT) {
                discardPackageDraft(category, state, packageResult);
            } else {
                var library = state.saved.packages();
                var merged = state.packageDraft.rebase(library);
                if (merged == null) {
                    discardPackageDraft(category, state, AbilityProgramManager.ResultCode.REVISION_CONFLICT);
                } else {
                    state.packageDraft = merged.equals(library) ? null : new ProgramPackageDraft(library, merged, library);
                    persistPackageDraft(state);
                }
            }
        }
        persist(state);
        if (state.draftKey != null && config.programDrafts.containsKey(state.draftKey)) persistDrafts(state);
        var currentCategory = AbilitySystemClient.category;
        if (screen != null
                && Minecraft.getInstance().gui.screen() == screen
                && matchesCategory(currentCategory, category)) {
            var editable = state.editable(selected);
            screen.applyServerState(selected, editable == null ? emptyProgram(player.getUUID(), category, selected) : editable,
                    state.saved.revision());
        }
        updatePackageView(category, state);
        sendPendingWrites(category, state);
    }

    public static void handleExtensionMismatch(Identifier category) {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player != null) {
            var state = state(player.getUUID(), category);
            state.extensionCompatible = false;
            state.serverSynchronized = false;
            state.importPending = false;
        }
        notify("message.academy.program.editor.extension_mismatch", ChatFormatting.RED);
        var currentCategory = AbilitySystemClient.category;
        if (screen != null
                && minecraft.gui.screen() == screen
                && matchesCategory(currentCategory, category)) {
            minecraft.gui.setScreen(null);
        }
    }

    public static void handleResult(
            Identifier category,
            int slot,
            AbilityProgramManager.FeedbackType type,
            long revision,
            AbilityProgramManager.ResultCode code,
            @Nullable ProgramDiagnosticCode diagnostic,
            int nodeId,
            ProgramVmDiagnostic vmDiagnostic,
            String diagnosticPort,
            String diagnosticDetail,
            List<ProgramRunTrace.Step> trace,
            boolean traceTruncated
    ) {
        try (var scope = ProgramNetworkMetrics.begin(ProgramNetworkMetrics.Kind.RESULT,
                ProgramNetworkMetrics.Phase.CLIENT_RESULT_APPLY)) {
            handleResultInternal(category, slot, type, revision, code, diagnostic, nodeId,
                    vmDiagnostic, diagnosticPort, diagnosticDetail, trace, traceTruncated);
            scope.succeeded(0);
        }
    }

    private static void showFailure(Component message) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        player.sendOverlayMessage(message.copy().withStyle(ChatFormatting.RED));
        player.sendSystemMessage(AcademyTextStyle.apply(message).withStyle(ChatFormatting.RED));
    }

    private static void handleResultInternal(
            Identifier category, int slot, AbilityProgramManager.FeedbackType type, long revision,
            AbilityProgramManager.ResultCode code, @Nullable ProgramDiagnosticCode diagnostic, int nodeId,
            ProgramVmDiagnostic vmDiagnostic, String diagnosticPort, String diagnosticDetail,
            List<ProgramRunTrace.Step> trace, boolean traceTruncated
    ) {
        if (!isSupportedCategoryId(category)) return;
        var player = Minecraft.getInstance().player;
        var state = player == null ? null : STATES.get(storageKey(player.getUUID(), category));
        if (type == AbilityProgramManager.FeedbackType.PACKAGE_SAVE) {
            if (state != null && state.writingLibrary) {
                if (code == AbilityProgramManager.ResultCode.INVALID_CATEGORY) {
                    state.writingLibrary = false;
                    discardPackageDraft(category, state, code);
                    sendPendingWrites(category, state);
                } else {
                    state.packageResult = code;
                }
            }
            return;
        }
        slot = Math.clamp(slot, 0, SLOT_COUNT - 1);
        if (state != null && state.writingSlot == slot) {
            if (type == AbilityProgramManager.FeedbackType.SAVE || code == AbilityProgramManager.ResultCode.REVISION_CONFLICT) {
                state.slotWriteAcknowledged = true;
            } else if (type == AbilityProgramManager.FeedbackType.ERROR) {
                state.writingSlot = -1;
                sendPendingWrites(category, state);
            }
        }
        boolean deferredError = type == AbilityProgramManager.FeedbackType.DEFERRED_ERROR;
        boolean traceFeedback = type == AbilityProgramManager.FeedbackType.TRACE || deferredError;
        boolean runtimeFailure = code == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                && diagnostic == null && vmDiagnostic != ProgramVmDiagnostic.NONE;
        boolean runtimeFeedback = traceFeedback || runtimeFailure
                || type == AbilityProgramManager.FeedbackType.COMPLETED
                || type == AbilityProgramManager.FeedbackType.DEFERRED;
        boolean savedRun = state != null && state.hasRunGraph(slot, revision);
        boolean displayedRun = savedRun && state.displaysSavedRunGraph(slot);
        if (savedRun && (traceFeedback || !trace.isEmpty())) {
            state.runTraces.put(slot, List.copyOf(trace));
            state.truncatedTraces.put(slot, traceTruncated);
        }
        if (traceFeedback) {
            if (deferredError && code == AbilityProgramManager.ResultCode.EXECUTION_FAILED && player != null) {
                var program = savedRun ? state.saved.slot(slot).program() : null;
                var catalog = AbilityProgramDefinitions.require(category).editorCatalog();
                var detail = ProgramDiagnosticText.locateRuntimeFailure(program, catalog, nodeId,
                        diagnosticPort, diagnosticDetail, vmDiagnostic);
                showFailure(Component.translatable("message.academy.program.execution.failed", slot + 1, detail));
            }
            if (savedRun) {
                if (code == AbilityProgramManager.ResultCode.EXECUTION_FAILED) {
                    state.failures.put(slot, new FailureFeedback(
                            null, nodeId, vmDiagnostic, diagnosticPort, diagnosticDetail, true));
                } else {
                    state.failures.remove(slot);
                }
            }
            var currentCategory = AbilitySystemClient.category;
            if (displayedRun && screen != null && Minecraft.getInstance().gui.screen() == screen
                    && matchesCategory(currentCategory, category)) {
                screen.applyRunTrace(slot, trace, traceTruncated);
                screen.applyProgramResult(slot, revision, null, nodeId,
                        code == AbilityProgramManager.ResultCode.EXECUTION_FAILED
                                ? vmDiagnostic : ProgramVmDiagnostic.NONE,
                        code != AbilityProgramManager.ResultCode.EXECUTION_FAILED,
                        diagnosticPort, diagnosticDetail);
            }
            return;
        }
        if (state != null && type == AbilityProgramManager.FeedbackType.SAVE) {
            state.runTraces.remove(slot);
            state.truncatedTraces.remove(slot);
        }
        if (state != null && (!runtimeFeedback || savedRun)) {
            if (type == AbilityProgramManager.FeedbackType.ERROR) {
                state.failures.put(slot, new FailureFeedback(
                        diagnostic, nodeId, vmDiagnostic, diagnosticPort, diagnosticDetail, runtimeFailure));
            } else {
                state.failures.remove(slot);
            }
        }
        if (state != null && state.importPending) {
            state.importPending = false;
            if (type == AbilityProgramManager.FeedbackType.ERROR) {
                var selected = state.saved.selectedSlot();
                state.saved = ProgramBook.empty(SLOT_COUNT).select(selected);
                state.serverSynchronized = true;
            }
        }
        if (type == AbilityProgramManager.FeedbackType.SAVE) {
            notify("message.academy.program.editor.saved", ChatFormatting.WHITE, slot + 1);
        } else if (type == AbilityProgramManager.FeedbackType.IMPORT) {
            notify("message.academy.program.editor.migrated", ChatFormatting.WHITE);
        } else if (type == AbilityProgramManager.FeedbackType.COMPLETED) {
            notify("message.academy.program.execution.completed", ChatFormatting.WHITE, slot + 1);
        } else if (type == AbilityProgramManager.FeedbackType.DEFERRED) {
            notify("message.academy.program.execution.deferred", ChatFormatting.GRAY, slot + 1);
        } else if (type == AbilityProgramManager.FeedbackType.LOOP_ENABLED) {
            notify("message.academy.program.execution.loop_enabled", ChatFormatting.WHITE, slot + 1);
        } else if (type == AbilityProgramManager.FeedbackType.LOOP_DISABLED) {
            notify("message.academy.program.execution.loop_disabled", ChatFormatting.GRAY, slot + 1);
        } else {
            var key = switch (code) {
                case INVALID_CATEGORY -> "message.academy.program.editor.invalid_category";
                case REVISION_CONFLICT -> "message.academy.program.editor.revision_conflict";
                case TOO_LARGE -> "message.academy.program.editor.too_large";
                case EMPTY_PROGRAM -> "message.academy.program.execution.empty_program";
                case EXECUTION_UNSUPPORTED -> "message.academy.program.execution.unsupported";
                case EXECUTION_FAILED -> "message.academy.program.execution.failed";
                case INVALID_PROGRAM, OK -> "message.academy.program.editor.invalid_program";
            };
            var program = state == null || (runtimeFailure && !savedRun) ? null : state.saved.slot(slot).program();
            var catalog = AbilityProgramDefinitions.require(category).editorCatalog();
            var detail = diagnostic == null
                    ? ProgramDiagnosticText.locateRuntimeFailure(program, catalog, nodeId,
                            diagnosticPort, diagnosticDetail, vmDiagnostic)
                    : ProgramDiagnosticText.describe(program, catalog,
                            new ProgramDiagnostic(diagnostic, nodeId, diagnosticPort));
            var message = code == AbilityProgramManager.ResultCode.INVALID_PROGRAM
                    ? Component.translatable("message.academy.program.editor.invalid_program_detail", slot + 1, detail)
                    : Component.translatable(key, slot + 1, detail);
            if (player != null) {
                showFailure(message);
            }
        }
        var currentCategory = AbilitySystemClient.category;
        if (screen != null
                && Minecraft.getInstance().gui.screen() == screen
                && matchesCategory(currentCategory, category)
                && (!runtimeFeedback || displayedRun)) {
            screen.applyProgramResult(
                    slot,
                    revision,
                    type == AbilityProgramManager.FeedbackType.ERROR ? diagnostic : null,
                    nodeId,
                    type == AbilityProgramManager.FeedbackType.ERROR
                            ? vmDiagnostic : ProgramVmDiagnostic.NONE,
                    type != AbilityProgramManager.FeedbackType.ERROR, diagnosticPort, diagnosticDetail
            );
            if (type == AbilityProgramManager.FeedbackType.SAVE) {
                screen.applyRunTrace(slot, List.of(), false);
            }
            if (!trace.isEmpty()) screen.applyRunTrace(slot, trace, traceTruncated);
        }
    }

    private static void notify(
            String key,
            ChatFormatting formatting,
            Object... arguments
    ) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.sendOverlayMessage(Component.translatable(key, arguments).withStyle(formatting));
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        if (activeSession != null) persistDrafts(activeSession.state);
        STATES.clear();
        starterDismissed = null;
        screen = null;
        activeSession = null;
        executionSequence = 0L;
    }

    private static final class Session implements ModularProgramEditorSession {
        private final AbilityCategory category;
        private final State state;
        private final UUID playerId;
        private final Set<Identifier> capabilities;
        private @Nullable ProgramRunStatusSelection observation;
        private int observationTicks;

        private Session(AbilityCategory category, State state) {
            this.category = category;
            this.state = state;
            var player = Minecraft.getInstance().player;
            playerId = player == null ? new UUID(0L, 0L) : player.getUUID();
            capabilities = learnedCapabilities();
        }

        @Override
        public @NonNull Component title() {
            return Component.translatable(
                    "screen.academy.program.editor.title",
                    Component.translatable(category.getDescriptionId())
            );
        }

        @Override
        public int slotCount() {
            return SLOT_COUNT;
        }

        @Override
        public boolean usesPrecisionChrome() {
            return true;
        }

        @Override
        public boolean showStarter() {
            // Wait for the current world's preference to avoid a prompt flashing on join.
            return Boolean.FALSE.equals(starterDismissed);
        }

        @Override
        public void dismissStarterForWorld() {
            starterDismissed = true;
            ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.DismissStarterPacket());
        }

        @Override
        public void clearDiagnostic(int slot) {
            state.failures.remove(slot);
        }

        @Override
        public void restoreDiagnostic(@NonNull ModularProgramScreen screen, int slot) {
            var failure = state.failures.get(slot);
            if (failure != null && (!failure.runtime() || state.displaysSavedRunGraph(slot))) {
                screen.applyProgramResult(slot, revision(), failure.diagnostic(),
                        failure.nodeId(), failure.vmDiagnostic(), false, failure.port(), failure.detail());
            }
        }

        @Override
        public @NonNull List<ProgramRunTrace.Step> lastRunTrace(int slot) {
            return state.displaysSavedRunGraph(slot) ? state.runTraces.getOrDefault(slot, List.of()) : List.of();
        }

        @Override
        public boolean lastRunTraceTruncated(int slot) {
            return state.displaysSavedRunGraph(slot) && state.truncatedTraces.getOrDefault(slot, false);
        }

        @Override
        public int selectedSlot() {
            return state.saved.selectedSlot();
        }

        @Override
        public long revision() {
            return state.saved.revision();
        }

        @Override
        public @NonNull AbilityProgram editableProgram(int slot) {
            slot = Math.clamp(slot, 0, SLOT_COUNT - 1);
            var draft = state.editable(slot);
            return draft == null ? emptyProgram(slot) : draft;
        }

        @Override
        public @NonNull AbilityProgram emptyProgram(int slot) {
            return AbilityProgramEditorClient.emptyProgram(playerId, category.getKey(), slot);
        }

        @Override
        public @Nullable AbilityProgram restoredProgram(int slot) {
            return state.saved.slot(Math.clamp(slot, 0, SLOT_COUNT - 1)).program();
        }

        @Override
        public @NonNull Set<Identifier> capabilities() {
            return capabilities;
        }

        @Override
        public void updateLocalProgram(int slot, @NonNull AbilityProgram program) {
            if (program.category().equals(category.getKey())) {
                state.edit(Math.clamp(slot, 0, SLOT_COUNT - 1), program);
            }
        }

        @Override
        public void selectSlot(int slot) {
            state.saved = state.saved.select(Math.clamp(slot, 0, SLOT_COUNT - 1));
            persist(state);
        }

        @Override
        public boolean supportsPackages() { return true; }

        @Override
        public @NonNull Map<String, ProgramPackage> packages() {
            return state.packages();
        }

        @Override
        public void updatePackages(@NonNull Map<String, ProgramPackage> packages) {
            if (state.packages().equals(packages)) return;
            try {
                ProgramBookCodec.encodePackageEdit(null, packages);
                var previous = state.packageDraft;
                var base = previous == null ? state.saved.packages() : previous.base();
                var submitted = previous == null ? base : previous.submitted();
                state.packageDraft = !state.writingLibrary && state.saved.packages().equals(packages) ? null
                        : new ProgramPackageDraft(base, packages, submitted);
                persistPackageDraft(state);
                sendPendingWrites(category.getKey(), state);
            } catch (IllegalArgumentException invalid) {
                AbilityProgramEditorClient.notify("message.academy.program.editor.too_large", ChatFormatting.RED);
                updatePackageView(category.getKey(), state);
            }
        }

        @Override
        public void saveProgram(
                int slot,
                @Nullable AbilityProgram program,
                long expectedRevision
        ) {
            saveProgram(slot, program, expectedRevision, state.packages());
        }

        @Override
        public void saveProgram(int slot, @Nullable AbilityProgram program, long expectedRevision,
                @NonNull Map<String, ProgramPackage> packages) {
            if (!state.extensionCompatible) {
                AbilityProgramEditorClient.notify(
                        "message.academy.program.editor.extension_mismatch", ChatFormatting.RED);
                return;
            }
            slot = Math.clamp(slot, 0, SLOT_COUNT - 1);
            if (state.saved.revision() != expectedRevision) {
                AbilityProgramEditorClient.notify(
                        "message.academy.program.editor.revision_conflict", ChatFormatting.RED);
                return;
            }
            if (program != null) {
                if (!program.category().equals(category.getKey())) {
                    AbilityProgramEditorClient.notify(
                            "message.academy.program.editor.invalid_category", ChatFormatting.RED);
                    return;
                }
                var validation = new ProgramEditorDocument(
                        program,
                        AbilityProgramDefinitions.require(category.getKey()),
                        capabilities
                ).validation();
                if (!validation.valid()) {
                    AbilityProgramEditorClient.notify(
                            "message.academy.program.editor.invalid_program", ChatFormatting.RED);
                    return;
                }
            }
            final byte[] encoded;
            try {
                encoded = ProgramBookCodec.encodeProgram(program);
            } catch (IllegalArgumentException exception) {
                AbilityProgramEditorClient.notify(
                        "message.academy.program.editor.too_large", ChatFormatting.RED);
                return;
            }
            updatePackages(packages);
            state.slotSaves.put(slot, encoded);
            sendPendingWrites(category.getKey(), state);
        }

        @Override
        public void closed(@NonNull ModularProgramScreen closed) {
            stopObserving();
            if (screen == closed) {
                persistDrafts(state);
                screen = null;
                if (activeSession == this) activeSession = null;
            }
        }

        private void stopObserving() {
            var previous = observation;
            observation = null;
            observationTicks = 0;
            if (previous != null && Minecraft.getInstance().getConnection() != null)
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ObserveRunPacket(previous.token(), null));
        }

        @Override
        public void observeRunStatus(@NonNull ModularProgramScreen observingScreen, int slot, boolean visible) {
            var client = Minecraft.getInstance();
            if (!visible || observingScreen != screen || client.gui.screen() != screen || client.level == null
                    || client.player == null || !state.serverSynchronized || !state.extensionCompatible
                    || AbilitySystemClient.category != category || !playerId.equals(client.player.getUUID())) {
                stopObserving(); return;
            }
            var saved = state.saved.slot(slot).program();
            if (saved == null) { stopObserving(); return; }
            var target = new ProgramRunStatus.Target(client.level.dimension().identifier(), category.getKey(),
                    slot, saved.id(), state.saved.revision());
            if (observation == null || !observation.target().equals(target)) {
                stopObserving();
                observation = new ProgramRunStatusSelection(UUID.randomUUID(), target);
            }
            if (observationTicks++ % 100 == 0)
                ProgramNetworkMetrics.sendToServer(new AbilityProgramManager.ObserveRunPacket(observation.token(), target));
        }

        @Override
        public @Nullable ProgramRunStatus runStatus(int slot) {
            return observation != null && observation.target().slot() == slot ? observation.current() : null;
        }

    }

    private record FailureFeedback(
            @Nullable ProgramDiagnosticCode diagnostic, int nodeId,
            ProgramVmDiagnostic vmDiagnostic, String port, String detail, boolean runtime
    ) {
    }

    public static void handleRunStatus(ProgramRunStatus status) {
        try (var scope = ProgramNetworkMetrics.begin(ProgramNetworkMetrics.Kind.RUN_STATUS,
                ProgramNetworkMetrics.Phase.CLIENT_STATUS_APPLY)) {
            var session = activeSession;
            var client = Minecraft.getInstance();
            if (session == null || screen == null || client.gui.screen() != screen || client.player == null
                    || client.level == null || session.observation == null
                    || !client.level.dimension().identifier().equals(status.target().dimension())) return;
            session.observation.accept(status);
            scope.succeeded(0);
        }
    }

    static final class State {
        private final Map<Integer, FailureFeedback> failures = new HashMap<>();
        private final Map<Integer, List<ProgramRunTrace.Step>> runTraces = new HashMap<>();
        private final Map<Integer, Boolean> truncatedTraces = new HashMap<>();
        private final String storageKey;
        private final @Nullable String draftKey;
        private final @Nullable AbilityProgram[] drafts = new AbilityProgram[SLOT_COUNT];
        private final long[] graphSinceRevision = new long[SLOT_COUNT];
        private final boolean[] draftMatchesRunGraph = new boolean[SLOT_COUNT];
        private ProgramBook saved;
        private boolean serverSynchronized;
        private boolean importPending;
        private boolean extensionCompatible = true;
        private @Nullable ProgramPackageDraft packageDraft;
        private AbilityProgramManager.@Nullable ResultCode packageResult;
        private boolean writingLibrary;
        private final LinkedHashMap<Integer, byte[]> slotSaves = new LinkedHashMap<>();
        private int writingSlot = -1;
        private boolean slotWriteAcknowledged;

        State(String storageKey, @Nullable String draftKey, Identifier category, ProgramBook saved, List<String> encoded) {
            this.storageKey = storageKey;
            this.draftKey = draftKey;
            this.saved = saved;
            Arrays.fill(graphSinceRevision, saved.revision());
            for (var slot = 0; slot < Math.min(SLOT_COUNT, encoded.size()); slot++) {
                var value = encoded.get(slot);
                if (value != null) drafts[slot] = decodeDraft(category, value);
                updateRunGraphMatch(slot, saved.slot(slot).program());
            }
        }

        private static boolean matchesSaved(AbilityProgram draft, @Nullable AbilityProgram saved) {
            return saved == null ? draft.graph().nodes().isEmpty() : saved.equals(draft);
        }

        private static boolean sameRunGraph(@Nullable AbilityProgram left, @Nullable AbilityProgram right) {
            return left != null && right != null && left.id().equals(right.id())
                    && left.schemaVersion() == right.schemaVersion() && left.graph().equals(right.graph());
        }

        boolean hasRunGraph(int slot, long revision) {
            // Feedback carries the book revision at cast time, not the revision on arrival.
            return saved.slot(slot).program() != null
                    && revision >= graphSinceRevision[slot] && revision <= saved.revision();
        }

        boolean displaysSavedRunGraph(int slot) {
            return saved.slot(slot).program() != null && (drafts[slot] == null || draftMatchesRunGraph[slot]);
        }

        private void updateRunGraphMatch(int slot, @Nullable AbilityProgram recorded) {
            var draft = drafts[slot];
            draftMatchesRunGraph[slot] = sameRunGraph(recorded, draft);
            if (draftMatchesRunGraph[slot] || recorded == null || draft == null || !recorded.id().equals(draft.id())) return;
            var definition = AbilityProgramDefinitions.find(recorded.category());
            if (definition == null) return;
            // The editor adds defaults and migrates both documents before showing them.
            // This is not a semantic edit and must not hide feedback on a reopened saved graph.
            var shownSaved = new ProgramEditorDocument(recorded, definition, Set.of()).program();
            var shownDraft = new ProgramEditorDocument(draft, definition, Set.of()).program();
            draftMatchesRunGraph[slot] = sameRunGraph(shownSaved, shownDraft);
        }

        void install(ProgramBook saved) {
            boolean libraryChanged = !this.saved.packages().equals(saved.packages());
            for (var slot = 0; slot < SLOT_COUNT; slot++) {
                if (libraryChanged || !sameRunGraph(this.saved.slot(slot).program(), saved.slot(slot).program())) {
                    graphSinceRevision[slot] = saved.revision();
                    failures.remove(slot);
                    runTraces.remove(slot);
                    truncatedTraces.remove(slot);
                }
                if (drafts[slot] != null && matchesSaved(drafts[slot], saved.slot(slot).program())) drafts[slot] = null;
                updateRunGraphMatch(slot, saved.slot(slot).program());
            }
            this.saved = saved;
        }

        Map<String, ProgramPackage> packages() {
            return packageDraft == null ? saved.packages() : packageDraft.target();
        }

        @Nullable AbilityProgram editable(int slot) {
            return drafts[slot] == null ? saved.slot(slot).program() : drafts[slot];
        }

        void edit(int slot, AbilityProgram program) {
            var recorded = saved.slot(slot).program();
            var next = matchesSaved(program, recorded) ? null : program;
            if (Objects.equals(drafts[slot], next)) return;
            drafts[slot] = next;
            updateRunGraphMatch(slot, recorded);
        }

        List<String> encodeDrafts(List<String> previous, IntConsumer onFailure) {
            var encoded = new ArrayList<String>(SLOT_COUNT);
            for (var slot = 0; slot < SLOT_COUNT; slot++) {
                var draft = drafts[slot];
                var value = "";
                if (draft != null) {
                    try {
                        // Use the local book envelope, not the validated network save payload.
                        var book = new ProgramBook(ProgramBook.CURRENT_SCHEMA_VERSION, 0, 0, List.of(new ProgramBook.Slot(draft)));
                        value = Base64.getEncoder().encodeToString(ProgramBookCodec.encode(book));
                    } catch (IllegalArgumentException ignored) {
                        onFailure.accept(slot);
                        if (slot < previous.size() && previous.get(slot) != null) value = previous.get(slot);
                    }
                }
                encoded.add(value);
            }
            return encoded.stream().allMatch(String::isEmpty) ? List.of() : List.copyOf(encoded);
        }
    }

    public static final class Config extends KeyBindingConfig {
        private Map<String, String> programBooks = new LinkedHashMap<>();
        private Map<String, List<String>> programDrafts = new LinkedHashMap<>();
        private Map<String, List<String>> packageDrafts = new LinkedHashMap<>();

        public Map<String, String> programBooks() {
            return Map.copyOf(programBooks);
        }

        public static final class Action implements TypeHandler<Config> {
            public static final TypeHandler<Config> INSTANCE = new Action();

            private Action() {
            }

            @Override
            public @NonNull Config getDefault() {
                return new Config();
            }

            @Override
            public @NonNull Class<Config> getTypeClass() {
                return Config.class;
            }
        }
    }
}
