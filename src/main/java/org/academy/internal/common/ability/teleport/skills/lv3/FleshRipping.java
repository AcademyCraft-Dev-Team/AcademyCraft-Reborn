package org.academy.internal.common.ability.teleport.skills.lv3;

import org.academy.api.client.resources.sounds.SkillSoundClient;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;

import org.academy.api.common.damage.DamageComposition;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.ability.ClientContext;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.renderer.TargetSelectionRenderer;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.ability.teleport.effect.TeleportDamage;
import org.academy.internal.common.ability.teleport.targeting.TeleportTargeting;
import org.academy.internal.common.ability.teleport.skills.lv1.SpaceFoldingTheorem;
import org.academy.internal.common.ability.teleport.skills.lv2.PiercingTeleportation;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;

public final class FleshRipping extends Skill {
    private static final double MAX_RANGE = 64.0;
    private static final int PROFICIENT_LOCK_GRACE_TICKS = 10;
    private static final float BASE_DAMAGE = 12.0f;
    private static final Identifier FLESH_RIPPING_ARMOR_ID = AcademyCraft.academy("flesh_ripping_armor");

    public FleshRipping() {
        super(Builder
                .of(AbilityCategories.TELEPORT.get())
                .damage()
                .level(AbilityLevel.LEVEL3)
                .energyCost(30_000)
                .cpCost(20)
                .iterationTicks(10)
                .maxStacks(10)
                .dependsOn(Skills.PIERCING_TELEPORTATION)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL3))
                .devCondition(new DevCondition.DependencyCondition("Cut Through", "academy:piercing_teleportation"))
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_START, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_START,
                InputSystem.combo(InputSystem.InputType.MOUSE, InputConstants.MOUSE_BUTTON_RIGHT,
                        InputConstants.PRESS, InputConstants.MOD_ALT)
        ), ctx -> Client.start());
        InputSystem.addKeyBinding(Client.KEY_NAME_END, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_END,
                InputSystem.combo(InputSystem.InputType.MOUSE, InputConstants.MOUSE_BUTTON_RIGHT,
                        InputConstants.RELEASE, InputConstants.MOD_ALT)
        ), ctx -> Client.end());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.TELEPORT.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.FLESH_RIPPING.get(),
                        List.of(PiercingTeleportation.Client.SKILL_INFO),
                        R.textures.flesh_ripping_icon,
                        130,
                        12
                )
        );
        public static final String KEY_NAME_START = SkillNames.FLESH_RIPPING + "_start";
        public static final String KEY_NAME_END = SkillNames.FLESH_RIPPING + "_end";
        public static Config CONFIG = new Config();
        private static @Nullable RippingContext currentContext;

        private static void start() {
            if (ClientUtil.hasScreen() || currentContext != null
                    || !AbilitySystemClient.canUseSkill(Skills.FLESH_RIPPING.get())) return;
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            currentContext = new RippingContext(player);
            AbilitySystemClient.registerContext(currentContext);
            SkillSoundClient.playLocal(SkillSounds.FLESH_RIPPING_AIM);
        }

        private static void end() {
            var context = currentContext;
            if (context == null) return;
            var targetId = context.targetEntityId;
            context.cleanup();
            if (!ClientUtil.hasScreen() && targetId >= 0) {
                MisakaNetworkClient.send(new CastPacket(targetId));
            }
            else SkillSoundClient.playLocal(SkillSounds.FLESH_RIPPING_CANCEL);
        }

        public static final class RippingContext extends ClientContext {
            private final LocalPlayer player;
            private int targetEntityId = -1;
            private int lastTargetSeenTick = -PROFICIENT_LOCK_GRACE_TICKS - 1;

            private RippingContext(LocalPlayer player) {
                this.player = player;
            }

            @SubscribeEvent
            public void onLevelRender(LevelRenderEvent event) {
                if (currentContext != this || player.isRemoved()
                        || !AbilitySystemClient.canUseSkill(Skills.FLESH_RIPPING.get())) {
                    SkillSoundClient.playLocal(SkillSounds.FLESH_RIPPING_CANCEL);
                    cleanup();
                    return;
                }
                var living = findTarget(player);
                if (living != null) {
                    targetEntityId = living.getId();
                    lastTargetSeenTick = player.tickCount;
                } else if (AbilitySystemClient.getSkillProficiencyMilestone(Skills.FLESH_RIPPING.get()) >= 2
                        && player.tickCount - lastTargetSeenTick <= PROFICIENT_LOCK_GRACE_TICKS
                        && player.level().getEntity(targetEntityId) instanceof LivingEntity retained
                        && retained.isAlive()
                        && player.distanceToSqr(retained) <= MAX_RANGE * MAX_RANGE) {
                    living = retained;
                }
                if (living != null) {
                    TargetSelectionRenderer.renderEntity(event, this, living,
                            TargetSelectionRenderer.Palette.TELEPORT, TargetSelectionRenderer.State.LOCKED);
                } else {
                    targetEntityId = -1;
                    var frame = event.getPartialTick();
                    var phase = TemporalEntityPresentation.samplePhase(player, frame);
                    var point = TemporalEntityPresentation.sampleEyePosition(player, frame, phase)
                            .add(player.getViewVector(phase).scale(MAX_RANGE));
                    TargetSelectionRenderer.renderDestination(event, this, point, TargetSelectionRenderer.Palette.TELEPORT);
                }
            }

            private static @Nullable LivingEntity findTarget(LocalPlayer player) {
                return TeleportTargeting.findFirstLivingEntity(player, MAX_RANGE);
            }

            private void cleanup() {
                AbilitySystemClient.unregisterContext(this);
                if (currentContext == this) currentContext = null;
            }
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public Config getDefault() {
                    return new Config();
                }

                @Override
                public Class<Config> getTypeClass() {
                    return Config.class;
                }
            }
        }
    }

    public static final class Server {
        @SubscribePacket
        public static void handle(CastPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.FLESH_RIPPING.get();
            boolean coordinated = CoordinatedEmpowermentQuery.isCoordinated(player);
            var range = coordinated ? 128.0 : skill.scaledRange(player, MAX_RANGE);
            if (!(player.level().getEntity(packet.getTargetEntityId()) instanceof LivingEntity target)
                    || target == player || !target.isAlive()
                    || CtaFriendlyFireWhitelist.shouldProtect(player, target)
                    || player.distanceToSqr(target) > range * range) return;

            skill.executeActive(player, (ctx, actualCost) -> {
                if (!target.isAlive() || target.level() != player.level()
                        || player.distanceToSqr(target) > range * range) return;
                List<LivingEntity> victims = coordinated
                        ? player.level().getEntitiesOfClass(LivingEntity.class,
                        target.getBoundingBox().inflate(5.0),
                        e -> e != player && e.isAlive() && !e.isRemoved()
                                && e.getBoundingBox().getCenter().distanceToSqr(target.getBoundingBox().getCenter()) <= 25.0
                                && !CtaFriendlyFireWhitelist.shouldProtect(player, e)
                                && !CoordinatedEmpowermentQuery.isCoordinatedAlly(player, e))
                        : List.of(target);
                if (victims.isEmpty()) victims = List.of(target);
                player.level().playSound(null, target.blockPosition(), SoundEvents.FLESH_RIPPING.get(),
                        SoundSource.PLAYERS, 1.0f, 1.0f);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_DART_FLICK, 9);
                boolean refunded = false;
                for (var victim : victims) {
                    var damage = TeleportDamage.fleshRipping(
                            BASE_DAMAGE,
                            victim.getMaxHealth(),
                            ctx.system().getPlayerDamageMultiplier(player.getUUID()),
                            SpaceFoldingTheorem.damageMultiplier(player)
                    );
                    var wasAlive = victim.isAlive();
                    DamageComposition.hurt(
                            victim, player.level(), SkillDamageSource.of(player, skill),
                            damage, victim.getMaxHealth() * 0.05f
                    );
                    if (wasAlive && !victim.isAlive() && !refunded) {
                        SkillSounds.FLESH_RIPPING_SEVER.play(victim);
                        SpaceFoldingTheorem.refundKillCost(player, actualCost);
                        refunded = true;
                    } else if (victim.isAlive() && ctx.milestone() >= 3) {
                        applyArmorRend(player, victim);
                    }
                }
            });
        }

        private static void applyArmorRend(ServerPlayer owner, LivingEntity target) {
            var armor = target.getAttribute(Attributes.ARMOR);
            if (armor == null) return;
            if (armor.getModifier(FLESH_RIPPING_ARMOR_ID) != null) {
                armor.removeModifier(FLESH_RIPPING_ARMOR_ID);
            }
            var reduction = target instanceof Player ? -0.10 : -0.20;
            armor.addTransientModifier(new AttributeModifier(
                    FLESH_RIPPING_ARMOR_ID,
                    reduction,
                    AttributeModifier.Operation.ADD_MULTIPLIED_BASE
            ));
            TimedSkillEffectRuntime.put(owner, target.getUUID(), Skills.FLESH_RIPPING.get(),
                    "armor_rend", 100, (float) -reduction);
            TimedSkillEffectRuntime.schedule(owner, 100, () -> {
                if (TimedSkillEffectRuntime.get(owner.getUUID(), target.getUUID(),
                        Skills.FLESH_RIPPING.get(), "armor_rend", owner.level().getGameTime()).isEmpty()) {
                    var current = target.getAttribute(Attributes.ARMOR);
                    if (current != null) current.removeModifier(FLESH_RIPPING_ARMOR_ID);
                }
            });
        }

        public static float adjustHealing(@Nullable LivingEntity target, float amount) {
            if (target == null || !Float.isFinite(amount) || amount <= 0.0f) return amount;
            var armorReduction = TimedSkillEffectRuntime.maxValueForTarget(
                    target.getUUID(), Skills.FLESH_RIPPING.get(), "armor_rend",
                    target.level().getGameTime());
            if (armorReduction <= 0.0f) return amount;
            // The milestone pairs 10%/20% armour reduction with 12.5%/25% healing reduction.
            return amount * Math.max(0.0f, 1.0f - armorReduction * 1.25f);
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class CastPacket extends Packet<ServerGamePacketListenerImpl, CastPacket> {
        public static final StreamCodec<ByteBuf, CastPacket> CODEC = ByteBufCodecs.VAR_INT
                .map(CastPacket::new, CastPacket::getTargetEntityId);
        private final int targetEntityId;

        public CastPacket(int targetEntityId) {
            this.targetEntityId = targetEntityId;
        }

        public int getTargetEntityId() {
            return targetEntityId;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, CastPacket> getPacketType() {
            return PacketTypes.FLESH_RIPPING_CAST.get();
        }
    }
}
