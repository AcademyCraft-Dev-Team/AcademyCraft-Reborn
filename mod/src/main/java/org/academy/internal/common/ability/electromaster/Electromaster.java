package org.academy.internal.common.ability.electromaster;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.academy.AcademyCraft;
import org.academy.api.client.render.graph.registry.PropertySpec;
import org.academy.api.client.render.graph.type.Value;
import org.academy.api.client.render.vfxgraph.curve.CurveEmission;
import org.academy.api.client.render.vfxgraph.model.VfxBlock;
import org.academy.api.client.render.vfxgraph.nodes.PortValueSource;
import org.academy.api.client.render.vfxgraph.nodes.VfxBlockRegistrationEvent;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.shape.SurfaceProjector;
import org.academy.api.client.render.vfxgraph.sim.ParticleBuffer;
import org.academy.api.client.render.vfxgraph.sim.SimNode;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.AbilityResourceSpec;
import org.academy.api.common.ability.SyncTypes;
import org.academy.api.common.ability.development.AbilityDevelopmentProfiles;
import org.academy.api.common.damage.DamageComposition;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.damage.TrueHealthDamageSource;
import org.academy.api.common.entitycontrol.MobGoalAccess;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.render.camera.CameraShakeManager;
import org.academy.internal.client.render.effect.FrameContext;
import org.academy.internal.client.render.effect.TickingVfx;
import org.academy.internal.client.render.effect.VfxContexts;
import org.academy.internal.client.render.vfxgraph.arc.ArcCurve;
import org.academy.internal.client.render.vfxgraph.arc.ArcCurveBuilder;
import org.academy.internal.client.render.vfxgraph.arc.ArcGroups;
import org.academy.internal.common.ability.electromaster.skills.lv5.LightningStorm;
import org.academy.internal.common.ability.electromaster.skills.lv5.Thunderclap;
import org.academy.internal.common.ability.electromaster.skystrike.SkyStrikeProfile;
import org.academy.internal.common.ability.electromaster.skystrike.SkyStrikeVisualPacket;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.ability.IronSandResourceManager;
import org.academy.internal.server.ability.electromaster.IronSandResourceService;
import org.academy.internal.server.entity.SurvivalDefense;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import java.lang.ref.WeakReference;
import java.util.*;
import static org.academy.api.client.render.vfxgraph.VfxNoise.unit;
import static org.academy.api.client.render.vfxgraph.nodes.VfxBlockTypes.type;
import static org.academy.internal.client.render.vfxgraph.arc.ElectricArcEmitter.*;

public final class Electromaster extends AbilityCategory {
    public static final int PARALYSIS_TICKS = 10;
    public static final int INTERRUPTION_MIN_TICKS = 10;
    public static final int INTERRUPTION_MAX_TICKS = 20;
    public static final int CHARGE_TIMEOUT_TICKS = 100;
    private static final ResourceLocation PARALYSIS_SPEED = ResourceLocation.fromNamespaceAndPath("academy", "electrical_paralysis");
    private static @Nullable IronSandResourceService resourceService;
    private final Map<UUID, ChargeState> charges = new HashMap<>();

    public Electromaster() {
        super(0.1F, AbilityDevelopmentProfiles.ELECTROMASTER);
    }

    public static long now(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return 0L;
        return level.getServer().getTickCount();
    }

    public static int chargePoints(String skill) {
        return switch (skill) {
            case "lightning_nova", "thunder_lance" -> 2;
            case "railgun", "thunderclap", "ball_lightning" -> 3;
            default -> 1;
        };
    }

