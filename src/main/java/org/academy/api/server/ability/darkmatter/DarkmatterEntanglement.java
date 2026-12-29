package org.academy.api.server.ability.darkmatter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterShape;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategoryNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterGeneration;
import org.academy.internal.common.ability.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.internal.common.world.entity.ability.DarkmatterBeetle;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
import org.academy.internal.server.ability.DarkmatterEntanglementData;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Predicate;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** Server-thread network operations scoped to a darkmatter owner. */
public final class DarkmatterEntanglement {
    public static final int PRODUCTION_INTERVAL_TICKS = 20;

    private DarkmatterEntanglement() {
    }

    public static boolean tune(ServerPlayer owner, Object target, int frequency) {
        if (!enabled(owner)) return false;
        var data = data(owner);
        if (target == owner || owner.getUUID().equals(target)) {
            data.setFrequency(owner.getUUID(), frequency);
            return true;
        }
        var id = endpoint(owner, target);
        return id != null && data.connect(owner.getUUID(), id, frequency, location(owner, target));
    }

    public static Balance read(ServerPlayer owner) {
        if (!enabled(owner)) return new Balance(0, 0, 0);
        var balance = data(owner).read(owner.getUUID());
        return new Balance(balance.cp(), balance.mp(), balance.life());
    }

    public static boolean collect(ServerPlayer owner, Object target) {
        if (!enabled(owner)) return false;
        var id = endpoint(owner, target);
        if (id == null) return false;
        var system = AbilitySystemServer.getSystem(owner);
        var player = owner.getUUID();
        var cp = system.getPlayerAvailableCP(player);
        var resources = system.getDarkmatterResourceManager();
        var view = resources.getView(owner);
        return data(owner).collect(player, id, Math.max(0, system.getPlayerMaxCP(player) - cp),
                Math.max(0, view.effectiveCapacity() - view.totalMatter()), amount -> {
                    if (amount.mp() > 0 && !resources.creditEarnedMatter(owner, (float) amount.mp())) return false;
                    if (amount.cp() > 0) system.setPlayerAvailableCP(player, cp + (float) amount.cp());
                    return true;
                });
    }

    public static boolean settle(ServerPlayer owner, @Nullable UUID local, double cp, double mp, boolean localOnly,
                                 Predicate<Balance> settleShortfall) {
        if (!enabled(owner)) return false;
        return data(owner).settle(owner.getUUID(), local, cp, mp, localOnly,
                missing -> settleShortfall.test(new Balance(missing.cp(), missing.mp(), 0)));
    }

    public static boolean settleNetwork(ServerPlayer owner, double cp, double mp) {
        return settleNetwork(owner, null, cp, mp);
    }

    public static boolean settleNetwork(ServerPlayer owner, @Nullable UUID local, double cp, double mp) {
        return settle(owner, local, cp, mp, false, balance -> balance.cp() == 0 && balance.mp() == 0);
    }

    public static void tick(ServerLevel level, DarkmatterBlockEntity block) {
        var owner = block.owner();
        var id = block.ensureEndpoint();
        if (owner == null || id == null) return;
        var data = DarkmatterEntanglementData.get(level.getServer());
        var address = new DarkmatterEntanglementData.Location(level.dimension().identifier(), block.getBlockPos());
        if (data.connected(owner, id)) data.move(owner, id, address);
        if (block.profile().behavior().effect() != DarkmatterBlockBehavior.Effect.FRACTAL) return;
        if (!data.connected(owner, id)) data.connect(owner, id, data.frequency(owner), address);
        produce(level, data, owner, id, DarkmatterShape.BLOCK.baseMatterCost(), 0);
    }

    /** Registers a producing endpoint before its placement or redstone behavior can run. */
    public static void onBlockPlaced(ServerLevel level, DarkmatterBlockEntity block) {
        var owner = block.owner();
        var id = block.ensureEndpoint();
        if (owner == null || id == null || block.profile().behavior().effect() != DarkmatterBlockBehavior.Effect.FRACTAL) return;
        var data = DarkmatterEntanglementData.get(level.getServer());
        var address = new DarkmatterEntanglementData.Location(level.dimension().identifier(), block.getBlockPos());
        if (data.connected(owner, id)) data.move(owner, id, address);
        else data.connect(owner, id, data.frequency(owner), address);
    }

