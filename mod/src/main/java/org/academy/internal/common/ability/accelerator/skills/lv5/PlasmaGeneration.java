package org.academy.internal.common.ability.accelerator.skills.lv5;

import org.lwjgl.glfw.GLFW;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.WorldBlockTargets;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.ability.SkillVfxStates;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.PlasmaChargeVisuals;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.network.SkillVfxState;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.Plasma;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;
import org.slf4j.Logger;

import java.util.*;

public class PlasmaGeneration extends Skill {
    public static final int TICKS_PER_STAGE = 40;
    public static final int MAX_STAGE = 6;
    public static final int MAX_CHARGE_TICKS = TICKS_PER_STAGE * MAX_STAGE;
    public static final double MAX_TARGET_RANGE = 128.0;
    public static final double TRAVEL_SPEED = 2.5;
    public static final float RADIUS_PER_STAGE = 5.0f;
    public static final float DAMAGE_PER_STAGE = 50.0f;
    public static final float BLOCK_BLAST_RADIUS_PER_STAGE = 2.5f;
    public static final int CP_PER_SECOND = 40;

    public PlasmaGeneration() {
        super(Builder
                .of(AbilityCategories.ACCELERATOR.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(CP_PER_SECOND)
                .iterationTicks(20)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.STORM_WING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("Storm Wing", "academy:storm_wing"))
        );
    }

    public static float calculateDamage(long chargeTicks) {
        return calculateStage(chargeTicks) * DAMAGE_PER_STAGE;
    }

    public static float calculateExplosionRadius(long chargeTicks) {
        return calculateStage(chargeTicks) * RADIUS_PER_STAGE;
    }

    public static int calculateStage(long chargeTicks) {
        return Mth.clamp((int) (Math.max(0L, chargeTicks) / TICKS_PER_STAGE), 0, MAX_STAGE);
    }

    public static float getChargeProgress(long startTick, long currentTick) {
        return Mth.clamp((float) Math.max(0, currentTick - startTick) / MAX_CHARGE_TICKS, 0.0f, 1.0f);
    }

    @Override
    public void initClient() {
        Client.registerPlasmaSession();
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);

