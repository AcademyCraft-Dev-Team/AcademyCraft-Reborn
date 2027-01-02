package org.academy;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;
import org.academy.api.server.ability.accelerator.VectorBlockThrow;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.movement.VectorDeliveryBody;
import org.academy.internal.common.structure.StructureBackendRouter;
import org.academy.internal.common.util.LevelUtil;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;

public final class AcademyVectorDelivery {
    private AcademyVectorDelivery() {
    }

    public static VectorBlockThrow.Body spawn(ServerLevel level, Vec3 center, BlockState state) {
        return VectorDeliveryBody.spawn(level, center, state);
    }

    public static StructurePose pose(Vec3 center) {
        return VectorDeliveryBody.pose(center);
    }

    public static boolean privateBlockPosition(ServerLevel level, BlockPos pos) {
        return StructureBackendRouter.privateBlockPosition(level, pos);
    }

    public static boolean canDestroyBlocks(ServerPlayer player) {
        return DestroyBlocksSetting.canDestroyBlocks(player, Skills.KINETIC_ENERGY_APPLIED.get());
    }

    public static boolean canAbilityBreak(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player) {
        return LevelUtil.canAbilityBreak(level, pos, state, player);
    }

    public static void hit(ServerPlayer player, LivingEntity entity) {
        SkillDamageUtil.apply(player, entity, Skills.KINETIC_ENERGY_APPLIED.get(), DamageTypes.VEC, 4);
    }
}
