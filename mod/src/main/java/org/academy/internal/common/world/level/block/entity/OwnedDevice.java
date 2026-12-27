package org.academy.internal.common.world.level.block.entity;

import org.academy.api.common.data.TagWriter;
import org.academy.api.common.data.TagReader;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public interface OwnedDevice {
    String OWNER_NBT_KEY = "academy_owner_uuid";

    @Nullable
    UUID getOwnerUuid();

    void setOwnerUuid(@Nullable UUID ownerUuid);

    default boolean isOwner(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        if (player instanceof ServerPlayer serverPlayer
                && serverPlayer.createCommandSourceStack().hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            return true;
        }
        UUID owner = getOwnerUuid();
        return owner != null && owner.equals(player.getUUID());
    }

    default void saveOwner(TagWriter output) {
        UUID owner = getOwnerUuid();
        if (owner != null) {
            output.putString(OWNER_NBT_KEY, owner.toString());
        }
    }

    default void loadOwner(TagReader input) {
        setOwnerUuid(input.getString(OWNER_NBT_KEY)
                .map(id -> {
                    try {
                        return UUID.fromString(id);
                    } catch (IllegalArgumentException ignored) {
                        return null;
                    }
                })
                .orElse(null));
    }

    static void assignPlacer(@Nullable Object blockEntity, @Nullable Player placer) {
        if (blockEntity instanceof OwnedDevice owned && placer != null) {
            owned.setOwnerUuid(placer.getUUID());
        }
    }
}
