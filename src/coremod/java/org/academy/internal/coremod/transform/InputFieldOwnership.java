package org.academy.internal.coremod.transform;

import net.neoforged.neoforgespi.transformation.BytecodeProvider;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;

import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Resolves inherited symbolic field owners without loading game classes. */
final class InputFieldOwnership {
    private static final String INPUT = "net/minecraft/client/player/ClientInput";
    private final BytecodeProvider bytecode;
    private final Map<String, Boolean> cache = new ConcurrentHashMap<>();

    InputFieldOwnership(BytecodeProvider bytecode) { this.bytecode = bytecode; }

    boolean isInputField(ClassNode current, FieldInsnNode field) {
        return inherits(current, field.owner, INPUT, field.name, field.desc);
    }

    boolean inherits(ClassNode current, String start, String target, String name, String desc) {
        var key = target + ":" + start + "." + name + desc;
        var known = cache.get(key);
        if (known != null) return known;
        String owner = start;
        var visited = new HashSet<String>();
        while (owner != null && visited.add(owner)) {
            if (owner.equals(target)) { cache.put(key, true); return true; }
            try {
                var node = current;
                if (!owner.equals(current.name)) {
                    node = new ClassNode();
                    new ClassReader(bytecode.getByteCode(owner.replace('/', '.'))).accept(node,
                            ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
                // A same-named field declared by a subclass is its own storage.
                if (node.fields.stream().anyMatch(declared -> declared.name.equals(name)
                        && declared.desc.equals(desc))) break;
                owner = node.superName;
            } catch (ClassNotFoundException unavailable) {
                break;
            }
        }
        cache.put(key, false);
        return false;
    }
}
