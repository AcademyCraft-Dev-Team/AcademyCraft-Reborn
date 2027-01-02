package org.academy.internal.common.ability.darkmatter;

import java.util.function.Consumer;
import org.academy.api.common.ability.Skill;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.Identifier;
import org.academy.api.client.resources.R;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.AbilityResourceSpec;
import org.academy.internal.common.ability.development.AbilityDevelopmentProfiles;

import java.util.Optional;

public final class Darkmatter extends AbilityCategory {
    public static final AbilityResourceSpec MATTER_RESOURCE = new AbilityResourceSpec(0.20f, 2.0f);

    public Darkmatter() {
        super(0.1f, AbilityDevelopmentProfiles.DARKMATTER);
    }

    @Override
    public Identifier getDeveloperIcon() {
        return R.textures.ICON_DARKMATTER;
    }

    @Override
    public String getDisplayName() {
        return "Dark Matter";
    }

    @Override
    public Optional<AbilityResourceSpec> getResourceSpec() {
        return Optional.of(MATTER_RESOURCE);
    }

    public static final class Channel {
        private final ServerLevel level;
        private final long duration;
        private long lastProcessedAt;
        private long expiresAt;

        public Channel(ServerLevel level, long now, long duration) {
            this.level = level;
            this.duration = duration;
            lastProcessedAt = now;
            expiresAt = now + duration;
        }

        public boolean renewIn(ServerLevel current, long now) {
            if (level != current) return false;
            expiresAt = now + duration;
            return true;
        }

        public long advance(ServerPlayer player, Skill skill, long now, Consumer<ServerPlayer> clear) {
            if (!player.isAlive() || player.hasDisconnected() || level != player.level()
                    || !skill.isEnabled(player) || now > expiresAt) {
                clear.accept(player);
                return 0;
            }
            long elapsed = now - lastProcessedAt;
            if (elapsed > 0) lastProcessedAt = now;
            return elapsed;
        }
    }
}
