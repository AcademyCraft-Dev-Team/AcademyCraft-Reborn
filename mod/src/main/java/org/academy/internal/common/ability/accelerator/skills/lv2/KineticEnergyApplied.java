package org.academy.internal.common.ability.accelerator.skills.lv2;

import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.config.SkillSettingsRegistry;
import org.academy.api.client.hud.terminal.TerminalHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.*;
import org.academy.api.common.ability.data.SkillData;
import org.academy.api.common.ability.effect.TimedSkillEffectRuntime;
import org.academy.api.common.ability.program.ProgramPowerScale;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.structure.StructureMiningEvent;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.api.common.structure.upgrade.StructureDamages;
import org.academy.api.common.structure.upgrade.StructureOperation;
import org.academy.api.server.ability.AreaEffectTargets;
import org.academy.api.server.ability.EntityAbilityService;
import org.academy.api.server.ability.ServerAbilities;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.ability.SkillVfxStates;
import org.academy.internal.client.hud.ability.ToggleStatusHud;
import org.academy.internal.client.renderer.entity.KineticShockwaveRenderer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorAccel;
import org.academy.internal.common.ability.program.ProgramDamage;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.network.SkillVfxState;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.structure.upgrade.damage.LiveStructureDamage;
import org.academy.internal.common.world.damagesource.*;
import org.academy.internal.server.ability.AbilityEffectPolicy;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.SkillVfxService;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.*;
import java.util.function.Predicate;

public class KineticEnergyApplied extends Skill {
    public static final int MIN_IMPACT_LEVEL = 1;
    public static final int MAX_IMPACT_LEVEL = 3;
    public static final int MAX_ACTOR_IMPACT_LEVEL = 6;
    public static final int DEFAULT_IMPACT_LEVEL = 1;
    public static final int PROGRAM_IMPACT_LEVEL = 3;
    public static final float BASE_PROGRAM_DAMAGE = 13.0f;
    public static final int MIN_PROGRAM_RADIUS = 0;
    public static final int MAX_PROGRAM_RADIUS = 32;
    public static final int DEFAULT_PROGRAM_RADIUS = 8;
    private static final float BASE_IMPACT_DAMAGE = 4.0f;
    private static final float MAX_VISUAL_RADIUS = 24.0f;
    private static final int MAX_BLOCKS_PER_TASK_TICK = 1024;
    private static final int MAX_SCANS_PER_TASK_TICK = 32768;
    private static final int MAX_TASKS_PER_PLAYER = 2;
    private static final int MIN_IMPACT_TRIGGER_INTERVAL_TICKS = 2;
    private static final String LEGACY_KINETIC_SUPERPOSITION = "academy:kinetic_superposition";
    private static final String LEGACY_DIRECTED_SHOCK = "academy:directed_shock";
    private static final Map<UUID, ArrayDeque<BreakTask>> BREAK_TASKS = new HashMap<>();
    private static final Map<UUID, Long> LAST_IMPACT_TRIGGER_TICKS = new HashMap<>();

