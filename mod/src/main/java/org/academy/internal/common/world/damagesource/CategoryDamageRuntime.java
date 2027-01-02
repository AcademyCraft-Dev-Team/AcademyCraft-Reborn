package org.academy.internal.common.world.damagesource;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.teleport.effect.NeedleDamage;
import org.jspecify.annotations.Nullable;

import java.util.*;

@EventBusSubscriber
public final class CategoryDamageRuntime {
    public static final int RADIATION_TICKS = 200;
    private static final EquipmentSlot[] ARMOR = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final Map<UUID, WearState> WEAR = new HashMap<>();

    private CategoryDamageRuntime() {
    }

    public static long now(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level)) throw new IllegalStateException("Expected a server level");
        return level.getServer().getTickCount();
    }

    public static int equipmentWear(float fixedDamage) {
        return fixedDamage > 0.0f && Float.isFinite(fixedDamage)
                ? Math.min(20, (int) Math.ceil(4.0f + fixedDamage * 0.5f)) : 0;
    }

    public static int electricalCharge(LivingEntity target) {
        return AbilityCategories.ELECTROMASTER.get().electricalCharge(target);
    }

    public static boolean isParalyzed(LivingEntity target) {
        return AbilityCategories.ELECTROMASTER.get().isParalyzed(target);
    }

    public static int electricalInterruptionTicks(LivingEntity target) {
        return AbilityCategories.ELECTROMASTER.get().electricalInterruptionTicks(target);
    }

    public static boolean blocksOutgoingDamage(DamageSource source) {
        var owner = source.getEntity();
        if (owner == null && source.getDirectEntity() instanceof Projectile projectile) {
            owner = projectile.getOwner();
        }
        if (owner == null) owner = source.getDirectEntity();
        if (owner instanceof LivingEntity attacker && NeedleDamage.isPinned(attacker)) return true;
        return AbilityCategories.ELECTROMASTER.get().blocksOutgoingDamage(source);
    }

    public static float outgoingDamage(DamageSource source, float damage) {
        return AbilityCategories.ELECTROMASTER.get().outgoingDamage(source, damage);
    }

    public static int addCharge(LivingEntity target, int points) {
        return AbilityCategories.ELECTROMASTER.get().addCharge(target, points);
    }

    public static int addCharge(LivingEntity target, int points, @Nullable DamageSource cause) {
        return AbilityCategories.ELECTROMASTER.get().addCharge(target, points, cause);
    }

    public static void applyRadiation(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel) || !target.isAlive()) return;
        for (var effect : List.of(MobEffects.NAUSEA, MobEffects.SLOWNESS,
                MobEffects.MINING_FATIGUE, MobEffects.WEAKNESS)) {
            target.addEffect(new MobEffectInstance(effect, RADIATION_TICKS, 0));
        }
    }

    public static void damageEquipment(LivingEntity target, int amount, boolean includeHands) {
        if (!(target.level() instanceof ServerLevel) || !target.isAlive() || amount <= 0) return;
        var now = now(target);
        var state = WEAR.computeIfAbsent(target.getUUID(), _ -> new WearState());
        if (now >= state.expires) {
            state.used.clear();
            state.expires = now + 10L;
        }
        for (var slot : ARMOR) wearSlot(target, slot, amount, state);
        if (includeHands) {
            wearSlot(target, EquipmentSlot.MAINHAND, amount, state);
            wearSlot(target, EquipmentSlot.OFFHAND, amount, state);
        }
    }

    private static void wearSlot(LivingEntity target, EquipmentSlot slot, int amount, WearState state) {
        var stack = target.getItemBySlot(slot);
        if (stack.isEmpty() || !stack.isDamageableItem()) return;
        var cap = amount > 20 ? 80 : 20;
        int used = state.used.getOrDefault(slot, 0);
        var accepted = Math.clamp(cap - used, 0, amount);
        if (accepted <= 0) return;
        state.used.put(slot, used + accepted);
        stack.hurtAndBreak(accepted, target, slot);
    }

    public static void completed(LivingEntity target,
                                 DamageContainer hit) {
        var healthDamage = DamageCompletionTracker.of(target).complete(target, hit);
        if (!(healthDamage > 0.0f) || !(hit.getSource() instanceof SkillDamageSource source)) return;
        if (source instanceof ReflectedSkillDamageSource reflected && !reflected.shouldTriggerSkillCallbacks()) return;
        if (source instanceof NeedleDamage) NeedleDamage.record(target, healthDamage);
        var category = source.getSkill().getCategory();
        if (category == AbilityCategories.ELECTROMASTER.get()) {
            AbilityCategories.ELECTROMASTER.get().onDamageCompleted(target, hit, healthDamage);
        } else if (category == AbilityCategories.MELTDOWNER.get()) {
            applyRadiation(target);
        } else if (category == AbilityCategories.AEROMANIP.get()) {
            var fixed = Math.max(0.0f, hit.getOriginalDamage()
                    - DamageComposition.maximumHealthPart(target, source));
            damageEquipment(target, equipmentWear(fixed), source.is(DamageTypes.LAMINAR_CUT));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (blocksOutgoingDamage(event.getSource())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent event) {
        var source = event.getSource();
        if (!(source instanceof SkillDamageSource skillSource)
                || skillSource.getSkill().getCategory() != AbilityCategories.TELEPORT.get()) return;
        var target = event.getEntity();
        if (!(target.level() instanceof ServerLevel) || target.getRandom().nextFloat() >= 0.25f) return;
        var head = headFor(target);
        if (head.isEmpty() || event.getDrops().stream().anyMatch(drop -> drop.getItem().is(head.getItem()))) return;
        event.getDrops().add(new ItemEntity(target.level(), target.getX(), target.getY(), target.getZ(), head));
    }

    public static ItemStack headFor(LivingEntity target) {
        if (target instanceof Player player) {
            var head = new ItemStack(Items.PLAYER_HEAD);
            head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(player.getGameProfile()));
            return head;
        }
        var type = target.getType();
        if (type == EntityTypes.SKELETON) return new ItemStack(Items.SKELETON_SKULL);
        if (type == EntityTypes.WITHER_SKELETON) return new ItemStack(Items.WITHER_SKELETON_SKULL);
        if (type == EntityTypes.ZOMBIE) return new ItemStack(Items.ZOMBIE_HEAD);
        if (type == EntityTypes.CREEPER) return new ItemStack(Items.CREEPER_HEAD);
        if (type == EntityTypes.PIGLIN) return new ItemStack(Items.PIGLIN_HEAD);
        if (type == EntityTypes.ENDER_DRAGON) return new ItemStack(Items.DRAGON_HEAD);
        return ItemStack.EMPTY;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tick(ServerTickEvent.Pre event) {
        var server = event.getServer();
        WEAR.values().removeIf(state -> server.getTickCount() >= state.expires);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target) || !(event.getLevel() instanceof ServerLevel)) return;
        WEAR.remove(target.getUUID());
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent ignored) {
        WEAR.clear();
    }

    private static final class WearState {
        final Map<EquipmentSlot, Integer> used = new EnumMap<>(EquipmentSlot.class);
        long expires;
    }
}
