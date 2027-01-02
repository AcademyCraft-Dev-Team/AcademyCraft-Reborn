package org.academy.addon.common.world.item;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.academy.AcademyCraft;
import org.academy.addon.common.darkmatter.DarkmatterShape;
import org.academy.addon.common.darkmatter.targeting.DarkmatterTargeting;
import org.academy.addon.registry.AddonSkills;
import org.academy.api.common.damage.SkillDamageSource;

import static org.academy.AcademyServices.ABILITIES;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class DarkmatterSpearItem extends DarkmatterEquipmentItem {
    private final Map<LivingEntity, Map<Integer, Long>> lastContacts = new WeakHashMap<>();

    public DarkmatterSpearItem(Properties properties) {
        super(properties.attributes(SwordItem.createAttributes(Tiers.NETHERITE, 0, 1.0f / .65f - 4)
                .withModifierAdded(Attributes.ENTITY_INTERACTION_RANGE,
                        new AttributeModifier(AcademyCraft.academy("spear_reach"), 1.5, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)));
    }

    @Override
    public DarkmatterShape darkmatterShape() {
        return DarkmatterShape.SPEAR;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!DarkmatterItemUtil.isOperational(stack)) return InteractionResultHolder.fail(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.SPEAR;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72_000;
    }

    public static List<LivingEntity> targets(ServerLevel level, LivingEntity attacker) {
        var eye = attacker.getEyePosition();
        var direction = attacker.getLookAngle();
        var reach = attacker instanceof Player player && player.isCreative() ? 6.5 : 4.5;
        var hit = level.clip(new ClipContext(eye, eye.add(direction.scale(reach)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, attacker));
        var end = hit.getLocation();
        if (eye.distanceToSqr(end) < 4.0) return List.of();
        var start = eye.add(direction.scale(2.0));
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(start, end).inflate(.125), target ->
                target != attacker && target.canBeHitByProjectile() && !attacker.isPassengerOfSameVehicle(target)
                        && DarkmatterTargeting.isAttackableBy(attacker, target)
                        && target.getBoundingBox().inflate(.125).clip(start, end).isPresent());
    }

    @Override
    public void onUseTick(Level world, LivingEntity attacker, ItemStack stack, int remaining) {
        if (!(world instanceof ServerLevel level) || !DarkmatterItemUtil.isOperational(stack)) return;
        int ticks = getUseDuration(stack, attacker) - remaining - 15;
        if (ticks < 0 || ticks > 300) return;
        var direction = attacker.getLookAngle();
        double speed = direction.dot(attacker.getKnownMovement()) * 20.0;
        double factor = attacker instanceof Player ? 1.0 : .2;
        var contacts = lastContacts.computeIfAbsent(attacker, key -> new HashMap<>());
        long now = level.getGameTime();
        contacts.values().removeIf(time -> now - time >= 10);
        for (var target : targets(level, attacker)) {
            if (contacts.putIfAbsent(target.getId(), now) != null) continue;
            double relativeSpeed = speed - direction.dot(target.getKnownMovement()) * 20.0;
            if (speed >= 0 && relativeSpeed >= 4.6 * factor) {
                var damage = (float) (attacker.getAttributeBaseValue(Attributes.ATTACK_DAMAGE)
                        + Math.floor(relativeSpeed * .7));
                if (attacker instanceof ServerPlayer player) {
                    damage *= ABILITIES.system(player).getPlayerDamageMultiplier(player.getUUID());
                    DarkmatterTargeting.hurt(level, target,
                            SkillDamageSource.of(player, AddonSkills.DARKMATTER_SHAPING.get()), damage);
                } else {
                    var source = attacker instanceof Player player
                            ? level.damageSources().playerAttack(player) : level.damageSources().mobAttack(attacker);
                    target.hurt(source, damage);
                }
            }
            if (ticks <= 200 && speed >= 5.1 * factor) target.knockback(.38, -direction.x, -direction.z);
            if (ticks <= 100 && speed >= 14 * factor) target.stopRiding();
        }
    }

    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int remaining) {
        if (!entity.level().isClientSide()) lastContacts.remove(entity);
    }
}
