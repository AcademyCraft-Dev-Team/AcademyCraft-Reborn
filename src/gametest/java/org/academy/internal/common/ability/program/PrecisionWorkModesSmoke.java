package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.program.*;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramExecutionBridge;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramNodeCatalog.PowerConfiguration;
import org.academy.internal.common.ability.darkmatter.program.DarkmatterProgramNodeIds;
import org.academy.internal.common.ability.darkmatter.program.ServerDarkmatterProgramRuntime;
import org.academy.internal.common.ability.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.item.DarkmatterBlockItem;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

import static org.academy.api.common.ability.program.ProgramValueTypes.*;

/** Fixtures that exercise the actual executors and durable worker tasks in an isolated world. */
public final class PrecisionWorkModesSmoke {
    private PrecisionWorkModesSmoke() {}

    public static void prepareShaping(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.DARKMATTER.get());
        ready(player, Skills.DARKMATTER_SHAPING.get());
        ready(player, Skills.DARKMATTER_DISASSEMBLE.get());
        ready(player, Skills.DARKMATTER_GENERATION.get());
        check(system.getDarkmatterResourceManager().debugSetPools(player, 40, 0, 0, 0),
                "Could not prepare shaping resources");
    }

    public static void checkShapedItem(ServerPlayer player) {
        check(player.getInventory().getNonEquipmentItems().stream()
                .filter(stack -> stack.is(org.academy.internal.common.world.item.Items.DARKMATTER_BLOCK.get()))
                .map(DarkmatterBlockItem::profile)
                .anyMatch(profile -> profile.hardness() == 4.25f && profile.explosionResistance() == 36.75f
                        && profile.gravity() && profile.behavior().range() == 3
                        && profile.behavior().template().map(Object::toString).orElse("").equals("minecraft:oak_fence")),
                "Shaped inventory item did not preserve the form's exact numbers and special properties");
    }

    public static BooleanSupplier start(ServerPlayer player) {
        var level = player.level();
        var base = player.blockPosition().above(4);
        for (var pos : BlockPos.betweenClosed(base.offset(-1, -1, -1), base.offset(8, 2, 7))) {
            level.setBlockAndUpdate(pos, pos.getY() < base.getY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        player.connection.teleport(base.getX() + .5, base.getY(), base.getZ() + .5, 0, 0);
        var block = base.east(2);
        level.setBlockAndUpdate(block, Blocks.DIRT.defaultBlockState());
        var target = Objects.requireNonNull(EntityTypes.COW.create(level, EntitySpawnReason.COMMAND));
        Objects.requireNonNull(target.getAttribute(Attributes.MAX_HEALTH)).setBaseValue(200);
        target.setHealth(target.getMaxHealth());
        target.snapTo(Vec3.atBottomCenterOf(base.south(2)));
        check(level.addFreshEntity(target), "Unable to spawn disassembly target");
        var health = target.getHealth();
        var transaction = ProgramActionTransaction.sequential();
        var id = DarkmatterProgramNodeIds.DISASSEMBLE;
        var context = context(id, transaction, new ServerDarkmatterProgramRuntime(player));
        var targets = new ProgramFactor.Collection(List.of(coordinate(block), new ProgramFactor.Entity(target.getUUID())));
        @SuppressWarnings("unchecked")
        var executor = (ProgramNodeExecutor<PowerConfiguration>)
                Objects.requireNonNull(DarkmatterProgramExecutionBridge.categoryExecutors().find(id));
        executor.execute(context, new PowerConfiguration(1), new ProgramInputView(Map.of(
                "targets", List.of(new ProgramValue<>(FACTOR_COLLECTION, targets)))));
        check(transaction.commit().successful(), "Mixed disassembly transaction failed");
        check(level.getBlockState(block).isAir(), "Mixed disassembly did not break the block");
        check(target.getHealth() < health, "Mixed disassembly did not damage the entity");
        check(DarkmatterRadiation.Server.getExposureTicks(player, target) > 0,
                "Mixed disassembly did not build exposure; health=" + target.getHealth());
        transaction.release();
        target.discard();

        AbilitySystemServer.getSystem(player).setPlayerAbilityCategory(player.getUUID(), AbilityCategories.MENTALOUT.get());
        ready(player, Skills.WIDE_AREA_INTERFERENCE.get());
        var worker = Objects.requireNonNull(EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND));
        worker.snapTo(Vec3.atBottomCenterOf(base.offset(2, 0, 3)));
        check(level.addFreshEntity(worker), "Unable to spawn worker");
        var first = base.offset(2, 0, 2);
        var second = base.offset(4, 0, 2);
        var unlisted = base.offset(3, 0, 2);
        var output = base.offset(3, 0, 4);
        for (var pos : List.of(first, second, unlisted)) level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
        runWork(player, worker, List.of(first, second), output, "mental_mining");
        var farm = base.offset(4, 0, 3);
        var chest = base.offset(4, 0, 4);
        var farmStarted = new boolean[1];
        var harvests = new int[1];
        var began = level.getGameTime();
        return () -> {
            check(level.getGameTime() - began < 480, "Work mode fixture timed out");
            if (!farmStarted[0]) {
                if (!level.getBlockState(first).isAir() || !level.getBlockState(second).isAir()
                        || level.getEntitiesOfClass(ItemEntity.class, new AABB(output).inflate(1),
                        item -> item.getItem().is(Items.DIRT)).stream().mapToInt(item -> item.getItem().getCount()).sum() < 2) return false;
                check(level.getBlockState(unlisted).is(Blocks.DIRT), "Mining touched an unlisted block");
                level.setBlockAndUpdate(farm.below(), Blocks.FARMLAND.defaultBlockState());
                level.setBlockAndUpdate(farm, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
                level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
                runWork(player, worker, List.of(farm), chest, "mental_farming");
                farmStarted[0] = true;
                return false;
            }
            if (!(level.getBlockEntity(chest) instanceof ChestBlockEntity storage)) return false;
            int wheat = 0;
            for (int slot = 0; slot < storage.getContainerSize(); slot++) {
                var stack = storage.getItem(slot);
                if (stack.is(Items.WHEAT)) wheat += stack.getCount();
            }
            if (wheat <= harvests[0] || !level.getBlockState(farm).is(Blocks.WHEAT)
                    || level.getBlockState(farm).getValue(CropBlock.AGE) == 7) return false;
            if (harvests[0] == 0) {
                harvests[0] = wheat;
                level.setBlockAndUpdate(farm, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
                return false;
            }
            return true;
        };
    }

    private static void ready(ServerPlayer player, Skill skill) {
        var system = AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerLevel(id, 5);
        system.setPlayerStatus(id, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(id, 10_000);
        system.setPlayerAvailableCP(id, 10_000);
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(id, skill.getKeyString());
        DestroyBlocksSetting.setDestroyBlocksEnabled(player, true);
        DestroyBlocksSetting.setSkillDestroyBlocksEnabled(player, skill, true);
    }

    @SuppressWarnings("unchecked")
    private static void runWork(ServerPlayer player, LivingEntity worker, List<BlockPos> positions, BlockPos output, String node) {
        var id = AcademyCraft.academy("program/core/action/" + node);
        var transaction = ProgramActionTransaction.sequential();
        var context = context(id, transaction, new ServerProgramTargetResolver(player, 32, 128));
        var executor = (ProgramNodeExecutor<Boolean>)
                Objects.requireNonNull(CommonProgramExecutors.INSTANCE.find(id));
        executor.execute(context, false, new ProgramInputView(Map.of(
                "entities", List.of(new ProgramValue<>(FACTOR_COLLECTION,
                        new ProgramFactor.Collection(List.of(new ProgramFactor.Entity(worker.getUUID()))))),
                "work_positions", List.of(new ProgramValue<>(FACTOR_COLLECTION,
                        new ProgramFactor.Collection(positions.stream().map(pos -> (ProgramFactor) coordinate(pos)).toList()))),
                "work_destination", List.of(new ProgramValue<>(VECTOR, coordinate(output).value())))));
        check(transaction.commit().successful(), "Work node rejected: " + node);
        transaction.release();
    }

    private static ProgramVmContext context(Identifier id, ProgramActionTransaction transaction, Object runtime) {
        var context = new ProgramVmContext(0, new HashMap<>(), new HashMap<>(), new ProgramExecutionFrame(transaction, runtime));
        context.enterNode(1, id);
        return context;
    }

    private static ProgramFactor.Vector coordinate(BlockPos pos) {
        return new ProgramFactor.Vector(new ProgramVector(pos.getX(), pos.getY(), pos.getZ()));
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }
}
