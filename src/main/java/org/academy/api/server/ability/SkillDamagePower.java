package org.academy.api.server.ability;

/** Optional actor-wide multiplier for the ordinary portion of a skill hit, queried at server-side damage settlement. */
public interface SkillDamagePower {
    float skillDamagePower();
}
