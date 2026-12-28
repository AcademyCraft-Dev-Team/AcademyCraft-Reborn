package org.academy.api.client.render.state;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public class AvatarRenderState extends HumanoidRenderState {
    public PlayerSkin skin = DefaultPlayerSkin.get(new UUID(0, 0));
    public boolean showLeftSleeve;
    public boolean showRightSleeve;
    public boolean isSpectator;
    public float fallFlyingTimeInTicks;
    public @Nullable Component scoreText;

    @Override
    public void extract(Entity entity, float tick) {
        super.extract(entity, tick);
        if (!(entity instanceof AbstractClientPlayer player)) return;
        skin = player.getSkin();
        showLeftSleeve = player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE);
        showRightSleeve = player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE);
        isSpectator = player.isSpectator();
        fallFlyingTimeInTicks = player.getFallFlyingTicks() + tick;
    }
}
