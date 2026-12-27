package org.academy.addon.common.darkmatter.skills.lv2;

import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.addon.client.AddonResources;
import org.academy.addon.client.darkmatter.DarkmatterClientState;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.addon.registry.*;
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
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class DarkmatterPhaseTuning extends Skill {
    static final float PHASE_PER_TICK = 0.01f;

    public DarkmatterPhaseTuning() {
        super(Builder
                .of(AddonAbilityCategories.DARKMATTER.get())
                .level(AbilityLevel.LEVEL2)
                .energyCost(10_000)
                .cpCost(0)
                .dependsOn(AddonSkills.DARKMATTER_SHAPING)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL2))
                .devCondition(new DevCondition.DependencyCondition(
                        "Dark Matter Shaping", "academy:darkmatter_shaping"))
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        register(Client.KEY_ALPHA, Client.LEGACY_KEY_ALPHA_PRESS, Client.LEGACY_KEY_ALPHA_RELEASE,
                Direction.ALPHA, 0);
        register(Client.KEY_BETA, Client.LEGACY_KEY_BETA_PRESS, Client.LEGACY_KEY_BETA_RELEASE,
                Direction.BETA, GLFW.GLFW_MOD_ALT);
        InputSystem.addKeyBinding(Client.KEY_PRESET, Client.CONFIG.getKeyBinding(Client.KEY_PRESET,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_J,
                        InputConstants.PRESS, GLFW.GLFW_MOD_CONTROL)), unused -> Client.cyclePreset());
        InputSystem.addKeyBinding(Client.KEY_SAVE_PRESET, Client.CONFIG.getKeyBinding(Client.KEY_SAVE_PRESET,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_J,
                        InputConstants.PRESS, GLFW.GLFW_MOD_SHIFT)), unused -> Client.savePreset());
        AcademyCraftClient.Config.INSTANCE.save();
    }

    private static void register(
            String keyName,
            String legacyPress,
            String legacyRelease,
            Direction direction,
            int modifiers
    ) {
        var binding = Client.CONFIG.getMaintainedKeyBinding(
                keyName,
                InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_J,
                        InputSystem.ANY_ACTION, modifiers),
                legacyPress,
                legacyRelease
        );
        InputSystem.addMaintainedKeyBinding(
                keyName,
                binding,
                unused -> Client.control(direction, true),
                unused -> Client.control(direction, false),
                unused -> Client.heartbeat(direction),
                () -> AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_PHASE_TUNING.get())
        );
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public enum Direction {
        ALPHA(1.0f),
        BETA(-1.0f);

        private final float sign;

        Direction(float sign) {
            this.sign = sign;
        }
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AddonAbilityCategories.DARKMATTER.get(),
                new AbilitySystemClient.SkillInfo(
                        AddonSkills.DARKMATTER_PHASE_TUNING.get(),
                        List.of(DarkmatterShaping.Client.SKILL_INFO),
                        AddonResources.textures.darkmatter_phase_tuning_icon,
                        98,
                        40
                )
        );
        public static final String KEY_ALPHA = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_alpha";
        public static final String KEY_BETA = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_beta";
        public static final String KEY_PRESET = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_preset";
        public static final String KEY_SAVE_PRESET = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_save_preset";
        private static final String LEGACY_KEY_ALPHA_PRESS = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_alpha_press";
        private static final String LEGACY_KEY_ALPHA_RELEASE = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_alpha_release";
        private static final String LEGACY_KEY_BETA_PRESS = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_beta_press";
        private static final String LEGACY_KEY_BETA_RELEASE = AddonSkillNames.DARKMATTER_PHASE_TUNING + "_beta_release";
        public static Config CONFIG = new Config();
        private static @Nullable Direction activeDirection;
        private static WeakReference<@Nullable ClientLevel> targetLevel = new WeakReference<>(null);
        private static int targetPercent = -1;

        private Client() {
        }

        private static void control(Direction direction, boolean pressed) {
            if (pressed) {
                if (activeDirection != null || ClientUtil.hasScreen()
                        || !AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_PHASE_TUNING.get())) return;
                activeDirection = direction;
                targetPercent = -1;
                MisakaNetworkClient.send(new ControlPacket(direction, true));
            } else if (activeDirection == direction) {
                activeDirection = null;
                MisakaNetworkClient.send(new ControlPacket(direction, false));
            }
        }

        private static void heartbeat(Direction direction) {
            if (activeDirection == direction) {
                MisakaNetworkClient.send(new ControlPacket(direction, true));
            }
        }

        private static void cyclePreset() {
            if (activeDirection != null || ClientUtil.hasScreen()
                    || !AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_PHASE_TUNING.get())) return;
            CONFIG.selectedPreset = Math.floorMod(CONFIG.selectedPreset + 1, 3);
            targetPercent = CONFIG.presets()[CONFIG.selectedPreset];
            targetLevel = new WeakReference<>(Minecraft.getInstance().level);
            AcademyCraftClient.Config.INSTANCE.save();
            MisakaNetworkClient.send(new PresetPacket(targetPercent));
        }

        private static void savePreset() {
            if (ClientUtil.hasScreen() || !AbilitySystemClient.canUseSkill(AddonSkills.DARKMATTER_PHASE_TUNING.get())) return;
            var percent = Math.round(DarkmatterClientState.alpha() * 100);
            CONFIG.presets()[Math.floorMod(CONFIG.selectedPreset, 3)] = percent;
            AcademyCraftClient.Config.INSTANCE.save();
            var player = Minecraft.getInstance().player;
            if (player != null) player.displayClientMessage(Component.translatable(
                    "message.academy.darkmatter.phase_preset_saved", percent, 100 - percent), true);
        }

        public static int activePresetTarget() {
            if (targetLevel.get() != Minecraft.getInstance().level) targetPercent = -1;
            if (targetPercent >= 0 && DarkmatterClientState.alphaPoints() == Math.round(
                    DarkmatterClientState.totalPoints() * targetPercent / 100.0f)) targetPercent = -1;
            return targetPercent;
        }

        public static class Config extends KeyBindingConfig {
            private int selectedPreset = 2;
            private int @Nullable [] alphaPresets = {80, 50, 20};

            private int[] presets() {
                if (alphaPresets == null || alphaPresets.length != 3) alphaPresets = new int[]{80, 50, 20};
                for (var i = 0; i < alphaPresets.length; i++) alphaPresets[i] = Math.clamp(alphaPresets[i], 0, 100);
                return alphaPresets;
            }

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
        private static final Map<UUID, TuningState> TUNING = new ConcurrentHashMap<>();

        private Server() {
        }

        @SubscribePacket
        public static void control(ControlPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (packet.pressed()) {
                beginTuning(player, packet.direction());
            } else {
                endTuning(player, packet.direction());
            }
        }

        @SubscribePacket
        public static void preset(PresetPacket packet) {
            var player = packet.getPacketListener().getPlayer();
            if (packet.percent < 0 || packet.percent > 100
                    || !AddonSkills.DARKMATTER_PHASE_TUNING.get().isEnabled(player)) return;
            var now = player.level().getGameTime();
            TUNING.put(player.getUUID(), new TuningState(null, player.level(), now, now + 240, packet.percent));
        }

        public static boolean beginTuning(ServerPlayer player, Direction direction) {
            if (!AddonSkills.DARKMATTER_PHASE_TUNING.get().isEnabled(player)) return false;
            TUNING.compute(player.getUUID(), (unused, existing) -> {
                var now = player.level().getGameTime();
                if (existing != null && existing.direction == direction
                        && existing.level == player.level()) {
                    existing.leaseExpiresAt = now + TuningState.LEASE_TICKS;
                    return existing;
                }
                return new TuningState(direction, player.level(), now,
                        now + TuningState.LEASE_TICKS, -1);
            });
            return true;
        }

        public static void endTuning(ServerPlayer player, Direction direction) {
            var state = TUNING.get(player.getUUID());
            if (state != null && state.direction == direction) clear(player);
        }

        public static boolean isTuning(ServerPlayer player) {
            return TUNING.containsKey(player.getUUID());
        }

        private static void finishSound(ServerPlayer player) {
                AddonSkillSounds.DARKMATTER_PHASE_TUNING_TURN.stop(player);
                AddonSkillSounds.DARKMATTER_PHASE_TUNING_SET.play(player);
            }

        public static void tick(ServerPlayer player) {
            var state = TUNING.get(player.getUUID());
            var skill = AddonSkills.DARKMATTER_PHASE_TUNING.get();
            if (state == null) return;
            if (!player.isAlive() || player.hasDisconnected() || state.level != player.level()
                    || !skill.isEnabled(player)) {
                clear(player);
                return;
            }
            var now = player.level().getGameTime();
            if (now > state.leaseExpiresAt) {
                clear(player);
                return;
            }
            var elapsedTicks = now - state.lastProcessedAt;
            if (elapsedTicks <= 0) return;
            state.lastProcessedAt = now;
            var resource = Darkmatter.resourceService();
            var phase = resource.getPhaseSnapshot(player);
            var delta = phasePointDelta(
                    phase.totalPoints(),
                    skill.getEffectiveProficiencyMilestone(player), elapsedTicks);
            if (state.targetPercent >= 0) {
                var goal = Math.round(phase.totalPoints() * state.targetPercent / 100.0f);
                var remaining = goal - phase.alphaPoints();
                if (Math.abs(remaining) <= delta) {
                    if (resource.setAlphaPoints(player, goal)) {
                        skill.reportActivity(player, true);
                        if (!state.visualActive) AddonSkillSounds.DARKMATTER_PHASE_TUNING_SET.play(player);
                        AbilityCastPresentation.triggerPose(player, SkillCastPoseId.MATTER_WEAVE, 10);
                    }
                    clear(player);
                    return;
                }
                delta = Math.copySign(delta, remaining);
            } else {
                delta *= state.direction.sign;
            }
            var changed = resource.tuneAlphaPoints(player, delta);
            if (changed) {
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterPhaseTuning.class, true);
                skill.reportActivity(player, true);
                if (!state.visualActive) (delta > 0 ? AddonSkillSounds.DARKMATTER_PHASE_TUNING_ALPHA : AddonSkillSounds.DARKMATTER_PHASE_TUNING_BETA).play(player);
                    AddonSkillSounds.DARKMATTER_PHASE_TUNING_TURN.loop(player);
                if (!state.visualActive || now - state.lastVisualTick >= 4) {
                    DarkmatterGraphEffects.phaseTuning(player);
                    state.visualActive = true;
                    state.lastVisualTick = now;
                }
            } else if (state.visualActive) {
                DarkmatterGraphEffects.stopPhaseTuning(player);
                finishSound(player);
                state.visualActive = false;
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterPhaseTuning.class, false);
            }
        }

        static float phaseStep(int milestone) {
            return PHASE_PER_TICK * (1.0f + Math.clamp(milestone, 0, 3) * 0.25f);
        }

        static float phasePointStep(int totalPoints, int milestone) {
            return Math.max(0, totalPoints) / 200.0f
                    * (1.0f + Math.clamp(milestone, 0, 3) * 0.25f);
        }

        static float phasePointDelta(int totalPoints, int milestone, long elapsedTicks) {
            if (elapsedTicks <= 0) return 0.0f;
            return phasePointStep(totalPoints, milestone) * elapsedTicks;
        }

        static void clear(ServerPlayer player) {
            var state = TUNING.remove(player.getUUID());
                if (state != null) {
                    if (state.visualActive) finishSound(player);
                DarkmatterGraphEffects.stopPhaseTuning(player);
                AbilityCastPresentation.setLoopPose(player, SkillCastPoseId.MATTER_WEAVE, DarkmatterPhaseTuning.class, false);
            }
        }

        private static final class TuningState {
            private static final long LEASE_TICKS = 60;
            private final @Nullable Direction direction;
            private final int targetPercent;
            private final Object level;
            private long lastProcessedAt;
            private long leaseExpiresAt;
            private boolean visualActive;
            private long lastVisualTick;

            private TuningState(@Nullable Direction direction, Object level, long lastProcessedAt,
                                long leaseExpiresAt, int targetPercent) {
                this.direction = direction;
                this.level = level;
                this.lastProcessedAt = lastProcessedAt;
                this.leaseExpiresAt = leaseExpiresAt;
                this.targetPercent = targetPercent;
            }
        }
    }

    @EventBusSubscriber
    public static final class Events {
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

    @PacketTarget(ThreadType.SERVER)
    public static final class PresetPacket extends Packet<ServerGamePacketListenerImpl, PresetPacket> {
        public static final StreamCodec<ByteBuf, PresetPacket> CODEC =
                ByteBufCodecs.VAR_INT.map(PresetPacket::new, packet -> packet.percent);
        private final int percent;

        private PresetPacket(int percent) {
            this.percent = percent;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, PresetPacket> getPacketType() {
            return AddonPacketTypes.DARKMATTER_PHASE_PRESET.get();
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class ControlPacket extends Packet<ServerGamePacketListenerImpl, ControlPacket> {
        public static final StreamCodec<ByteBuf, ControlPacket> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.map(
                        value -> Direction.values()[Math.clamp(value, 0, Direction.values().length - 1)],
                        Enum::ordinal
                ), ControlPacket::direction,
                ByteBufCodecs.BOOL, ControlPacket::pressed,
                ControlPacket::new
        );
        private final Direction direction;
        private final boolean pressed;

        public ControlPacket(Direction direction, boolean pressed) {
            this.direction = direction;
            this.pressed = pressed;
        }

        public Direction direction() {
            return direction;
        }

        public boolean pressed() {
            return pressed;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, ControlPacket> getPacketType() {
            return AddonPacketTypes.DARKMATTER_PHASE_TUNING_CONTROL.get();
        }
    }
}
