package org.academy.addon.common.darkmatter.skills.lv1;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.addon.registry.AddonAbilityCategories;
import org.academy.addon.registry.AddonSkillNames;
import org.academy.addon.registry.AddonSkillSounds;
import org.academy.addon.registry.AddonSkills;
import org.academy.addon.server.ability.DarkmatterGraphEffects;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Serverbound;
import org.misaka.api.server.network.ServerReceiveContext;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class DarkmatterGeneration extends Skill {
    static final float SECONDS_TO_FILL_BASE_CAPACITY = 10.0f;
    static final float PHASE_RATE_PER_POWER = 0.15f;

    public DarkmatterGeneration() {
        super(Builder
                .of(AddonAbilityCategories.DARKMATTER.get())
                .level(AbilityLevel.LEVEL1)
                .energyCost(5_000)
                .cpCost(0)
                .iterationTicks(20)
                .maxStacks(NO_STACK_LIMIT)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL1))
        );
    }

    private static void register(
            String keyName,
            String legacyPress,
            String legacyRelease,
            Mode mode,
            int modifiers
    ) {
        var binding = Client.CONFIG.getMaintainedKeyBinding(
                keyName,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_G,
                        InputSystem.ANY_ACTION, modifiers),
                legacyPress,
                legacyRelease
        );
        InputSystem.addMaintainedKeyBinding(
                keyName,
                binding,
                unused -> Client.control(mode, true),
                unused -> Client.control(mode, false),
                unused -> Client.heartbeat(mode),
                () -> AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_GENERATION.get())
        );
    }

    public static float unitsForDuration(float baseCapacity, long heldTicks, float phasePower,
                                         float gammaPower, int proficiencyMilestone,
                                         float gammaMagnitudeMultiplier) {
        if (!Float.isFinite(baseCapacity) || baseCapacity <= 0.0f || heldTicks <= 0) return 0.0f;
        var milestone = Math.clamp(proficiencyMilestone, 0, 3);
        var safePhase = Float.isFinite(phasePower) ? Math.max(0.0f, phasePower) : 0.0f;
        var safeGamma = Float.isFinite(gammaPower) ? Math.max(0.0f, gammaPower) : 0.0f;
        var gammaCoefficient = (milestone >= 3 ? 0.15f : 0.10f)
                * Math.max(1.0f, gammaMagnitudeMultiplier);
        var multiplier = (1.0f + PHASE_RATE_PER_POWER * safePhase)
                * (1.0f + gammaCoefficient * safeGamma);
        if (milestone >= 1) multiplier *= 1.15f;
        return baseCapacity / SECONDS_TO_FILL_BASE_CAPACITY
                * heldTicks / 20.0f
                * multiplier;
    }

    static float unitsForDuration(
            float baseCapacity,
            long heldTicks,
            float phasePower,
            float gammaPower,
            int proficiencyMilestone
    ) {
        return unitsForDuration(baseCapacity, heldTicks, phasePower, gammaPower,
                proficiencyMilestone, 1.0f);
    }

    static float cpPerCreatedMatter(float gammaPower, int proficiencyMilestone) {
        return cpPerCreatedMatter(gammaPower, proficiencyMilestone, 1.0f);
    }

    public static float cpPerCreatedMatter(float gammaPower, int proficiencyMilestone,
                                           float gammaMagnitudeMultiplier) {
        var milestone = Math.clamp(proficiencyMilestone, 0, 3);
        var base = milestone >= 2 ? 1.8f : 2.0f;
        var gammaCoefficient = (milestone >= 3 ? 0.15f : 0.10f)
                * Math.max(1.0f, gammaMagnitudeMultiplier);
        var gamma = Float.isFinite(gammaPower) ? Math.max(0.0f, gammaPower) : 0.0f;
        return Math.max(1.0f, base - gammaCoefficient * gamma);
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        register(
                Client.KEY_CREATE,
                Client.LEGACY_KEY_CREATE_PRESS,
                Client.LEGACY_KEY_CREATE_RELEASE,
                Mode.CREATE,
                0
        );
        register(
                Client.KEY_ERASE,
                Client.LEGACY_KEY_ERASE_PRESS,
                Client.LEGACY_KEY_ERASE_RELEASE,
                Mode.ERASE,
                GLFW.GLFW_MOD_ALT
        );
        AcademyCraftClient.Config.INSTANCE.save();
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public enum Mode {
        CREATE,
        ERASE
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AddonAbilityCategories.DARKMATTER.get(),
                new AbilitySystemClient.SkillInfo(
                        AddonSkills.DARKMATTER_GENERATION.get(),
                        List.of(),
                        AcademyCraft.academy("textures/ability/darkmatter/skill/darkmatter_generation/icon.png"),
                        20,
                        72
                )
        );
        public static final String KEY_CREATE = AddonSkillNames.DARKMATTER_GENERATION + "_create";
        public static final String KEY_ERASE = AddonSkillNames.DARKMATTER_GENERATION + "_erase";
        private static final String LEGACY_KEY_CREATE_PRESS = AddonSkillNames.DARKMATTER_GENERATION + "_create_press";
        private static final String LEGACY_KEY_CREATE_RELEASE = AddonSkillNames.DARKMATTER_GENERATION + "_create_release";
        private static final String LEGACY_KEY_ERASE_PRESS = AddonSkillNames.DARKMATTER_GENERATION + "_erase_press";
        private static final String LEGACY_KEY_ERASE_RELEASE = AddonSkillNames.DARKMATTER_GENERATION + "_erase_release";
        public static Config CONFIG = new Config();
        private static @Nullable Mode activeMode;

        @SuppressWarnings("unused")
        private Client() {
        }

        private static void control(Mode mode, boolean pressed) {
            if (pressed) {
                if (activeMode != null || ClientUtil.hasScreen()
                        || !AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_GENERATION.get())) return;
                activeMode = mode;
                MisakaNetworkClient.send(new ControlPacket(mode, true));
            } else if (activeMode == mode) {
                activeMode = null;
                MisakaNetworkClient.send(new ControlPacket(mode, false));
            }
        }

        private static void heartbeat(Mode mode) {
            if (activeMode == mode) MisakaNetworkClient.send(new ControlPacket(mode, true));
        }

        public static class Config extends KeyBindingConfig {
            public enum Action implements TypeHandler<Config> {
                INSTANCE;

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
        private static final Map<UUID, HoldState> HOLDING = new ConcurrentHashMap<>();

        @SuppressWarnings("unused")
        private Server() {
        }

        @SubscribePacket
        public static void control(ControlPacket packet, ServerReceiveContext received) {
            var player = received.player();
            if (packet.pressed()) {
                beginGeneration(player, packet.mode());
            } else endGeneration(player, packet.mode());
        }

        public static boolean beginGeneration(@Nullable ServerPlayer player, @Nullable Mode mode) {
            if (player == null || mode == null || !AddonSkills.DARKMATTER_GENERATION.get().isEnabled(player))
                return false;
            HOLDING.compute(player.getUUID(), (unused, existing) -> {
                var now = player.serverLevel().getGameTime();
                if (existing != null && existing.mode == mode
                        && existing.channel.renewIn(player.serverLevel(), now)) {
                    return existing;
                }
                if (existing != null) DarkmatterGraphEffects.stopGeneration(player, existing.mode == Mode.ERASE);
                if (existing != null) {
                    stopSound(player, existing);
                    AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterGeneration.class, false);
                }
                return new HoldState(mode, now, player.serverLevel());
            });
            return true;
        }

        public static void endGeneration(ServerPlayer player, Mode mode) {
            var state = HOLDING.remove(player.getUUID());
            if (state != null && state.mode != mode) {
                HOLDING.putIfAbsent(player.getUUID(), state);
            } else if (state != null) {
                DarkmatterGraphEffects.stopGeneration(player, state.mode == Mode.ERASE);
                stopSound(player, state);
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterGeneration.class, false);
            }
        }

        private static void stopSound(ServerPlayer player, HoldState state) {
            if (state.visualActive) AddonSkillSounds.DARKMATTER_GENERATION_CLOSE.play(player);
        }

        static void tick(ServerPlayer player) {
            var state = HOLDING.get(player.getUUID());
            if (state == null) return;
            var skill = AddonSkills.DARKMATTER_GENERATION.get();
            var now = player.serverLevel().getGameTime();
            var elapsedTicks = state.channel.advance(player, skill, now, Server::clear);
            if (elapsedTicks <= 0) return;
            var resource = Darkmatter.resourceService();
            var snapshot = resource.getPhaseSnapshot(player);
            var milestone = skill.getEffectiveProficiencyMilestone(player);
            var phasePower = state.mode == Mode.CREATE
                    ? snapshot.alphaPower() : snapshot.betaPower();
            var gammaMagnitude = DarkmatterSixWings.Server.gammaMagnitudeMultiplier(player);
            var units = unitsForDuration(resource.getBaseCapacity(player), elapsedTicks,
                    phasePower, snapshot.activeGammaPower(), milestone, gammaMagnitude);
            var changed = state.mode == Mode.CREATE
                    ? resource.create(player, units,
                    cpPerCreatedMatter(snapshot.activeGammaPower(), milestone, gammaMagnitude))
                    : resource.erase(player, units, milestone >= 2
                    ? Math.max(1, Math.round(skill.getIterationTicks(player) * 0.8f))
                    : skill.getIterationTicks(player));
            if (changed) {
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterGeneration.class, true);
                if (!state.triggered) {
                    skill.reportTrigger(player);
                    state.triggered = true;
                }
                skill.reportActivity(player, true);
                var sound = state.mode == Mode.CREATE
                        ? AddonSkillSounds.DARKMATTER_GENERATION_START : AddonSkillSounds.DARKMATTER_GENERATION_ERASE;
                sound.pulse(player, player.position(), 16);
                if (!state.visualActive || now - state.lastVisualTick >= 4) {
                    DarkmatterGraphEffects.generation(player, state.mode == Mode.ERASE);
                    state.visualActive = true;
                    state.lastVisualTick = now;
                }
            } else if (state.visualActive) {
                DarkmatterGraphEffects.stopGeneration(player, state.mode == Mode.ERASE);
                stopSound(player, state);
                state.visualActive = false;
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterGeneration.class, false);
            }
        }

        static void clear(ServerPlayer player) {
            var state = HOLDING.remove(player.getUUID());
            if (state != null) {
                DarkmatterGraphEffects.stopGeneration(player, state.mode == Mode.ERASE);
                stopSound(player, state);
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterGeneration.class, false);
            }
        }

        private static final class HoldState {
            private static final long LEASE_TICKS = 60;
            private final Mode mode;
            private final Darkmatter.Channel channel;
            private boolean triggered;
            private boolean visualActive;
            private long lastVisualTick;

            private HoldState(Mode mode, long now, ServerLevel level) {
                this.mode = mode;
                channel = new Darkmatter.Channel(level, now, LEASE_TICKS);
            }
        }
    }

    @EventBusSubscriber
    public static final class Events {
        @SuppressWarnings("unused")
        private Events() {
        }

        @SubscribeEvent
        public static void onTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.tick(player);
        }

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clear(player);
        }

        @SubscribeEvent
        public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player) Server.clear(player);
        }
    }

    public record ControlPacket(Mode mode, boolean pressed) implements Serverbound {
        public static final StreamCodec<ByteBuf, ControlPacket> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.map(
                        value -> Mode.values()[Math.clamp(value, 0, Mode.values().length - 1)],
                        Enum::ordinal
                ), ControlPacket::mode,
                ByteBufCodecs.BOOL, ControlPacket::pressed,
                ControlPacket::new
        );
    }
}
