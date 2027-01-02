package org.academy.internal.client.ability.program;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.AbilityCategoryNames;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.ability.program.compile.ProgramBookCodec;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class AbilityProgramEditorClientTest {
    private static AbilityProgram runtimeGraph(Identifier category, UUID id, int value) {
        var configuration = new JsonObject();
        configuration.addProperty("value", value);
        return new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, id, "Graph", category, new ProgramGraph(
                List.of(new ProgramGraph.Node(5, AcademyCraft.academy("program/core/data/integer_constant"), 1, configuration)),
                List.of()), ProgramEditorLayout.EMPTY);
    }

    private static String draftBytes(AbilityProgram draft) {
        return Base64.getEncoder().encodeToString(ProgramBookCodec.encodeProgram(draft));
    }

    @Test
    void dirtyGraphCannotDisplayTheSavedRunEvenWhenNodeIdsMatch() {
        var category = AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
        var program = runtimeGraph(category, UUID.randomUUID(), 0);
        var saved = ProgramBook.empty(AbilityProgramEditorClient.SLOT_COUNT).replaceSlot(3, program);
        var state = new AbilityProgramEditorClient.State("saved", null, category, saved, List.of());
        assertTrue(state.displaysSavedRunGraph(3));
        state.edit(3, runtimeGraph(category, program.id(), 2));
        assertTrue(state.hasRunGraph(3, saved.revision()));
        assertFalse(state.displaysSavedRunGraph(3));
        state.edit(3, program);
        assertTrue(state.displaysSavedRunGraph(3));
    }

    @Test
    void revisionsOfOtherSlotsDoNotInvalidateAnUnchangedSavedRunGraph() {
        var category = AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
        var program = runtimeGraph(category, UUID.randomUUID(), 0);
        var saved = ProgramBook.empty(AbilityProgramEditorClient.SLOT_COUNT).replaceSlot(3, program);
        var state = new AbilityProgramEditorClient.State("saved", null, category, saved, List.of());
        var otherSlotChanged = saved.replaceSlot(4, runtimeGraph(category, UUID.randomUUID(), 7));
        state.install(otherSlotChanged);
        assertTrue(state.hasRunGraph(3, saved.revision()));
        assertFalse(state.hasRunGraph(4, saved.revision()));

        var ownSlotChanged = otherSlotChanged.replaceSlot(3, runtimeGraph(category, program.id(), 2));
        state.install(ownSlotChanged);
        assertFalse(state.hasRunGraph(3, otherSlotChanged.revision()));
        assertTrue(state.hasRunGraph(3, ownSlotChanged.revision()));
        assertFalse(state.hasRunGraph(3, ownSlotChanged.revision() + 1));
    }

    @Test
    void keyFeedbackUsesProgramCodesForKeyboardAndModifiers() {
        var pressed = Set.of(InputConstants.KEY_A, InputConstants.KEY_0, InputConstants.KEY_SPACE,
                InputConstants.KEY_BACKSLASH, InputConstants.KEY_UP, InputConstants.KEY_F1,
                InputConstants.KEY_F13, InputConstants.KEY_NUMPAD1, InputConstants.KEY_RCONTROL);
        var down = new BitSet();
        AbilityProgramEditorClient.sampleProgramKeys(down, pressed::contains);
        assertArrayEquals(new int[]{32, 48, 65, 92, 265, 290, 302, 321, 345}, down.stream().toArray());
    }

    @Test
    void sharedPrecisionOperationEditorUsesUnmodifiedBackslashKeyByDefault() {
        var key = AbilityProgramEditorClient.defaultOpenKey();

        assertEquals(InputSystem.InputType.KEYBOARD, key.type());
        assertEquals(Set.of(InputConstants.KEY_BACKSLASH), key.keys());
        assertEquals(InputConstants.PRESS, key.action());
        assertEquals(0, key.modifiers());
        assertFalse(key.availableWhenScreen());
        assertFalse(key.unbound());
    }

    @Test
    void oldEqualDefaultCanBeRecognizedForMigration() {
        assertEquals(Set.of(InputConstants.KEY_EQUALS),
                AbilityProgramEditorClient.legacyDefaultOpenKey().keys());
    }

    @Test
    void customSkillSlotsUseAltNumberExecutionKeys() {
        var keys = new int[]{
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
        assertEquals(AbilityProgramEditorClient.SLOT_COUNT, keys.length);
        for (var keyCode : keys) {
            var key = AbilityProgramEditorClient.defaultExecuteKey(keyCode);
            assertEquals(InputSystem.InputType.KEYBOARD, key.type());
            assertEquals(Set.of(keyCode), key.keys());
            assertEquals(InputConstants.PRESS, key.action());
            assertEquals(InputConstants.MOD_ALT, key.modifiers());
            assertFalse(key.availableWhenScreen());
            assertFalse(key.unbound());
        }
    }

    @Test
    void categoryRoutingExcludesUnregisteredAndUndevelopedCategories() {
        assertTrue(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR)));
        assertTrue(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy(AbilityCategoryNames.TELEPORT)));
        assertFalse(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy("unregistered_category")));
        assertFalse(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy(AbilityCategoryNames.LEVEL0)));
        assertFalse(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy("unknown_category")));
    }

    @Test
    void persistentBooksAreBoundToTheirAbilityCategory() {
        var accelerator = AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
        var program = new AbilityProgram(
                AbilityProgram.CURRENT_SCHEMA_VERSION,
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "Vector slot",
                accelerator,
                ProgramGraph.EMPTY,
                ProgramEditorLayout.EMPTY
        );
        var book = new ProgramBook(
                ProgramBook.CURRENT_SCHEMA_VERSION,
                7,
                2,
                List.of(
                        new ProgramBook.Slot(program),
                        ProgramBook.Slot.EMPTY,
                        ProgramBook.Slot.EMPTY,
                        ProgramBook.Slot.EMPTY
                )
        );
        var encoded = Base64.getEncoder().encodeToString(ProgramBookCodec.encode(book));

        var decoded = AbilityProgramEditorClient.decodeBook(accelerator, encoded);

        assertEquals(7, decoded.revision());
        assertEquals(2, decoded.selectedSlot());
        assertEquals(program, decoded.slot(0).program());

        var wrongCategory = AbilityProgramEditorClient.decodeBook(
                AcademyCraft.academy(AbilityCategoryNames.TELEPORT), encoded);
        assertEquals(0, wrongCategory.revision());
        assertNull(wrongCategory.slot(0).program());
        assertTrue(AbilityProgramEditorClient.shouldImportCachedBook(
                ProgramBook.empty(AbilityProgramEditorClient.SLOT_COUNT), book));
        assertFalse(AbilityProgramEditorClient.shouldImportCachedBook(
                book, ProgramBook.empty(AbilityProgramEditorClient.SLOT_COUNT)));
    }

    @Test
    void invalidDraftRoundTripsWithoutReplacingSavedSlotsDuringSync() {
        var category = AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
        var savedProgram = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(),
                "Saved", category, ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY);
        var invalidDraft = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, savedProgram.id(),
                "Draft", category, new ProgramGraph(List.of(new ProgramGraph.Node(0, AcademyCraft.academy("missing_node"),
                1, new JsonObject())), List.of()), ProgramEditorLayout.EMPTY);
        var saved = ProgramBook.empty(AbilityProgramEditorClient.SLOT_COUNT)
                .replaceSlot(0, savedProgram).replaceSlot(1, savedProgram);
        var state = new AbilityProgramEditorClient.State("saved", "draft", category, saved, List.of());
        state.edit(0, invalidDraft);
        var deleted = new AbilityProgram(AbilityProgram.CURRENT_SCHEMA_VERSION, UUID.randomUUID(), "Cleared draft",
                category, ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY);
        state.edit(1, deleted);

        var encoded = state.encodeDrafts(List.of(), slot -> fail("Could not encode draft " + slot));
        var reloaded = new AbilityProgramEditorClient.State("saved", "draft", category, saved, encoded);
        reloaded.install(saved);
        assertEquals(invalidDraft, reloaded.editable(0));
        assertEquals(deleted, reloaded.editable(1));
        assertNull(reloaded.editable(2));
        assertEquals(savedProgram, saved.slot(0).program());
        assertEquals(savedProgram, saved.slot(1).program());

        reloaded.edit(0, savedProgram);
        reloaded.install(saved.replaceSlot(1, null));
        assertTrue(reloaded.encodeDrafts(encoded, slot -> fail("Could not encode draft " + slot)).isEmpty());
    }

    @Test
    void removedTeleportNodesCannotBlockCrossWorldImportOrHideTheSavedSlot() {
        var category = AcademyCraft.academy(AbilityCategoryNames.TELEPORT);
        var obsolete = new ProgramGraph.Node(1, AcademyCraft.academy("program/core/action/factor_block_item_teleport"),
                1, new JsonObject());
        var surviving = new ProgramGraph.Node(2, AcademyCraft.academy("program/core/value/text"),
                1, new JsonObject());
        var unconnected = new AbilityProgram(1, UUID.randomUUID(), "Good slot", category, ProgramGraph.EMPTY,
                ProgramEditorLayout.EMPTY);
        var old = new AbilityProgram(1, UUID.randomUUID(), "Old transfer", category,
                new ProgramGraph(List.of(obsolete), List.of()), ProgramEditorLayout.EMPTY);
        var cached = ProgramBook.empty(10).replaceSlot(0, unconnected).replaceSlot(1, old).select(1);
        var restored = AbilityProgramEditorClient.decodeBook(category,
                Base64.getEncoder().encodeToString(ProgramBookCodec.encode(cached)));
        assertEquals(unconnected, restored.slot(0).program());
        assertTrue(restored.slot(1).empty());
        assertEquals(cached.selectedSlot(), restored.selectedSlot());
        assertTrue(AbilityProgramEditorClient.shouldImportCachedBook(ProgramBook.empty(10), restored));

        var position = new ProgramEditorLayout.NodePosition(40, 60);
        var partial = new AbilityProgram(1, old.id(), old.name(), category,
                new ProgramGraph(List.of(obsolete, surviving),
                        List.of(new ProgramGraph.Edge(new ProgramGraph.Endpoint(2, "text"),
                                new ProgramGraph.Endpoint(1, "target")))),
                new ProgramEditorLayout(Map.of(1, position, 2, position)));
        var drafts = List.of(draftBytes(old), draftBytes(partial));
        var state = new AbilityProgramEditorClient.State("saved", "draft", category, restored, drafts);
        assertEquals(unconnected, state.editable(0));
        var editable = state.editable(1);
        assertNotNull(editable);
        assertEquals(List.of(surviving), editable.graph().nodes());
        assertTrue(editable.graph().edges().isEmpty());
        assertEquals(Map.of(2, position), editable.editorLayout().nodePositions());
        var encoded = state.encodeDrafts(drafts, slot -> fail("Could not store recovered draft " + slot));
        var reloaded = new AbilityProgramEditorClient.State("saved", "draft", category, restored, encoded);
        assertEquals(editable, reloaded.editable(1));
    }

    @Test
    void unsentPackageUndoSurvivesReconnectAfterTheServerCommittedThePreviousEdit() {
        var category = AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
        var item = new ProgramPackage("local", new AbilityProgram(1, UUID.randomUUID(), "Local",
                category, ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY), List.of(), List.of());
        var other = new ProgramPackage("other", item.program(), List.of(), List.of());
        var pending = new ProgramPackageDraft(Map.of(), Map.of(), Map.of(item.name(), item));
        var restored = ProgramPackageDraft.decode(pending.encode(), category);
        assertEquals(pending, restored);
        assertNotNull(restored);
        assertEquals(Map.of(other.name(), other), restored.rebase(Map.of(item.name(), item, other.name(), other)));
        assertNull(ProgramPackageDraft.decode(pending.encode(), AcademyCraft.academy(AbilityCategoryNames.TELEPORT)));
        var changed = new ProgramPackage(item.name(), new AbilityProgram(1, UUID.randomUUID(), "Changed",
                category, ProgramGraph.EMPTY, ProgramEditorLayout.EMPTY), List.of(), List.of());
        assertNull(restored.rebase(Map.of(item.name(), changed)));
        assertTrue(AbilityProgramEditorClient.shouldImportCachedBook(ProgramBook.empty(10),
                ProgramBook.empty(10).withPackages(Map.of(item.name(), item))));
    }

    @Test
    void draftKeysIsolateWorldsPlayersAndCategories() {
        var player = UUID.randomUUID();
        var accelerator = AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
        var teleport = AcademyCraft.academy(AbilityCategoryNames.TELEPORT);
        var key = AbilityProgramEditorClient.draftStorageKey(player, accelerator, "world:first");
        assertNotEquals(key, AbilityProgramEditorClient.draftStorageKey(player, accelerator, "world:second"));
        assertNotEquals(key, AbilityProgramEditorClient.draftStorageKey(player, teleport, "world:first"));
        assertNotEquals(key, AbilityProgramEditorClient.draftStorageKey(UUID.randomUUID(), accelerator, "world:first"));
    }

    @Test
    void corruptBookFallsBackWithoutAffectingOtherPlayerOrCategoryKeys() {
        var player = UUID.fromString("20000000-0000-0000-0000-000000000002");
        var accelerator = AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR);
        var teleport = AcademyCraft.academy(AbilityCategoryNames.TELEPORT);

        var decoded = AbilityProgramEditorClient.decodeBook(accelerator, "not base64");

        assertEquals(AbilityProgramEditorClient.SLOT_COUNT, decoded.slots().size());
        assertTrue(decoded.slots().stream().allMatch(ProgramBook.Slot::empty));
        assertNotEquals(AbilityProgramEditorClient.storageKey(player, accelerator), AbilityProgramEditorClient.storageKey(player, teleport));
        assertNotEquals(AbilityProgramEditorClient.storageKey(player, accelerator), AbilityProgramEditorClient.storageKey(UUID.randomUUID(), accelerator));
    }
}
