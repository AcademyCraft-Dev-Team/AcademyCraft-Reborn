package org.academy.api.common.ability.event;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.bus.api.Event;
import org.academy.internal.common.ability.program.OwnedProjectileLaunches;

/**
 * Fired on the NeoForge server bus before the first physical step of a controllable shot,
 * before automatic program dispatch. Consumers must recheck eligibility before writing.
 */
public final class OwnedProjectileLaunchEvent extends Event {
    private final ServerPlayer player;
    private final Projectile projectile;

    public OwnedProjectileLaunchEvent(ServerPlayer player, Projectile projectile) {
        this.player = player;
        this.projectile = projectile;
    }

    public ServerPlayer player() { return player; }
    public Projectile projectile() { return projectile; }

    /** True only for the original event during its synchronous server notification. */
    public boolean isCurrent() {
        return OwnedProjectileLaunches.isCurrent(this);
    }
}
