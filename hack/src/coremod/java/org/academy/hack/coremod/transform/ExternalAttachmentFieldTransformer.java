package org.academy.hack.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

final class ExternalAttachmentFieldTransformer {
    static final String GUARD = "org/academy/internal/common/ability/accelerator/reflection/ExternalAttachmentFields";
    private static final String STORAGE = GUARD + "$Storage";

    private ExternalAttachmentFieldTransformer() {
    }

    static int apply(ClassNode owner, ExternalAttachmentFieldIndex index) {
        if (GUARD.equals(owner.name)) return RuntimeHookActivation.install(owner, "markBytecodeHookActive");
        int changed = 0;
        if (index.storage(owner) && !owner.interfaces.contains(STORAGE)) {
            if (owner.fields.stream().anyMatch(field -> field.name.equals("academy$externalBinding"))
                    || owner.methods.stream().anyMatch(method -> method.name.equals("academy$getExternalBinding")
                    || method.name.equals("academy$setExternalBinding"))) return 0;
            owner.interfaces.add(STORAGE);
            owner.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_TRANSIENT | Opcodes.ACC_SYNTHETIC,
                    "academy$externalBinding", "Ljava/lang/Object;", null, null));
            var getter = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC,
                    "academy$getExternalBinding", "()Ljava/lang/Object;", null, null);
            getter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            getter.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, owner.name,
                    "academy$externalBinding", "Ljava/lang/Object;"));
            getter.instructions.add(new InsnNode(Opcodes.ARETURN));
            getter.maxLocals = 1;
            getter.maxStack = 1;
            owner.methods.add(getter);
            var setter = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC,
                    "academy$setExternalBinding", "(Ljava/lang/Object;)V", null, null);
            setter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            setter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
            setter.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, owner.name,
                    "academy$externalBinding", "Ljava/lang/Object;"));
            setter.instructions.add(new InsnNode(Opcodes.RETURN));
            setter.maxLocals = 2;
            setter.maxStack = 2;
            owner.methods.add(setter);
            changed++;
        }
        for (var method : owner.methods) {
            if (method.name.startsWith("<")
                    || method.name.equals("academy$getExternalBinding")
                    || method.name.equals("academy$setExternalBinding")) continue;
            int local = Math.max(method.maxLocals, Type.getArgumentsAndReturnSizes(method.desc) >> 2);
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof FieldInsnNode field) || !index.accessesStorage(field)) continue;
                var opcode = field.getOpcode();
                if (opcode == Opcodes.PUTFIELD) {
                    if (isGuard(field.getPrevious(), "guardWrite")) continue;
                    var type = Type.getType(field.desc);
                    var storage = local + type.getSize();
                    method.maxLocals = Math.max(method.maxLocals, storage + 1);
                    var guard = new InsnList();
                    guard.add(new VarInsnNode(type.getOpcode(Opcodes.ISTORE), local));
                    guard.add(new VarInsnNode(Opcodes.ASTORE, storage));
                    guard.add(new VarInsnNode(Opcodes.ALOAD, storage));
                    guard.add(new VarInsnNode(Opcodes.ALOAD, storage));
                    guard.add(new LdcInsnNode(field.name));
                    guard.add(new VarInsnNode(Opcodes.ALOAD, storage));
                    guard.add(new FieldInsnNode(Opcodes.GETFIELD, field.owner, field.name, field.desc));
                    guard.add(new VarInsnNode(type.getOpcode(Opcodes.ILOAD), local));
                    var descriptor = switch (field.desc) {
                        case "B", "S", "I" -> "I";
                        default -> field.desc;
                    };
                    guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GUARD, "guardWrite",
                            "(Ljava/lang/Object;Ljava/lang/String;" + descriptor + descriptor + ")" + descriptor, false));
                    method.instructions.insertBefore(field, guard);
                    changed++;
                } else if (opcode == Opcodes.GETFIELD) {
                    if (isGuard(field.getNext(), "guardRead")
                            || field.getNext() instanceof VarInsnNode load && isGuard(load.getNext(), "guardWrite"))
                        continue;
                    method.maxLocals = Math.max(method.maxLocals, local + 1);
                    var before = new InsnList();
                    before.add(new VarInsnNode(Opcodes.ASTORE, local));
                    before.add(new VarInsnNode(Opcodes.ALOAD, local));
                    before.add(new LdcInsnNode(field.name));
                    before.add(new VarInsnNode(Opcodes.ALOAD, local));
                    method.instructions.insertBefore(field, before);
                    var descriptor = switch (field.desc) {
                        case "B", "S", "I" -> "I";
                        default -> field.desc;
                    };
                    var after = new InsnList();
                    after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GUARD, "guardRead",
                            "(Ljava/lang/Object;Ljava/lang/String;" + descriptor + ")" + descriptor, false));
                    method.instructions.insert(field, after);
                    changed++;
                }
            }
        }
        return changed;
    }

    private static boolean isGuard(AbstractInsnNode instruction, String name) {
        return instruction instanceof MethodInsnNode call && call.owner.equals(GUARD) && call.name.equals(name);
    }
}
