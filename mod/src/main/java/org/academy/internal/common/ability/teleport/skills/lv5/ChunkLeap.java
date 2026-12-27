package org.academy.internal.common.ability.teleport.skills.lv5;

import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.resources.R;
import org.academy.api.client.resources.sounds.SkillSoundClient;
import org.academy.api.client.util.ClientUtil;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.ability.teleport.ChunkLeapClientConfig;
import org.academy.internal.client.gui.screen.ChunkLeapScreen;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapCost;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.map.ChunkMapClientState;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportSelect;

import java.util.List;
import org.academy.internal.common.sounds.SkillSounds;

public final class ChunkLeap extends Skill {
    public ChunkLeap() {
        super(Builder
                .of(AbilityCategories.TELEPORT.get())
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(ChunkLeapCost.BASE)
                .iterationTicks(20)
                .maxStacks(NO_STACK_LIMIT)
                .dependsOn(Skills.AREA_TELEPORT_SELECT)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition(
                        "Area Teleport", "academy:area_teleport_select"))
        );
    }

    public boolean executeSwap(ServerPlayer player, long chunkCount, long entityCount, Runnable action) {
        var cost = ChunkLeapCost.forSwap(chunkCount, entityCount);
        return executeActive(player, context -> cost, (context, actualCost) -> action.run());
    }

    public boolean executeEntityTeleport(ServerPlayer player, Runnable action) {
        var cost = ChunkLeapCost.forEntityTeleport();
        return executeActive(player, context -> cost, (context, actualCost) -> action.run());
    }

    @Override
    public void initClient() {
        var key = getKey();
        AcademyCraftConfig.registerTypeHandler(key, ChunkLeapClientConfig.Action.INSTANCE);
        var config = AcademyCraftClient.Config.INSTANCE.<ChunkLeapClientConfig>getConfig(key);
        config.registerSettings(this);
        ChunkLeapPackets.initClient();
        Client.registerKeyBinding(config);
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        ChunkLeapPackets.initServer();
    }

    public static final class Client {
        public static final AbilitySystemClient.SkillInfo SKILL_INFO = AbilitySystemClient.addSkillInfo(
                AbilityCategories.TELEPORT.get(),
                new AbilitySystemClient.SkillInfo(
                        Skills.CHUNK_LEAP.get(),
                        List.of(AreaTeleportSelect.Client.SKILL_INFO),
                        R.textures.chunk_leap_icon,
                        190,
                        60
                )
        );
        public static final String KEY_NAME_OPEN = SkillNames.CHUNK_LEAP + "_open";

        private static void registerKeyBinding(ChunkLeapClientConfig config) {
            InputSystem.addScreenKeyBinding(KEY_NAME_OPEN, config.getKeyBinding(
                    KEY_NAME_OPEN,
                    InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_C,
                            InputConstants.PRESS, GLFW.GLFW_MOD_ALT)
            ), ctx -> openMap());
        }

        private static void openMap() {
            var minecraft = Minecraft.getInstance();
            if (minecraft.player == null) return;
            if (minecraft.screen instanceof ChunkLeapScreen) {
                minecraft.setScreen(null);
                return;
            }
            if (ClientUtil.hasScreen()) return;
            if (!AbilitySystemClient.canUseSkill(Skills.CHUNK_LEAP.get())) return;
            ChunkMapClientState.clear();
            minecraft.setScreen(new ChunkLeapScreen());
            SkillSoundClient.playLocal(SkillSounds.CHUNK_LEAP_MAP);
        }
    }
}
