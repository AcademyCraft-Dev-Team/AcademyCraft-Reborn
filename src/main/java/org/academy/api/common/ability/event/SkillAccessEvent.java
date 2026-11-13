package org.academy.api.common.ability.event;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.academy.api.common.ability.Skill;

/** Server-side admission check shared by learning, grants and execution. Listeners must not mutate skill state. */
public final class SkillAccessEvent extends Event implements ICancellableEvent {
    private final Skill skill;
    private final ServerPlayer player;

    public SkillAccessEvent(Skill skill, ServerPlayer player) {
        this.skill = skill;
        this.player = player;
    }

    public Skill skill() {
        return skill;
    }

    public ServerPlayer player() {
        return player;
    }
}
