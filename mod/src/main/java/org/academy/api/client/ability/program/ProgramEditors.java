package org.academy.api.client.ability.program;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBindings;
import org.academy.api.common.ability.program.ProgramCatalogs.Definition;
import org.academy.api.common.ability.program.ProgramCatalogs.Entry;
import org.academy.api.common.ability.program.ProgramCatalogs.Group;
import org.academy.api.common.ability.program.ProgramValueType;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

public interface ProgramEditors {
    ProgramWindow open(ModularProgramEditorSession<ProgramWindow> session);

    boolean isSupportedCategoryId(Identifier category);

    boolean isDeleteKey(int key);

    boolean configurationOptionNeedsTooltip(float labelWidth, int availableWidth);

    int expandedConfigurationRowHeight(int detailLineCount);

    int categoryAccent(Identifier category);

    int portColor(ProgramValueType type);

    List<Option> options(Entry entry, String field, JsonElement currentValue);

    List<Card> cards(List<? extends Entry> entries, Set<Identifier> capabilities, boolean hasEntry, Layer layer, String query, Function<String, String> translate);

    List<Card> cards(List<? extends Entry> entries, Set<Identifier> capabilities, boolean hasEntry, Layer layer, String query, Function<String, String> translate, Function<Entry, String> entrySearchText);

    List<Kind> forCategory(Definition definition);

    List<Kind> available(Definition definition, Set<Identifier> capabilities);

    Set<Identifier> requiredCapabilities(Definition definition, Kind kind);

    AbilityProgram create(AbilityProgram empty, Definition definition, Set<Identifier> capabilities, Kind kind);

    enum Kind {
        ACCELERATOR_GUIDE_STRUCTURE("accelerator", "accelerator_center_motion", Shape.STRUCTURE_MOVE),
        ACCELERATOR_ROTATE_STRUCTURE("accelerator", "accelerator_center_motion", Shape.STRUCTURE_SPIN),
        ELECTROMASTER_GUIDE_STRUCTURE("electromaster", "electromaster_center_motion", Shape.STRUCTURE_MOVE),
        ELECTROMASTER_ROTATE_STRUCTURE("electromaster", "electromaster_center_motion", Shape.STRUCTURE_SPIN),
        AEROMANIP_GUIDE_STRUCTURE("aeromanip", "aeromanip_center_motion", Shape.STRUCTURE_MOVE),
        AEROMANIP_ROTATE_STRUCTURE("aeromanip", "aeromanip_center_motion", Shape.STRUCTURE_SPIN),
        AEROMANIP_LAMINAR_CUT("aeromanip", "laminar_cut", Shape.LOOK_DIRECTION),
        TELEPORT_FORWARD("teleport", "self_teleport", Shape.TELEPORT),
        MELTDOWNER_MINING_BEAM("meltdowner", "mining_beam", Shape.MINING),
        CONSTRUCTION_DISASSEMBLE_BLOCK(ProgramBindings.CONSTRUCTION, "disassemble", Shape.BLOCK_TARGET),
        CONSTRUCTION_DISASSEMBLE_ENTITY(ProgramBindings.CONSTRUCTION, "disassemble", Shape.ENTITY_TARGET),
        CONTROL_MENTAL_STUPOR(ProgramBindings.CONTROL, "mental_stupor", Shape.ENTITY_SET_TARGET),
        ACCELERATOR_GUIDE_OWNED_NEARBY("accelerator", "structure/move_group", Shape.OWNED_STRUCTURE_SET),
        ELECTROMASTER_RECHARGE_LOW_BATTERY("electromaster", "factor_current_recharge", Shape.LOW_BATTERY),
        AEROMANIP_GUIDE_WITH_NOZZLES("aeromanip", "structure/move_group", Shape.NOZZLE_STRUCTURE_SET),
        TELEPORT_CHECKED_FORWARD("teleport", "self_teleport", Shape.CHECKED_TELEPORT),
        MELTDOWNER_LOCKED_MINING("meltdowner", "mining_beam", Shape.LOCKED_MINING),
        CONSTRUCTION_FILTERED_BLOCK(ProgramBindings.CONSTRUCTION, "disassemble", Shape.FILTERED_BLOCK),
        CONTROL_ROSTER_GUARD(ProgramBindings.CONTROL, "guard_mode", Shape.ROSTER_GUARD),
        AEROMANIP_VORTEX_COMPRESSION("aeromanip", "adiabatic_compression", Shape.VORTEX_COMPRESSION),
        CONSTRUCTION_CUT_INTERFERENCE(ProgramBindings.CONSTRUCTION, ProgramBindings.node("field").substring(ProgramBindings.node("field").lastIndexOf('/') + 1), Shape.CUT_INTERFERENCE);

        private final Identifier category;
        private final Identifier action;
        private final Shape shape;

        Kind(String category, String action, Shape shape) {
            this.category = AcademyCraft.academy(category);
            var domain = switch (shape) {
                case STRUCTURE_MOVE, STRUCTURE_SPIN, LOW_BATTERY -> "core";
                default -> category;
            };
            this.action = AcademyCraft.academy("program/" + domain + "/action/" + action);
            this.shape = shape;
        }

        public Identifier category() {
            return category;
        }

        public Identifier action() {
            return action;
        }

        public Shape shape() {
            return shape;
        }

        public boolean advanced() {
            return shape.ordinal() >= Shape.OWNED_STRUCTURE_SET.ordinal();
        }

        public String translationKey() {
            return "screen.academy.program.task_template." + ProgramBindings.translation(name().toLowerCase(Locale.ROOT));
        }

        public String descriptionTranslationKey() {
            return translationKey() + ".description";
        }
    }

    enum Shape {
        STRUCTURE_MOVE, STRUCTURE_SPIN, TELEPORT, MINING, BLOCK_TARGET, ENTITY_SET_TARGET, LOOK_DIRECTION, ENTITY_TARGET,
        OWNED_STRUCTURE_SET, LOW_BATTERY, NOZZLE_STRUCTURE_SET, CHECKED_TELEPORT,
        LOCKED_MINING, FILTERED_BLOCK, ROSTER_GUARD, VORTEX_COMPRESSION, CUT_INTERFERENCE
    }

    enum Layer {
        COMMON,
        ADVANCED;

        public String translationKey() {
            return "screen.academy.program.palette.layer." + name().toLowerCase(Locale.ROOT);
        }
    }

    record Card(String id, String titleTranslationKey, String descriptionTranslationKey, Group group,
                List<Entry> members, boolean family) {
    }

    record Option(JsonPrimitive value, Component label) {
    }
}
