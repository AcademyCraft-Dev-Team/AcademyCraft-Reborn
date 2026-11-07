package org.academy.internal.common.ability.accelerator.skills.lv5;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.hud.ability.ToggleStatusHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.structure.StructureQueries;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.AbilityActorContext;
import org.academy.api.server.ability.AbilityCastRequest;
import org.academy.api.server.ability.AbilityExecutionHandle;
import org.academy.api.server.ability.AbilitySkillExecutor;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.entity.EntityExecutionHandle;
import org.academy.api.server.entity.EntityExecutionService;
import org.academy.api.server.entity.VitalSuppressionLease;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.world.damagesource.CtaFriendlyFireWhitelist;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.damagesource.ReflectedSkillDamageSource;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static org.lwjgl.glfw.GLFW.*;

public final class CrossingTheAbyss extends Skill {
    private static final float RESERVED_CP = 100.0f;
    public static final int SEPARATION_CP = 80;
    public static final int SEPARATION_DELAY_TICKS = 20;
    public static final int SEPARATION_COOLDOWN_TICKS = 240;
    public static final double SEPARATION_RANGE = 32.0;

    public CrossingTheAbyss() {
        super(Builder.of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .passive()
                .initiallyDisabled()
                .allowHiddenDependencies()
                .maintenanceCost(RESERVED_CP)
                .cpCost(SEPARATION_CP)
                .iterationTicks(20)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.WHITE_WING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("White Wing", "academy:white_wing")));
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_L, GLFW_RELEASE, GLFW_MOD_ALT)
        ), _ -> Client.toggle());
        InputSystem.addKeyBinding(Client.KEY_NAME_SEPARATE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_SEPARATE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, GLFW_KEY_L, GLFW_RELEASE,
                        GLFW_MOD_ALT | GLFW_MOD_CONTROL)
        ), _ -> Client.separate());
        ToggleStatusHud.Companion.registerStateProvider(Skills.CROSSING_THE_ABYSS.get(), () -> {
            var player = Minecraft.getInstance().player;
            return player != null && player.getData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get());
        });
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
        EntityAbilityService.register(new AbilitySkillExecutor() {
            @Override public Skill skill() { return CrossingTheAbyss.this; }
            @Override public int minimumLevel() { return 5; }
            @Override public int cooldownTicks() { return SEPARATION_COOLDOWN_TICKS; }
            @Override public double range() { return SEPARATION_RANGE; }
            @Override
            public AbilityExecutionHandle start(AbilityActorContext actor, AbilityCastRequest request,
                                                Predicate<LivingEntity> permittedTarget) {
                var target = request.target();
                if (target == null || !permittedTarget.test(target)) return null;
                return EntityExecutionService.authorize(actor.subject(), target,
                        SkillDamageSource.of(actor.subject(), skill(), DamageTypes.CTA),
                        skill().getKey(), SEPARATION_DELAY_TICKS,
                        () -> permittedTarget.test(target) && EntityAbilityService.canAct(actor.subject())
                                && actor.subject().distanceToSqr(target) <= Math.pow(SEPARATION_RANGE
                                * org.academy.api.server.ability.SkillTuning.rangeMultiplier(actor.subject().level(), skill()), 2)
                                && StructureQueries.clearSightline((ServerLevel) actor.subject().level(),
                                actor.subject().getEyePosition(), target.getBoundingBox().getCenter()));
            }
        });
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(Skills.CROSSING_THE_ABYSS.get(),
                        List.of(WhiteWing.Client.SKILL_INFO), R.textures.crossing_the_abyss_icon, 180, 50));
        public static final String KEY_NAME_TOGGLE = SkillNames.CROSSING_THE_ABYSS + "_toggle";
        public static final String KEY_NAME_SEPARATE = SkillNames.CROSSING_THE_ABYSS + "_separate";
        public static Config CONFIG = new Config();

        private Client() {}

        private static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.CROSSING_THE_ABYSS.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
        }

        private static void separate() {
            var player = Minecraft.getInstance().player;
            if (player != null && player.getData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get())) {
                MisakaNetworkClient.send(SeparatePacket.INSTANCE);
            }
        }

        public static class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();
                private Action() {}
                @Override public Config getDefault() { return new Config(); }
                @Override public Class<Config> getTypeClass() { return Config.class; }
            }
        }
    }

    public static final class Server {
        private static final int MAX_SUPPRESSIONS = 4096;
        private static final Map<SuppressionKey, Suppression> SUPPRESSIONS = new HashMap<>();

        private Server() {}

        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.CROSSING_THE_ABYSS.get();
            skill.toggle(player);
            sync(player, skill.isEnabled(player));
            if (!skill.isEnabled(player)) clearForAttacker(player);
        }

        @SubscribePacket
        public static void handleSeparate(SeparatePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var target = pickTarget(player);
            if (target != null) trySeparate(player, target, 1.0f);
        }

        public static boolean isActive(ServerPlayer player) {
            return player != null && player.isAlive() && !player.hasDisconnected()
                    && Skills.CROSSING_THE_ABYSS.get().isEnabled(player)
                    && player.getData(AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get());
        }

        /** Player and precision-operation entry point. The common execution service owns no CP. */
        public static EntityExecutionHandle trySeparate(ServerPlayer player, LivingEntity target, float costMultiplier) {
            var skill = Skills.CROSSING_THE_ABYSS.get();
            if (!Float.isFinite(costMultiplier) || costMultiplier <= 0 || !canSeparate(player, target)) return null;
            if (TimedSkillEffectRuntime.get(player.getUUID(), player.getUUID(), skill,
                    "separation_cooldown", player.level().getGameTime()).isPresent()) return null;
            var accepted = new EntityExecutionHandle[1];
            skill.executeActive(player, context -> SEPARATION_CP * costMultiplier, (context, actualCost) -> {
                if (!canSeparate(player, target)) return;
                var source = SkillDamageSource.of(player, skill, DamageTypes.CTA);
                accepted[0] = EntityExecutionService.authorize(
                        player, target, source, skill.getKey(), SEPARATION_DELAY_TICKS,
                        () -> permittedSeparation(player, target));
                if (accepted[0] != null) {
                    TimedSkillEffectRuntime.put(player, player.getUUID(), skill,
                            "separation_cooldown", SEPARATION_COOLDOWN_TICKS, 1);
                }
            });
            return accepted[0];
        }

        public static boolean canSeparate(ServerPlayer player, LivingEntity target) {
            return permittedSeparation(player, target)
                    && !EntityExecutionService.isPreparing(target) && !EntityExecutionService.isTerminal(target);
        }

        private static boolean permittedSeparation(ServerPlayer player, LivingEntity target) {
            if (!isActive(player) || player.isSpectator() || target == null || target == player
                    || target.level() != player.level() || target.isRemoved() || !target.isAlive()
                    || target.isSpectator() || CtaFriendlyFireWhitelist.shouldProtect(player, target)
                    || PvpSetting.shouldPrevent(player, target)) return false;
            var range = Skills.CROSSING_THE_ABYSS.get().scaledRange(player, SEPARATION_RANGE);
            return player.distanceToSqr(target) <= range * range
                    && StructureQueries.clearSightline(player.level(), player.getEyePosition(),
                    target.getBoundingBox().getCenter());
        }

        private static LivingEntity pickTarget(ServerPlayer player) {
            if (!isActive(player)) return null;
            var range = Skills.CROSSING_THE_ABYSS.get().scaledRange(player, SEPARATION_RANGE);
            var origin = player.getEyePosition();
            var direction = player.getLookAngle();
            var end = WorldBlockTargets.clip(player, origin, origin.add(direction.scale(range)),
                    ClipContext.Block.COLLIDER).position();
            var hit = ProjectileUtil.getEntityHitResult(player.level(), player, origin, end,
                    player.getBoundingBox().expandTowards(direction.scale(range)).inflate(1),
                    entity -> entity instanceof LivingEntity living && living != player && living.isAlive(), 0.3f);
            return hit != null && hit.getEntity() instanceof LivingEntity living ? living : null;
        }

        public static void forceDeactivate(ServerPlayer player) {
            if (player == null) return;
            var skill = Skills.CROSSING_THE_ABYSS.get();
            var data = skill.getRuntimeData(player).orElse(null);
            if (data != null && data.isEnabled()) {
                var system = AbilitySystemServer.getSystem(player);
                system.toggleSkill(player.getUUID(), skill.getKeyString());
                system.releaseMaintenanceOccupation(player.getUUID(), skill.getKeyString());
            }
            sync(player, false);
            clearForAttacker(player);
        }

        private static void tick(ServerPlayer player) {
            var skill = Skills.CROSSING_THE_ABYSS.get();
            var active = skill.isEnabled(player) && player.isAlive() && !player.hasDisconnected();
            if (active) {
                active = AbilitySystemServer.getSystem(player).ensurePermanentOccupation(
                        player.getUUID(), skill.getMaintenanceCost(player), skill);
                if (!active) forceDeactivate(player);
            } else if (skill.getRuntimeData(player).map(data -> data.isEnabled()).orElse(false)) {
                forceDeactivate(player);
            }
            sync(player, active);
        }

        private static void sync(ServerPlayer player, boolean active) {
            var attachment = AttachmentTypes.CROSSING_THE_ABYSS_ACTIVE.get();
            if (player.getData(attachment) != active) {
                player.setData(attachment, active);
                player.syncData(attachment);
            }
        }

        private static void commitDamage(LivingDamageEvent.Post event) {
            var target = event.getEntity();
            if (!(target.level() instanceof ServerLevel) || !(event.getHealthDamage() > 0)
                    || ReflectedSkillDamageSource.isReflected(event.getSource())) return;
            var attacker = resolvePlayer(event.getSource());
            if (!isActive(attacker) || target == attacker || !target.isAlive()
                    || CtaFriendlyFireWhitelist.shouldProtect(attacker, target)) return;
            var skill = Skills.CROSSING_THE_ABYSS.get();
            var duration = skill.hasProficiencyMilestone(attacker, 2) ? 200 : 160;
            var key = new SuppressionKey(attacker.getUUID(), target.getUUID());
            var existing = SUPPRESSIONS.get(key);
            if (existing != null && existing.target == target && existing.lease.refresh(duration)) return;
            {
                if (existing != null) {
                    existing.lease.close();
                    SUPPRESSIONS.remove(key);
                }
                if (SUPPRESSIONS.size() >= MAX_SUPPRESSIONS) return;
                var lease = VitalSuppressionService.acquire(target,
                        Identifier.fromNamespaceAndPath("academy", "crossing_the_abyss/" + attacker.getUUID()), duration);
                SUPPRESSIONS.put(key, new Suppression(attacker, target, lease));
            }
        }

        private static ServerPlayer resolvePlayer(DamageSource source) {
            if (source.getEntity() instanceof ServerPlayer player) return player;
            if (source.getDirectEntity() instanceof ServerPlayer player) return player;
            if (source.getDirectEntity() instanceof Projectile projectile
                    && projectile.getOwner() instanceof ServerPlayer player) return player;
            return null;
        }

        private static void clearForAttacker(ServerPlayer attacker) {
            SUPPRESSIONS.entrySet().removeIf(entry -> {
                if (!entry.getKey().attacker.equals(attacker.getUUID())) return false;
                entry.getValue().lease.close();
                return true;
            });
        }

        private static void cleanup() {
            SUPPRESSIONS.entrySet().removeIf(entry -> {
                var state = entry.getValue();
                if (isActive(state.attacker) && state.attacker.level() == state.target.level()
                        && state.target.isAlive() && !state.target.isRemoved() && state.lease.isActive()) return false;
                state.lease.close();
                return true;
            });
        }

        private static void clearAll() {
            SUPPRESSIONS.values().forEach(state -> state.lease.close());
            SUPPRESSIONS.clear();
        }

        private static void spreadHealingReduction(LivingDeathEvent event) {
            var attacker = resolvePlayer(event.getSource());
            var skill = Skills.CROSSING_THE_ABYSS.get();
            if (!isActive(attacker) || !skill.hasProficiencyMilestone(attacker, 3)) return;
            var target = event.getEntity();
            var range = skill.scaledRange(attacker, 6.0f);
            for (var nearby : target.level().getEntitiesOfClass(LivingEntity.class,
                    target.getBoundingBox().inflate(range), entity -> entity != attacker && entity != target
                            && entity.isAlive() && !CtaFriendlyFireWhitelist.shouldProtect(attacker, entity))) {
                TimedSkillEffectRuntime.put(attacker, nearby.getUUID(), skill, "healing_reduction", 100, 0.25f);
            }
        }

        private record SuppressionKey(UUID attacker, UUID target) {}
        private record Suppression(ServerPlayer attacker, LivingEntity target, VitalSuppressionLease lease) {}
    }

    @EventBusSubscriber(modid = AcademyCraft.MOD_ID)
    public static final class Events {
        private Events() {}

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.tick(player);
        }

        @SubscribeEvent
        public static void onDamageApplied(LivingDamageEvent.Post event) { Server.commitDamage(event); }

        @SubscribeEvent
        public static void onDeath(LivingDeathEvent event) { Server.spreadHealingReduction(event); }

        @SubscribeEvent
        public static void onServerTick(ServerTickEvent.Post event) { Server.cleanup(); }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) { Server.clearAll(); }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class SeparatePacket extends Packet<ServerGamePacketListenerImpl, SeparatePacket> {
        public static final SeparatePacket INSTANCE = new SeparatePacket();
        public static final StreamCodec<ByteBuf, SeparatePacket> CODEC = StreamCodec.unit(INSTANCE);
        private SeparatePacket() {}
        @Override public PacketType<ServerGamePacketListenerImpl, SeparatePacket> getPacketType() {
            return PacketTypes.CROSSING_THE_ABYSS_SEPARATE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);
        private TogglePacket() {}
        @Override public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.CROSSING_THE_ABYSS_TOGGLE.get();
        }
    }
}
