package org.academy.internal.common.ability.meltdowner.skills.lv3;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import net.minecraft.client.player.AbstractClientPlayer;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.*;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.ServerContext;
import org.academy.api.server.ability.meltdowner.MeltdownerProjectileEffects;
import org.academy.api.server.util.ServerPlayerUtil;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.meltdowner.beam.MeltdownerBeamDamage;
import org.academy.internal.common.ability.meltdowner.skills.lv1.SingleHighSpeedElectronBeam;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.attribute.PlayerAttributeRuntime;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.team.TeamRelations;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.*;

public final class LightShield extends Skill {
    static final int CP_INTERVAL_TICKS = 2;
    static final int ATTACK_INTERVAL_TICKS = 4;
    static final double ATTACK_RADIUS = 3.5;
    static final float BASE_DAMAGE = 3.0f;
    private static final ResourceLocation TRUE_RESISTANCE_MODIFIER_ID =
            AcademyCraft.academy("light_shield_true_resistance");
    private static final String LEGACY_ELECTRON_BARRIER = "academy:electron_barrier";
    private static final List<String> REMOVED_SKILLS = List.of(
            "academy:trace_ring",
            "academy:homing_blast"
    );

    public LightShield() {
        super(Builder
                .of(AbilityCategories.MELTDOWNER.get())
                .damage()
                .level(AbilityLevel.LEVEL3)
                .energyCost(30_000)
                .iterationTicks(5)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL3))
                .devCondition(new DevCondition.DependencyCondition(
                        "Single High-Speed Electron Beam",
                        "academy:single_high_speed_electron_beam"
                ))
        );
    }

    static float calculateDamage(float abilityPower, float playerMultiplier) {
        return MeltdownerBeamDamage.calculate(
                BASE_DAMAGE * Math.max(0.0f, abilityPower),
                0.0f,
                0.0f,
                playerMultiplier,
                false
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        Client.CONFIG.copyLegacyKeyBinding(Client.KEY_NAME_END, Client.OLD_KEY_NAME_STOP);
        InputSystem.addKeyBinding(Client.KEY_NAME_START, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_START,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_H, InputConstants.PRESS, 0)
        ), unused -> Client.start());
        InputSystem.addKeyBinding(Client.KEY_NAME_END, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_END,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_H, InputConstants.RELEASE, 0)
        ), unused -> Client.stop());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.MELTDOWNER.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.LIGHT_SHIELD.get(),
                        List.of(SingleHighSpeedElectronBeam.Client.SKILL_INFO),
                        R.textures.light_shield_icon,
                        55,
                        15
                )
        );
        public static final String KEY_NAME_START = SkillNames.LIGHT_SHIELD + "_start";
        public static final String KEY_NAME_END = SkillNames.LIGHT_SHIELD + "_end";
        private static final String OLD_KEY_NAME_STOP = SkillNames.LIGHT_SHIELD + "_stop";
        public static Config CONFIG = new Config();

        private static void start() {
            if (ClientUtil.hasScreen() || !AbilitySystemClient.canUseSkill(Skills.LIGHT_SHIELD.get())) return;
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            MisakaNetworkClient.send(StartPacket.INSTANCE);
        }

        private static void stop() {
            MisakaNetworkClient.send(StopPacket.INSTANCE);
        }

        public static final class ShieldPose {
            private ShieldPose() {
            }

            public static void firstPerson(PoseStack poses, LocalPlayer player, float partialTick) {
                var yaw = Mth.rotLerp(partialTick, player.yBobO, player.yBob);
                var pitch = Mth.lerp(partialTick, player.xBobO, player.xBob);
                poses.mulPose(Axis.YP.rotationDegrees(sway(player.getViewYRot(partialTick) - yaw)));
                poses.mulPose(Axis.XP.rotationDegrees(sway(player.getViewXRot(partialTick) - pitch)));
                poses.translate(0, 0, -1.5);
            }

            static float sway(float degrees) {
                return 3.0f * (float) Math.tanh(Mth.wrapDegrees(degrees) / 28.0);
            }

            public static void thirdPerson(PoseStack poses, AbstractClientPlayer player, float partialTick,
                                           float yaw, float pitch) {
                poses.translate(0, -0.25, 0);
                if (player.isFallFlying()) {
                    var view = player.getViewVector(partialTick);
                    var motion = player.getDeltaMovement();
                    var product = view.horizontalDistanceSqr() * motion.horizontalDistanceSqr();
                    if (product > 0) {
                        var cosine = (motion.x * view.x + motion.z * view.z) / Math.sqrt(product);
                        var direction = Math.signum(motion.x * view.z - motion.z * view.x);
                        poses.mulPose(Axis.YP.rotation((float) (direction * Math.acos(Math.clamp(cosine, -1, 1)))));
                    }
                    if (!player.isAutoSpinAttack()) {
                        var time = player.getFallFlyingTicks() + partialTick;
                        poses.mulPose(Axis.XP.rotationDegrees(Math.min(time * time / 100f, 1f) * (-90 - pitch)));
                    }
                } else {
                    var swim = player.getSwimAmount(partialTick);
                    if (swim > 0) poses.mulPose(Axis.XP.rotationDegrees(swim * (player.isInWater() ? -90 - pitch : -90)));
                }
                face(poses, yaw, pitch);
            }

            static void face(PoseStack poses, float yaw, float pitch) {
                poses.mulPose(Axis.YP.rotationDegrees(yaw));
                poses.mulPose(Axis.XP.rotationDegrees(pitch));
                poses.translate(0, 0, -1.4);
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
        private static final Map<Player, Context> CONTEXT_MAP = createContextMap();

        private Server() {
        }

        @SubscribePacket
        public static void handleStart(StartPacket packet, ServerReceiveContext received) {
            var player = received.player();
            Events.migrateLegacySkills(player);
            var skill = Skills.LIGHT_SHIELD.get();
            if (!skill.isEnabled(player) || CONTEXT_MAP.containsKey(player)) return;
            var context = new Context(player);
            CONTEXT_MAP.put(player, context);
            AbilitySystemServer.registerContext(context);
            ControlSovereignty.maintain(player, skill.getKey(), true);
            skill.reportTrigger(player);
            AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MELT_SHIELD_WALL, LightShield.class, true);
        }

        @SubscribePacket
        public static void handleStop(StopPacket packet, ServerReceiveContext received) {
            var context = CONTEXT_MAP.get(received.player());
            if (context != null) context.end();
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private static final Set<ServerPlayer> MIGRATED_PLAYERS =
                Collections.newSetFromMap(new WeakHashMap<>());

        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player && ServerPlayerUtil.isOnline(player)) {
                migrateLegacySkills(player);
            }
        }

        private static void migrateLegacySkills(ServerPlayer player) {
            if (MIGRATED_PLAYERS.contains(player)) return;
            var system = AbilitySystemServer.getSystem(player);
            var playerData = system.findPlayerData(player.getUUID()).orElse(null);
            if (playerData == null) return;
            var map = playerData.getMutableSkillDataMap();
            var changed = false;

            var legacyBarrier = map.remove(LEGACY_ELECTRON_BARRIER);
            if (legacyBarrier != null) {
                var skill = Skills.LIGHT_SHIELD.get();
                var target = map.get(skill.getKeyString());
                if (target == null) {
                    target = skill.createData();
                    map.put(skill.getKeyString(), target);
                }
                mergeProgress(target, legacyBarrier);
                target.setEnabled(target.isEnabled() || legacyBarrier.isEnabled());
                system.releaseMaintenanceOccupation(player.getUUID(), LEGACY_ELECTRON_BARRIER);
                changed = true;
            }

            for (var removedKey : REMOVED_SKILLS) {
                if (map.remove(removedKey) != null) changed = true;
                system.releaseMaintenanceOccupation(player.getUUID(), removedKey);
            }
            if (changed) {
                playerData.markDirty();
                system.getSyncManager().schedulePlayerSync(player.getUUID(), SyncTypes.SKILL_DATA);
            }
            MIGRATED_PLAYERS.add(player);
        }

        private static void mergeProgress(SkillData target, SkillData legacy) {
            target.setProficiency(Math.max(target.getProficiency(), legacy.getProficiency()));
        }
    }

    public static final class Context extends ServerContext {
        private final ServerLevel initialLevel;
        private int ticks;
        private int refundedThisSecond;
        private boolean ended;

        private Context(ServerPlayer player) {
            super(player);
            initialLevel = player.serverLevel();
            player.setData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get(), true);
            player.syncData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get());
            PlayerAttributeRuntime.syncTrueResistanceModifier(
                    player,
                    TRUE_RESISTANCE_MODIFIER_ID,
                    2.0,
                    true
            );
            initialLevel.playSound(
                    null,
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    SoundEvents.LIGHT_SHIELD_STARTUP.get(),
                    SoundSource.PLAYERS,
                    1.0f,
                    1.0f
            );
        }

        @SubscribeEvent
        public void onTick(ServerTickEvent.Pre ignored) {
            var skill = Skills.LIGHT_SHIELD.get();
            if (level() != initialLevel
                    || !skill.isEnabled(player)
                    || !player.isAlive()
                    || player.hasDisconnected()) {
                end();
                return;
            }

            ticks++;
            if (ticks % 20 == 1) refundedThisSecond = 0;
            skill.reportActivity(player, true);
            SkillSounds.LIGHT_SHIELD_SUSTAIN.loop(player);
            var system = AbilitySystemServer.getSystem(player);
            if (ticks % CP_INTERVAL_TICKS == 0
                    && !system.tryTimedOccupation(player.getUUID(), 4.0f, skill)) {
                end();
                return;
            }
            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 10, 1, false, false, true));
            destroyIncomingProjectiles();
            var abilityPower = system.getPlayerAbilityPowerMultiplier(player.getUUID());
            var playerMultiplier = system.getPlayerDamageMultiplier(player.getUUID());
            if (ticks % ATTACK_INTERVAL_TICKS == 0) {
                applyRadialPulse(skill, abilityPower, playerMultiplier);
            }
        }

        private void destroyIncomingProjectiles() {
            var skill = Skills.LIGHT_SHIELD.get();
            if (!skill.hasProficiencyMilestone(player, 3)) return;
            var origin = player.getEyePosition();
            var forward = player.getLookAngle().normalize();
            var right = forward.cross(new Vec3(0.0, 1.0, 0.0));
            if (right.lengthSqr() <= 1.0e-8) right = new Vec3(1.0, 0.0, 0.0);
            else right = right.normalize();
            for (var projectile : initialLevel.getEntitiesOfClass(
                    Projectile.class,
                    player.getBoundingBox().inflate(4.0),
                    projectile -> MeltdownerProjectileEffects.canDissolve(player, projectile)
            )) {
                var delta = projectile.position().subtract(origin);
                var forwardDistance = delta.dot(forward);
                var sideDistance = Math.abs(delta.dot(right));
                if (forwardDistance >= 0.0 && forwardDistance <= 3.0
                        && sideDistance <= 1.0 && Math.abs(delta.y) <= 1.5
                        && MeltdownerProjectileEffects.dissolve(player, projectile, false)) {
                    SkillSounds.LIGHT_SHIELD_DEFLECT.pulse(player, projectile.position(), 3);
                    if (refundedThisSecond < 10) {
                        var refund = Math.min(2, 10 - refundedThisSecond);
                        var system = AbilitySystemServer.getSystem(player);
                        system.setPlayerAvailableCP(player.getUUID(),
                                system.getPlayerAvailableCP(player.getUUID()) + refund);
                        refundedThisSecond += refund;
                    }
                }
            }
        }

        private void applyRadialPulse(LightShield skill, float abilityPower, float playerMultiplier) {
            var damage = calculateDamage(abilityPower, playerMultiplier);
            var source = SkillDamageSource.of(player, skill);
            var pulseRadius = skill.scaledRange(player,
                    skill.hasProficiencyMilestone(player, 2) ? 4.5f : ATTACK_RADIUS);
            var targets = initialLevel.getEntitiesOfClass(
                    Mob.class,
                    player.getBoundingBox().inflate(pulseRadius),
                    mob -> mob.isAlive()
                            && mob.getType().getCategory() == MobCategory.MONSTER
                            && !TeamRelations.areAllied(player, mob)
            );
            for (var target : targets) {
                var delta = target.position().subtract(player.position());
                var direction = new Vec3(delta.x, 0.0, delta.z);
                if (direction.lengthSqr() <= 1.0e-8) {
                    var look = player.getLookAngle().scale(-1.0);
                    direction = new Vec3(look.x, 0.0, look.z);
                }
                if (direction.lengthSqr() > 1.0e-8) {
                    direction = direction.normalize().scale(
                            skill.hasProficiencyMilestone(player, 2) ? 0.78 : 0.65);
                    target.push(direction.x, 0.25, direction.z);
                }
                SkillSounds.LIGHT_SHIELD_REPEL.pulse(player, target.position(), 4);
                target.hurt(source, damage);
            }
        }

        private void end() {
            if (ended) return;
            unregister();
        }

        @Override
        protected void onUnregistered() {
            ended = true;
            ControlSovereignty.maintain(player, Skills.LIGHT_SHIELD.get().getKey(), false);
            AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MELT_SHIELD_WALL, LightShield.class, false);
            SkillSounds.LIGHT_SHIELD_SUSTAIN.stop(player);
            SkillSounds.LIGHT_SHIELD_CLOSE.play(player);
            player.setData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get(), false);
            player.syncData(AttachmentTypes.LIGHT_SHIELD_ACTIVE.get());
            PlayerAttributeRuntime.syncTrueResistanceModifier(
                    player,
                    TRUE_RESISTANCE_MODIFIER_ID,
                    2.0,
                    false
            );
            Server.CONTEXT_MAP.remove(player, this);
        }
    }

    public static final class StartPacket implements Serverbound {
        public static final StartPacket INSTANCE = new StartPacket();
        public static final StreamCodec<ByteBuf, StartPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StartPacket() {
        }
    }

    public static final class StopPacket implements Serverbound {
        public static final StopPacket INSTANCE = new StopPacket();
        public static final StreamCodec<ByteBuf, StopPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StopPacket() {
        }
    }
}
