package org.academy.addon.common.world.level.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.academy.addon.common.darkmatter.DarkmatterBlockBehavior;
import org.academy.addon.common.darkmatter.DarkmatterBlockProfile;
import org.academy.addon.common.world.level.block.DarkmatterConfigurableBlock;
import org.academy.addon.registry.AddonBlockEntityTypes;
import org.academy.addon.server.ability.DarkmatterBlockViews;
import org.academy.addon.server.ability.DarkmatterEntanglementData;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class DarkmatterBlockEntity extends BlockEntity {
    private DarkmatterBlockProfile profile = DarkmatterBlockProfile.DEFAULT;
    private @Nullable UUID owner;
    private @Nullable UUID endpoint;
    private boolean falling;
    private boolean powered;
    private long delayUntil = -1;
    private long signalUntil = -1;
    private boolean emitting;
    private long lastStepTick = Long.MIN_VALUE;

    public DarkmatterBlockEntity(BlockPos pos, BlockState state) {
        super(AddonBlockEntityTypes.DARKMATTER_BLOCK.get(), pos, state);
    }

    public DarkmatterBlockProfile profile() {
        return profile;
    }

    public void setProfile(@Nullable DarkmatterBlockProfile profile) {
        this.profile = profile == null ? DarkmatterBlockProfile.DEFAULT : profile;
        syncProfileState();
        setChanged();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        syncProfileState();
    }

    private void syncProfileState() {
        if (level instanceof ServerLevel server
                && getBlockState().getBlock() instanceof DarkmatterConfigurableBlock block) {
            var state = block.stateForProfile(profile, server, worldPosition);
            if (state != getBlockState()) server.setBlockAndUpdate(worldPosition, state);
        }
    }

    public @Nullable UUID owner() {
        return owner;
    }

    public void initialize(DarkmatterBlockProfile profile, @Nullable UUID owner) {
        this.owner = owner;
        if (owner != null && endpoint == null) endpoint = UUID.randomUUID();
        setProfile(profile);
    }

    public @Nullable UUID endpoint() {
        return endpoint;
    }

    public @Nullable UUID ensureEndpoint() {
        if (owner != null && endpoint == null) {
            endpoint = UUID.randomUUID();
            setChanged();
        }
        return endpoint;
    }

    public void beginFall() {
        falling = true;
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (!falling && owner != null && endpoint != null && level instanceof ServerLevel server) {
            DarkmatterEntanglementData.get(server.getServer()).remove(owner, endpoint);
        }
    }

    public boolean powerChanged(boolean signal) {
        if (powered == signal) return false;
        powered = signal;
        setChanged();
        return true;
    }

    public long delayUntil() {
        return delayUntil;
    }

    public void setDelayUntil(long time) {
        delayUntil = time;
        setChanged();
    }

    public boolean acceptStep(long tick) {
        if (lastStepTick != Long.MIN_VALUE && tick - lastStepTick < 10) return false;
        lastStepTick = tick;
        return true;
    }

    public long signalUntil() {
        return signalUntil;
    }

    public boolean emitting() {
        return emitting;
    }

    public void setSignalUntil(long time) {
        signalUntil = time;
        setChanged();
    }

    public boolean updateSignal(long time) {
        var next = signalUntil > time;
        if (next == emitting) return false;
        emitting = next;
        setChanged();
        return true;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("hardness_milli", Math.round(profile.hardness() * 1_000.0f));
        output.putInt("explosion_resistance_milli",
                Math.round(profile.explosionResistance() * 1_000.0f));
        output.putBoolean("gravity", profile.gravity());
        output.store("profile", DarkmatterBlockProfile.CODEC, profile);
        if (owner != null) output.store("owner", UUIDUtil.CODEC, owner);
        if (endpoint != null) output.store("endpoint", UUIDUtil.CODEC, endpoint);
        output.putBoolean("powered", powered);
        output.putLong("delay_until", delayUntil);
        output.putLong("signal_until", signalUntil);
        output.putBoolean("emitting", emitting);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        profile = input.read("profile", DarkmatterBlockProfile.CODEC).orElseGet(() -> new DarkmatterBlockProfile(
                input.getFloatOr("hardness", input.getIntOr("hardness_milli", 5_000) / 1_000.0f),
                input.getFloatOr("explosion_resistance", input.getIntOr("explosion_resistance_milli", 30_000) / 1_000.0f),
                input.getBooleanOr("gravity", false)));
        owner = input.read("owner", UUIDUtil.CODEC).orElse(null);
        endpoint = input.read("endpoint", UUIDUtil.CODEC).orElse(null);
        powered = input.getBooleanOr("powered", false);
        delayUntil = input.getLongOr("delay_until", -1);
        signalUntil = input.getLongOr("signal_until", -1);
        emitting = input.getBooleanOr("emitting", false);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return updateFor(DarkmatterBlockViews.observer());
    }

    public CompoundTag updateFor(@Nullable UUID observer) {
        var tag = new CompoundTag();
        tag.putFloat("hardness", profile.hardness());
        tag.putFloat("explosion_resistance", profile.explosionResistance());
        tag.putBoolean("gravity", profile.gravity());
        var behavior = profile.behavior();
        if (behavior.customAppearance() || !behavior.passage().equals(DarkmatterBlockBehavior.AccessRule.NONE)) {
            DarkmatterBlockProfile.CODEC.encodeStart(NbtOps.INSTANCE, visibleProfile(observer))
                    .result().ifPresent(encoded -> tag.put("profile", encoded));
        }
        return tag;
    }

    private DarkmatterBlockProfile visibleProfile(@Nullable UUID observer) {
        var behavior = profile.behavior();
        var passage = observer != null && behavior.passage().permits(observer)
                ? new DarkmatterBlockBehavior.AccessRule(false, List.of(observer)) : DarkmatterBlockBehavior.AccessRule.NONE;
        var visibility = behavior.visibility().equals(DarkmatterBlockBehavior.AccessRule.ALL)
                || observer != null && behavior.visibility().permits(observer)
                ? DarkmatterBlockBehavior.AccessRule.ALL : DarkmatterBlockBehavior.AccessRule.NONE;
        return new DarkmatterBlockProfile(profile.hardness(), profile.explosionResistance(),
                profile.gravity(), new DarkmatterBlockBehavior(behavior.template(), 1, Optional.empty(), 0, 20,
                DarkmatterBlockBehavior.Effect.NONE, passage, visibility, DarkmatterBlockBehavior.Funding.CASTER,
                behavior.glint(), behavior.jadeDisguise(), false));
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