    private static boolean discharge(LivingEntity target, @Nullable DamageSource cause, int count) {
        var level = (ServerLevel) target.level();
        DamageSource source;
        if (cause instanceof SkillDamageSource skillSource && cause.getEntity() instanceof ServerPlayer owner) {
            source = SkillDamageSource.of(owner, skillSource.getSkill(), DamageTypes.ELECTRO_DAMAGE)
                    .withElectricalChargePoints(0).withoutHostilityMark();
        } else {
            source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                    .getOrThrow(DamageTypes.ELECTRO_DAMAGE),
                    cause == null ? null : cause.getDirectEntity(), cause == null ? null : cause.getEntity());
        }
        var before = CTAEntityActuallyHurt.readTrueHealth(target);
        if (target.isInvulnerableTo(source)
                || SurvivalDefense.applyHealthReadGuard(target, 0.0f) >= before
                || EntityControlApi.clampHealthWrite(target, 0.0f) >= before) return false;
        var settings = level.getServer().getAcademyCraftServer()
                .getAbilityConfig().electromaster;
        var damage = settings.paralysisDamage(target.getMaxHealth());
        if (damage <= 0.0f) return true;
        var total = (float) Math.min(Float.MAX_VALUE, (double) damage * count);
        var dischargeSource = TrueHealthDamageSource.of(source);
        var maximumHealthPart = damage > settings.paralysisDamage(0.0f) ? total : 0.0f;
        var accepted = DamageComposition.withMaximumHealthPart(target, dischargeSource, maximumHealthPart,
                () -> SkillDamageUtil.applyVerifiedTrueHealth(target, dischargeSource, total));
        return accepted && CTAEntityActuallyHurt.readTrueHealth(target) < before;
    }

    @SuppressWarnings("unchecked")
    private static void interrupt(LivingEntity target) {
        target.stopUsingItem();
        if (target instanceof ServerPlayer player) AbilitySystemServer.getSystem(player).interruptActiveSkills(player);
        if (target instanceof Mob mob) {
            if (mob instanceof MobGoalAccess access) access.academy$stopAutonomousGoals();
            ((Brain<LivingEntity>) mob.getBrain()).stopAll((ServerLevel) mob.level(), mob);
            mob.getNavigation().stop();
        }
    }

    private static void syncParalysis(LivingEntity target) {
        var speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && !speed.hasModifier(PARALYSIS_SPEED)) {
            speed.addTransientModifier(new AttributeModifier(PARALYSIS_SPEED, -0.8,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void syncItemCooldowns(LivingEntity target, ChargeState state) {
        if (target instanceof ServerPlayer player) {
            for (var index = 0; index < player.getInventory().getContainerSize(); index++) {
                var stack = player.getInventory().getItem(index);
                if (stack.isEmpty()) continue;
                var cooldowns = player.getCooldowns();
                var group = stack.getItem();
                var current = cooldowns.cooldowns.get(group);
                var end = current == null ? cooldowns.tickCount : current.endTime;
                var remaining = (int) Math.max(0L, state.interruptedUntil - now(target));
                if (end - cooldowns.tickCount >= remaining) continue;
                cooldowns.addCooldown(group, remaining);
                state.cooldownEnds.put(group, cooldowns.tickCount + remaining);
            }
        }
    }

    private static void clearParalysis(LivingEntity target, ChargeState state) {
        var speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(PARALYSIS_SPEED);
        state.paralyzedUntil = 0;
    }

    private static void clearInterruption(LivingEntity target, ChargeState state) {
        if (target instanceof ServerPlayer player) {
            var cooldowns = player.getCooldowns();
            state.cooldownEnds.forEach((group, ownEnd) -> {
                var current = cooldowns.cooldowns.get(group);
                if (current != null && current.endTime == ownEnd) {
                    cooldowns.removeCooldown(group);
                }
            });
        }
        state.cooldownEnds.clear();
        state.interruptedUntil = 0;
    }

    public static IronSandResourceService resourceService() {
        return Objects.requireNonNull(resourceService);
    }

    public int electricalCharge(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel)) return 0;
        var state = charges.get(target.getUUID());
        return state != null && state.target.get() == target && now(target) < state.chargeExpires ? state.points : 0;
    }

    public boolean isParalyzed(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel)) return false;
        var state = charges.get(target.getUUID());
        return state != null && state.target.get() == target && now(target) < state.paralyzedUntil;
    }

    public int electricalInterruptionTicks(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel)) return 0;
        var state = charges.get(target.getUUID());
        return state != null && state.target.get() == target
                ? (int) Math.max(0L, state.interruptedUntil - now(target)) : 0;
    }

    public boolean blocksMobAttack(LivingEntity attacker) {
        return attacker instanceof Mob && electricalInterruptionTicks(attacker) > 0;
    }

    public boolean blocksOutgoingDamage(DamageSource source) {
        var owner = source.getEntity();
        if (owner == null && source.getDirectEntity() instanceof Projectile projectile) {
            owner = projectile.getOwner();
        }
        if (owner == null) owner = source.getDirectEntity();
        return owner instanceof LivingEntity attacker && blocksMobAttack(attacker);
    }

    public float outgoingDamage(DamageSource source, float damage) {
        if (blocksOutgoingDamage(source)) return 0.0f;
        return source.getEntity() instanceof LivingEntity attacker && isParalyzed(attacker)
                ? damage * 0.8f : damage;
    }

    public void onDamageCompleted(LivingEntity target, DamageContainer hit, float healthDamage) {
        if (!(hit.getSource() instanceof SkillDamageSource source) || !(healthDamage > 0.0f)) return;
        addCharge(target, source.electricalChargePoints() >= 0
                ? source.electricalChargePoints()
                : chargePoints(source.getSkill().getKey().getPath()), source);
    }

    public int addCharge(LivingEntity target, int points) {
        return addCharge(target, points, null);
    }

    public int addCharge(LivingEntity target, int points, @Nullable DamageSource cause) {
        if (!(target.level() instanceof ServerLevel) || !target.isAlive() || points <= 0
                || target instanceof Player player && DamageTypes.isImmunePlayer(player)) return 0;
        var state = charges.computeIfAbsent(target.getUUID(), unused -> new ChargeState(target));
        var now = now(target);
        if (now >= state.chargeExpires) state.points = 0;
        var sum = (long) state.points + points;
        var discharges = (int) Math.min(Integer.MAX_VALUE, sum / 5L);
        state.points = (int) (sum % 5L);
        state.chargeExpires = now + CHARGE_TIMEOUT_TICKS;
        if (discharges > 0) {
            var duration = INTERRUPTION_MIN_TICKS + target.getRandom().nextInt(
                    INTERRUPTION_MAX_TICKS - INTERRUPTION_MIN_TICKS + 1);
            if (!discharge(target, cause, discharges)) return 0;
            if (!target.isAlive()) return discharges;
            SkillSounds.ARC_GENERATE_OVERLOAD.play(target);
            state.paralyzedUntil = now + PARALYSIS_TICKS;
            state.interruptedUntil = Math.max(state.interruptedUntil, now + duration);
            interrupt(target);
            syncParalysis(target);
            syncItemCooldowns(target, state);
        }
        return discharges;
    }

    public void tick(MinecraftServer server) {
        for (var entry : List.copyOf(charges.entrySet())) {
            var state = entry.getValue();
            var target = state.target.get();
            if (target == null) {
                charges.remove(entry.getKey());
                continue;
            }
            if (target.level().getServer() != server) continue;
            if (!target.isAlive() || target.isRemoved()) {
                clearParalysis(target, state);
                clearInterruption(target, state);
                charges.remove(entry.getKey());
                continue;
            }
            if (state.paralyzedUntil > 0 && now(target) >= state.paralyzedUntil) clearParalysis(target, state);
            else if (state.paralyzedUntil > 0) syncParalysis(target);
            if (state.interruptedUntil > 0 && now(target) >= state.interruptedUntil) clearInterruption(target, state);
            else if (state.interruptedUntil > 0) {
                interrupt(target);
                target.setJumping(false);
                target.setDeltaMovement(0.0, Math.min(0.0, target.getDeltaMovement().y), 0.0);
                syncItemCooldowns(target, state);
            }
            if (now(target) >= state.chargeExpires && state.paralyzedUntil == 0 && state.interruptedUntil == 0)
                charges.remove(entry.getKey());
        }
    }

    public void leave(LivingEntity target) {
        var state = charges.remove(target.getUUID());
        if (state != null) {
            clearParalysis(target, state);
            clearInterruption(target, state);
        }
    }

    public void stop() {
        charges.values().forEach(state -> {
            var target = state.target.get();
            if (target != null) {
                clearParalysis(target, state);
                clearInterruption(target, state);
            }
        });
        charges.clear();
    }

    @Override
    public Optional<AbilityResourceSpec> getResourceSpec() {
        return Optional.of(AbilityResourceSpec.fixed(100));
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        var system = context.getAcademyCraftServer().getAbilitySystemServer();
        var ledger = new IronSandResourceManager(system.getPlayerDataManager(), system.getPlayerCPManager(),
                system.getSyncManager());
        system.bindSubsystem(ledger, SyncTypes.IRON_SAND_RESOURCE, () -> {
            if (resourceService == ledger) resourceService = null;
        });
        system.registerResourceLedger(this, ledger);
        resourceService = ledger;
    }

    @Override
    public Optional<ResourceKey<DamageType>> getDefaultDamageType() {
        return Optional.of(DamageTypes.ELECTRO_DAMAGE);
    }

    @Override
    public ResourceLocation getIcon() {
        return R.textures.ability.electromaster.icon;
    }

    @Override
    public String getDisplayName() {
        return "Electromaster";
    }

    private static final class ChargeState {
        final WeakReference<LivingEntity> target;
        final Map<Item, Integer> cooldownEnds = new HashMap<>();
        int points;
        long chargeExpires;
        long paralyzedUntil;
        long interruptedUntil;

        ChargeState(LivingEntity target) {
            this.target = new WeakReference<>(target);
        }
    }

    public static final class Client {
        private static boolean skyStrikeRegistered;

        private Client() {
        }

        public static void registerSkyStrike() {
            if (skyStrikeRegistered) return;
            skyStrikeRegistered = true;
            SkyStrikeVisualPacket.initClient();
        }

        public enum SkyStrikeDetail {
            FULL,
            REDUCED,
            COLUMN_ONLY
        }

        @EventBusSubscriber(Dist.CLIENT)
        public static final class GraphBlocks {
            private GraphBlocks() {
            }

            @SubscribeEvent
            public static void register(VfxBlockRegistrationEvent event) {
                var metadata = event.metadata();
                var blocks = event.blocks();
                metadata.register(type("vfx.block.ball_lightning", "spawn", "Ball Lightning Shell and Filaments",
                        BallLightningArcEmitter.properties()));
                blocks.register("vfx.block.ball_lightning", BallLightningArcEmitter::create);
                metadata.register(type("vfx.block.iron_sand", "spawn", "Iron Sand / Granular Field and Embedded Currents",
                        IronSandEmitter.properties()));
                blocks.register("vfx.block.iron_sand", IronSandEmitter::create);
            }
        }

        private static final class BallLightningArcEmitter {
            private BallLightningArcEmitter() {
            }

            public static List<PropertySpec> properties() {
                return List.of(number("radius", 0.2f), number("ring_count", 8), number("ring_segments", 12),
                        number("branch_count", 4), number("opacity", 1), number("detail", 1));
            }

            public static SimNode create(VfxBlock block, PortValueSource ports) {
                var group = ArcGroups.next();
                float[] epoch = {Float.NaN};
                return (buffer, ctx) -> {
                    ctx.arcs().removeGroup(group);
                    var time = time(ctx, epoch);
                    var opacity = value(block, ctx, "opacity", 1, 0, 1);
                    if (opacity <= 0.001f) return;
                    var detail = value(block, ctx, "detail", 1, 0, 1);
                    var radius = value(block, ctx, "radius", 0.2f, 0.01f, 8);
                    var ringCount = Math.max(1, Math.round(value(block, ctx, "ring_count", 8, 1, 16) * detail));
                    var ringSegments = Math.max(6, Math.round(value(block, ctx, "ring_segments", 12, 6, 32) * detail));
                    var branchCount = Math.round(value(block, ctx, "branch_count", 4, 0, 12) * detail);
                    var seed = (long) ctx.paramFloat("seed", 42);
                    var out = new CurveEmission(ctx.arcs(), group, 128, 128, "electricity");
                    var random = new Random(seed);

                    for (var i = 0; i < ringCount; i++) {
                        var breath = Mth.sin(time * 0.5f + i * 0.785f);
                        var ringRadius = radius * (1f + 0.8f * breath);
                        var rotSpeed = 1f + 0.6f * ((i * 12345L) % 100 / 100f);
                        var theta = time * rotSpeed + i;
                        var phi = i * 2.399963f;
                        var nx = Mth.cos(theta) * Mth.sin(phi);
                        var ny = Mth.cos(phi);
                        var nz = Mth.sin(theta) * Mth.sin(phi);
                        var ringSeed = seed + 1000L + i * 123L;
                        ArcCurveBuilder.ring(out, 0, 0, 0, nx, ny, nz, ringRadius, ringSegments,
                                radius * 0.12f, 0.12f, 0.48f, 1f, opacity * 0.48f, 1f, ringSeed);
                        ArcCurveBuilder.ring(out, 0, 0, 0, nx, ny, nz, ringRadius, ringSegments,
                                radius * 0.035f, 0.78f, 0.94f, 1f, opacity * 0.92f, 1f, ringSeed + 1);
                    }

                    for (var i = 0; i < branchCount; i++) {
                        var theta = random.nextDouble() * Mth.TWO_PI;
                        var phi = Math.acos(2 * random.nextDouble() - 1);
                        var distance = radius * (2f + random.nextDouble() * 4f);
                        var ex = (float) (distance * Math.sin(phi) * Math.cos(theta));
                        var ey = (float) (distance * Math.cos(phi));
                        var ez = (float) (distance * Math.sin(phi) * Math.sin(theta));
                        ArcCurveBuilder.blueWhiteLine(out, 0, 0, 0, ex, ey, ez,
                                radius * 0.12f, 8, opacity, 1f, seed + i * 211L,
                                2, 2, 1.2f, 0.35f, 0.4f);
                    }
                };
            }
        }

        private static final class IronSandEmitter {
            private IronSandEmitter() {
            }

            public static List<PropertySpec> properties() {
                return List.of(number("form", 0), number("radius", 2), number("count", 2600),
                        number("grain_size", 0.065f), number("band_width", 0.32f), number("height", 2.1f),
                        number("speed", 1.4f), number("duration", 0.65f), number("opacity", 1),
                        number("detail", 1), number("arc_count", 7), number("arc_width", 0.015f), number("source_elevation", 0));
            }

            public static SimNode create(VfxBlock block, PortValueSource ports) {
                var group = ArcGroups.next();
                float owner = group;
                float[] epoch = {Float.NaN};
                var point = new Vector3f();
                var path = new ArcCurve();
                var grains = new Grains();
                return (buffer, ctx) -> {
                    for (var i = buffer.count() - 1; i >= 0; i--) if (buffer.mass(i) == owner) buffer.kill(i);
                    ctx.arcs().removeGroup(group);
                    var t = time(ctx, epoch);
                    var form = Math.round(value(block, ctx, "form", 0, 0, 3));
                    var duration = value(block, ctx, "duration", 0.65f, 0.1f, 4);
                    var fade = value(block, ctx, "opacity", 1, 0, 1);
                    if (form == 1 || form == 2) fade *= 1 - smooth((t / duration - 0.65f) / 0.35f);
                    if (fade < 0.001f) return;
                    var radius = value(block, ctx, "radius", 2, 0.1f, 64);
                    var size = value(block, ctx, "grain_size", 0.065f, 0.008f, 0.5f);
                    var band = value(block, ctx, "band_width", 0.32f, 0.01f, 3);
                    var height = value(block, ctx, "height", 2.1f, 0.1f, 12);
                    var speed = value(block, ctx, "speed", 1.4f, 0, 8);
                    var elevation = value(block, ctx, "source_elevation", 0, -1, 1);
                    var lift = form == 1 ? smooth(t / 0.09f) * (1 - smooth((t / duration - 0.48f) / 0.52f)) : 0;
                    var tilt = form == 1 ? (float) Math.asin(elevation) * lift : 0f;
                    float tiltCos = (float) Math.cos(tilt), tiltSin = (float) Math.sin(tilt);
                    var progress = form == 2 ? smooth(t / duration) : 0f;
                    var detail = value(block, ctx, "detail", 1, 0.15f, 1);
                    var count = Math.min(buffer.remainingSpawns(), Math.round(value(block, ctx, "count", 2600, 32, 6000) * detail));
                    var seed = (long) ctx.paramFloat("seed", 42);
                    var data = grains.prepare(seed, count);
                    var layer = ParticleBuffer.layerByte("iron_sand");
                    for (var n = 0; n < count; n++) {
                        int at = n * Grains.STRIDE;
                        float u = data[at], v = data[at + 1], w = data[at + 2];
                        position(form, u, v, w, t, lift, progress, radius, band, height, speed, point);
                        if (form == 1) orientGuard(point, tiltCos, tiltSin);
                        var i = buffer.spawn();
                        buffer.setMass(i, owner);
                        buffer.setLayer(i, layer);
                        buffer.setPosition(i, point.x, point.y, point.z);
                        var metal = data[at + 3];
                        buffer.setColor(i, metal, metal, metal, fade * (0.78f + v * 0.22f));
                        buffer.setSize(i, size * data[at + 4]);
                        buffer.setRotation(i, u * 31 + t * (v - 0.5f) * 3);
                        buffer.setLifetime(i, 100);
                    }
                    var arcs = Math.round(value(block, ctx, "arc_count", 7, 0, 20) * detail);
                    var width = value(block, ctx, "arc_width", 0.015f, 0.001f, 0.12f);
                    var frameSeed = seed + (long) (t * 18) * 911;
                    for (var a = 0; a < arcs; a++) {
                        var start = unit(frameSeed, a + 101);
                        var span = form == 2 ? 0.20f : form == 1 ? 0.26f : 0.065f;
                        path.clearPoints();
                        for (var p = 0; p <= 18; p++) {
                            var f = p / 18f;
                            var u = form == 1 || form == 2 ? Math.clamp(start + span * f, 0, 1) : (start + span * f) % 1;
                            var v = form == 1 ? Math.clamp(0.12f + unit(frameSeed, a + 210) * 0.60f
                                    + f * 0.18f + (unit(frameSeed + a * 37L, p) - 0.5f) * 0.035f, 0, 1)
                                    : 0.5f + (unit(frameSeed + a * 37L, p) - 0.5f) * 0.3f;
                            position(form, u, v, form == 3 ? (a % 6 + 0.5f) / 6 : 0.5f,
                                    t, lift, progress, radius, band, height, speed, point);
                            if (form == 1) orientGuard(point, tiltCos, tiltSin);
                            var jitter = (unit(frameSeed + a * 53L, p + 30) - 0.5f) * 0.07f;
                            path.addPoint(point.x, point.y + jitter, point.z,
                                    width * (0.12f + (float) Math.sin(f * Math.PI)), 0);
                        }
                        emit(ctx, path, group, frameSeed + a, fade * 0.8f);
                    }
                };
            }

            private static Vector3f position(int form, float u, float v, float w, float time, float lift, float progress,
                                             float radius, float band, float height, float speed, Vector3f result) {
                float angle, r, y;
                if (form == 1) {
                    angle = (u - 0.5f) * 1.18f;
                    r = radius - lift * (0.43f + 0.16f * (float) Math.sin(v * Math.PI)) + (w - 0.5f) * band;
                    var crown = 0.72f + 0.28f * (float) Math.sin(u * Math.PI);
                    y = 0.13f + lift * (0.10f + v * height * crown) + (1 - lift) * v * 0.20f;
                    y += (float) Math.sin(u * 35 + time * 24) * 0.035f * lift;
                } else if (form == 2) {
                    angle = (float) Math.toRadians(-60 + 120 * progress - (1 - u) * 24);
                    r = 0.45f + u * (radius - 0.45f);
                    y = 1 + (float) Math.sin(u * 11 - time * 25) * 0.09f + (v - 0.5f) * band;
                    r += (w - 0.5f) * band;
                } else if (form == 3) {
                    var stream = Math.min(5, (int) (w * 6));
                    angle = u * (float) (Math.PI * 2) + time * speed * (stream % 2 == 0 ? 1 : -1);
                    r = radius * (0.23f + stream * 0.15f) + (v - 0.5f) * band;
                    y = 0.65f + (float) Math.sin(angle * 2 + stream) * height * 0.24f + v * height * 0.32f;
                } else {
                    angle = u * (float) (Math.PI * 2) + time * speed;
                    var curl = angle * 9 - time * 5;
                    r = radius + (v - 0.5f) * band + (float) Math.sin(curl + w * 6.28f) * 0.035f;
                    y = 0.10f + w * 0.22f + (float) Math.sin(curl) * 0.045f;
                }
                return result.set((float) Math.sin(angle) * r, y, (float) Math.cos(angle) * r);
            }

            private static float smooth(float x) {
                x = Math.clamp(x, 0, 1);
                return x * x * (3 - 2 * x);
            }

            private static Vector3f orientGuard(Vector3f point, float c, float s) {
                var y = point.y - 1.1f;
                return point.set(point.x, 1.1f + y * c + point.z * s, point.z * c - y * s);
            }

            private static final class Grains {
                private static final int STRIDE = 5;
                private long seed;
                private int prepared;
                private float[] data = new float[0];

                float[] prepare(long seed, int count) {
                    if (this.seed != seed) {
                        this.seed = seed;
                        prepared = 0;
                    }
                    if (data.length < count * STRIDE) data = Arrays.copyOf(data, count * STRIDE);
                    for (; prepared < count; prepared++) {
                        int at = prepared * STRIDE;
                        int index = prepared * 7;
                        data[at] = unit(seed, index);
                        data[at + 1] = unit(seed, index + 1);
                        data[at + 2] = unit(seed, index + 2);
                        data[at + 3] = 0.42f + unit(seed, index + 3) * 0.58f;
                        data[at + 4] = 0.45f + unit(seed, index + 4) * 0.9f;
                    }
                    return data;
                }
            }
        }

        public static final class SkyStrike {
            public static void spawn(Vec3 impact, long seed, SkyStrikeProfile profile) {
                spawn(impact, seed, profile, profile.ringEndRadius());
            }

            public static void spawn(Vec3 impact, long seed, SkyStrikeProfile profile, float radius) {
                var minecraft = Minecraft.getInstance();
                if (minecraft.level == null) return;
                var cameraPos = minecraft.gameRenderer.getMainCamera().getPosition();
                var distance = cameraPos.distanceTo(impact);
                if (!Double.isFinite(distance) || distance > SkyStrikeVisualPacket.BROADCAST_RANGE + 1.0) return;

                var detail = distance <= 48.0
                        ? SkyStrikeDetail.FULL
                        : distance <= 96.0
                        ? SkyStrikeDetail.REDUCED
                        : SkyStrikeDetail.COLUMN_ONLY;
                var flashSetting = profile == SkyStrikeProfile.THUNDERCLAP
                        ? Thunderclap.Client.CONFIG.getFlashIntensity()
                        : LightningStorm.Client.CONFIG.getFlashIntensity();
                var shakeSetting = profile == SkyStrikeProfile.THUNDERCLAP
                        ? Thunderclap.Client.CONFIG.getShakeIntensity()
                        : LightningStorm.Client.CONFIG.getShakeIntensity();
                var feedbackAttenuation = distanceAttenuation(distance, profile.feedbackRange());
                var shakeAttenuation = distanceAttenuation(distance, profile.shakeRange());
                VfxContexts.register(new SkyStrikeEffect(
                        impact,
                        seed,
                        profile,
                        radius,
                        detail,
                        flashSetting,
                        feedbackAttenuation
                ));
                CameraShakeManager.add(new CameraShakeManager.Shake(
                        seed,
                        profile.shakeDegrees() * CameraShakeManager.clampUnit(shakeAttenuation)
                                * CameraShakeManager.clampUnit(shakeSetting),
                        profile.shakeDurationTicks(),
                        profile.shakeCapDegrees()));
            }

            static float distanceAttenuation(double distance, double range) {
                if (!Double.isFinite(distance) || !Double.isFinite(range) || range <= 0.0) return 0.0f;
                return (float) Mth.clamp(1.0 - Math.max(0.0, distance) / range, 0.0, 1.0);
            }

            @SubscribeEvent
            public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
                clear();
            }

            @SubscribeEvent
            public static void onLevelUnload(LevelEvent.Unload event) {
                if (!event.getLevel().isClientSide()) return;
                clear();
            }

            private static void clear() {
                CameraShakeManager.clear();
                SkyStrikeEffect.clearConcurrency();
            }
        }

        public static final class SkyStrikeEffect implements TickingVfx {
            private static final int MAX_DETAILED_EFFECTS = 12;
            private static final int FULL_SURFACE_BUDGET = 4;
            private static final ResourceLocation FLASH_ASSET = ResourceLocation.fromNamespaceAndPath(
                    AcademyCraft.MOD_ID, "vfxgraph/sky_strike_flash");
            private static final Set<SkyStrikeEffect> ACTIVE = new HashSet<>();
            private static int activeDetailedEffects;
            private final SkyStrikeProfile profile;
            private final float flashIntensity;
            private final float feedbackAttenuation;
            private final boolean detailedSlot;
            private final ActiveEffect graph;
            private final ActiveEffect flashGraph;
            private float ageTicks;
            private boolean alive = true;
            private boolean released;

            public SkyStrikeEffect(Vec3 impact, long seed, SkyStrikeProfile profile, float radius,
                                   SkyStrikeDetail requestedDetail, float flashIntensity, float feedbackAttenuation) {
                this.profile = profile;
                this.flashIntensity = clamp01(flashIntensity);
                this.feedbackAttenuation = clamp01(feedbackAttenuation);
                var detail = claimDetail(requestedDetail);
                detailedSlot = detail != SkyStrikeDetail.COLUMN_ONLY;
                var asset = ResourceLocation.fromNamespaceAndPath(AcademyCraft.MOD_ID,
                        profile == SkyStrikeProfile.THUNDERCLAP
                                ? "vfxgraph/sky_strike_thunderclap" : "vfxgraph/sky_strike_storm");
                var position = new Vector3f((float) impact.x, (float) impact.y, (float) impact.z);
                try {
                    graph = VfxGraphManager.INSTANCE.spawn(asset, position);
                } catch (RuntimeException failure) {
                    releaseSlot();
                    throw failure;
                }
                try {
                    flashGraph = VfxGraphManager.INSTANCE.spawn(FLASH_ASSET, position);
                } catch (RuntimeException failure) {
                    graph.stop();
                    releaseSlot();
                    throw failure;
                }
                ACTIVE.add(this);
                graph.bind("time", () -> Value.of(ageTicks / 20f));
                graph.bind("ground_radius", () -> Value.of(radius));
                graph.bind("seed", () -> Value.of((float) ((seed ^ (seed >>> 32)) & 0xFFFFFFL)));
                graph.bind("detail", () -> Value.of(switch (detail) {
                    case FULL -> 1f;
                    case REDUCED -> 0.45f;
                    case COLUMN_ONLY -> 0f;
                }));
                graph.bind("surface_detail", () -> Value.of(surfaceDetailScale()));
                graph.bind("cloud_opacity", () -> Value.of(profile == SkyStrikeProfile.THUNDERCLAP ? 1f : 0.32f));
                var level = Minecraft.getInstance().level;
                if (level != null) graph.bindSurface("ground", new SkyStrikeTerrain(level, impact));
                graph.setAlwaysVisible(true);
                graph.setMinimumFarPlane(256);
                flashGraph.setAlwaysVisible(true);
                flashGraph.bind("flash_alpha", () -> Value.of(screenAlpha()));
                flashGraph.bind("flash_cap", () -> Value.of(profile.flashCap()));
            }

            private static float surfaceDetailScale() {
                return Math.min(1f, (float) FULL_SURFACE_BUDGET / Math.max(1, activeDetailedEffects));
            }

            private static SkyStrikeDetail claimDetail(SkyStrikeDetail requested) {
                if (requested == SkyStrikeDetail.COLUMN_ONLY) return requested;
                if (activeDetailedEffects >= MAX_DETAILED_EFFECTS) return SkyStrikeDetail.COLUMN_ONLY;
                activeDetailedEffects++;
                return requested;
            }

            static void clearConcurrency() {
                for (var effect : List.copyOf(ACTIVE)) effect.finish();
                activeDetailedEffects = 0;
            }

            private static float clamp01(float value) {
                return Float.isFinite(value) ? Mth.clamp(value, 0, 1) : 0;
            }

            private void finish() {
                alive = false;
                graph.stop();
                flashGraph.stop();
                ACTIVE.remove(this);
                releaseSlot();
            }

            @Override
            public void tick(FrameContext ctx) {
                if (!alive) return;
                if (Float.isFinite(ctx.dt()) && ctx.dt() > 0) ageTicks += Math.min(ctx.dt(), 4);
                if (ageTicks >= profile.lifetimeTicks()) {
                    finish();
                }
            }

            @Override
            public boolean isAlive() {
                return alive;
            }

            @Override
            public void onRemoved() {
                if (alive) finish();
            }

            private float screenAlpha() {
                return profile.flashAlpha() * flashCurve(ageTicks)
                        * flashIntensity * feedbackAttenuation;
            }

            private float flashCurve(float age) {
                var initial = age < profile.flashDurationTicks()
                        ? Mth.square(1f - age / profile.flashDurationTicks()) : 0;
                if (!profile.restrike()) return initial;
                var restrike = Math.max(0, 1f - Math.abs(age - 3f) / 0.65f) * 0.45f;
                return Math.min(1, initial + restrike);
            }

            private void releaseSlot() {
                if (!detailedSlot || released) return;
                released = true;
                activeDetailedEffects = Math.max(0, activeDetailedEffects - 1);
            }
        }

        public static final class SkyStrikeTerrain implements SurfaceProjector {
            private final ClientLevel level;
            private final Vec3 origin;
            private final Map<Long, Float> heights = new HashMap<>();

            SkyStrikeTerrain(ClientLevel level, Vec3 origin) {
                this.level = level;
                this.origin = origin;
            }

            @Override
            public Vector3f project(float x, float y, float z, Vector3f destination) {
                var blockX = (int) Math.floor(origin.x + x);
                var blockZ = (int) Math.floor(origin.z + z);
                var key = ((long) blockX << 32) ^ (blockZ & 0xFFFFFFFFL);
                float ground = heights.computeIfAbsent(key, ignored -> sample(blockX, blockZ));
                return destination.set(x, ground + 0.08f, z);
            }

            private float sample(int x, int z) {
                if (!level.isLoaded(new BlockPos(x, (int) origin.y, z))) return Float.NaN;
                var start = new Vec3(x + 0.5, origin.y + 16, z + 0.5);
                var end = new Vec3(x + 0.5, origin.y - 32, z + 0.5);
                var hit = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.ANY, CollisionContext.empty()));
                return hit.getType() == HitResult.Type.MISS ? Float.NaN : (float) (hit.getLocation().y - origin.y);
            }
        }
    }
}
