package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.*;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

public final class VectorDeliveryPlaySmoke {
    private VectorDeliveryPlaySmoke() {}

    @SuppressWarnings("unchecked")
    public static BooleanSupplier start(ServerPlayer player) {
        var level = player.level();
        var origin = player.blockPosition().above(14);
        var feet = Vec3.atBottomCenterOf(origin);
        level.setBlockAndUpdate(origin.below(), Blocks.STONE.defaultBlockState());
        player.connection.teleport(feet.x, feet.y, feet.z, -90, 0);
        player.setGameMode(GameType.SURVIVAL);
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
        system.setPlayerLevel(player.getUUID(), 5);
        system.setPlayerBaseMaxCP(player.getUUID(), 10_000);
        system.setPlayerAvailableCP(player.getUUID(), 10_000);
        var skill = Skills.KINETIC_ENERGY_APPLIED.get();
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLD_BLOCK, 2));
        var target = BlockPos.containing(player.getEyePosition().add(16, 0, 0));
        for (int x = 0; x <= 16; x++) {
            level.setBlockAndUpdate(target.west(x), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(target.west(x).below(), Blocks.AIR.defaultBlockState());
        }
        var transaction = ProgramActionTransaction.sequential();
        var context = new ProgramVmContext(level.getGameTime(), new HashMap<>(), new HashMap<>(),
                new ProgramExecutionFrame(transaction, new ServerAcceleratorProgramRuntime(player)));
        var id = CommonProgramNodeIds.THROW_HELD_BLOCK;
        var definition = AbilityProgramDefinitions.require(AbilityCategories.ACCELERATOR.get().getKey());
        var executor = (ProgramNodeExecutor<Object>)
                Objects.requireNonNull(definition.executors().find(id));
        var json = new JsonObject();
        json.addProperty("mode", "direction_distance");
        var config = Objects.requireNonNull(definition.nodeLookup().find(id)).configurationCodec().parse(JsonOps.INSTANCE, json).getOrThrow();
        var inputs = new ProgramInputView(Map.of(
                "direction", List.of(new ProgramValue<>(ProgramValueTypes.VECTOR, new ProgramVector(7, 0, 0))),
                "distance", List.of(new ProgramValue<>(ProgramValueTypes.FLOAT, 16.0))));
        context.enterNode(1, id);
        long started = level.getGameTime();
        return () -> {
            if (level.getGameTime() - started > 100) throw new IllegalStateException("Vector delivery timed out");
            var step = executor.execute(context, config, inputs);
            if (step.directive() == ProgramNodeStep.Directive.RETRY) return false;
            if (!level.getBlockState(target).is(Blocks.GOLD_BLOCK) || player.getMainHandItem().getCount() != 1
                    || level.getGameTime() - started < 5) throw new IllegalStateException("Incorrect physical delivery");
            transaction.commit();
            transaction.release();
            return true;
        };
    }
}
