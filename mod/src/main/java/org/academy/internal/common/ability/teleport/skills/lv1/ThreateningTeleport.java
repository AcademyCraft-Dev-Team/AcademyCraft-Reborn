package org.academy.internal.common.ability.teleport.skills.lv1;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.ability.ClientContext;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.render.vfx.TargetSelectionRenderer;
import org.academy.internal.client.time.TemporalEntityPresentation;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.effect.NeedleDamage;
import org.academy.internal.common.ability.teleport.effect.TeleportDamage;
import org.academy.internal.common.ability.teleport.effect.TeleportedItems;
import org.academy.internal.common.ability.teleport.targeting.TeleportTargeting;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;

public final class ThreateningTeleport extends Skill {
    static final double MAX_RANGE = 64.0;
    static final double UNTARGETED_RANGE = 16.0;
    static final float BASE_DAMAGE = 4.0f;

    public ThreateningTeleport() {
        super(Builder
                .of(AbilityCategories.TELEPORT.get())
                .damage()
                .level(AbilityLevel.LEVEL1)
                .energyCost(5_000)
                .cpCost(10)
                .iterationTicks(5)
                .maxStacks(10)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL1))
        );
    }

    static @Nullable Vec3 untargetedDestination(LivingEntity source, Vec3 eyePosition, Vec3 viewDirection) {
        var level = source.level();
        var end = untargetedDestination(eyePosition, viewDirection);
        var hit = level.clip(new ClipContext(eyePosition, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source));
        var direction = viewDirection.normalize();
        var distance = hit.getType() == HitResult.Type.MISS ? UNTARGETED_RANGE : hit.getLocation().distanceTo(eyePosition);
        var dimensions = EntityTypes.ITEM.getDimensions();
        for (; distance > 0; distance -= dimensions.width()) {
            var point = eyePosition.add(direction.scale(distance));
            var block = BlockPos.containing(point);
            if (level.isInWorldBounds(block) && level.getWorldBorder().isWithinBounds(block)
                    && level.noCollision(dimensions.makeBoundingBox(point))) return point;
        }
        return null;
    }

    static boolean shouldDropTeleportedItem(boolean hitApplied, boolean targetKilled) {
        return !hitApplied || targetKilled;
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_START, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_START,
                InputSystem.combo(InputSystem.InputType.MOUSE, InputConstants.MOUSE_BUTTON_LEFT,
                        InputConstants.PRESS, InputConstants.MOD_ALT)
        ), ctx -> Client.start());
        InputSystem.addKeyBinding(Client.KEY_NAME_END, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_END,
                InputSystem.combo(InputSystem.InputType.MOUSE, InputConstants.MOUSE_BUTTON_LEFT,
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
                        Skills.THREATENING_TELEPORT.get(),
                        List.of(),
                        R.textures.threatening_teleport_icon,
                        30,
                        50
                )
        );
        public static final String KEY_NAME_START = SkillNames.THREATENING_TELEPORT + "_start";
        public static final String KEY_NAME_END = SkillNames.THREATENING_TELEPORT + "_end";
        public static Config CONFIG = new Config();
        private static @Nullable TargetContext currentContext;

        private static void start() {
            if (ClientUtil.hasScreen() || !AbilitySystemClient.canUseSkill(Skills.THREATENING_TELEPORT.get())) {
                return;
            }
            var minecraft = Minecraft.getInstance();
            var player = minecraft.player;
            if (player == null || player.getMainHandItem().isEmpty() || currentContext != null) return;
            currentContext = new TargetContext(player);
            AbilitySystemClient.registerContext(currentContext);
        }

        private static void end() {
            var context = currentContext;
            if (context == null) return;
            var targetId = context.targetEntityId;
            context.cleanup();
            if (!ClientUtil.hasScreen()) {
                MisakaNetworkClient.send(new CastPacket(targetId));
            }
        }

        private static final class TargetContext extends ClientContext {
            private final LocalPlayer player;
            private int targetEntityId;

            private TargetContext(LocalPlayer player) {
                this.player = player;
                updateTarget();
            }

            @SubscribeEvent
            public void onLevelRender(LevelRenderEvent event) {
                if (currentContext != this || player.isRemoved()
                        || !AbilitySystemClient.canUseSkill(Skills.THREATENING_TELEPORT.get())
                        || player.getMainHandItem().isEmpty()) {
                    cleanup();
                    return;
                }
                var target = updateTarget();
                if (target != null) {
                    TargetSelectionRenderer.renderEntity(event, this, target,
                            TargetSelectionRenderer.Palette.TELEPORT, TargetSelectionRenderer.State.LOCKED);
                } else {
                    var frame = event.getPartialTick();
                    var phase = TemporalEntityPresentation.samplePhase(player, frame);
                    var point = ThreateningTeleport.untargetedDestination(
                            player,
                            TemporalEntityPresentation.sampleEyePosition(player, frame, phase),
                            player.getViewVector(phase)
                    );
                    if (point == null) return;
                    TargetSelectionRenderer.renderDestination(event, this, point, TargetSelectionRenderer.Palette.TELEPORT);
                }
            }

            private @Nullable LivingEntity updateTarget() {
                var target = TeleportTargeting.findFirstLivingEntity(player, MAX_RANGE);
                targetEntityId = target == null ? -1 : target.getId();
                return target;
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
            var skill = Skills.THREATENING_TELEPORT.get();
            if (player.getMainHandItem().isEmpty()) return;
            boolean coordinated = CoordinatedEmpowermentQuery.isCoordinated(player);
            var targetRange = coordinated ? 128.0 : skill.scaledRange(player, MAX_RANGE);
            var lockedTarget = TeleportTargeting.findFirstLivingEntity(player, targetRange);
            var untargetedDestination = lockedTarget == null
                    ? ThreateningTeleport.untargetedDestination(player, player.getEyePosition(), player.getLookAngle())
                    : null;
            if (lockedTarget == null && untargetedDestination == null) return;

            skill.executeActive(player, (ctx, actualCost) -> {
                if (lockedTarget != null && (!lockedTarget.isAlive()
                        || lockedTarget.level() != player.level()
                        || player.distanceToSqr(lockedTarget) > targetRange * targetRange)) {
                    return;
                }
                var mainHand = player.getMainHandItem();
                if (mainHand.isEmpty()) {
                    return;
                }

                var teleported = mainHand.split(1);
                var recall = ctx.milestone() >= 3;
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.TELEPORT_DART_FLICK, 9);

                if (lockedTarget == null) {
                    TeleportedItems.drop(player.level(), player, untargetedDestination, teleported, recall);
                    player.level().playSound(
                            null,
                            BlockPos.containing(untargetedDestination),
                            SoundEvents.THREATENING_TELEPORT.get(),
                            SoundSource.PLAYERS,
                            1.0f,
                            1.0f
                    );
                    return;
                }

                var attackDamage = player.getAttribute(Attributes.ATTACK_DAMAGE);
                var weaponBonus = attackDamage == null
                        ? 0.0f
                        : (float) Math.max(0.0, attackDamage.getValue() - attackDamage.getBaseValue());
                var needle = NeedleDamage.isNeedle(teleported);
                if (needle) weaponBonus += NeedleDamage.ironSwordBonus();
                var system = AbilitySystemServer.getSystem(player);
                var damage = TeleportDamage.threatening(
                        BASE_DAMAGE,
                        weaponBonus,
                        system.getPlayerAbilityPowerMultiplier(player.getUUID()),
                        system.getPlayerDamageMultiplier(player.getUUID()),
                        SpaceFoldingTheorem.damageMultiplier(player)
                );

                player.level().playSound(null, lockedTarget.blockPosition(), SoundEvents.THREATENING_TELEPORT.get(),
                        SoundSource.PLAYERS, 1.0f, 1.0f);
                var source = SkillDamageSource.of(player, skill);
                var effectiveSource = needle ? new NeedleDamage(source) : source;
                hit(player, lockedTarget, teleported, recall, effectiveSource, damage);
                if (coordinated) {
                    var center = lockedTarget.getBoundingBox().getCenter();
                    for (var nearby : player.level().getEntitiesOfClass(LivingEntity.class,
                            lockedTarget.getBoundingBox().inflate(5.0),
                            e -> e != player && e != lockedTarget && e.isAlive() && !e.isRemoved()
                                    && e.getBoundingBox().getCenter().distanceToSqr(center) <= 25.0
                                    && !CoordinatedEmpowermentQuery.isCoordinatedAlly(player, e)
                                    && !PvpSetting.shouldPrevent(player, e)
                                    && !FriendlyFireSetting.shouldPrevent(player, e))) {
                        nearby.hurtServer(player.level(), effectiveSource, damage);
                    }
                }
                if (!lockedTarget.isAlive()) {
                    SpaceFoldingTheorem.refundKillCost(player, actualCost);
                }
            });
        }

        static void hit(ServerPlayer player, LivingEntity target, ItemStack paid, boolean recall,
                        SkillDamageSource source, float damage) {
            var reject = TeleportedItems.embed(target, player, paid, recall);
            var applied = false;
            try {
                applied = target.hurtServer(player.level(), source, damage);
            } finally {
                var killed = !target.isAlive();
                if (shouldDropTeleportedItem(applied, killed)) {
                    if (killed) TeleportedItems.release(target);
                    else reject.run();
                }
            }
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
            return PacketTypes.THREATENING_TELEPORT_CAST.get();
        }
    }

    static Vec3 untargetedDestination(Vec3 eyePosition, Vec3 viewDirection) {
        var direction = viewDirection.normalize();
        if (direction.lengthSqr() < 1.0e-6) return eyePosition;
        return eyePosition.add(direction.scale(UNTARGETED_RANGE));
    }
}
