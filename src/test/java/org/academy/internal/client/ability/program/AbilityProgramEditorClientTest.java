package org.academy.internal.client.ability.program;

import com.mojang.blaze3d.platform.InputConstants;
import org.academy.AcademyCraft;
import org.academy.api.client.input.InputSystem;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AbilityProgramEditorClientTest {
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
        assertEquals(Set.of(GLFW.GLFW_KEY_EQUAL),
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
        assertEquals(keys.length, AbilityProgramEditorClient.SLOT_COUNT);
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
    void categoryRoutingIncludesMentaloutButExcludesUndevelopedPlayers() {
        assertTrue(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy(AbilityCategoryNames.ACCELERATOR)));
        assertTrue(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy(AbilityCategoryNames.TELEPORT)));
        assertTrue(AbilityProgramEditorClient.isSupportedCategoryId(
                AcademyCraft.academy(AbilityCategoryNames.MENTALOUT)));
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
                1, new com.google.gson.JsonObject())), List.of()), ProgramEditorLayout.EMPTY);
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
