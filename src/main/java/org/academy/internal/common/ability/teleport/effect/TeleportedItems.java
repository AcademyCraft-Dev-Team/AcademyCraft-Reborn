package org.academy.internal.common.ability.teleport.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Paid items travel with the victim, not with a particular attack or online player. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TeleportedItems {
    public static final int MAX_STACKS = 128;

    private TeleportedItems() {}

    public record Deposit(UUID caster, ItemStack stack, boolean recall) {
        public static final Codec<Deposit> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("caster").forGetter(Deposit::caster),
                ItemStack.CODEC.fieldOf("stack").forGetter(Deposit::stack),
                Codec.BOOL.fieldOf("recall").forGetter(Deposit::recall)
        ).apply(i, Deposit::new));
    }

    /** Reserve before hurtServer: the death drop hook may run before the damage call returns. */
    public static Runnable embed(LivingEntity target, ServerPlayer caster, ItemStack item, boolean recall) {
        if (item.isEmpty()) return () -> {};
        var previous = target.getData(AttachmentTypes.TELEPORTED_ITEMS);
        var stacks = new ArrayList<>(previous);
        var merged = false;
        for (var index = 0; index < stacks.size(); index++) {
            var entry = stacks.get(index);
            if (!entry.caster.equals(caster.getUUID()) || entry.recall != recall
                    || !ItemStack.isSameItemSameComponents(entry.stack, item)) continue;
            var count = entry.stack.getCount() + item.getCount();
            if (count > entry.stack.getMaxStackSize()) continue;
            stacks.set(index, new Deposit(entry.caster, entry.stack.copyWithCount(count), recall));
            merged = true;
            break;
        }
        if (!merged) {
            if (stacks.size() >= MAX_STACKS) {
                // Bound the attachment even on immortal targets without deleting the paid item.
                drop(caster.level(), caster, target.position(), item, recall);
                return () -> {};
            }
            stacks.add(new Deposit(caster.getUUID(), item.copy(), recall));
        }
        var reserved = List.copyOf(stacks);
        target.setData(AttachmentTypes.TELEPORTED_ITEMS, reserved);
        return () -> {
            // Never replace a list already drained by death or updated by a nested damage call.
            if (target.getExistingDataOrNull(AttachmentTypes.TELEPORTED_ITEMS) != reserved) return;
            if (previous.isEmpty()) target.removeData(AttachmentTypes.TELEPORTED_ITEMS);
            else target.setData(AttachmentTypes.TELEPORTED_ITEMS, previous);
            drop(caster.level(), caster, target.position(), item, recall);
        };
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLivingDrops(LivingDropsEvent event) {
        release(event.getEntity());
    }

    @SubscribeEvent
    public static void onRemoved(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof LivingEntity living
                && living.getRemovalReason() == Entity.RemovalReason.KILLED) release(living);
    }

    public static void release(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return;
        // Drop hooks and direct-damage fallback can both fire for the same kill.
        var stacks = target.removeData(AttachmentTypes.TELEPORTED_ITEMS);
        if (stacks == null) return;
        for (var entry : stacks) {
            var caster = level.getServer().getPlayerList().getPlayer(entry.caster);
            drop(level, caster, target.position(), entry.stack, entry.recall);
        }
    }

    public static void drop(ServerLevel level, @Nullable ServerPlayer caster, Vec3 destination,
                            ItemStack stack, boolean recall) {
        if (stack.isEmpty()) return;
        var block = BlockPos.containing(destination);
        if (!level.isInWorldBounds(block) || !level.getWorldBorder().isWithinBounds(block)) {
            if (caster != null) {
                returnToCaster(caster, stack.copy());
                return;
            }
            destination = Vec3.atCenterOf(level.getWorldBorder().clampToBounds(
                    destination.x, Math.clamp(destination.y, level.getMinY(), level.getMaxY() - 1), destination.z));
        }
        var dropped = new ItemEntity(level, destination.x, destination.y, destination.z, stack.copy());
        dropped.setDeltaMovement(Vec3.ZERO);
        dropped.setDefaultPickUpDelay();
        if (caster != null) dropped.setThrower(caster);
        if (!level.addFreshEntity(dropped)) {
            if (caster != null) returnToCaster(caster, stack.copy());
            return;
        }
        if (recall && caster != null) {
            TimedSkillEffectRuntime.schedule(caster, 60, () -> {
                if (!dropped.isAlive() || !ItemStack.isSameItemSameComponents(stack, dropped.getItem())) return;
                // A neighbouring drop may have merged into this one. Recall only what was paid.
                var remaining = dropped.getItem().copy();
                var returning = remaining.split(stack.getCount());
                if (remaining.isEmpty()) dropped.discard();
                else dropped.setItem(remaining);
                returnToCaster(caster, returning);
            });
        }
    }

    private static void returnToCaster(ServerPlayer player, ItemStack stack) {
        if (player.isAlive() && !player.hasDisconnected()) player.getInventory().add(stack);
        if (stack.isEmpty()) return;
        if (player.drop(stack, false) == null && !stack.isEmpty()) {
            player.getInventory().placeItemBackInInventory(stack);
        }
    }
}
