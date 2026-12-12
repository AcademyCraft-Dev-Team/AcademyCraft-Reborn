package org.academy.internal.common.ability.teleport.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.entitycontrol.EntityMotionGuard;

/** Only the two teleport delivery paths mark a hit; holding a needle never changes other attacks. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class NeedleDamage extends SkillDamageSource {
    private static final String PIN_SOURCE = "academy:teleport_needle";
    private static final int PIN_TICKS = 200;

    public NeedleDamage(SkillDamageSource source) {
        super(source.typeHolder(), source.getDirectEntity(), source.getEntity(), source.getSkill());
    }

    public static boolean isNeedle(ItemStack stack) {
        return stack.is(org.academy.internal.common.world.item.Items.NEEDLE.get());
    }

    public static float ironSwordBonus() {
        return (float) Items.IRON_SWORD.getDefaultInstance().getAttributeModifiers()
                .compute(Attributes.ATTACK_DAMAGE, 0.0, EquipmentSlot.MAINHAND);
    }

    public static float finalDamage(float damage) {
        var scaled = damage * 1.5f;
        return scaled > 0.0f && Float.isFinite(scaled) ? scaled : 0.0f;
    }

    public record Progress(float damage, long pinnedUntil) {
        public static final Progress EMPTY = new Progress(0, 0);
        public static final MapCodec<Progress> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.FLOAT.fieldOf("damage").forGetter(Progress::damage),
                Codec.LONG.fieldOf("pinned_until").forGetter(Progress::pinnedUntil)
        ).apply(i, Progress::new));

        Progress add(float loss, float maximum, long now) {
            if (!(loss > 0) || !Float.isFinite(loss) || !(maximum > 0) || !Float.isFinite(maximum)) return this;
            var threshold = maximum * 0.5f;
            var sum = damage + loss;
            return sum >= threshold
                    ? new Progress(sum % threshold, now + PIN_TICKS)
                    : new Progress(sum, pinnedUntil);
        }
    }

    public static void record(LivingEntity target, float healthDamage) {
        if (!(target.level() instanceof ServerLevel level) || !target.isAlive()) return;
        var previous = target.getData(AttachmentTypes.NEEDLE_PROGRESS);
        var next = previous.add(healthDamage, target.getMaxHealth(), level.getGameTime());
        target.setData(AttachmentTypes.NEEDLE_PROGRESS, next);
        if (next.pinnedUntil > previous.pinnedUntil) pin(target, PIN_TICKS);
    }

    private static void pin(LivingEntity target, long duration) {
        EntityMotionGuard.imprison(target, PIN_SOURCE, duration);
        target.stopUsingItem();
        target.swinging = false;
        if (target instanceof Mob mob) {
            mob.stopInPlace();
            mob.getNavigation().stop();
        }
    }

    public static boolean isPinned(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return false;
        var progress = target.getExistingDataOrNull(AttachmentTypes.NEEDLE_PROGRESS);
        return progress != null && progress.pinnedUntil > level.getGameTime();
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof LivingEntity living && isPinned(living)) {
            var until = living.getData(AttachmentTypes.NEEDLE_PROGRESS).pinnedUntil;
            pin(living, until - event.getLevel().getGameTime());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (isPinned(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUse(PlayerInteractEvent.RightClickItem event) {
        if (!isPinned(event.getEntity())) return;
        switch (event.getItemStack().getUseAnimation()) {
            case BOW, CROSSBOW, TRIDENT, SPEAR -> event.setCanceled(true);
        }
    }
}
