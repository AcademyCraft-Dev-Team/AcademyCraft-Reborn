package org.academy.internal.common.ability.program.migrate;

import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.AbilityProgram;
import org.academy.api.common.ability.program.ProgramBook;
import org.academy.api.common.ability.program.ProgramEditorLayout;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.internal.common.ability.program.ProgramPackageNodes;
import org.academy.internal.common.ability.program.registry.ProgramNodeLookup;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

/** Recovery for persisted graphs after built-in nodes are removed from the registry. */
public final class ProgramStoredGraphRecovery {
    private ProgramStoredGraphRecovery() {
    }

    public static ProgramBook book(ProgramBook book, ProgramNodeLookup lookup) {
        var unavailablePackages = new HashSet<String>();
        for (var item : book.packages().values()) {
            if (hasRemovedNode(item.program(), lookup)) unavailablePackages.add(item.name());
        }
        if (!unavailablePackages.isEmpty()) {
            boolean changed;
            do {
                changed = false;
                for (var item : book.packages().values()) {
                    if (!unavailablePackages.contains(item.name()) && calls(item.program(), unavailablePackages)) {
                        changed |= unavailablePackages.add(item.name());
                    }
                }
            } while (changed);
        }
        var slots = new ArrayList<>(book.slots());
        var removedSlots = new ArrayList<Integer>();
        for (int i = 0; i < slots.size(); i++) {
            var program = slots.get(i).program();
            if (program != null && (hasRemovedNode(program, lookup) || calls(program, unavailablePackages))) {
                // Removing an action from a saved graph could leave a different executable program.
                slots.set(i, ProgramBook.Slot.EMPTY);
                removedSlots.add(i + 1);
            }
        }
        if (removedSlots.isEmpty() && unavailablePackages.isEmpty()) return book;
        var packages = new LinkedHashMap<>(book.packages());
        packages.keySet().removeAll(unavailablePackages);
        AcademyCraft.LOGGER.info("Recovered precision operation book: cleared slots {}, removed obsolete packages {}",
                removedSlots, unavailablePackages);
        return new ProgramBook(book.schemaVersion(), book.revision(), book.selectedSlot(), slots, packages);
    }

    public static @Nullable AbilityProgram draft(AbilityProgram draft, ProgramNodeLookup lookup) {
        var removed = new HashSet<Integer>();
        for (var node : draft.graph().nodes()) {
            if (removedBuiltIn(node, lookup)) removed.add(node.id());
        }
        if (removed.isEmpty()) return draft;
        var nodes = draft.graph().nodes().stream().filter(node -> !removed.contains(node.id())).toList();
        if (nodes.isEmpty()) return null;
        var edges = draft.graph().edges().stream()
                .filter(edge -> !removed.contains(edge.from().nodeId()) && !removed.contains(edge.to().nodeId())).toList();
        var positions = new LinkedHashMap<>(draft.editorLayout().nodePositions());
        positions.keySet().removeAll(removed);
        return new AbilityProgram(draft.schemaVersion(), draft.id(), draft.name(), draft.category(),
                new ProgramGraph(nodes, edges), new ProgramEditorLayout(positions));
    }

    private static boolean hasRemovedNode(AbilityProgram program, ProgramNodeLookup lookup) {
        return program.graph().nodes().stream().anyMatch(node -> removedBuiltIn(node, lookup));
    }

    private static boolean removedBuiltIn(ProgramGraph.Node node, ProgramNodeLookup lookup) {
        var type = node.type();
        return type.getNamespace().equals(AcademyCraft.MOD_ID) && type.getPath().startsWith("program/")
                && lookup.find(type) == null;
    }

    private static boolean calls(AbilityProgram program, Set<String> removedPackages) {
        if (removedPackages.isEmpty()) return false;
        for (var node : program.graph().nodes()) {
            var call = ProgramPackageNodes.decodeCall(node);
            if (call != null && removedPackages.contains(call.name())) return true;
        }
        return false;
    }
}
