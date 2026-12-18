package org.academy.addon.common.darkmatter;

import net.minecraft.server.level.ServerPlayer;
import org.academy.api.common.ability.Skill;

public interface DarkmatterResourceService {
    DarkmatterPhaseSnapshot getPhaseSnapshot(ServerPlayer player);

    DarkmatterResourceView getView(ServerPlayer player);

    float getBaseCapacity(ServerPlayer player);

    float getEffectiveCapacity(ServerPlayer player);

    boolean setAlphaPoints(ServerPlayer player, int points);

    boolean tuneAlphaPoints(ServerPlayer player, float deltaPoints);

    boolean create(ServerPlayer player, float requestedUnits, float cpPerUnit);

    boolean erase(ServerPlayer player, float requestedUnits, int iterationTicks);

    boolean consume(ServerPlayer player, float requestedUnits, Skill consumer, int iterationTicks);

    float consumeUpTo(ServerPlayer player, float requestedUnits, Skill consumer, int iterationTicks);

    boolean creditEarnedMatter(ServerPlayer player, float units);

    boolean reserve(ServerPlayer player, float units, Skill consumer, int iterationTicks);

    float releaseReservation(ServerPlayer player, float units);

    void reconcile(ServerPlayer player);

    boolean debugSetPools(ServerPlayer player, float natural, float created, float cpDebt, float reserved);

    void requestSync(ServerPlayer player);
}
