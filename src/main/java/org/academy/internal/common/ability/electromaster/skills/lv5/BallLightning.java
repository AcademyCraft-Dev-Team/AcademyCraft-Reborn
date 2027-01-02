package org.academy.internal.common.ability.electromaster.skills.lv5;

import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.packet.Serverbound;
import net.minecraft.server.level.ServerLevel;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;

import org.academy.api.common.damage.DamageComposition;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.QuantumUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.arc.ArcPath;
import org.academy.api.common.arc.Branch;
import org.academy.api.common.arc.modifier.HelixModifier;
import org.academy.api.common.arc.modifier.JaggedModifier;
import org.academy.api.common.arc.modifier.NoiseFieldModifier;
import org.academy.api.common.arc.modifier.TaperModifier;
import org.academy.api.common.arc.path.LinePath;
import org.academy.api.common.arc.property.AttributeCurve;
import org.academy.api.common.arc.property.Knot;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.damage.MaxHealthDamage;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.util.MathUtil;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.ElectromasterGraphEffects;
import org.academy.api.server.ability.ServerContext;
import org.academy.api.server.team.TeamRelations;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.entity.skill.ArcEffect;
import org.academy.internal.common.world.entity.skill.LightOrb;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public class BallLightning extends Skill {
    public static final String KEY_NAME_ACTIVATE = SkillNames.BALL_LIGHTNING + "_activate";
    public static final float MAX_RADIUS = 64.0F;
    public static final int MAX_DURATION_TICKS = 2000;

    public BallLightning() {
        super(Builder.of(AbilityCategories.ELECTROMASTER.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(80)
                .iterationTicks(20)
                .maxStacks(1)
                .dependsOn(Skills.LIGHTNING_NOVA)
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.BallLightningConfig.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);

        var legacyDefault = InputSystem.combo(
                InputSystem.InputType.KEYBOARD, InputConstants.KEY_Y, InputConstants.PRESS, 0
        );
        var previousDefault = InputSystem.combo(
                InputSystem.InputType.KEYBOARD, InputConstants.KEY_Z, InputConstants.PRESS, 0
        );
        var obsoleteXDefault = InputSystem.combo(
                InputSystem.InputType.KEYBOARD, InputConstants.KEY_X,
                InputConstants.PRESS, InputConstants.MOD_CONTROL
        );
        var newDefault = InputSystem.combo(
                InputSystem.InputType.KEYBOARD, InputConstants.KEY_N,
                InputConstants.PRESS, InputConstants.MOD_CONTROL
        );
        var configured = Client.CONFIG.getKeyBindingMigratingDefaults(
                KEY_NAME_ACTIVATE,
                newDefault,
                legacyDefault,
                previousDefault,
                obsoleteXDefault
        );
        AcademyCraftClient.Config.INSTANCE.setConfig(key, Client.CONFIG);
        AcademyCraftClient.Config.INSTANCE.save();
        InputSystem.addKeyBinding(KEY_NAME_ACTIVATE, configured, ctx -> Client.handler());
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.ELECTROMASTER.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.BALL_LIGHTNING.get(),
                        List.of(),
                        R.textures.ball_lightning_icon,
                        184,
                        72
                )
        );
        public static BallLightningConfig CONFIG = new BallLightningConfig();

        public static void handler() {
            var minecraft = Minecraft.getInstance();
            if (minecraft.gui.screen() != null
                    || !AbilitySystemClient.canUseSkill(Skills.BALL_LIGHTNING.get())) return;
            MisakaNetworkClient.send(ActivatePacket.INSTANCE);
        }

        public static class BallLightningConfig extends KeyBindingConfig {
            public static final class Action implements TypeHandler<BallLightningConfig> {
                public static final TypeHandler<BallLightningConfig> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public BallLightningConfig getDefault() {
                    return new BallLightningConfig();
                }

                @Override
                public Class<BallLightningConfig> getTypeClass() {
                    return BallLightningConfig.class;
                }
            }
        }
    }

    public static final class Server {
        private static final MaxHealthDamage IMPACT_DAMAGE = MaxHealthDamage.rebalance(10.0f, 0.30f);
        private static final Map<ServerPlayer, Context> ACTIVE = new WeakHashMap<>();

        public static float calculateImpactDamage(float maxHealth, float abilityPower, float playerMultiplier) {
            return IMPACT_DAMAGE.calculate(maxHealth,
                    Math.max(0.0f, abilityPower) * Math.max(0.0f, playerMultiplier));
        }

        @SubscribePacket
        public static void handle(ActivatePacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (ACTIVE.containsKey(player)) return;
            Skills.BALL_LIGHTNING.get().executeActive(player, (skillContext, _) -> {
                var context = new Context(player, skillContext.milestone());
                ACTIVE.put(player, context);
                AbilitySystemServer.registerContext(context);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.ELECTRO_SPEAR_THRUST, 10);
            });
        }

        public static class Context extends ServerContext {
            private static final float BASE_SCALE = 0.2F;
            private static final int RING_COUNT = 8;
            private static final int RING_SEGMENTS = 12;
            private static final AttributeCurve TAPER_CURVE = new AttributeCurve(List.of(
                    new Knot(0.0f, 0.0f), new Knot(0.5f, 1.0f), new Knot(1.0f, 0.0f)
            ));
            private static final AttributeCurve NOISE_STR = new AttributeCurve(List.of(
                    new Knot(0f, 0.8f), new Knot(1f, 0.8f)
            ));

            private final ArcEffect visualEntity;
            private final LightOrb coreOrb;
            private final float timeSeed;
            private final int proficiencyMilestone;

            private int existedTicks = 0;
            private Vec3 position;
            private Vec3 velocity;
            @Nullable
            private Vec3 roamTarget;
            private int strafeDir = 1;

            @Nullable
            private Entity targetEntity = null;

            private BehaviorState currentState;
            private int stateTimer;
            private final ForcedEvolution.Phase phase;
            private boolean ended;

            public Context(ServerPlayer player, int proficiencyMilestone) {
                super(player);
                this.proficiencyMilestone = proficiencyMilestone;
                phase = ForcedEvolution.phase(player);
                position = player.getEyePosition().add(0, 1, 0);
                timeSeed = (float) (MathUtil.RANDOM.nextDouble() * 10000);

                var look = player.getLookAngle();
                velocity = look.scale(0.5f);

                currentState = BehaviorState.START;
                stateTimer = 12;

                var level = level();
                visualEntity = new ArcEffect(level, MAX_DURATION_TICKS);
                coreOrb = new LightOrb(level, MAX_DURATION_TICKS, 0.15f, this::updateCoreOrb);

                visualEntity.setPos(position);
                coreOrb.setPos(position);
                level.addFreshEntity(coreOrb);
                SkillSounds.BALL_LIGHTNING_SPAWN.play(coreOrb);
                level.addFreshEntity(visualEntity);
            }

            @SubscribeEvent
            public void onTick(ServerTickEvent.Post ignored) {
                if (player.hasDisconnected() || !player.isAlive()
                        || !Skills.BALL_LIGHTNING.get().isEnabled(player)
                        || existedTicks++ >= MAX_DURATION_TICKS || visualEntity.isRemoved()) {
                    end();
                    return;
                }

                Skills.BALL_LIGHTNING.get().reportActivity(player, true);
                updateTarget();
                updateStateTransition();
                updatePhysics();
                checkImpact();
                updateVisuals();
            }

            private void updateCoreOrb() {
                var lifeTime = coreOrb.getLifeTime();
                if (lifeTime <= 5) {
                    coreOrb.setScale(coreOrb.getScale() * 0.5f);
                } else if (lifeTime <= 10) {
                    coreOrb.setScale(coreOrb.getScale() * 2f);
                } else {
                    var scale = 0.1f + 0.2f * Mth.sin(lifeTime * 0.2f);
                    coreOrb.setScale(scale);
                    var bluePulse = 0.6f + 0.4f * Mth.sin(lifeTime * 0.1f);
                    coreOrb.setColor(0.3f, 0.6f, bluePulse);
                }
            }

            private static boolean isValidTarget(ServerPlayer caster, LivingEntity entity) {
                return entity != caster
                        && !entity.isSpectator()
                        && !(entity instanceof Player p && DamageTypes.isImmunePlayer(p))
                        && !TeamRelations.areAllied(caster, entity)
                        && !PvpSetting.shouldPrevent(caster, entity);
            }

            private void updateTarget() {
                if (targetEntity != null && (targetEntity.isRemoved() || !targetEntity.isAlive()
                        || (targetEntity instanceof LivingEntity living && !isValidTarget(player, living)))) {
                    targetEntity = null;
                }

                if (targetEntity == null && currentState != BehaviorState.START) {
                    var searchRadius = phase.range * Skills.BALL_LIGHTNING.get().scaledRange(player,
                            proficiencyMilestone >= 2 ? MAX_RADIUS * 1.2f : MAX_RADIUS);
                    var entities = MathUtil.getEntitiesInSphereByHP(level(), position, searchRadius,
                            e -> isValidTarget(player, e));
                    if (!entities.isEmpty()) {
                        targetEntity = entities.getFirst();
                    }
                }
            }

            private void updateStateTransition() {
                if (stateTimer > 0) {
                    stateTimer--;
                    return;
                }

                switch (currentState) {
                    case START -> {
                        currentState = BehaviorState.ROAMING;
                        stateTimer = 0;
                    }
                    case ROAMING -> {
                        if (targetEntity != null) {
                            currentState = BehaviorState.TRACK;
                        } else {
                            var rx = position.x + (MathUtil.RANDOM.nextDouble() - 0.5) * 40;
                            var rz = position.z + (MathUtil.RANDOM.nextDouble() - 0.5) * 40;
                            var ry = position.y + (MathUtil.RANDOM.nextDouble() - 0.5) * 10;
                            roamTarget = new Vec3(rx, ry, rz);
                            stateTimer = 40 + MathUtil.RANDOM.nextInt(40);
                        }
                    }
                    case TRACK -> {
                        if (targetEntity == null) {
                            currentState = BehaviorState.ROAMING;
                            return;
                        }
                        var dist = position.distanceTo(targetEntity.getBoundingBox().getCenter());
                        if (dist <= 12.0) {
                            selectCombatState();
                        } else {
                            stateTimer = 5;
                        }
                    }
                    case STAY, SLIDE, DASH -> {
                        if (targetEntity == null) {
                            currentState = BehaviorState.ROAMING;
                        } else {
                            currentState = BehaviorState.TRACK;
                            stateTimer = 0;
                        }
                    }
                }
            }

            private void selectCombatState() {
                var rng = MathUtil.RANDOM.nextFloat();
                if (rng < 0.2f) {
                    currentState = BehaviorState.SLIDE;
                    stateTimer = 20 + MathUtil.RANDOM.nextInt(30);
                    strafeDir = MathUtil.RANDOM.nextBoolean() ? 1 : -1;
                } else if (rng < 0.6f) {
                    currentState = BehaviorState.STAY;
                    stateTimer = 15 + MathUtil.RANDOM.nextInt(25);
                } else {
                    currentState = BehaviorState.DASH;
                    stateTimer = 30 + MathUtil.RANDOM.nextInt(15);
                }
            }

            private void updatePhysics() {
                var force = Vec3.ZERO;
                var drag = 0.96f;
                var maxSpeed = 0.5;

                if (currentState == BehaviorState.ROAMING) {
                    if (roamTarget != null) {
                        var toRoam = roamTarget.subtract(position);
                        force = toRoam.normalize().scale(0.03);
                    }
                }

                if (targetEntity != null) {
                    var toTarget = targetEntity.getBoundingBox().getCenter().subtract(position);

                    switch (currentState) {
                        case TRACK -> {
                            force = toTarget.normalize().scale(0.08);
                            maxSpeed = 1.2;
                            drag = 0.92f;
                        }
                        case STAY -> {
                            var t = existedTicks * 0.15 + timeSeed;
                            var noise = new Vec3(Mth.sin(t), Mth.cos(t * 0.8), Mth.sin(t * 1.2)).scale(0.04);
                            force = noise.add(toTarget.normalize().scale(0.015));
                            drag = 0.85f;
                            maxSpeed = 0.1;
                        }
                        case SLIDE -> {
                            var up = new Vec3(0, 1, 0);
                            var tangent = toTarget.cross(up).normalize().scale(strafeDir);
                            force = tangent.scale(0.12).add(toTarget.normalize().scale(0.04));
                            var heightDiff = targetEntity.getY() + targetEntity.getBbHeight() / 2.0 - position.y;
                            force = force.add(0, heightDiff * 0.03, 0);
                            drag = 0.95f;
                        }
                        case DASH -> {
                            force = toTarget.normalize().scale(0.25);
                            drag = 0.99f;
                            maxSpeed = 2.0;
                        }
                    }
                }

                velocity = velocity.add(force);
                if (proficiencyMilestone >= 2) maxSpeed *= 1.2;
                if (velocity.lengthSqr() > maxSpeed * maxSpeed) {
                    velocity = velocity.normalize().scale(maxSpeed);
                }

                velocity = velocity.scale(drag);
                position = position.add(velocity);

                visualEntity.setPos(position);
                visualEntity.setDeltaMovement(velocity);
                coreOrb.setPos(position);
                SkillSounds.BALL_LIGHTNING_SEEK.loop(coreOrb);
                coreOrb.setDeltaMovement(velocity);
            }

            private static void burst(ServerLevel level, Vec3 position, float radius) {
                ElectromasterGraphEffects.spawnNovaRing(level, position, -1, 0, .1f, (radius - .1f) * 5,
                        .2f, 0, level.getRandom().nextLong(), ElectromasterGraphEffects.nextNovaId(), 0);
            }

            private void checkImpact() {
                if (targetEntity != null && position.distanceTo(targetEntity.position()) <= 4.0) {
                    var level = level();
                    SkillSounds.BALL_LIGHTNING_BLAST.play(level, position);
                    var impactRadius = phase.range * Skills.BALL_LIGHTNING.get().scaledRange(player, 5.0f);
                    if (phase != ForcedEvolution.Phase.OFF) burst(level, position, impactRadius);
                    var entities = MathUtil.getEntitiesInSphereByHP(level, position, impactRadius,
                            e -> isValidTarget(player, e));
                    var damageSource = phase.source(SkillDamageSource.of(player, Skills.BALL_LIGHTNING.get()));
                    var system = AbilitySystemServer.getSystem(player);
                    for (var entity : entities) {
                        var hurt = DamageComposition.hurt(entity, level, damageSource,
                                calculateImpactDamage(
                                        entity.getMaxHealth(),
                                        1.0f,
                                        system.getPlayerDamageMultiplier(player.getUUID()) * phase.damage
                                ), entity.getMaxHealth() * IMPACT_DAMAGE.maxHealthRatio());
                        if (hurt) {
                            QuantumUtil.enableQuantum(entity, 0.5f, 0x3366FF);
                        }
                    }
                    if (proficiencyMilestone >= 3) {
                        SkillSounds.BALL_LIGHTNING_SPLIT.play(level, position);
                        AbilitySystemServer.registerContext(new MiniContext(player, phase, position,
                                new Vec3(1, 0.15, 0).normalize()));
                        AbilitySystemServer.registerContext(new MiniContext(player, phase, position,
                                new Vec3(-1, 0.15, 0).normalize()));
                    }
                    end();
                }
            }

            private static final class MiniContext extends ServerContext {
                private final LightOrb orb;
                private Vec3 position;
                private Vec3 velocity;
                private int ticks;
                private boolean ended;

                private final ForcedEvolution.Phase phase;

                private MiniContext(ServerPlayer player, ForcedEvolution.Phase phase, Vec3 position, Vec3 direction) {
                    super(player);
                    this.phase = phase;
                    this.position = position;
                    velocity = direction.scale(0.8);
                    orb = new LightOrb(player.level(), 100, 0.08f, () -> {
                    });
                    orb.setColor(0.25f, 0.55f, 1.0f);
                    orb.setPos(position);
                    player.level().addFreshEntity(orb);
                }

                @SubscribeEvent
                public void onTick(ServerTickEvent.Post ignored) {
                    if (ended || player.hasDisconnected() || !player.isAlive() || ticks++ >= 100) {
                        endMini();
                        return;
                    }
                    var seekRadius = phase.range * Skills.BALL_LIGHTNING.get().scaledRange(player, 24.0f);
                    var targets = MathUtil.getEntitiesInSphereByHP(level(), position, seekRadius,
                            entity -> isValidTarget(player, entity));
                    if (!targets.isEmpty()) {
                        var delta = targets.getFirst().getBoundingBox().getCenter().subtract(position);
                        if (delta.lengthSqr() > 1.0e-8)
                            velocity = velocity.scale(0.75).add(delta.normalize().scale(0.25));
                    }
                    if (velocity.lengthSqr() > 0.96 * 0.96) velocity = velocity.normalize().scale(0.96);
                    position = position.add(velocity);
                    orb.setPos(position);
                    SkillSounds.BALL_LIGHTNING_SEEK.loop(orb);
                    if (!targets.isEmpty() && position.distanceToSqr(targets.getFirst().position()) <= 4.0) {
                        var system = AbilitySystemServer.getSystem(player);
                        var source = phase.source(SkillDamageSource.of(player, Skills.BALL_LIGHTNING.get()).withElectricalChargePoints(1));
                        SkillSounds.BALL_LIGHTNING_SMALL.play(orb);
                        var miniImpactRadius = phase.range * Skills.BALL_LIGHTNING.get().scaledRange(player, 3.0f);
                        if (phase != ForcedEvolution.Phase.OFF) burst(level(), position, miniImpactRadius);
                        for (var target : MathUtil.getEntitiesInSphereByHP(
                                level(), position, miniImpactRadius, entity -> isValidTarget(player, entity))) {
                            DamageComposition.hurt(
                                    target, level(), source, calculateImpactDamage(target.getMaxHealth(),
                                        1.0f,
                                            system.getPlayerDamageMultiplier(player.getUUID()) * phase.damage) * 0.3f,
                                    target.getMaxHealth() * IMPACT_DAMAGE.maxHealthRatio() * 0.3f);
                        }
                        endMini();
                    }
                }

                private void endMini() {
                    if (ended) return;
                    ended = true;
                    SkillSounds.BALL_LIGHTNING_SEEK.stop(orb);
                    orb.discard();
                    unregister();
                }
            }

            private void end() {
                if (ended) return;
                ended = true;
                ACTIVE.remove(player, this);
                unregister();
                visualEntity.discard();
                SkillSounds.BALL_LIGHTNING_SEEK.stop(coreOrb);
                coreOrb.setLifeTime(10);
            }

            private void updateVisuals() {
                List<ArcPath> paths = new ArrayList<>();
                var time = existedTicks * 0.1f;

                for (var i = 0; i < RING_COUNT; i++) {
                    var breath = Mth.sin(time * 0.5f + i * 0.785f);
                    var currentRadius = BASE_SCALE * (1.0f + 0.8f * breath);
                    var rotSpeed = 1f + 0.6f * ((i * 12345L) % 100 / 100f);
                    var seed = 1000L + i * 123L;

                    var ax = ((seed * 31 % 100) / 50f) - 1f;
                    var ay = ((seed * 53 % 100) / 50f) - 1f;
                    var az = ((seed * 17 % 100) / 50f) - 1f;

                    var rotation = new AxisAngle4f(time * rotSpeed + i, ax, ay, az).normalize();
                    addRing(paths, rotation, currentRadius, time, i);
                }

                for (var i = 0; i < 8; i++) {
                    paths.add(new ArcPath(
                            new LinePath(randPos(), randPos()),
                            List.of(
                                    new NoiseFieldModifier(NOISE_STR, 0.5f, 0.2f, 10086L + i * 100L),
                                    new TaperModifier(TAPER_CURVE, 1.0f)
                            ),
                            1.8f,
                            List.of()
                    ));
                }

                var branchCount = MathUtil.RANDOM.nextInt(1, 4);
                for (var i = 0; i < branchCount; i++) {
                    if (MathUtil.RANDOM.nextFloat() < 0.6f) {
                        var r = 2.0 + Math.abs(MathUtil.RANDOM.nextGaussian() * 4.0);
                        if (r <= 6f) {
                            var ang = Math.random() * 6.28;
                            var target = position.add(r * Mth.cos(ang), MathUtil.RANDOM.nextDouble(-2, 2), r * Mth.sin(ang));
                            paths.add(new ArcPath(
                                    new LinePath(position.toVector3f(), target.toVector3f()),
                                    List.of(
                                            new HelixModifier(0.15f, 1.0f, 0),
                                            new JaggedModifier(2f, 4, MathUtil.RANDOM.nextLong()),
                                            new TaperModifier(TAPER_CURVE, 1.0f)
                                    ),
                                    2.5f,
                                    generateRandomBranches()
                            ));
                        }
                    }
                }
                visualEntity.setArcPaths(paths);
            }

            private void addRing(List<ArcPath> paths, AxisAngle4f rot, float radius, float time, int seedIndex) {
                var q = new Quaternionf(rot);
                for (var i = 0; i < RING_SEGMENTS; i++) {
                    var a1 = (float) (i * 6.28 / RING_SEGMENTS);
                    var a2 = (float) ((i + 1) * 6.28 / RING_SEGMENTS);

                    var p1 = new Vector3f(Mth.cos(a1) * radius, 0, Mth.sin(a1) * radius)
                            .rotate(q).add(position.toVector3f());
                    var p2 = new Vector3f(Mth.cos(a2) * radius, 0, Mth.sin(a2) * radius)
                            .rotate(q).add(position.toVector3f());

                    var tangent = new Vector3f(p2).sub(p1).normalize();

                    paths.add(new ArcPath(
                            new LinePath(p1, p2),
                            List.of(
                                    new HelixModifier(0.15f, 1.0f, time * 5.0f + seedIndex),
                                    new JaggedModifier(0.4f, 2, 100L + seedIndex + i),
                                    new TaperModifier(TAPER_CURVE, 1.0f)
                            ),
                            2f,
                            generateSmallAngleBranches(tangent)
                    ));
                }
            }

            private List<Branch> generateSmallAngleBranches(Vector3f mainTangent) {
                List<Branch> branches = new ArrayList<>();
                if (MathUtil.RANDOM.nextFloat() < 0.6f) {
                    var angle = MathUtil.RANDOM.nextFloat() * 0.1f;
                    var rotAxis = generateOrthoVector(mainTangent);
                    var branchDir = new Vector3f(mainTangent).rotateAxis(angle, rotAxis.x, rotAxis.y, rotAxis.z)
                            .normalize().mul(0.7f * 0.4f);

                    var mainBranchPath = new ArcPath(
                            new LinePath(new Vector3f(), branchDir),
                            List.of(
                                    new JaggedModifier(0.4f, 3, MathUtil.RANDOM.nextLong()),
                                    new TaperModifier(TAPER_CURVE, 1.0f)
                            ),
                            0.6f,
                            List.of()
                    );
                    branches.add(new Branch(0.3f + MathUtil.RANDOM.nextFloat() * 0.4f, mainBranchPath));

                    if (MathUtil.RANDOM.nextFloat() < 0.5f) {
                        var subBranchProgress = 0.4f + MathUtil.RANDOM.nextFloat() * 0.4f;
                        var subRotAxis = generateOrthoVector(branchDir);
                        var subAngle = 0.1f + MathUtil.RANDOM.nextFloat() * 0.2f;
                        var subDir = new Vector3f(branchDir).rotateAxis(subAngle, subRotAxis.x, subRotAxis.y, subRotAxis.z)
                                .normalize().mul(0.7f * 0.2f);

                        var subBranchPath = new ArcPath(
                                new LinePath(new Vector3f(), subDir),
                                List.of(
                                        new JaggedModifier(0.3f, 2, MathUtil.RANDOM.nextLong()),
                                        new TaperModifier(TAPER_CURVE, 1.0f)
                                ),
                                0.3f,
                                List.of()
                        );
                        branches.add(new Branch(subBranchProgress, subBranchPath));
                    }
                }
                return branches;
            }

            private List<Branch> generateRandomBranches() {
                List<Branch> branches = new ArrayList<>();
                if (MathUtil.RANDOM.nextFloat() < 0.3f) {
                    var count = 1 + MathUtil.RANDOM.nextInt(2);
                    for (var i = 0; i < count; i++) {
                        var dir = new Vector3f(
                                (float) MathUtil.RANDOM.nextGaussian(),
                                (float) MathUtil.RANDOM.nextGaussian(),
                                (float) MathUtil.RANDOM.nextGaussian()
                        ).normalize().mul(2.0f);

                        branches.add(new Branch(
                                0.2f + MathUtil.RANDOM.nextFloat() * 0.6f,
                                new ArcPath(
                                        new LinePath(new Vector3f(), dir),
                                        List.of(new JaggedModifier(0.6f, 2, MathUtil.RANDOM.nextLong())),
                                        0.8f,
                                        List.of()
                                )
                        ));
                    }
                }
                return branches;
            }

            private Vector3f randPos() {
                var r = (float) (BASE_SCALE * 0.6f * Math.cbrt(MathUtil.RANDOM.nextDouble()));
                var theta = (float) (MathUtil.RANDOM.nextDouble() * 6.28);
                var phi = (float) Math.acos(2 * MathUtil.RANDOM.nextDouble() - 1);
                return position.toVector3f().add(
                        r * Mth.sin(phi) * Mth.cos(theta),
                        r * Mth.sin(phi) * Mth.sin(theta),
                        r * Mth.cos(phi)
                );
            }

            private Vector3f generateOrthoVector(Vector3f input) {
                var randomVec = new Vector3f((float) Math.random(), (float) Math.random(), (float) Math.random());
                var ortho = new Vector3f(input).cross(randomVec).normalize();
                if (ortho.lengthSquared() < 0.001f) {
                    ortho = new Vector3f(input).cross(new Vector3f(0, 1, 0)).normalize();
                }
                return ortho;
            }

            private enum BehaviorState {
                START,
                ROAMING,
                TRACK,
                STAY,
                SLIDE,
                DASH
            }
        }
    }

    public static final class ActivatePacket implements Serverbound {
        public static final ActivatePacket INSTANCE = new ActivatePacket();
        public static final StreamCodec<ByteBuf, ActivatePacket> CODEC = StreamCodec.unit(INSTANCE);

        private ActivatePacket() {
        }
    }
}