    public KineticEnergyApplied() {
        super(Builder
                .of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL2)
                .energyCost(10_000)
                .passive()
                .initiallyDisabled()
                .maintenanceCost(15)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.VECTOR_ACCEL)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL2))
                .devCondition(new DevCondition.DependencyCondition("Vector Acceleration", "academy:vector_accel"))
        );
    }

    public static int clampImpactLevel(int level) {
        return Mth.clamp(level, MIN_IMPACT_LEVEL, MAX_IMPACT_LEVEL);
    }

    public static int nextImpactLevel(int level) {
        var current = clampImpactLevel(level);
        return current >= MAX_IMPACT_LEVEL ? MIN_IMPACT_LEVEL : current + 1;
    }

    public static float getImpactRadius(int impactLevel) {
        return getActorImpactRadius(clampImpactLevel(impactLevel));
    }

    public static float getActorImpactRadius(int impactLevel) {
        var level = Mth.clamp(impactLevel, MIN_IMPACT_LEVEL, MAX_ACTOR_IMPACT_LEVEL);
        return level * 2.0f + 2.0f;
    }

    public static float getImpactDamage(int impactLevel, float abilityPower, float damageMultiplier) {
        return getActorImpactDamage(clampImpactLevel(impactLevel), abilityPower, damageMultiplier);
    }

    public static float getActorImpactDamage(int impactLevel, float abilityPower, float damageMultiplier) {
        var level = Mth.clamp(impactLevel, MIN_IMPACT_LEVEL, MAX_ACTOR_IMPACT_LEVEL);
        return (BASE_IMPACT_DAMAGE + level * level)
                * Math.max(0.0f, abilityPower)
                * Math.max(0.0f, damageMultiplier);
    }

    public static float getProgramImpactDamage(
            float power,
            float abilityPower,
            float damageMultiplier
    ) {
        return getImpactDamage(PROGRAM_IMPACT_LEVEL, abilityPower, damageMultiplier)
                * ProgramPowerScale.damageMultiplier(power);
    }

    static boolean isDistinctImpactTrigger(long previousTick, long currentTick) {
        return currentTick < previousTick
                || currentTick - previousTick >= MIN_IMPACT_TRIGGER_INTERVAL_TICKS;
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        Client.registerSettings();
        if (!Client.CONFIG.containsKeyBinding(Client.KEY_NAME_BLOCK_BREAK)
                && Client.CONFIG.containsKeyBinding(Client.OLD_KEY_NAME_SHOCKWAVE_TOGGLE)) {
            Client.CONFIG.setKeyBinding(Client.KEY_NAME_BLOCK_BREAK,
                    Client.CONFIG.getKeyBinding(Client.OLD_KEY_NAME_SHOCKWAVE_TOGGLE));
        }

        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, Client.CONFIG.getKeyBinding(Client.KEY_NAME_TOGGLE,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_K,
                        InputConstants.RELEASE, GLFW.GLFW_MOD_ALT)
        ), ctx -> Client.toggle());
        InputSystem.addKeyBinding(Client.KEY_NAME_BLOCK_BREAK,
                Client.CONFIG.getKeyBinding(Client.KEY_NAME_BLOCK_BREAK,
                        InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_K,
                                InputConstants.PRESS, 0)),
                ctx -> Client.toggleBlockBreak());
        InputSystem.addKeyBinding(Client.KEY_NAME_IMPACT_LEVEL,
                Client.CONFIG.getKeyBinding(Client.KEY_NAME_IMPACT_LEVEL,
                        InputSystem.combo(InputSystem.InputType.MOUSE, GLFW.GLFW_MOUSE_BUTTON_5,
                                InputConstants.PRESS, 0)),
                ctx -> Client.cycleImpactLevel());

        ToggleStatusHud.Companion.registerDetailProvider(
                Skills.KINETIC_ENERGY_APPLIED.get(), Client::statusText
        );
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        @EventBusSubscriber(Dist.CLIENT)
        public static final class Shockwaves {
            private static final List<Wave> ACTIVE = new ArrayList<>();

            private record Wave(SkillVfxState.Burst burst, long start, float pitch, float yaw) {
            }

            private Shockwaves() {
            }

            public static void spawn(SkillVfxState.Burst burst) {
                var direction = burst.direction();
                var yaw = (float) Math.toDegrees(Math.atan2(direction.z, direction.x)) - 90f;
                var pitch = (float) -Math.toDegrees(Math.atan2(direction.y, Math.hypot(direction.x, direction.z)));
                ACTIVE.add(new Wave(burst, SkillVfxStates.tick(), pitch, yaw));
            }

            public static void tick(long tick) {
                ACTIVE.removeIf(wave -> tick - wave.start() >= wave.burst().lifetimeTicks());
            }

            public static void clear() {
                ACTIVE.clear();
            }

            @SubscribeEvent
            public static void render(LevelRenderEvent event) {
                if (ACTIVE.isEmpty()) return;
                var pose = event.poseStack();
                for (var wave : ACTIVE) {
                    var burst = wave.burst();
                    var age = SkillVfxStates.tick() - wave.start() + event.getPartialTick();
                    var progress = Math.clamp(age / Math.max(1, burst.lifetimeTicks()), 0f, 1f);
                    var relative = burst.position().subtract(event.getCameraPosition());
                    pose.pushPose();
                    pose.translate(relative.x, relative.y, relative.z);
                    KineticShockwaveRenderer.renderRings(pose, burst.radius() * progress, progress,
                            burst.intensity(), wave.pitch(), wave.yaw());
                    pose.popPose();
                }
            }
        }

        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.KINETIC_ENERGY_APPLIED.get(),
                        List.of(VectorAccel.Client.SKILL_INFO),
                        R.textures.kinetic_energy_applied_icon,
                        118,
                        74
                )
        );
        public static final String KEY_NAME_TOGGLE = SkillNames.KINETIC_ENERGY_APPLIED + "_toggle";
        public static final String KEY_NAME_BLOCK_BREAK = SkillNames.KINETIC_ENERGY_APPLIED + "_block_break_toggle";
        public static final String KEY_NAME_IMPACT_LEVEL = SkillNames.KINETIC_ENERGY_APPLIED + "_impact_level";
        private static final String OLD_KEY_NAME_SHOCKWAVE_TOGGLE =
                SkillNames.KINETIC_ENERGY_APPLIED + "_shockwave_toggle";
        public static Config CONFIG = new Config();
        private static boolean settingsRegistered;

        private Client() {
        }

        private static void registerSettings() {
            if (settingsRegistered) return;
            settingsRegistered = true;
            SkillSettingsRegistry.register(
                    Skills.KINETIC_ENERGY_APPLIED.get(),
                    new SkillSettingsRegistry.Module(
                            "shockwave",
                            "",
                            List.of(new SkillSettingsRegistry.Toggle(
                                    "block_drops",
                                    "app.academy.skill_settings.advanced.kinetic_block_drops",
                                    Client::blockDropsEnabled,
                                    Client::setBlockDropsEnabled
                            ))
                    )
            );
        }

        public static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.KINETIC_ENERGY_APPLIED.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
        }

        public static void toggleBlockBreak() {
            if (!AbilitySystemClient.canToggleSkill(Skills.KINETIC_ENERGY_APPLIED.get())) return;
            MisakaNetworkClient.send(ToggleShockwavePacket.INSTANCE);
        }

        public static void cycleImpactLevel() {
            MisakaNetworkClient.send(CycleImpactLevelPacket.INSTANCE);
        }

        private static boolean blockDropsEnabled() {
            var player = Minecraft.getInstance().player;
            return player == null || player.getData(AttachmentTypes.KINETIC_BLOCK_DROPS_ENABLED.get());
        }

        private static void setBlockDropsEnabled(boolean enabled) {
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            player.setData(AttachmentTypes.KINETIC_BLOCK_DROPS_ENABLED.get(), enabled);
            MisakaNetworkClient.send(new SetBlockDropsPacket(enabled));
        }

        public static String statusText() {
            var player = Minecraft.getInstance().player;
            if (player == null) {
                return Component.translatable("hud.academy.toggle_status.on").getString();
            }
            var blockBreak = player.getData(AttachmentTypes.KINETIC_BLOCK_BREAK_ENABLED.get());
            var impactLevel = clampImpactLevel(player.getData(AttachmentTypes.KINETIC_IMPACT_LEVEL.get()));
            return Component.translatable(
                    "hud.academy.kinetic_energy_applied.detail",
                    Component.translatable("hud.academy.toggle_status.on"),
                    Component.translatable(blockBreak
                            ? "hud.academy.toggle_status.on"
                            : "hud.academy.toggle_status.off"),
                    impactLevel
            ).getString();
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

    @EventBusSubscriber(Dist.CLIENT)
    public static final class ClientEvents {
        private ClientEvents() {
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onLeftClickEmpty(PlayerInteractEvent.LeftClickEmpty event) {
            var minecraft = Minecraft.getInstance();
            if (event.getEntity() != minecraft.player || ClientUtil.hasScreen()
                    || TerminalHud.Companion.isActive() || minecraft.isPaused()) return;
            if (!AbilitySystemClient.getSkillData(Skills.KINETIC_ENERGY_APPLIED.get())
                    .map(SkillData::isEnabled).orElse(false)) return;
            MisakaNetworkClient.send(AttackWavePacket.INSTANCE);
        }
    }

    public static final class Server {
        private static final Set<ServerPlayer> MIGRATED_PLAYERS = Collections.newSetFromMap(new WeakHashMap<>());
        private static final ResourceLocation MOD_MOVEMENT_SPEED = AcademyCraft.academy("kea_movement_speed");
        private static final ResourceLocation MOD_KNOCKBACK_RESISTANCE = AcademyCraft.academy("kea_knockback_resistance");
        private static final ResourceLocation MOD_STEP_HEIGHT = AcademyCraft.academy("kea_step_height");
        private static final ResourceLocation MOD_MOVEMENT_EFFICIENCY = AcademyCraft.academy("kea_movement_efficiency");
        private static final ResourceLocation MOD_EXPLOSION_KNOCKBACK_RESISTANCE = AcademyCraft.academy("kea_explosion_knockback_resistance");
        private static final ResourceLocation MOD_JUMP_STRENGTH = AcademyCraft.academy("kea_jump_strength");

        private Server() {
        }

        @SubscribePacket
        public static void handleToggle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
                var skill = Skills.KINETIC_ENERGY_APPLIED.get();
                var wasEnabled = skill.isEnabled(player);
                skill.toggle(player);
                if (wasEnabled != skill.isEnabled(player)) (wasEnabled ? SkillSounds.KINETIC_ENERGY_APPLIED_OFF : SkillSounds.KINETIC_ENERGY_APPLIED_ON).play(player);
        }

        @SubscribePacket
        public static void handleToggleShockwave(ToggleShockwavePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!Skills.KINETIC_ENERGY_APPLIED.get().isEnabled(player)) return;
            player.setData(AttachmentTypes.KINETIC_BLOCK_BREAK_ENABLED.get(),
                    !player.getData(AttachmentTypes.KINETIC_BLOCK_BREAK_ENABLED.get()));
        }

        @SubscribePacket
        public static void handleCycleImpactLevel(CycleImpactLevelPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!Skills.KINETIC_ENERGY_APPLIED.get().isEnabled(player)) return;
            player.setData(AttachmentTypes.KINETIC_IMPACT_LEVEL.get(),
                    nextImpactLevel(player.getData(AttachmentTypes.KINETIC_IMPACT_LEVEL.get())));
        }

        @SubscribePacket
        public static void handleSetBlockDrops(SetBlockDropsPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            player.setData(AttachmentTypes.KINETIC_BLOCK_DROPS_ENABLED.get(), packet.enabled());
            player.syncData(AttachmentTypes.KINETIC_BLOCK_DROPS_ENABLED.get());
        }

        @SubscribePacket
        public static void handleAttackWave(AttackWavePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (!canCreateShockwave(player)) return;
            attackAir(player);
        }

        public static float onProjectileShoot(Projectile projectile, Entity shooter, float velocity) {
            if (!(shooter instanceof ServerPlayer player)) return velocity;
            var skill = Skills.KINETIC_ENERGY_APPLIED.get();
            if (!skill.isEnabled(player) || !player.isAlive() || player.hasDisconnected()) return velocity;
            spawnProjectileEffect(projectile, player);
            return velocity * 2.0f;
        }

        private static boolean canCreateShockwave(ServerPlayer player) {
            return player != null
                    && player.isAlive()
                    && !player.hasDisconnected()
                    && Skills.KINETIC_ENERGY_APPLIED.get().isEnabled(player);
        }

        private static boolean canCreateProgramShockwave(ServerPlayer player) {
            if (player == null || !player.isAlive() || player.hasDisconnected()) return false;
            var skill = Skills.KINETIC_ENERGY_APPLIED.get();
            var system = AbilitySystemServer.getSystem(player);
            var category = system.getPlayerAbilityCategory(player.getUUID());
            return category != null
                    && LearningHelper.isSkillAvailableForCategory(category, skill)
                    && skill.getRuntimeData(player).isPresent();
        }

        private static void attackAir(ServerPlayer player) {
            if (!(player.serverLevel() instanceof ServerLevel level)) return;
            if (!serverSeesAir(player, level)) return;
            if (!claimImpactTrigger(player)) return;

            var impactLevel = clampImpactLevel(player.getData(AttachmentTypes.KINETIC_IMPACT_LEVEL.get()));
            var look = normalizeOrDefault(player.getViewVector(1.0f));
            var center = player.getEyePosition().add(look.scale(impactLevel * impactLevel));
            executeImpact(level, player, center, look, impactLevel, null);
        }

        private static boolean claimImpactTrigger(ServerPlayer player) {
            long currentTick = player.tickCount;
            var playerId = player.getUUID();
            var previousTick = LAST_IMPACT_TRIGGER_TICKS.get(playerId);
            if (previousTick != null && !isDistinctImpactTrigger(previousTick, currentTick)) return false;
            LAST_IMPACT_TRIGGER_TICKS.put(playerId, currentTick);
            return true;
        }

        private static boolean executeImpact(ServerLevel level, ServerPlayer player, Vec3 center,
                                             Vec3 direction, int impactLevel, @Nullable BlockPos priorityBlock) {
            var system = AbilitySystemServer.getSystem(player);
            if (!system.tryTimedAttackOccupation(
                    player.getUUID(),
                    impactLevel * 10.0f,
                    Skills.KINETIC_ENERGY_APPLIED.get(),
                    5
            )) return false;
            applyImpactEffects(level, player, center, direction, impactLevel, priorityBlock, system);
            return true;
        }

        private static void applyImpactEffects(
                ServerLevel level,
                ServerPlayer player,
                Vec3 center,
                Vec3 direction,
                int impactLevel,
                @Nullable BlockPos priorityBlock,
                AbilitySystemServer system
        ) {
            var blockRadius = getImpactRadius(impactLevel);
            var radius = Skills.KINETIC_ENERGY_APPLIED.get().hasProficiencyMilestone(player, 2)
                    ? blockRadius * 1.15f
                    : blockRadius;
            var targetRadius = Skills.KINETIC_ENERGY_APPLIED.get().scaledRange(player, radius);
            var damage = getImpactDamage(
                    impactLevel,
                    system.getPlayerAbilityPowerMultiplier(player.getUUID()),
                    system.getPlayerDamageMultiplier(player.getUUID())
            );
            applyAreaDamage(level, player, center, direction, targetRadius, damage, impactLevel);
            spawnShockwave(level, player, center, direction, radius, impactLevel);
            if (canDestroyBlocks(player)) {
                enqueueBreakTask(level, player, center, blockRadius, direction, impactLevel, priorityBlock);
            }
        }

        public static boolean tryReserveProgramImpacts(ServerPlayer player, List<Integer> levels) {
            if (!canCreateProgramShockwave(player) || levels == null || levels.isEmpty()) return false;
            var costs = new ArrayList<Float>(levels.size());
            for (var level : levels) {
                if (level == null || level < 1 || level > 5) return false;
                costs.add(level * 10.0f);
            }
            return tryReserveProgramImpactCosts(player, costs);
        }

        public static boolean tryReserveProgramImpactCosts(
                ServerPlayer player,
                List<Float> costs
        ) {
            if (!canCreateProgramShockwave(player) || costs == null || costs.isEmpty()) return false;
            var charges = new ArrayList<ServerAbilities.TimedOccupationCharge>(costs.size());
            for (var cost : costs) {
                if (cost == null || !Float.isFinite(cost) || cost < 0.0f) return false;
                charges.add(new ServerAbilities.TimedOccupationCharge(cost, 5));
            }
            return AbilitySystemServer.getSystem(player).tryTimedOccupations(
                    player.getUUID(), Skills.KINETIC_ENERGY_APPLIED.get(), charges);
        }

        public static boolean executeReservedProgramImpact(
                ServerPlayer player,
                Vec3 center,
                Vec3 direction,
                int impactLevel
        ) {
            if (!validProgramImpact(player, center, direction)) return false;
            var level = player.serverLevel();
            var clampedLevel = clampImpactLevel(impactLevel);
            applyImpactEffects(
                    level,
                    player,
                    center,
                    normalizeOrDefault(direction),
                    clampedLevel,
                    null,
                    AbilitySystemServer.getSystem(player)
            );
            return true;
        }

        public static boolean executeConfiguredProgramImpact(
                ServerPlayer player,
                Vec3 center,
                Vec3 direction,
                float power,
                boolean destroyBlocks,
                int radius
        ) {
            return executeConfiguredProgramImpact(player, center, direction, power, destroyBlocks, radius, null);
        }

        public static boolean executeConfiguredProgramImpact(ServerPlayer player, Vec3 center, Vec3 direction,
                float power, boolean destroyBlocks, int radius, @Nullable ProgramProjection projection) {
            if (projection != null && (!projection.validOrigin(player) || !projection.origin().equals(center))) return false;
            if (!validConfiguredProgramImpact(player, center, direction)
                    || !ProgramPowerScale.isAccepted(power)
                    || radius < MIN_PROGRAM_RADIUS
                    || radius > MAX_PROGRAM_RADIUS) {
                return false;
            }
            var level = projection == null ? player.serverLevel() : projection.level();
            var system = AbilitySystemServer.getSystem(player);
            var damage = getProgramImpactDamage(
                    power,
                    system.getPlayerAbilityPowerMultiplier(player.getUUID()),
                    system.getPlayerDamageMultiplier(player.getUUID())
            );
            var normalized = normalizeOrDefault(direction);
            if (damage > 0.0f && projection != null) {
                var source = SkillDamageSource.of(player, Skills.KINETIC_ENERGY_APPLIED.get(), DamageTypes.CTA);
                for (var target : AreaEffectTargets.inSphereByBoundsCenter(level, center, radius, LivingEntity::isAlive)) {
                    var handle = ProgramProjection.target(player, level, center, target);
                    if (handle != null) projectedHit(player, target, source, damage, handle);
                }
            } else if (damage > 0.0f) {
                applyAreaDamage(
                        level, player, center, normalized, radius, damage, PROGRAM_IMPACT_LEVEL);
            }
            spawnShockwave(level, player, center, normalized, radius, PROGRAM_IMPACT_LEVEL);
            if (destroyBlocks && DestroyBlocksSetting.canDestroyBlocks(
                    player, Skills.KINETIC_ENERGY_APPLIED.get())) {
                enqueueBreakTask(
                        level,
                        player,
                        center,
                        radius,
                        normalized,
                        PROGRAM_IMPACT_LEVEL,
                        null, projection
                );
            }
            return true;
        }

        public static boolean tryExecuteProgramImpact(
                ServerPlayer player,
                Vec3 center,
                Vec3 direction,
                int impactLevel
        ) {
            if (!validProgramImpact(player, center, direction)) {
                return false;
            }
            return executeImpact(
                    player.serverLevel(),
                    player,
                    center,
                    normalizeOrDefault(direction),
                    clampImpactLevel(impactLevel),
                    null
            );
        }

        private static boolean validProgramImpact(ServerPlayer player, Vec3 center, Vec3 direction) {
            return canCreateShockwave(player) && validProgramImpactGeometry(player, center, direction);
        }

        private static boolean validConfiguredProgramImpact(
                ServerPlayer player,
                Vec3 center,
                Vec3 direction
        ) {
            return canCreateProgramShockwave(player)
                    && validProgramImpactGeometry(player, center, direction);
        }

        private static boolean validProgramImpactGeometry(
                ServerPlayer player,
                Vec3 center,
                Vec3 direction
        ) {
            return player != null
                    && player.serverLevel() instanceof ServerLevel
                    && center != null
                    && direction != null
                    && Double.isFinite(center.x)
                    && Double.isFinite(center.y)
                    && Double.isFinite(center.z)
                    && Double.isFinite(direction.x)
                    && Double.isFinite(direction.y)
                    && Double.isFinite(direction.z)
                    && direction.lengthSqr() > 1.0E-12;
        }

        private static void applyAreaDamage(ServerLevel level, ServerPlayer player, Vec3 center,
                                            Vec3 direction, float radius, float damage, int impactLevel) {
            var source = SkillDamageSource.of(
                    player,
                    Skills.KINETIC_ENERGY_APPLIED.get(),
                    DamageTypes.CTA
            );
            var targets = AreaEffectTargets.inSphereByBoundsCenter(level, center, radius,
                    target -> canStrikeTarget(player, target));

            for (var target : targets) {
                applyImpactDamage(level, player, target, source, damage);
            }
        }

        public static boolean canStrikeTarget(ServerPlayer player, LivingEntity target) {
            return target != player && target.level() == player.serverLevel() && target.isAlive()
                    && !target.isSpectator() && !CtaFriendlyFireWhitelist.shouldProtect(player, target);
        }

        public static void strikeTarget(ServerPlayer player, LivingEntity target, Vec3 direction, int impactLevel) {
            strikeTarget(player, target, direction, impactLevel, null);
        }

        public static void strikeTarget(ServerPlayer player, LivingEntity target, Vec3 direction, int impactLevel,
                                        @Nullable ProgramProjection projection) {
            if (projection == null ? !canStrikeTarget(player, target) : !projection.permits(player, target, true)) return;
            var level = projection == null ? player.serverLevel() : projection.level();
            var system = AbilitySystemServer.getSystem(player);
            var source = SkillDamageSource.of(player, Skills.KINETIC_ENERGY_APPLIED.get(), DamageTypes.CTA);
            var damage = getImpactDamage(impactLevel, system.getPlayerAbilityPowerMultiplier(player.getUUID()),
                    system.getPlayerDamageMultiplier(player.getUUID()));
            if (projection == null) applyImpactDamage(level, player, target, source, damage);
            else projectedHit(player, target, source, damage, projection);
            spawnShockwave(level, player, target.getBoundingBox().getCenter(), direction, 1.0f, impactLevel);
        }

        private static void projectedHit(ServerPlayer player, LivingEntity target, SkillDamageSource source,
                                         float damage, ProgramProjection handle) {
            applyImpactDamage(handle.level(), player, target, source, damage,
                    Skills.KINETIC_ENERGY_APPLIED.get().hasProficiencyMilestone(player, 3),
                    entity -> handle.permits(player, entity, true), handle);
        }

        private static void applyImpactDamage(ServerLevel level, ServerPlayer player, LivingEntity target,
                                              SkillDamageSource source, float damage) {
            applyImpactDamage(level, player, target, source, damage,
                    Skills.KINETIC_ENERGY_APPLIED.get().hasProficiencyMilestone(player, 3), unused -> true);
        }

        public static void applyImpactDamage(ServerLevel level, LivingEntity player, LivingEntity target,
                                             SkillDamageSource source, float damage, boolean reverberation,
                                             Predicate<LivingEntity> permitted) {
            applyImpactDamage(level, player, target, source, damage, reverberation, permitted, null);
        }

        private static void applyImpactDamage(ServerLevel level, LivingEntity player, LivingEntity target,
                SkillDamageSource source, float damage, boolean reverberation,
                Predicate<LivingEntity> permitted, @Nullable ProgramProjection projection) {
            var origin = ProgramDamage.capture();
            if (projection == null && origin == null) CTADamageUtil.applyCompositeDamage(target, player, source, damage);
            else ProgramDamage.hurt(origin, target, source, damage, 0, projection, () -> {
                CTADamageUtil.applyCompositeDamage(target, player, source, damage);
                return true;
            });
            target.hurtMarked = true;
            var skill = Skills.KINETIC_ENERGY_APPLIED.get();
            var now = level.getGameTime();
            if (reverberation && player instanceof ServerPlayer owner
                    && TimedSkillEffectRuntime.get(
                    player.getUUID(), target.getUUID(), skill, "reverberation_cd", now).isEmpty()
                    && TimedSkillEffectRuntime.put(
                    owner, target.getUUID(), skill, "reverberation_cd", 20, 0.0f)) {
                TimedSkillEffectRuntime.schedule(owner, 6, () -> {
                    if (!target.isAlive() || target.level() != level || !permitted.test(target)) return;
                    float echo = damage * 0.3f;
                    if (projection == null && origin == null) target.hurt(source, echo);
                    else ProgramDamage.hurt(origin, target, source, echo, 0, projection,
                            () -> target.hurt(source, echo));
                });
            }
        }

        public static void spawnShockwave(ServerLevel level, LivingEntity player, Vec3 center,
                                           Vec3 direction, float radius, int impactLevel) {
            var normalized = normalizeOrDefault(direction);
            SkillVfxService.shockwave(
                    level, center, normalized, Math.min(radius, MAX_VISUAL_RADIUS), impactLevel);

            var soundPosition = player.level() == level ? audiblePosition(player, center) : center;
            var wave = switch (impactLevel) {
                    case 1 -> SkillSounds.KINETIC_ENERGY_APPLIED_WAVE1;
                    case 2 -> SkillSounds.KINETIC_ENERGY_APPLIED_WAVE2;
                    default -> SkillSounds.KINETIC_ENERGY_APPLIED_WAVE3;
                };
            level.playSound(null, soundPosition.x, soundPosition.y, soundPosition.z,
                    wave.event(), SoundSource.PLAYERS,
                    Mth.clamp(0.75f + impactLevel * 0.08f, 0.75f, 1.25f),
                    Mth.clamp(1.08f - impactLevel * 0.025f, 0.9f, 1.08f));
        }

        private static void spawnProjectileEffect(Projectile projectile, Entity shooter) {
            var look = shooter.getLookAngle();
            if (shooter.level() instanceof ServerLevel level) {
                SkillVfxService.distortionRing(
                        level, projectile.position().add(look), look, -1);
            }
        }

        private static boolean serverSeesAir(ServerPlayer player, ServerLevel level) {
            var start = player.getEyePosition();
            var look = normalizeOrDefault(player.getViewVector(1.0f));
            var end = start.add(look.scale(player.blockInteractionRange()));

            var blockHit = level.clip(new ClipContext(
                    start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (blockHit.getType() != HitResult.Type.MISS) return false;

            var entityRange = look.scale(player.entityInteractionRange());
            var searchBox = player.getBoundingBox().expandTowards(entityRange).inflate(1.0);
            var entityHit = ProjectileUtil.getEntityHitResult(
                    level, player, start, start.add(entityRange), searchBox,
                    entity -> entity instanceof LivingEntity living
                            && living != player
                            && living.isAlive()
                            && !living.isSpectator()
                            && living.isPickable()
                            && !CtaFriendlyFireWhitelist.shouldProtect(player, living),
                    0.3f
            );
            return entityHit == null;
        }

        private static boolean canDestroyBlocks(ServerPlayer player) {
            var decision = AbilityEffectPolicy.blockDestruction(player.serverLevel());
            if (decision != AbilityEffectPolicy.Decision.DEFAULT) {
                return decision == AbilityEffectPolicy.Decision.ALLOW;
            }
            return player.getData(AttachmentTypes.KINETIC_BLOCK_BREAK_ENABLED.get())
                    && DestroyBlocksSetting.canDestroyBlocks(player, Skills.KINETIC_ENERGY_APPLIED.get());
        }

        private static void enqueueBreakTask(ServerLevel level, ServerPlayer player, Vec3 center,
                                             float radius, Vec3 direction, int impactLevel,
                                             @Nullable BlockPos priorityBlock) {
            enqueueBreakTask(level, player, center, radius, direction, impactLevel, priorityBlock, null);
        }

        private static void enqueueBreakTask(ServerLevel level, ServerPlayer player, Vec3 center,
                float radius, Vec3 direction, int impactLevel, @Nullable BlockPos priorityBlock, @Nullable ProgramProjection projection) {
            var tasks = BREAK_TASKS.computeIfAbsent(player.getUUID(), ignored -> new ArrayDeque<>());
            while (tasks.size() >= MAX_TASKS_PER_PLAYER) tasks.removeFirst().cancel();
            tasks.addLast(new BreakTask(
                    level.dimension(), center, radius, impactLevel,
                    player.getData(AttachmentTypes.KINETIC_BLOCK_DROPS_ENABLED.get()), projection
            ));
        }

        private static void tickBreakTasks(ServerPlayer player) {
            var tasks = BREAK_TASKS.get(player.getUUID());
            if (tasks == null || tasks.isEmpty()) return;
            if (!(player.serverLevel() instanceof ServerLevel level)) {
                tasks.clear();
                return;
            }

            var task = tasks.peekFirst();
            if (task == null) return;
            if (task.projection != null) level = task.projection.level();
            if (!task.dimension.equals(level.dimension()) || player.isDeadOrDying() || player.isRemoved()
                    || task.projection != null && (!task.projection.validOrigin(player) || !player.mayBuild()
                    || !DestroyBlocksSetting.canDestroyBlocks(player, Skills.KINETIC_ENERGY_APPLIED.get()))) {
                tasks.removeFirst().cancel();
            } else if (task.tick(level, player)) {
                tasks.removeFirst().cancel();
            }
            if (tasks.isEmpty()) BREAK_TASKS.remove(player.getUUID());
        }

        private static Vec3 normalizeOrDefault(Vec3 direction) {
            if (direction == null || !Double.isFinite(direction.x) || !Double.isFinite(direction.y)
                    || !Double.isFinite(direction.z) || direction.lengthSqr() < 1.0E-6) {
                return new Vec3(0.0, 1.0, 0.0);
            }
            return direction.normalize();
        }

        private static Vec3 audiblePosition(LivingEntity player, Vec3 center) {
            var origin = player.getEyePosition();
            var offset = center.subtract(origin);
            if (offset.lengthSqr() <= 144.0 || offset.lengthSqr() < 1.0E-6) return center;
            return origin.add(offset.normalize().scale(12.0));
        }

        private static void migrateLegacySkills(ServerPlayer player) {
            if (MIGRATED_PLAYERS.contains(player)) return;
            var system = AbilitySystemServer.getSystem(player);
            var playerData = system.getPlayerData(player.getUUID());
            if (playerData == null) return;

            var map = playerData.getMutableSkillDataMap();
            var legacySuperposition = map.remove(LEGACY_KINETIC_SUPERPOSITION);
            var legacyDirectedShock = map.remove(LEGACY_DIRECTED_SHOCK);
            var changed = legacySuperposition != null || legacyDirectedShock != null;
            if (changed) {
                var skill = Skills.KINETIC_ENERGY_APPLIED.get();
                var target = map.get(skill.getKeyString());
                if (target == null) {
                    target = skill.createData();
                    map.put(skill.getKeyString(), target);
                }
                mergeProgress(target, legacySuperposition);
                mergeProgress(target, legacyDirectedShock);
                if (legacySuperposition != null && legacySuperposition.isEnabled()) target.setEnabled(true);
                playerData.markDirty();
                system.releaseMaintenanceOccupation(player.getUUID(), LEGACY_KINETIC_SUPERPOSITION);
                system.releaseMaintenanceOccupation(player.getUUID(), LEGACY_DIRECTED_SHOCK);
                system.getSyncManager().schedulePlayerSync(player.getUUID(), SyncTypes.SKILL_DATA);
            }
            MIGRATED_PLAYERS.add(player);
        }

        private static void mergeProgress(SkillData target, @Nullable SkillData legacy) {
            if (legacy == null) return;
            target.setProficiency(Math.max(target.getProficiency(), legacy.getProficiency()));
        }

        public static void syncAttributes(LivingEntity player, boolean enabled) {
            syncModifier(player.getAttribute(Attributes.MOVEMENT_SPEED), MOD_MOVEMENT_SPEED, 0.1, enabled);
            syncModifier(player.getAttribute(Attributes.KNOCKBACK_RESISTANCE), MOD_KNOCKBACK_RESISTANCE, 1.0, enabled);
            syncModifier(player.getAttribute(Attributes.STEP_HEIGHT), MOD_STEP_HEIGHT, 0.4, enabled);
            syncModifier(player.getAttribute(Attributes.MOVEMENT_EFFICIENCY), MOD_MOVEMENT_EFFICIENCY, 1.0, enabled);
            syncModifier(player.getAttribute(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE),
                    MOD_EXPLOSION_KNOCKBACK_RESISTANCE, 1.0, enabled);
            syncModifier(player.getAttribute(Attributes.JUMP_STRENGTH), MOD_JUMP_STRENGTH, 0.58, enabled);
        }

        private static void syncModifier(@Nullable AttributeInstance attribute, ResourceLocation id, double amount, boolean enabled) {
            if (attribute == null) return;
            var current = attribute.getModifier(id);
            if (!enabled) {
                if (current != null) attribute.removeModifier(id);
                return;
            }
            if (current != null && Double.compare(current.amount(), amount) == 0) return;
            if (current != null) attribute.removeModifier(id);
            attribute.addTransientModifier(new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);

        private TogglePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.KINETIC_ENERGY_APPLIED_TOGGLE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ToggleShockwavePacket extends Packet<ServerGamePacketListenerImpl, ToggleShockwavePacket> {
        public static final ToggleShockwavePacket INSTANCE = new ToggleShockwavePacket();
        public static final StreamCodec<ByteBuf, ToggleShockwavePacket> CODEC = StreamCodec.unit(INSTANCE);

        private ToggleShockwavePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ToggleShockwavePacket> getPacketType() {
            return PacketTypes.KINETIC_ENERGY_APPLIED_SHOCKWAVE_TOGGLE.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class CycleImpactLevelPacket extends Packet<ServerGamePacketListenerImpl, CycleImpactLevelPacket> {
        public static final CycleImpactLevelPacket INSTANCE = new CycleImpactLevelPacket();
        public static final StreamCodec<ByteBuf, CycleImpactLevelPacket> CODEC = StreamCodec.unit(INSTANCE);

        private CycleImpactLevelPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, CycleImpactLevelPacket> getPacketType() {
            return PacketTypes.KINETIC_ENERGY_APPLIED_IMPACT_LEVEL.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class SetBlockDropsPacket extends Packet<ServerGamePacketListenerImpl, SetBlockDropsPacket> {
        public static final StreamCodec<ByteBuf, SetBlockDropsPacket> CODEC =
                ByteBufCodecs.BOOL.map(SetBlockDropsPacket::new, SetBlockDropsPacket::enabled);
        private final boolean enabled;

        public SetBlockDropsPacket(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean enabled() {
            return enabled;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, SetBlockDropsPacket> getPacketType() {
            return PacketTypes.KINETIC_ENERGY_APPLIED_BLOCK_DROPS_SET.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class AttackWavePacket extends Packet<ServerGamePacketListenerImpl, AttackWavePacket> {
        public static final AttackWavePacket INSTANCE = new AttackWavePacket();
        public static final StreamCodec<ByteBuf, AttackWavePacket> CODEC = StreamCodec.unit(INSTANCE);

        private AttackWavePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, AttackWavePacket> getPacketType() {
            return PacketTypes.KINETIC_ENERGY_APPLIED_ATTACK_WAVE.get();
        }
    }

    static boolean isWithinProgramBreakRadius(
            Vec3 center,
            BlockPos origin,
            double radiusSquared,
            BlockPos position
    ) {
        if (radiusSquared == 0.0) return position.equals(origin);
        var x = position.getX() + 0.5 - center.x;
        var y = position.getY() + 0.5 - center.y;
        var z = position.getZ() + 0.5 - center.z;
        return x * x + y * y + z * z <= radiusSquared;
    }

    private static final class BreakTask {
        private final @Nullable ProgramProjection projection;
        private final ResourceKey<Level> dimension;
        private final StructureDamage.Request request;
        private StructureDamage.@Nullable ActiveActor authority;
        private @Nullable UUID operation;

        private BreakTask(ResourceKey<Level> dimension, Vec3 center, float radius, int impactLevel, boolean dropBlocks,
                          @Nullable ProgramProjection projection) {
            this.projection = projection;
            this.dimension = dimension;
            request = new StructureDamage.Request(
                    UUID.randomUUID(), center, radius, impactLevel, MAX_SCANS_PER_TASK_TICK,
                    MAX_BLOCKS_PER_TASK_TICK, dropBlocks
                    ? StructureDamage.DropPolicy.EXISTING_SKILL_RULES
                    : StructureDamage.DropPolicy.NO_DROPS);
        }

        private boolean tick(ServerLevel level, ServerPlayer player) {
            var service = StructureDamages.service();
            StructureDamage.Batch batch;
            if (authority == null) {
                authority = new StructureDamage.ActiveActor(
                        new StructureOperation.ActorContext(level, player));
                var query = projection == null ? service.query(authority, request)
                        : LiveStructureDamage
                        .projectedQuery(service, authority, request, projection);
                operation = query.operationId().orElse(null);
                if (operation == null) return true;
                batch = query.value().orElse(null);
            } else {
                var progress = service.status(authority, operation);
                if (progress.value().isEmpty()) return true;
                var state = progress.value().orElseThrow();
                if (state.phase() == StructureDamage.Phase.COMPLETED
                        || state.phase() == StructureDamage.Phase.CANCELLED
                        || state.phase() == StructureDamage.Phase.RECOVERY_REQUIRED) return true;
                batch = state.preparedBatch().orElse(null);
            }
            if (batch == null) return false;
            var result = service.apply(authority, batch);
            return result.status() != StructureOperation.Status.RUNNING;
        }

        private void cancel() {
            if (authority != null && operation != null) {
                StructureDamages.service().cancel(authority, operation);
            }
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            Server.migrateLegacySkills(player);
            Server.tickBreakTasks(player);

            var skill = Skills.KINETIC_ENERGY_APPLIED.get();
            var enabled = skill.isEnabled(player) && player.isAlive() && !player.hasDisconnected();
            var system = AbilitySystemServer.getSystem(player);
            if (enabled) {
                enabled = system.ensurePermanentOccupation(
                        player.getUUID(), skill.getMaintenanceCost(player), skill);
                if (!enabled) system.toggleSkill(player.getUUID(), skill.getKeyString());
            }
            Server.syncAttributes(player, enabled);
        }

        @SubscribeEvent
        public static void onAttackEntity(AttackEntityEvent event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            if (!(event.getTarget() instanceof LivingEntity target) || !target.isAlive()) return;
            if (!Server.canCreateShockwave(player)) return;
            if (!Server.claimImpactTrigger(player)) return;

            var center = target.getBoundingBox().getCenter();
            var impactLevel = clampImpactLevel(player.getData(AttachmentTypes.KINETIC_IMPACT_LEVEL.get()));
            Server.executeImpact(player.serverLevel(), player, center,
                    center.subtract(player.getEyePosition()), impactLevel, null);
        }

        @SubscribeEvent
        public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
            if (!Server.canCreateShockwave(player)) return;
            if (!Server.claimImpactTrigger(player)) return;

            var aim = WorldBlockTargets.clip(player, player.getEyePosition(),
                    player.getEyePosition().add(player.getLookAngle().scale(player.blockInteractionRange())), ClipContext.Block.OUTLINE);
            var structure = aim.source() == WorldBlockTargets.Source.STRUCTURE;
            var center = structure ? aim.position() : Vec3.atCenterOf(event.getPos());

            if (center.distanceToSqr(player.getEyePosition()) > 4096) return;
            var impactLevel = clampImpactLevel(player.getData(AttachmentTypes.KINETIC_IMPACT_LEVEL.get()));
            Server.executeImpact(player.serverLevel(), player, center,
                    center.subtract(player.getEyePosition()), impactLevel, structure ? null : event.getPos());
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onStructureMining(StructureMiningEvent event) {
            if (event.isCanceled() || event.phase() != StructureMiningEvent.Phase.START) return;
            var player = event.actor();
            if (!Server.canCreateShockwave(player) || !Server.claimImpactTrigger(player)) return;
            var center = event.hit().worldPoint();
            var impactLevel = clampImpactLevel(player.getData(AttachmentTypes.KINETIC_IMPACT_LEVEL.get()));
            Server.executeImpact(player.serverLevel(), player, center, center.subtract(player.getEyePosition()), impactLevel, null);
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) clearTransientState(player);
        }

        @SubscribeEvent
        public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) clearTransientState(player);
        }

        @SubscribeEvent
        public static void onLivingDeath(LivingDeathEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) clearTransientState(player);
        }

        private static void clearTransientState(ServerPlayer player) {
            var tasks = BREAK_TASKS.remove(player.getUUID());
            if (tasks != null) tasks.forEach(BreakTask::cancel);
            LAST_IMPACT_TRIGGER_TICKS.remove(player.getUUID());
        }

        private static @Nullable LivingEntity augmentingActor(DamageSource source, LivingEntity target) {
            if (ReflectedSkillDamageSource.isReflected(source)) return null;
            if (source instanceof SkillDamageSource skillSource
                    && skillSource.getSkill() == Skills.KINETIC_ENERGY_APPLIED.get()) return null;

            var owner = source.getEntity() instanceof LivingEntity caster ? caster
                    : source.getDirectEntity() instanceof Projectile projectile && projectile.getOwner() instanceof LivingEntity shooter ? shooter
                    : source.getDirectEntity() instanceof LivingEntity direct ? direct : null;
            return owner != target && owner != null && owner.level() instanceof ServerLevel ? owner : null;
        }

        @SubscribeEvent
        public static void onIncomingDamage(LivingIncomingDamageEvent event) {
            var target = event.getEntity();
            var owner = augmentingActor(event.getSource(), target);
            if (owner == null) return;
            var skill = Skills.KINETIC_ENERGY_APPLIED.get();
            float bonusDamage;
            if (owner instanceof ServerPlayer player) {
                if (!skill.isEnabled(player)) return;
                if (CtaFriendlyFireWhitelist.shouldProtect(player, target)) {
                    event.setAmount(0.0f);
                    event.setCanceled(true);
                    return;
                }
                var system = AbilitySystemServer.getSystem(player);
                bonusDamage = 4f * system.getPlayerAbilityPowerMultiplier(player.getUUID())
                        * system.getPlayerDamageMultiplier(player.getUUID());
            } else {
                bonusDamage = actorBonusDamage(owner, target);
                if (bonusDamage < 0.0f) return;
            }
            var healthPart = DamageComposition.maximumHealthPart(target, event.getSource());
            if (event.getAmount() <= healthPart) return;
            event.setAmount(DamageComposition.scaleFixedPart(event.getAmount(), healthPart, 2.0f));
            applyBonusDamage(target, owner, bonusDamage);
        }

        public static float augmentActorTrueDamage(LivingEntity target, DamageSource source, float amount) {
            var owner = augmentingActor(source, target);
            if (owner == null || owner instanceof ServerPlayer) return amount;
            var bonus = actorBonusDamage(owner, target);
            if (bonus < 0.0f) return amount;
            var healthPart = DamageComposition.maximumHealthPart(target, source);
            if (amount <= healthPart) return amount;
            applyBonusDamage(target, owner, bonus);
            return DamageComposition.scaleFixedPart(amount, healthPart, 2.0f);
        }

        private static float actorBonusDamage(LivingEntity owner, LivingEntity target) {
            if (!EntityAbilityService.isRunning(owner, Skills.KINETIC_ENERGY_APPLIED.get().getKey())
                    || !EntityAbilityService.mayTarget(owner, target)) return -1.0f;
            var profile = EntityAbilityService.inspect(owner).orElseThrow().profile();
            return (float) (4 * profile.abilityPower() * profile.damageMultiplier());
        }

        private static void applyBonusDamage(LivingEntity target, LivingEntity owner, float damage) {
            CTADamageUtil.applyCompositeDamage(target, owner,
                    SkillDamageSource.of(owner, Skills.KINETIC_ENERGY_APPLIED.get(), DamageTypes.CTA), damage);
        }
    }
}