    public static void tick(ServerLevel level, DarkmatterBeetle beetle) {
        beetle.getOwnerUUID().ifPresent(owner -> {
            var data = DarkmatterEntanglementData.get(level.getServer());
            if (data.connected(owner, beetle.getUUID())) {
                produce(level, data, owner, beetle.getUUID(), beetle.investment(), beetle.getHealth());
            }
        });
    }

    private static void produce(ServerLevel level, DarkmatterEntanglementData data, UUID ownerId,
                                UUID endpoint, float matterCapacity, float life) {
        var owner = level.getServer().getPlayerList().getPlayer(ownerId);
        var alpha = 0.0f;
        var gamma = 0.0f;
        var gammaMagnitude = 1.0f;
        var milestone = 0;
        if (owner != null && enabled(owner)) {
            var resources = AbilitySystemServer.getSystem(owner).getDarkmatterResourceManager();
            var phase = resources.getPhaseSnapshot(owner);
            alpha = phase.alphaPower();
            gamma = phase.activeGammaPower();
            gammaMagnitude = DarkmatterSixWings.Server.gammaMagnitudeMultiplier(owner);
            milestone = Skills.DARKMATTER_GENERATION.get().getEffectiveProficiencyMilestone(owner);
        }
        var matter = DarkmatterGeneration.unitsForDuration(matterCapacity, PRODUCTION_INTERVAL_TICKS,
                alpha, gamma, milestone, gammaMagnitude);
        var cpPerMatter = DarkmatterGeneration.cpPerCreatedMatter(gamma, milestone, gammaMagnitude);
        var baseCpPerMatter = DarkmatterGeneration.cpPerCreatedMatter(0, 0, 1);
        data.update(ownerId, endpoint, (double) matter * cpPerMatter, matter, life,
                (double) matterCapacity * baseCpPerMatter, matterCapacity);
    }

    private static boolean enabled(ServerPlayer owner) {
        var category = AbilitySystemServer.getSystem(owner).getPlayerAbilityCategory(owner.getUUID());
        return owner.isAlive() && !owner.isSpectator() && category != null
                && category.getKey().equals(AcademyCraft.academy(AbilityCategoryNames.DARKMATTER));
    }

    private static @Nullable UUID endpoint(ServerPlayer owner, Object target) {
        var ownerId = owner.getUUID();
        var data = data(owner);
        if (target instanceof UUID id) {
            if (data.connected(ownerId, id)) return id;
            for (var level : owner.level().getServer().getAllLevels()) {
                if (level.getEntity(id) instanceof DarkmatterBeetle beetle && beetle.isAlive()
                        && beetle.getOwnerUUID().filter(ownerId::equals).isPresent()) return id;
            }
            return null;
        }
        if (target instanceof DarkmatterBeetle beetle && beetle.isAlive()
                && beetle.getOwnerUUID().filter(ownerId::equals).isPresent()) return beetle.getUUID();
        var address = location(owner, target);
        if (address == null) return null;
        var level = owner.level().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, address.dimension()));
        if (level != null && hasChunkAt(level, address.pos())) {
            return level.getBlockEntity(address.pos()) instanceof DarkmatterBlockEntity block && ownerId.equals(block.owner())
                    ? block.ensureEndpoint() : null;
        }
        return data.find(ownerId, address);
    }

    private static DarkmatterEntanglementData.@Nullable Location location(ServerPlayer owner, Object target) {
        if (target instanceof BlockPos pos) {
            return new DarkmatterEntanglementData.Location(owner.level().dimension().identifier(), pos);
        }
        if (target instanceof ProgramBlockPosition(var dimension, var x, var y, var z)) {
            return new DarkmatterEntanglementData.Location(dimension,
                    new BlockPos(x, y, z));
        }
        return null;
    }

    private static DarkmatterEntanglementData data(ServerPlayer owner) {
        return DarkmatterEntanglementData.get(owner.level().getServer());
    }

    public record Balance(double cp, double mp, double life) {
    }
}
