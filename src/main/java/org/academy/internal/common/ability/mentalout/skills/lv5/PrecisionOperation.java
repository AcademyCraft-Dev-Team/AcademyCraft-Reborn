package org.academy.internal.common.ability.mentalout.skills.lv5;

import org.academy.internal.common.ability.program.*;
import com.google.gson.annotations.SerializedName;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.program.migration.PrecisionProgramBookMigrator;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.skilldata.SkillData;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.internal.common.ability.program.compile.ProgramBookCodec;
import org.academy.internal.common.ability.program.editor.PrecisionProgramExporter;
import org.academy.internal.common.ability.program.migration.PrecisionProgramAliases;
import org.academy.internal.common.ability.mentalout.precision.PrecisionGraph;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

public final class PrecisionOperation {
    private static final int SLOT_COUNT = AbilityProgramManager.SLOT_COUNT;
    private static final UUID LEGACY_OWNER = new UUID(0L, 0L);

    private PrecisionOperation() {
    }

    public static Data normalizeData(@Nullable Data data) {
        return normalizeData(LEGACY_OWNER, data);
    }

    public static Data normalizeData(UUID ownerId, @Nullable Data data) {
        if (data == null) data = new Data();
        data.programBook(ownerId);
        return data;
    }

    private static ProgramBook loadBook(UUID ownerId, Data data) {
        if (data.encodedBook != null && !data.encodedBook.isBlank()) {
            try {
                var book = ProgramBookCodec.decode(Base64.getDecoder().decode(data.encodedBook)).bookIfValid();
                if (book != null && validBook(book)) return book;
            } catch (IllegalArgumentException ignored) {
            }
        }
        return PrecisionProgramBookMigrator.migrate(ownerId, data).book();
    }

    public static Data normalizeLegacyData(@Nullable Data data) {
        if (data == null) data = new Data();
        normalizeSlots(data);
        return data;
    }

    private static ArrayList<PrecisionGraph> normalizeSlots(Data data) {
        var migrateFlow = data.schemaVersion == 1;
        var legacy = data.schemaVersion > 0 && data.schemaVersion < 3;
        data.revision = Math.max(0L, data.revision);
        var normalized = new ArrayList<PrecisionGraph>(4);
        var source = data.slots == null ? List.<PrecisionGraph>of() : data.slots;
        for (var slot = 0; slot < 4; slot++) {
            var graph = slot < source.size() ? source.get(slot) : null;
            if (graph == null) graph = PrecisionGraph.EMPTY;
            if (migrateFlow) {
                var migration = PrecisionGraph.migrateLegacy(graph);
                normalized.add(migration.valid() ? migration.graph() : PrecisionGraph.EMPTY);
            } else {
                var validation = graph.validate();
                normalized.add(validation.valid() ? validation.normalized() : PrecisionGraph.EMPTY);
            }
        }
        data.slots = normalized;
        if (legacy) data.revision++;
        if (data.schemaVersion < Data.SCHEMA_VERSION) data.schemaVersion = 3;
        return normalized;
    }

    private static boolean validBook(ProgramBook book) {
        if (book.schemaVersion() != ProgramBook.CURRENT_SCHEMA_VERSION
                || book.slots().isEmpty()
                || book.slots().size() > SLOT_COUNT) {
            return false;
        }
        return book.slots().stream().allMatch(slot -> {
            var program = slot.program();
            return program == null || program.schemaVersion() == AbilityProgram.CURRENT_SCHEMA_VERSION
                    && program.category().equals(AbilityCategories.MENTALOUT.get().getKey());
        });
    }

    public static final class Data extends SkillData {
        public static final int SCHEMA_VERSION = 5;
        public static final Identifier ID = AcademyCraft.academy("precision_operation");

        @SerializedName("schemaVersion")
        private int schemaVersion = SCHEMA_VERSION;
        @SerializedName("revision")
        private long revision;
        @SerializedName("slots")
        private @Nullable List<PrecisionGraph> slots = new ArrayList<>(List.of(
                PrecisionGraph.EMPTY,
                PrecisionGraph.EMPTY,
                PrecisionGraph.EMPTY,
                PrecisionGraph.EMPTY
        ));
        @SerializedName("programBook")
        private @Nullable String encodedBook = "";
        private transient @Nullable ProgramBook cachedBook;

        public long revision() {
            return revision;
        }

        public int schemaVersion() {
            return schemaVersion;
        }

        public ProgramBook programBook(UUID ownerId) {
            return cachedBook != null ? cachedBook : installBook(loadBook(ownerId, this));
        }

        public @Nullable AbilityProgram program(UUID ownerId, int slot) {
            return programBook(ownerId).slot(Mth.clamp(slot, 0, SLOT_COUNT - 1)).program();
        }

        public void replaceProgram(UUID ownerId, int slot, @Nullable AbilityProgram program) {
            var changed = programBook(ownerId).replaceSlot(
                    Mth.clamp(slot, 0, SLOT_COUNT - 1), program);
            installBook(changed);
        }

        public PrecisionGraph slot(int slot) {
            var book = programBook(LEGACY_OWNER);
            var exported = PrecisionProgramExporter.export(book.slot(Mth.clamp(slot, 0, 3)).program());
            return exported.valid() ? exported.graph() : PrecisionGraph.EMPTY;
        }

        public PrecisionGraph legacySlot(int slot) {
            return normalizeSlots(this).get(Mth.clamp(slot, 0, 3));
        }

        public void replaceSlot(int slot, @Nullable PrecisionGraph graph) {
            var validation = graph == null ? PrecisionGraph.EMPTY.validate() : graph.validate();
            if (!validation.valid()) throw new IllegalArgumentException(validation.diagnostic().name());
            var legacy = legacySnapshot();
            var index = Mth.clamp(slot, 0, 3);
            legacy.set(index, validation.normalized());
            slots = legacy;
            revision++;
            schemaVersion = 3;
            encodedBook = "";
            cachedBook = null;
        }

        public Data copy() {
            var copy = new Data();
            copy.setProficiency(getProficiency());
            copy.setEnabled(isEnabled());
            copy.schemaVersion = schemaVersion;
            copy.revision = revision;
            copy.slots = slots == null ? null : new ArrayList<>(slots);
            copy.encodedBook = encodedBook;
            copy.cachedBook = cachedBook;
            return copy;
        }

        private ProgramBook installBook(ProgramBook book) {
            book = PrecisionProgramAliases.canonicalize(book.resize(SLOT_COUNT));
            cachedBook = book;
            encodedBook = Base64.getEncoder().encodeToString(ProgramBookCodec.encode(book));
            revision = book.revision();
            schemaVersion = SCHEMA_VERSION;
            slots = null;
            return book;
        }

        private ArrayList<PrecisionGraph> legacySnapshot() {
            if (cachedBook != null || encodedBook != null && !encodedBook.isBlank()) {
                var book = programBook(LEGACY_OWNER);
                var legacy = new ArrayList<PrecisionGraph>(4);
                for (var slot = 0; slot < 4; slot++) {
                    var exported = PrecisionProgramExporter.export(book.slot(slot).program());
                    if (!exported.valid()) {
                        throw new IllegalStateException("Program cannot be represented by the legacy editor");
                    }
                    legacy.add(exported.graph());
                }
                return legacy;
            }
            return new ArrayList<>(normalizeSlots(this));
        }

        @Override
        public Identifier getType() {
            return ID;
        }
    }
}
