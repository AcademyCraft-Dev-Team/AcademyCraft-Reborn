package org.academy.internal.coremod.transform;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

final class ExternalAttachmentFieldTransformer {
    private static final String GUARD = "org/academy/internal/common/ability/accelerator/reflection/ExternalAttachmentFields";
    private static final String STORAGE = GUARD + "$Storage";

    private ExternalAttachmentFieldTransformer() {
    }

    static int apply(ClassNode owner, ExternalAttachmentFieldIndex index) {
        int changed = 0;
        if (index.storage(owner) && !owner.interfaces.contains(STORAGE)) {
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
            if (method.name.startsWith("<")) continue;
            int local = VectorHealthFieldTransformer.localCapacity(method);
            for (var instruction : method.instructions.toArray()) {
                if (!(instruction instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.PUTFIELD
                        || !index.writesStorage(field)) continue;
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
                guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GUARD, "guard",
                        "(Ljava/lang/Object;Ljava/lang/String;" + descriptor + descriptor + ")" + descriptor, false));
                method.instructions.insertBefore(field, guard);
                changed++;
            }
        }
        return changed;
    }
}
