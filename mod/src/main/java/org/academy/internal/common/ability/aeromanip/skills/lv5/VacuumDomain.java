package org.academy.internal.common.ability.aeromanip.skills.lv5;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.ability.AbilityResourceUsage;
import org.academy.api.server.ability.AreaQueryService;
import org.academy.api.server.ability.CoordinatedEmpowermentQuery;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.hud.ability.ToggleStatusHud;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.aeromanip.Aeromanip;
import org.academy.internal.common.ability.aeromanip.AeromanipSuffocationRuntime;
import org.academy.internal.common.ability.aeromanip.VacuumVisuals;
import org.academy.internal.common.ability.aeromanip.config.AeromanipConfig;
import org.academy.internal.common.ability.aeromanip.skills.lv2.BreathingBubble;
import org.academy.internal.common.ability.aeromanip.skills.lv4.VortexPull;
import org.academy.internal.common.ability.aeromanip.targeting.AeromanipTargeting;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.network.PacketTypes;
import org.academy.internal.common.sounds.SkillSounds;
import org.academy.internal.common.sounds.SoundEvents;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.server.ability.AbilitySystemServer;
import org.academy.internal.server.damage.AbilityDamageService;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class VacuumDomain extends Skill {
    static final double RADIUS = 50.0;
    static final double MILESTONE_THREE_RADIUS = 100.0;
    static final int BASE_AIR_DRAIN_PER_PULSE = 40;
    static final int MILESTONE_TWO_AIR_DRAIN_PER_PULSE = 60;
    static final int DROWNING_AIR_THRESHOLD = -20;
    private static final int EFFECT_INTERVAL_TICKS = 2;
    private static final int DAMAGE_INTERVAL_TICKS = 10;
    private static final float DAMAGE_FRACTION = 0.05f;

    public VacuumDomain() {
        super(Builder.of(AbilityCategories.AEROMANIP.get())
                .damage()
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .passive()
                .initiallyDisabled()
                .maintenanceCost(80)
                .iterationTicks(20)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.VORTEX_PULL)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5)));
    }

    static double radiusForMilestone(int milestone) {
        return milestone >= 3 ? MILESTONE_THREE_RADIUS : RADIUS;
    }

    static boolean isInsideDomain(Vec3 center, Vec3 target, double radius) {
        return target.distanceToSqr(center) <= radius * radius;
    }

    static int airSupplyAfterPulse(
            int currentAirSupply,
            int maxAirSupply,
            int drain,
            boolean protectedByBreathingBubble
    ) {
        if (protectedByBreathingBubble) return Math.max(0, maxAirSupply);
        return Math.max(DROWNING_AIR_THRESHOLD, currentAirSupply - Math.max(0, drain));
    }

    static boolean shouldDealDamage(int ticks, int airSupply) {
        return ticks > 0 && ticks % DAMAGE_INTERVAL_TICKS == 0
                && airSupply <= DROWNING_AIR_THRESHOLD;
    }

    static float baseDamage(float maxHealth) {
        return Math.max(0.0f, maxHealth) * DAMAGE_FRACTION;
    }

    @Override
    public void initClient() {
        VacuumVisuals.initClient();
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        var defaultBinding = InputSystem.combo(
                InputSystem.InputType.KEYBOARD,
                InputConstants.KEY_Y,
                InputConstants.RELEASE,
                0);
        var binding = Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_TOGGLE,
                Client.CONFIG.getKeyBinding(Client.LEGACY_KEY_NAME_CAST, defaultBinding));
        InputSystem.addKeyBinding(Client.KEY_NAME_TOGGLE, binding, unused -> Client.toggle());
        ToggleStatusHud.Companion.registerStateProvider(
                Skills.VACUUM_DOMAIN.get(),
                () -> AbilitySystemClient.getSkillData(Skills.VACUUM_DOMAIN.get())
                        .map(data -> data.isEnabled())
                        .orElse(false));
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO =
                AbilitySystemClient.addSkillInfo(
                        AbilityCategories.AEROMANIP.get(),
                        new AbilitySystemClient.SkillInfo(
                                Skills.VACUUM_DOMAIN.get(),
                                List.of(VortexPull.Client.SKILL_INFO),
                                R.textures.vacuum_domain_icon,
                                130,
                                72));
        public static final String KEY_NAME_TOGGLE = SkillNames.VACUUM_DOMAIN + "_toggle";
        public static final String LEGACY_KEY_NAME_CAST = SkillNames.VACUUM_DOMAIN + "_cast";
        public static Config CONFIG = new Config();

        private Client() {
        }

        private static void toggle() {
            if (!AbilitySystemClient.beginToggleRequest(Skills.VACUUM_DOMAIN.get())) return;
            MisakaNetworkClient.send(TogglePacket.INSTANCE);
        }

        public static final class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final Action INSTANCE = new Action();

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
        private static final Map<ServerPlayer, Domain> ACTIVE =
                new IdentityHashMap<>();

        private Server() {
        }

        @SubscribePacket
        public static void handle(TogglePacket packet) {
            var player = packet.getPacketListener().getPlayer();
            var skill = Skills.VACUUM_DOMAIN.get();
            skill.toggle(player);
            if (!skill.isEnabled(player)) stop(player);
        }

        private static boolean start(ServerPlayer player) {
            var current = ACTIVE.get(player);
            if (current != null && (current.level != player.serverLevel() || current.query.isClosed())) stop(player);
            if (ACTIVE.containsKey(player)) return false;
            ACTIVE.put(player, new Domain(player));
            return true;
        }

        public static void stop(ServerPlayer player) {
            var domain = ACTIVE.remove(player);
            if (domain != null) {
                SkillSounds.VACUUM_DOMAIN_VACUUM.stop(player);
                SkillSounds.VACUUM_DOMAIN_RETURN.play(player);
            }
            if (domain != null) domain.query.close();
        }
        private static void disable(ServerPlayer player, VacuumDomain skill) {
            stop(player);
            var system = AbilitySystemServer.getSystem(player);
            system.releaseMaintenanceOccupation(player.getUUID(), skill.getKeyString());
            if (skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        }

        private static boolean canAffectTarget(ServerPlayer owner, LivingEntity target) {
            if (target == owner || !target.isAlive() || target.isRemoved()) {
                return false;
            }
            if (target instanceof TamableAnimal animal && animal.isOwnedBy(owner)) return false;
            if (CoordinatedEmpowermentQuery.isCoordinatedAlly(owner, target)) return false;
            return AeromanipTargeting.canAffectNegatively(owner, target);
        }

        private static void applyDomain(ServerPlayer owner, int milestone) {
            var domain = ACTIVE.get(owner);
            if (domain == null) return;
            domain.milestone = milestone;
            var radius = radiusForMilestone(milestone) * AeromanipConfig.rangeMultiplier(owner, SkillNames.VACUUM_DOMAIN);
            domain.query.update(owner.getBoundingBox().getCenter(), radius, EFFECT_INTERVAL_TICKS,
                    ProficiencyPolicy.server(owner).maxBonusEntitiesPerTick());
            domain.visual.update((float) Math.min(radius, 12));
        }

        private static final class Domain implements AreaQueryService.Effect {
            final ServerPlayer owner;
            final ServerLevel level;
            final AbilityResourceUsage lease;
            final AreaQueryService.Session query;
            final VacuumVisuals.Lease visual;
            final Int2LongOpenHashMap damageAt = new Int2LongOpenHashMap();
            final SkillDamageSource damageSource;
            int milestone;
            Domain(ServerPlayer owner) {
                this.owner = owner; level = owner.serverLevel();
                lease = Aeromanip.resourceService().beginUse(owner);
                damageSource = SkillDamageSource.of(owner, Skills.VACUUM_DOMAIN.get(), DamageTypes.VACUUM_SUFFOCATION);
                visual = new VacuumVisuals.Lease(owner);
                query = AreaQueryService.open(level, owner, AreaQueryService.Point.BOUNDS_CENTER, this);
            }
            @Override public boolean matches(LivingEntity target) { return canAffectTarget(owner, target); }
            @Override public void apply(LivingEntity target, long tick) {
                boolean protectedByBubble = BreathingBubble.Server.protects(target);
                float suffocation;
                if (protectedByBubble) {
                    AeromanipSuffocationRuntime.clear(target);
                    suffocation = 0.0f;
                } else {
                    float pulseDelta = milestone >= 2
                            ? AeromanipSuffocationRuntime.VACUUM_MILESTONE_PULSE_DELTA
                            : AeromanipSuffocationRuntime.VACUUM_PULSE_DELTA;
                    suffocation = AeromanipSuffocationRuntime.apply(owner, target, pulseDelta);
                }
                long due = damageAt.getOrDefault(target.getId(), tick + Math.floorMod(-owner.tickCount, DAMAGE_INTERVAL_TICKS));
                if (tick >= due) {
                    damageAt.put(target.getId(), tick + DAMAGE_INTERVAL_TICKS);
                    if (!protectedByBubble && suffocation >= 200.0f) {
                        float damage = baseDamage(target.getMaxHealth());
                        AbilityDamageService.applySource(level, target, damageSource, damage, damage);
                    }
                } else damageAt.put(target.getId(), due);
            }
            @Override public void removed(LivingEntity target) { damageAt.remove(target.getId()); }
            @Override public void closed() { lease.close(); visual.close(); damageAt.clear(); }
        }
    }
    @EventBusSubscriber
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            var skill = Skills.VACUUM_DOMAIN.get();
            var enabled = skill.isEnabled(player) && player.isAlive() && !player.hasDisconnected();
            if (enabled) {
                enabled = AbilitySystemServer.getSystem(player).ensurePermanentOccupation(
                        player.getUUID(),
                        skill.getMaintenanceCost(player),
                        skill);
            }
            var opened = false;
            if (enabled) {
                opened = Server.start(player);
                var interval = Math.max(1, Math.round(AeromanipConfig.skillFloat(
                        player, SkillNames.VACUUM_DOMAIN,
                        "compressedAirIntervalTicks", 10.0f)));
                if (player.tickCount % interval == 0) {
                    var baseCost = Math.max(0.0f, AeromanipConfig.skillFloat(
                            player, SkillNames.VACUUM_DOMAIN,
                            "compressedAirPerInterval", 8.0f));
                    var airCost = skill.getEffectiveProficiencyMilestone(player) >= 1
                            ? baseCost * 0.75f
                            : baseCost;
                    enabled = skill.executeContinuousWithResource(
                            player, unused -> 0.0f, unused -> airCost, (unused, unused2) -> { }, true);
                }
            }
            if (!enabled) {
                Server.disable(player, skill);
                return;
            }
            SkillSounds.VACUUM_DOMAIN_VACUUM.loop(player);
            if (opened) {
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.AERO_DOME_HOLD, 10);
                player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.AIRFLOW_DOMAIN.get(),
                        SoundSource.PLAYERS, 0.55f, 0.9f + player.getRandom().nextFloat() * 0.2f);
            }
            Server.applyDomain(player, skill.getEffectiveProficiencyMilestone(player));
        }

        @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.stop(player);
        }
        @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.stop(player);
        }
        @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
            Server.ACTIVE.values().forEach(domain -> domain.query.close()); Server.ACTIVE.clear();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class TogglePacket
            extends Packet<ServerGamePacketListenerImpl, TogglePacket> {
        public static final TogglePacket INSTANCE = new TogglePacket();
        public static final StreamCodec<ByteBuf, TogglePacket> CODEC = StreamCodec.unit(INSTANCE);

        private TogglePacket() {
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, TogglePacket> getPacketType() {
            return PacketTypes.VACUUM_DOMAIN_TOGGLE.get();
        }
    }
}
