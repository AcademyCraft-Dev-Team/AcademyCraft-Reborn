package org.academy.internal.common.ability.mentalout.skills.lv2;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import org.academy.api.server.ability.MentaloutVisualEffects;
import org.academy.api.common.ability.SkillCastPoseId;
import org.academy.api.server.ability.AbilityCastPresentation;
import org.academy.internal.common.sounds.SkillSounds;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.mentalout.control.MentaloutControlContext;
import org.academy.internal.common.ability.mentalout.control.MentaloutRequestGuard;
import org.academy.internal.common.ability.mentalout.skills.lv1.TargetMisidentification;
import org.academy.internal.common.network.PacketTypes;
import org.jspecify.annotations.NonNull;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.annotation.SubscribePacket;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.List;

public final class MentalStupor extends Skill {
    public MentalStupor() {
        super(Builder
                .of(AbilityCategories.MENTALOUT.get())
                .level(AbilityLevel.LEVEL2)
                .programCast(Server::tryToggle)
                .energyCost(10_000)
                .cpCost(0)
                .iterationTicks(0)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.TARGET_MISIDENTIFICATION)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL2))
                .devCondition(new DevCondition.DependencyCondition(
                        "Target Misidentification", "academy:target_misidentification"))
        );
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, Client.Config.Action.INSTANCE);
        Client.CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(key);
        InputSystem.addKeyBinding(Client.KEY_NAME_USE, Client.CONFIG.getKeyBinding(
                Client.KEY_NAME_USE,
                InputSystem.combo(
                        InputSystem.InputType.KEYBOARD,
                        InputConstants.KEY_H,
                        InputConstants.PRESS,
                        0
                )
        ), _ -> Client.use());
    }

    @Override
    public void initServer(@NonNull MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.MENTALOUT.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.MENTAL_STUPOR.get(),
                        List.of(TargetMisidentification.Client.SKILL_INFO),
                        R.textures.ability.mentalout.skill.mental_stupor.icon,
                        116,
                        76
                )
        );
        public static final String KEY_NAME_USE = SkillNames.MENTAL_STUPOR + "_use";
        public static Config CONFIG = new Config();

        private Client() {
        }

        private static void use() {
            if (ClientUtil.hasScreen() || !AbilitySystemClient.canUseSkill(Skills.MENTAL_STUPOR.get())) return;
            MisakaNetworkClient.send(new UsePacket(MentaloutRequestGuard.nextClientSequence()));
        }

        public static final class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                public static final TypeHandler<Config> INSTANCE = new Action();

                private Action() {
                }

                @Override
                public @NonNull Config getDefault() {
                    return new Config();
                }

                @Override
                public @NonNull Class<Config> getTypeClass() {
                    return Config.class;
                }
            }
        }
    }

    public static final class Server {
        private Server() {
        }

        @SubscribePacket
        public static void handle(UsePacket packet) {
            if (MentaloutRequestGuard.acceptSkillUse(
                    packet.getPacketListener(),
                    MentaloutRequestGuard.SkillUse.MENTAL_STUPOR,
                    packet.requestSequence
            )) {
                tryToggle(packet.getPacketListener().getPlayer());
            }
        }

        public static boolean tryToggle(ServerPlayer player) {
            var skill = Skills.MENTAL_STUPOR.get();
            if (!skill.isEnabled(player)) {
                feedback(player, "message.academy.mentalout.skill_unavailable");
                return false;
            }
            var context = MentaloutControlContext.get(player);
            if (context == null || !context.hasEntries()) {
                feedback(player, "message.academy.mentalout.roster_empty");
                return false;
            }
            var wasActive = context.isStuporEnabled();
            var result = context.toggleStupor();
            boolean applied = !result.insufficientCp() && (wasActive != result.active() || result.applied() > 0);
            if (applied) {
                SkillSounds.MENTAL_STUPOR_KEY.play(player);
                (result.active() ? SkillSounds.MENTAL_STUPOR_STOP : SkillSounds.MENTAL_STUPOR_CLEAR).play(player);
                AbilityCastPresentation.triggerPose(player, SkillCastPoseId.MENTAL_REMOTE_CLICK, 10);
                MentaloutVisualEffects.remotePulse(player);
            }
            if (result.insufficientCp()) {
                feedback(player, "message.academy.mentalout.insufficient_cp");
            } else if (wasActive) {
                feedback(player, "message.academy.mentalout.mental_stupor.cleared");
            } else if (!result.active()) {
                feedback(player, "message.academy.mentalout.no_supported_targets");
            } else {
                feedback(
                        player,
                        "message.academy.mentalout.batch_applied",
                        result.applied(),
                        result.skipped(),
                        result.failed()
                );
            }
            return applied;
        }

        private static void feedback(ServerPlayer player, String key, Object... arguments) {
            player.sendOverlayMessage(Component.translatable(key, arguments));
        }
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class UsePacket extends Packet<ServerGamePacketListenerImpl, UsePacket> {
        public static final StreamCodec<ByteBuf, UsePacket> CODEC = ByteBufCodecs.LONG.map(
                UsePacket::new,
                UsePacket::getRequestSequence
        );
        private final long requestSequence;

        public UsePacket(long requestSequence) {
            this.requestSequence = requestSequence;
        }

        public long getRequestSequence() {
            return requestSequence;
        }

        @Override
        public @NonNull PacketType<ServerGamePacketListenerImpl, UsePacket> getPacketType() {
            return PacketTypes.MENTAL_STUPOR_USE.get();
        }
    }
}
