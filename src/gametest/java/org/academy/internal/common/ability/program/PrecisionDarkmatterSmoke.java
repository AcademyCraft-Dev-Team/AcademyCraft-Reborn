package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.program.ServerDarkmatterProgramRuntime;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;

public final class PrecisionDarkmatterSmoke {
    private PrecisionDarkmatterSmoke() {}

    public static BooleanSupplier start(ServerPlayer player) throws Exception {
        var level = player.level();
        var system = AbilitySystemServer.getSystem(player);
        var owner = player.getUUID();
        system.setPlayerAbilityCategory(owner, AbilityCategories.DARKMATTER.get());
        system.setPlayerLevel(owner, 5);
        system.setPlayerStatus(owner, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(owner, 10_000);
        system.setPlayerAvailableCP(owner, 9_000);
        var generation = Skills.DARKMATTER_GENERATION.get();
        system.addPlayerSkill(player, generation.getKeyString());
        if (!generation.isEnabled(player)) system.toggleSkill(owner, generation.getKeyString());
        var shaping = Skills.DARKMATTER_SHAPING.get();
        system.addPlayerSkill(player, shaping.getKeyString());
        if (!shaping.isEnabled(player)) system.toggleSkill(owner, shaping.getKeyString());
        var resources = system.getDarkmatterResourceManager();
        check(resources.debugSetPools(player, 35, 0, 0, 0), "Unable to initialize darkmatter resources");
        var runtime = new ServerDarkmatterProgramRuntime(player);
        var pos = player.blockPosition().offset(4, 3, 0);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        var profile = new DarkmatterBlockProfile(8, 30, false,
                new DarkmatterBlockBehavior(Optional.of(net.minecraft.resources.Identifier.parse("minecraft:oak_fence")),
                        1, Optional.empty(), 0, 20, DarkmatterBlockBehavior.Effect.FRACTAL));
        runtime.constructBlock(new ProgramBlockPosition(level.dimension().identifier(), pos.getX(), pos.getY(), pos.getZ()),
                profile).apply();
        var coordinates = new ProgramFactor.Vector(new ProgramVector(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5));
        var target = new ProgramValue<>(FACTOR, coordinates);
        var frequency = new ProgramValue<>(FLOAT, 23.0);
        run(runtime, "action/darkmatter_tune", new ProgramInputView(Map.of("frequency", List.of(frequency))));
        run(runtime, "action/darkmatter_tune", new ProgramInputView(Map.of(
                "target", List.of(target), "frequency", List.of(frequency))));
        var aim = Vec3.atCenterOf(pos).subtract(player.getEyePosition());
        player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                (float) Math.toDegrees(Math.atan2(-aim.x, aim.z)),
                (float) -Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance())));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0, false, false));
        return () -> {
            var output = run(runtime, "query/darkmatter_entanglement", new ProgramInputView(Map.of())).outputs();
            var cp = ((Number) output.get("cp").value()).doubleValue();
            var mp = ((Number) output.get("mp").value()).doubleValue();
            if (cp <= 0 || mp <= 0) return false;
            run(runtime, "action/darkmatter_settle", new ProgramInputView(Map.of("cp", List.of(new ProgramValue<>(FLOAT, cp)))));
            var afterSettle = run(runtime, "query/darkmatter_entanglement", new ProgramInputView(Map.of())).outputs();
            check(((Number) afterSettle.get("cp").value()).doubleValue() == 0, "Network settlement did not debit the selected frequency");
            var before = resources.getView(player).totalMatter();
            run(runtime, "action/darkmatter_collect", new ProgramInputView(Map.of("target", List.of(target))));
            check(resources.getView(player).totalMatter() > before, "Collect node did not credit the owner");
            return true;
        };
    }

    @SuppressWarnings("unchecked")
    private static ProgramNodeStep run(ServerDarkmatterProgramRuntime runtime, String path, ProgramInputView inputs) {
        var transaction = ProgramActionTransaction.sequential();
        var id = AcademyCraft.academy("program/core/" + path);
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), new ProgramExecutionFrame(transaction, runtime));
        context.enterNode(1, id);
        var executor = (ProgramNodeExecutor<Boolean>) CommonProgramExecutors.INSTANCE.find(id);
        var step = executor.execute(context, false, inputs);
        check(transaction.commit().successful(), "Darkmatter node could not commit: " + path);
        transaction.release();
        return step;
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
