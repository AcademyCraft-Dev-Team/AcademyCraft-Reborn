package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramStructureReference;
import org.academy.api.common.structure.StructureCaptureRequest;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureSpaces;
import org.academy.api.common.structure.StructureTransactions;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.api.server.ability.AbilitySystemServer;

import java.util.List;
import java.util.function.BooleanSupplier;

public final class PrecisionStructurePushSmoke {
    private PrecisionStructurePushSmoke() {}

    public static BooleanSupplier start(ServerPlayer player) {
        var level = player.level();
        var server = level.getServer();
        var ability = AbilitySystemServer.getSystem(player);
        var skill = Skills.VECTOR_ACCEL.get();
        ability.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) ability.toggleSkill(player.getUUID(), skill.getKeyString());
        var block = player.blockPosition().offset(4, 7, 4);
        var previous = level.getBlockState(block);
        level.setBlockAndUpdate(block, Blocks.IRON_BLOCK.defaultBlockState());
        var capture = StructureTransactions.capture(level,
                new StructureCaptureRequest(List.of(block), 1, 1, StructureCaptureRequest.ALLOW, true));
        check(capture.pending() || capture.succeeded(), "Structure push could not capture a physical fixture: " + capture);
        return () -> {
            var result = StructureTransactions.poll(server, capture.transactionId()).orElseThrow();
            if (result.pending()) return false;
            check(result.succeeded(), "Structure push fixture did not commit: " + result);
            var reference = result.structure().orElseThrow();
            var handle = StructureSpaces.resolve(server, reference).orElseThrow();
            var before = StructureDynamics.motion(level, reference).orElse(null);
            if (before == null) return false;
            try {
                var runtime = new ServerAcceleratorProgramRuntime(player);
                var target = new ProgramStructureReference(reference, handle.runtimeId());
                var direction = new ProgramDirection(1, 0, 0);
                var transaction = new ProgramActionTransaction();
                transaction.stage(0, runtime.pushStructure(target, direction, 30));
                transaction.stage(1, runtime.pushStructure(target, direction, -20));
                transaction.stage(2, runtime.pushStructure(target, direction, 0));
                var settled = transaction.commit();
                check(settled.successful(), "Structure push could not settle: " + settled);
                var after = StructureDynamics.motion(level, reference).orElseThrow();
                check(Math.abs(after.linearVelocity().x - (before.linearVelocity().x + 10)) < 0.01,
                        "Structure pushes did not sum before clamping: " + after.linearVelocity());
                check(after.angularVelocity().distanceTo(before.angularVelocity()) < 0.01,
                        "A structure push changed angular velocity");
                transaction.release();
                return true;
            } finally {
                StructureTransactions.discard(server, reference);
                level.setBlockAndUpdate(block, previous);
            }
        };
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