        InputSystem.addKeyBinding(Client.KEY_NAME_CHARGE, Client.CONFIG.getKeyBinding(Client.KEY_NAME_CHARGE,
                        InputSystem.combo(InputSystem.InputType.MOUSE, GLFW.GLFW_MOUSE_BUTTON_4, InputConstants.PRESS, 0)),
                unused -> Client.onChargeStart());
        InputSystem.addKeyBinding(Client.KEY_NAME_RELEASE, Client.CONFIG.getKeyBinding(Client.KEY_NAME_RELEASE,
                        InputSystem.combo(InputSystem.InputType.MOUSE, GLFW.GLFW_MOUSE_BUTTON_4, InputConstants.RELEASE, 0)),
                unused -> Client.onFire());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ACCELERATOR.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.PLASMA_GENERATION.get(),
                        List.of(),
                        R.textures.ability.accelerator.skill.plasma_generation.icon,
                        175,
                        14
                )
        );
        public static final String KEY_NAME_CHARGE = SkillNames.PLASMA_GENERATION + "_charge";
        public static final String KEY_NAME_RELEASE = SkillNames.PLASMA_GENERATION + "_release";
        public static Config CONFIG = new Config();
        private static boolean charging;

        private Client() {
        }

        private static final Map<Long, PlasmaReplica> PLASMA_REPLICAS = new HashMap<>();

        private static void registerPlasmaSession() {
            SkillVfxStates.registerSession(new SkillVfxStates.Session() {
                @Override
                public void accept(long id, SkillVfxState state, long tick) {
                    if (state instanceof SkillVfxState.Plasma plasma) {
                        acceptPlasma(id, plasma, tick);
                    } else if (state instanceof SkillVfxState.End end) {
                        var replica = PLASMA_REPLICAS.remove(id);
                        if (replica != null) replica.release();
                    }
                }

                @Override
                public void tick(long tick) {
                    var iterator = PLASMA_REPLICAS.entrySet().iterator();
                    while (iterator.hasNext()) {
                        var entry = iterator.next();
                        if (entry.getValue().snapshot.expired(tick)) {
                            entry.getValue().release();
                            iterator.remove();
                            continue;
                        }
                        entry.getValue().apply(tick);
                    }
                }

                @Override
                public void reset() {
                    PLASMA_REPLICAS.values().forEach(PlasmaReplica::release);
                    PLASMA_REPLICAS.clear();
                }
            });
        }

        private static void acceptPlasma(long id, SkillVfxState.Plasma state, long tick) {
            var level = Minecraft.getInstance().level;
            if (level == null) return;
            var existing = PLASMA_REPLICAS.get(id);
            if (existing == null) {
                var mirror = new Plasma(EntityTypes.PLASMA.get(), level);
                var replica = new PlasmaReplica(mirror, state, tick);
                PLASMA_REPLICAS.put(id, replica);
                replica.apply(tick);
                PlasmaVfxClient.spawnCharge(mirror);
                return;
            }
            existing.snapshot = existing.snapshot.update(state, tick);
            existing.apply(tick);
        }

        private static final class PlasmaReplica {
            final Plasma entity;
            SkillVfxStates.Snapshot<SkillVfxState.Plasma> snapshot;

            PlasmaReplica(Plasma entity, SkillVfxState.Plasma state, long now) {
                this.entity = entity;
                snapshot = new SkillVfxStates.Snapshot<>(state, now);
            }

            void apply(long now) {
                entity.applyVisualSnapshot(snapshot.state(), snapshot.elapsed(now));
            }

            void release() {
                PlasmaVfxClient.release(entity);
            }
        }

        @EventBusSubscriber(Dist.CLIENT)
        public static final class PlasmaVfxClient {
            private static final Logger LOGGER = AcademyCraft.getLogger();
            private static final ResourceLocation CHARGE_ASSET = ResourceLocation.fromNamespaceAndPath(
                    AcademyCraft.MOD_ID, "vfxgraph/plasma_cannon_charge"
            );
            private static final ResourceLocation FOCUS_ASSET = ResourceLocation.fromNamespaceAndPath(
                    AcademyCraft.MOD_ID, "vfxgraph/plasma_cannon_focus"
            );
            private static final ResourceLocation PROJECTILE_ASSET = ResourceLocation.fromNamespaceAndPath(
                    AcademyCraft.MOD_ID, "vfxgraph/plasma_cannon_projectile"
            );
            private static final ResourceLocation IMPACT_ASSET = ResourceLocation.fromNamespaceAndPath(
                    AcademyCraft.MOD_ID, "vfxgraph/plasma_cannon_impact"
            );
            private static final float FOCUS_START = PlasmaChargeVisuals.FOCUS_START;
            private static final float TORNADO_EXPAND_MIN = 0.5f;
            private static final float TORNADO_EXPAND_MAX = 3.0f;
            private static final float PLASMA_MINIMUM_FAR_PLANE = 512.0f;
            private static final int IMPACT_LIFETIME_TICKS = 60;
            private static final Map<Plasma, PlasmaEffects> EFFECTS = new IdentityHashMap<>();
            private static final ArrayList<TimedEffect> IMPACTS = new ArrayList<>();

            private PlasmaVfxClient() {
            }

            public static void register() {
            }

            @SubscribeEvent
            public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
                if (event.getLevel().isClientSide() && event.getEntity() instanceof Plasma plasma) {
                    spawnCharge(plasma);
                }
            }

            @SubscribeEvent
            public static void onClientTick(ClientTickEvent.Post event) {
                tickImpacts();
                var manager = VfxGraphManager.INSTANCE;
                var iterator = EFFECTS.entrySet().iterator();
                while (iterator.hasNext()) {
                    var entry = iterator.next();
                    var plasma = entry.getKey();
                    var effects = entry.getValue();
                    effects.capturePosition(plasma);

                    if (plasma.isRemoved()) {
                        stop(manager, effects.gather);
                        stop(manager, effects.focus);
                        stop(manager, effects.projectile);
                        iterator.remove();
                        continue;
                    }

                    if (!plasma.isLaunched()) {
                        if (plasma.getGatherProgress() >= FOCUS_START && effects.focus == null) {
                            effects.focus = spawnFocus(plasma, effects);
                        }
                        continue;
                    }

                    if (!effects.launched) {
                        effects.launched = true;
                        stop(manager, effects.gather);
                        effects.gather = null;
                        stop(manager, effects.focus);
                        effects.focus = null;
                        effects.projectile = spawnProjectile(plasma, effects);
                    }
                    effects.updateProjectilePosition(plasma);
                }
            }

            public static void spawnCharge(Plasma plasma) {
                var manager = VfxGraphManager.INSTANCE;
                var previous = EFFECTS.remove(plasma);
                if (previous != null) {
                    stop(manager, previous.gather);
                    stop(manager, previous.focus);
                    stop(manager, previous.projectile);
                }
                ActiveEffect gather = null;
                try {
                    var fixedOrigin = chargeOrigin(plasma);
                    var fixedFocus = worldPosition(plasma);
                    var fixedFocusOffset = new Vector3f(fixedFocus).sub(fixedOrigin);
                    if (plasma.isLaunched()) {
                        var effects = new PlasmaEffects(null, fixedFocus, fixedOrigin);
                        effects.launched = true;
                        effects.projectile = spawnProjectile(plasma, effects);
                        EFFECTS.put(plasma, effects);
                        return;
                    }
                    gather = manager.spawn(CHARGE_ASSET, new Vector3f(fixedOrigin));
                    configureVisibility(gather, new Vector3f(fixedOrigin).add(0f, 64f, 0f), 152f);
                    gather.bind("emission", () -> Value.of(gatherEmission(plasma)));
                    gather.bind("charge_progress", () -> Value.of(plasma.getGatherProgress()));
                    gather.bind("expand_rate", () -> Value.of(tornadoExpandRate(plasma)));
                    gather.bind("focus_offset", () -> Value.of(new Vector3f(fixedFocusOffset)));
                    EFFECTS.put(plasma, new PlasmaEffects(gather, fixedFocus, fixedOrigin));
                } catch (RuntimeException exception) {
                    stop(manager, gather);
                    LOGGER.error("Unable to spawn graph-authored plasma charge VFX", exception);
                }
            }

            public static void release(Plasma plasma) {
                var effects = EFFECTS.remove(plasma);
                if (effects == null) return;
                var manager = VfxGraphManager.INSTANCE;
                stop(manager, effects.gather);
                stop(manager, effects.focus);
                stop(manager, effects.projectile);
            }

            private static @Nullable ActiveEffect spawnFocus(Plasma plasma, PlasmaEffects effects) {
                try {
                    var effect = VfxGraphManager.INSTANCE.spawn(FOCUS_ASSET, new Vector3f(effects.fixedFocus));
                    configureVisibility(effect, effects.fixedFocus, 32f);
                    effect.bind("convergence_progress", () -> Value.of(convergenceProgress(plasma)));
                    effect.bind("formation_progress", () -> Value.of(formationProgress(plasma)));
                    return effect;
                } catch (RuntimeException exception) {
                    LOGGER.error("Unable to spawn graph-authored plasma focus VFX", exception);
                    return null;
                }
            }

            private static @Nullable ActiveEffect spawnProjectile(Plasma plasma, PlasmaEffects effects) {
                try {
                    effects.projectileOrigin.set(worldPosition(plasma));
                    effects.projectilePosition.zero();
                    var direction = initialDirection(plasma);
                    effects.projectileDirection.set((float) direction.x, (float) direction.y, (float) direction.z);
                    var effect = VfxGraphManager.INSTANCE.spawn(PROJECTILE_ASSET, new Vector3f(effects.projectileOrigin));
                    configureVisibility(effect, effects.projectileOrigin, 128f);
                    effect.bind("projectile_position", () -> {
                        effects.updateProjectilePosition(plasma);
                        effect.setCullingSphere(worldPosition(plasma), 128f);
                        return Value.of(new Vector3f(effects.projectilePosition));
                    });
                    effect.bind("launch_scale", () -> Value.of(plasma.getLaunchScale()));
                    effect.bind("projectile_direction", () -> Value.of(new Vector3f(effects.projectileDirection)));
                    return effect;
                } catch (RuntimeException exception) {
                    LOGGER.error("Unable to spawn graph-authored plasma projectile VFX", exception);
                    return null;
                }
            }

            public static void spawnImpact(Vector3f position) {
                try {
                    var effect = VfxGraphManager.INSTANCE.spawn(IMPACT_ASSET, new Vector3f(position));
                    configureVisibility(effect, position, 96f);
                    IMPACTS.add(new TimedEffect(effect));
                } catch (RuntimeException exception) {
                    LOGGER.error("Unable to spawn graph-authored plasma impact VFX", exception);
                }
            }

            private static void tickImpacts() {
                var iterator = IMPACTS.iterator();
                while (iterator.hasNext()) {
                    var timed = iterator.next();
                    timed.age++;
                    if (timed.age > IMPACT_LIFETIME_TICKS) {
                        VfxGraphManager.INSTANCE.stop(timed.effect);
                        iterator.remove();
                    }
                }
            }

            public static void clear() {
                var manager = VfxGraphManager.INSTANCE;
                for (var e : EFFECTS.values()) {
                    stop(manager, e.gather);
                    stop(manager, e.focus);
                    stop(manager, e.projectile);
                }
                for (var impact : IMPACTS) stop(manager, impact.effect);
                EFFECTS.clear();
                IMPACTS.clear();
            }

            private static Vector3f chargeOrigin(Plasma plasma) {
                var visualOrigin = plasma.visualChargeOrigin();
                if (visualOrigin != null) return visualOrigin.toVector3f();
                var owner = owner(plasma);
                if (owner != null) {
                    return worldPosition(owner);
                }
                return new Vector3f((float) plasma.getX(), (float) plasma.getY() - 31f, (float) plasma.getZ());
            }

            private static @Nullable Entity owner(Plasma plasma) {
                var ownerId = plasma.getOwnerEntityId();
                return ownerId == 0 ? null : plasma.level().getEntity(ownerId);
            }

            private static Vec3 initialDirection(Plasma plasma) {
                var owner = owner(plasma);
                var look = owner == null ? Vec3.ZERO : owner.getLookAngle();
                return look.lengthSqr() < 1.0E-6 ? new Vec3(0.0, 0.0, 1.0) : look.normalize();
            }

            private static Vector3f worldPosition(Entity entity) {
                return entity instanceof Plasma plasma && !Minecraft.getInstance().isPaused()
                        ? plasma.visualPosition().toVector3f()
                        : new Vector3f((float) entity.getX(), (float) entity.getY(), (float) entity.getZ());
            }

            private static float gatherEmission(Plasma plasma) {
                if (plasma.isRemoved() || plasma.isLaunched()) {
                    return 0.0f;
                }
                var eased = (float) Mth.smoothstep(Mth.clamp(plasma.getGatherProgress(), 0.0f, 1.0f));
                return Mth.clamp(0.32f + eased * 0.68f, 0.0f, 1.0f);
            }

            private static float tornadoExpandRate(Plasma plasma) {
                var firstStage = Mth.clamp(
                        plasma.getGatherProgress() * PlasmaGeneration.MAX_STAGE,
                        0.0f,
                        1.0f
                );
                return Mth.lerp(firstStage, TORNADO_EXPAND_MIN, TORNADO_EXPAND_MAX);
            }

            private static float convergenceProgress(Plasma plasma) {
                return PlasmaChargeVisuals.convergence(plasma.getGatherProgress());
            }

            private static float formationProgress(Plasma plasma) {
                return PlasmaChargeVisuals.formation(plasma.getGatherProgress());
            }

            private static void configureVisibility(ActiveEffect effect, Vector3f center, float radius) {
                effect.setAlwaysVisible(false);
                effect.setCullingSphere(center, radius);
                effect.setRenderDistance(256f);
                effect.setMinimumFarPlane(PLASMA_MINIMUM_FAR_PLANE);
            }

            private static void stop(VfxGraphManager manager, @Nullable ActiveEffect effect) {
                if (effect != null) {
                    manager.stop(effect);
                }
            }

            private static final class PlasmaEffects {
                private @Nullable ActiveEffect gather;
                private @Nullable ActiveEffect focus;
                private @Nullable ActiveEffect projectile;
                private final Vector3f projectileOrigin = new Vector3f();
                private final Vector3f projectilePosition = new Vector3f();
                private final Vector3f projectileDirection = new Vector3f(0f, 0f, 1f);
                private final Vector3f lastPosition;
                private final Vector3f fixedOrigin;
                private final Vector3f fixedFocus;
                private boolean launched;

                private PlasmaEffects(@Nullable ActiveEffect gather, Vector3f initialPosition, Vector3f fixedOrigin) {
                    this.gather = gather;
                    this.lastPosition = new Vector3f(initialPosition);
                    this.fixedOrigin = new Vector3f(fixedOrigin);
                    this.fixedFocus = new Vector3f(initialPosition);
                }

                private void capturePosition(Plasma plasma) {
                    var current = worldPosition(plasma);
                    var dx = current.x - lastPosition.x;
                    var dy = current.y - lastPosition.y;
                    var dz = current.z - lastPosition.z;
                    var lengthSquared = dx * dx + dy * dy + dz * dz;
                    if (launched && lengthSquared > 1.0E-5f) {
                        var inverseLength = 1f / (float) Math.sqrt(lengthSquared);
                        projectileDirection.set(dx * inverseLength, dy * inverseLength, dz * inverseLength);
                    }
                    lastPosition.set(current);
                }

                private void updateProjectilePosition(Plasma plasma) {
                    projectilePosition.set(worldPosition(plasma)).sub(projectileOrigin);
                }
            }

            private static final class TimedEffect {
                private final ActiveEffect effect;
                private int age;

                private TimedEffect(ActiveEffect effect) {
                    this.effect = effect;
                }
            }
        }

        public static void onChargeStart() {
            if (charging || Minecraft.getInstance().screen != null
                    || !AbilitySystemClient.canUseSkill(Skills.PLASMA_GENERATION.get())) return;
            charging = true;
            MisakaNetworkClient.send(StartPacket.INSTANCE);
        }

        public static void onFire() {
            if (!charging) return;
            charging = false;
            MisakaNetworkClient.send(ReleasePacket.INSTANCE);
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
        private static final int MAX_HOLD_TICKS = 600;
        private static final Map<UUID, ChargeState> CHARGE_STATES = new HashMap<>();

        private Server() {
        }

        @SubscribePacket
        public static void handleStart(StartPacket packet) {
            startCharge(packet.getPacketListener().getPlayer());
        }

        public static boolean startCharge(ServerPlayer player) {
            var skill = Skills.PLASMA_GENERATION.get();
            if (!player.isAlive() || player.hasDisconnected() || !skill.isEnabled(player)
                    || TemporalApi.get(player).effectiveScale(player, TemporalChannel.ENTITY) <= 0.0
                    || !(player.serverLevel() instanceof ServerLevel level)) return false;
            clearCharge(player);
            var plasma = new Plasma(EntityTypes.PLASMA.get(), level);
            var focus = chargeFocus(player, level);
            plasma.setPos(focus.x, focus.y, focus.z);
            plasma.setOwnerEntityId(player.getId());
            plasma.setGatherProgress(0.01f);
            if (!level.addFreshEntity(plasma)) return false;
            CHARGE_STATES.put(player.getUUID(), new ChargeState(level.dimension(), plasma.getId()));
            AbilityCastPresentation.beginChargePose(player, SkillCastPoseId.VECTOR_CHARGE_BRACE,
                    PlasmaGeneration.class, 0.0f);
            skill.reportTrigger(player);
            var gather = fullChargeTicks(player) < MAX_CHARGE_TICKS
                    ? SkillSounds.PLASMA_GENERATION_GATHER_FAST : SkillSounds.PLASMA_GENERATION_GATHER;
            gather.start(player);
            return true;
        }

        @SubscribePacket
        public static void handleRelease(ReleasePacket packet) {
            releaseCharge(packet.getPacketListener().getPlayer());
        }

        public static void releaseCharge(ServerPlayer player) {
            var state = CHARGE_STATES.get(player.getUUID());
            if (state != null) state.releaseRequested = true;
        }

        private static int fullChargeTicks(ServerPlayer player) {
            return Skills.PLASMA_GENERATION.get().hasProficiencyMilestone(player, 2)
                    ? Math.round(MAX_CHARGE_TICKS * 0.8f) : MAX_CHARGE_TICKS;
        }

        private static void finishCharge(ServerPlayer player, Plasma plasma, int chargeTicks) {
            var fullTicks = fullChargeTicks(player);
            var stage = calculateStage((long) chargeTicks * MAX_CHARGE_TICKS / fullTicks);
            if (stage == 0) {
                SkillSounds.PLASMA_GENERATION_ABORT.play(player);
                plasma.discard();
                return;
            }
            launch(player, plasma, stage, PlasmaChargeVisuals.formation(Math.min(1f, (float) chargeTicks / fullTicks)));
            SkillSounds.PLASMA_GENERATION_LAUNCH.play(player);
            AbilityCastPresentation.releaseChargePose(player, SkillCastPoseId.VECTOR_CHARGE_BRACE,
                    PlasmaGeneration.class, SkillCastPoseId.VECTOR_PALM_SNAP, 11);
        }

        private static void launch(ServerPlayer player, Plasma plasma, int stage, float launchScale) {
            var skill = Skills.PLASMA_GENERATION.get();
            var targetPos = findTarget(player);
            var damage = stage * DAMAGE_PER_STAGE
                    * AbilitySystemServer.getSystem(player).getPlayerAbilityPowerMultiplier(player.getUUID())
                    * AbilitySystemServer.getSystem(player).getPlayerDamageMultiplier(player.getUUID());
            var destroyBlocks = DestroyBlocksSetting.canDestroyBlocks(player, skill);
            var damageRadius = skill.scaledRange(player, stage * RADIUS_PER_STAGE
                    * (skill.hasProficiencyMilestone(player, 2) ? 1.1f : 1.0f));
            plasma.launch(
                    player.getUUID(),
                    targetPos,
                    TRAVEL_SPEED,
                    damage,
                    damageRadius,
                    destroyBlocks ? stage * BLOCK_BLAST_RADIUS_PER_STAGE : 0.0f,
                    destroyBlocks,
                    skill.getEffectiveProficiencyMilestone(player),
                    launchScale
            );
        }

        public static Vec3 findTarget(ServerPlayer player) {
            var targetRange = Skills.PLASMA_GENERATION.get().scaledRange(player, MAX_TARGET_RANGE);
            var start = player.getEyePosition();
            var look = player.getLookAngle();
            var end = start.add(look.scale(targetRange));
            end = WorldBlockTargets.clip(player, start, end, ClipContext.Block.OUTLINE).position();
            var searchBox = player.getBoundingBox().expandTowards(end.subtract(start)).inflate(1.0);
            var entityHit = ProjectileUtil.getEntityHitResult(
                    player.serverLevel(), player, start, end, searchBox,
                    entity -> entity != player && !entity.isSpectator()
                            && entity.isAlive() && entity.isPickable()
                            && !PvpSetting.shouldPrevent(player, entity),
                    0.3f
            );
            if (entityHit != null) {
                return entityHit.getEntity().getBoundingBox().getCenter();
            }
            return end;
        }

        private static void tick(ServerPlayer player) {
            var state = CHARGE_STATES.get(player.getUUID());
            if (state == null) return;
            var skill = Skills.PLASMA_GENERATION.get();
            if (!player.isAlive() || player.hasDisconnected()
                    || !state.dimension.equals(player.serverLevel().dimension())
                    || !skill.isEnabled(player)) {
                clearCharge(player);
                return;
            }
            if (!(player.serverLevel() instanceof ServerLevel level)
                    || !(level.getEntity(state.plasmaEntityId) instanceof Plasma plasma)) {
                clearCharge(player);
                return;
            }
            if (state.releaseRequested) {
                CHARGE_STATES.remove(player.getUUID());
                try {
                    finishCharge(player, plasma, state.chargeTicks);
                } finally {
                    endChargePose(player);
                }
                return;
            }
            if (++state.chargeTicks > MAX_HOLD_TICKS) {
                clearCharge(player);
                return;
            }
            skill.reportActivity(player, true);
            if (state.chargeTicks % 20 == 0) {
                var paid = skill.executeContinuous(player, (unused, unused2) -> {
                }, true);
                if (!paid) {
                    clearCharge(player);
                    return;
                }
            }
            var fullTicks = fullChargeTicks(player);
            if (state.chargeTicks == fullTicks) stopGatherSound(player);
            if (state.chargeTicks >= fullTicks) SkillSounds.PLASMA_GENERATION_BUILD.loop(player);
            var stageTicks = fullTicks / MAX_STAGE;
            if (state.chargeTicks <= fullTicks && state.chargeTicks % stageTicks == 0) {
                var stageSound = switch (state.chargeTicks / stageTicks) {
                    case 1 -> SkillSounds.PLASMA_GENERATION_TIER1;
                    case 2 -> SkillSounds.PLASMA_GENERATION_TIER2;
                    case 3 -> SkillSounds.PLASMA_GENERATION_TIER3;
                    case 4 -> SkillSounds.PLASMA_GENERATION_TIER4;
                    case 5 -> SkillSounds.PLASMA_GENERATION_TIER5;
                    default -> SkillSounds.PLASMA_GENERATION_TIER6;
                };
                stageSound.play(player);
            }
            AbilityCastPresentation.showCharge(player, skill, state.chargeTicks, fullTicks, MAX_STAGE);
            var progress = Math.min(1f, (float) state.chargeTicks / fullTicks);
            plasma.setGatherProgress(Math.max(0.01f, progress));
            plasma.setDeltaMovement(Vec3.ZERO);
            AbilityCastPresentation.updateChargePose(player, SkillCastPoseId.VECTOR_CHARGE_BRACE,
                    PlasmaGeneration.class, progress);
        }

        private static Vec3 chargeFocus(ServerPlayer player, ServerLevel level) {
            var look = player.getLookAngle();
            var horizontal = new Vec3(look.x, 0.0, look.z);
            if (horizontal.lengthSqr() < 1.0E-6) {
                horizontal = new Vec3(0.0, 0.0, 1.0);
            } else {
                horizontal = horizontal.normalize();
            }
            var y = Mth.clamp(player.getY() + 31.0, level.getMinBuildHeight() + 1.0, (level.getMaxBuildHeight() - 1) - 1.0);
            return new Vec3(
                    player.getX() + horizontal.x * 6.0,
                    y,
                    player.getZ() + horizontal.z * 6.0
            );
        }

        private static void clearCharge(ServerPlayer player) {
            var state = CHARGE_STATES.remove(player.getUUID());
            endChargePose(player);
            if (state == null) return;
            if (player.isAlive() && !player.hasDisconnected()) SkillSounds.PLASMA_GENERATION_ABORT.play(player);
            var level = player.serverLevel().getServer().getLevel(state.dimension);
            if (level != null && level.getEntity(state.plasmaEntityId) instanceof Plasma plasma) {
                plasma.discard();
            }
        }

        private static void stopGatherSound(ServerPlayer player) {
            SkillSounds.PLASMA_GENERATION_GATHER.stop(player);
            SkillSounds.PLASMA_GENERATION_GATHER_FAST.stop(player);
        }

        private static void endChargePose(ServerPlayer player) {
            AbilityCastPresentation.endChargePose(player, SkillCastPoseId.VECTOR_CHARGE_BRACE, PlasmaGeneration.class);
            stopGatherSound(player);
            SkillSounds.PLASMA_GENERATION_BUILD.stop(player);
        }

        private static final class ChargeState {
            private final ResourceKey<Level> dimension;
            private final int plasmaEntityId;
            private int chargeTicks;
            private boolean releaseRequested;

            private ChargeState(ResourceKey<Level> dimension, int plasmaEntityId) {
                this.dimension = dimension;
                this.plasmaEntityId = plasmaEntityId;
            }
        }
    }

    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.tick(player);
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clearCharge(player);
        }

        @SubscribeEvent
        public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clearCharge(player);
        }

        @SubscribeEvent
        public static void onLivingDeath(LivingDeathEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clearCharge(player);
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class StartPacket extends Packet<ServerGamePacketListenerImpl, StartPacket> {
        public static final StartPacket INSTANCE = new StartPacket();
        public static final StreamCodec<ByteBuf, StartPacket> CODEC = StreamCodec.unit(INSTANCE);

        private StartPacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, StartPacket> getPacketType() {
            return PacketTypes.PLASMA_GENERATION_START.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ReleasePacket extends Packet<ServerGamePacketListenerImpl, ReleasePacket> {
        public static final ReleasePacket INSTANCE = new ReleasePacket();
        public static final StreamCodec<ByteBuf, ReleasePacket> CODEC = StreamCodec.unit(INSTANCE);

        private ReleasePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ReleasePacket> getPacketType() {
            return PacketTypes.PLASMA_GENERATION_RELEASE.get();
        }
    }
}
