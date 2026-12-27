package org.academy.internal.common.world.level.block.entity;

import org.academy.api.common.data.TagWriter;
import org.academy.api.common.data.TagReader;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.wireless.WirelessNode;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.client.definitions.AbilityDeveloperAnimation;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class AbilityDeveloperBlockEntity extends MultiBlockEntity implements WirelessUser/*, GeoBlockEntity*/ {
    private final EnergyUpdateThrottle energyUpdates = new EnergyUpdateThrottle();
    public static final int CLOSE_DELAY_TICKS = 20;
    public static final int MAX_ENERGY_STORAGE = 1_440_000;

    public final AnimationState openingState = new AnimationState();
    public final AnimationState closingState = new AnimationState();
    public final AnimationState standingState = new AnimationState();
    public final AnimationState lyingDownState = new AnimationState();
    @Nullable
    public String name;
    public int energyStored;
    public int ticks;
    // Transient client animation state. Serializing it would let energy updates restart the door animation.
    public boolean isOpen = false;
    @Nullable
    private BlockPos connectedNodePos = null;
    private boolean playerNearby = false;
    private int closeDelayTicks = -1;

    public AbilityDeveloperBlockEntity(BlockPos pos, BlockState blockState) {
        super(BlockEntityTypes.ABILITY_DEVELOPER.get(), pos, blockState);
        if (isMain()) {
            lyingDownState.start(ticks);
        }
    }

    public void setOpen(boolean open) {
        var targetAnimationState = open ? openingState : closingState;
        if (isOpen == open && targetAnimationState.isStarted()) return;

        var previousIsOpen = isOpen;
        isOpen = open;
        var currentAnimationState = previousIsOpen ? openingState : closingState;
        var targetAnimationDefinition = open ? AbilityDeveloperAnimation.OPENING : AbilityDeveloperAnimation.CLOSING;
        currentAnimationState.updateTime(ticks, 1.0f);
        var elapsedMillis = currentAnimationState.getAccumulatedTime();
        openingState.stop();
        closingState.stop();
        if (elapsedMillis > 0) {
            var elapsedSeconds = elapsedMillis / 1000.0f;
            var totalDuration = targetAnimationDefinition.lengthInSeconds();
            var targetStartSeconds = Mth.clamp(totalDuration - elapsedSeconds, 0.0f, totalDuration);
            var targetElapsedTicks = (long) (targetStartSeconds * 20.0f);
            var adjustedStartTick = ticks - targetElapsedTicks;
            targetAnimationState.start((int) Mth.clamp(adjustedStartTick, Integer.MIN_VALUE, Integer.MAX_VALUE));
        } else {
            targetAnimationState.start(ticks);
        }
    }

    public void startOpening() {
        closeDelayTicks = CLOSE_DELAY_TICKS;
        setOpen(true);
    }

    public void keepOpen() {
        closeDelayTicks = -1;
        setOpen(true);
    }

    public void scheduleClosing() {
        closeDelayTicks = CLOSE_DELAY_TICKS;
    }

    private void handleStateChangeOnClient(boolean wasNearby, boolean isNearby) {
        if (wasNearby == isNearby) return;

        var currentAnimationState = wasNearby ? standingState : lyingDownState;
        var targetAnimationState = isNearby ? standingState : lyingDownState;
        var targetAnimationDefinition = isNearby ? AbilityDeveloperAnimation.STANDING : AbilityDeveloperAnimation.LYING_DOWN;

        currentAnimationState.updateTime(ticks, 1.0f);

        var elapsedMillis = currentAnimationState.getAccumulatedTime();
        currentAnimationState.stop();

        if (elapsedMillis > 0) {
            var elapsedSeconds = elapsedMillis / 1000.0f;
            var totalDuration = targetAnimationDefinition.lengthInSeconds();
            var targetStartSeconds = Mth.clamp(totalDuration - elapsedSeconds, 0.0f, totalDuration);
            var targetElapsedTicks = (long) (targetStartSeconds * 20.0f);
            var adjustedStartTick = ticks - targetElapsedTicks;
            targetAnimationState.start((int) Mth.clamp(adjustedStartTick, Integer.MIN_VALUE, Integer.MAX_VALUE));
        } else {
            targetAnimationState.start(ticks);
        }
    }

    @Override
    public boolean suppliesWirelessEnergy() {
        return false;
    }

    @Override
    public boolean acceptsWirelessEnergy() {
        return true;
    }

    @Override
    public @Nullable BlockPos getConnectedNodePosition() {
        if (!isMain() && level != null && mainPos != null) {
            var mainBE = getMain();
            if (mainBE instanceof AbilityDeveloperBlockEntity mainDevBE) {
                return mainDevBE.getConnectedNodePosition();
            }
            return null;
        }
        return connectedNodePos;
    }

    @Override
    public void setConnectedNodePosition(@Nullable BlockPos nodePos) {
        if (!isMain() && level != null && mainPos != null) {
            var mainBE = getMain();
            if (mainBE instanceof AbilityDeveloperBlockEntity mainDevBE) {
                mainDevBE.setConnectedNodePosition(nodePos);
            }
            return;
        }
        if (!Objects.equals(connectedNodePos, nodePos)) {
            connectedNodePos = nodePos;
            setChanged();
            if (level != null && !level.isClientSide()) {
                level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        if (maxExtract <= 0) return 0;
        if (!isMain() && level != null) {
            var mainBE = getMain();
            if (mainBE instanceof AbilityDeveloperBlockEntity mainDeveloper) {
                return mainDeveloper.extractEnergy(maxExtract, simulate);
            }
            return 0;
        }
        var extracted = Math.min(maxExtract, energyStored);
        if (!simulate && extracted > 0) setEnergyStored(energyStored - extracted);
        return extracted;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        if (maxReceive <= 0) return 0;
        if (!isMain() && level != null) {
            var mainBE = getMain();
            if (mainBE instanceof AbilityDeveloperBlockEntity mainDeveloper) {
                return mainDeveloper.receiveEnergy(maxReceive, simulate);
            }
            return 0;
        }
        var maxEnergyCanStore = getMaxEnergyStorage();
        var energyStoredDouble = getEnergyStored();
        var maxCanReceive = Math.max(0, maxEnergyCanStore - energyStoredDouble);
        var energyToReceive = Math.min(maxReceive, maxCanReceive);
        if (energyToReceive <= 0) return 0;
        if (!simulate) setEnergyStored(getEnergyStored() + energyToReceive);
        return energyToReceive;
    }

    @Override
    public int getEnergyStored() {
        if (!isMain() && level != null) {
            var mainBE = getMain();
            if (mainBE instanceof AbilityDeveloperBlockEntity mainDeveloper) {
                return mainDeveloper.getEnergyStored();
            }
        }
        return energyStored;
    }

    public void setEnergyStored(int newEnergy) {
        var clamped = Mth.clamp(newEnergy, 0, getMaxEnergyStorage());
        if (clamped != energyStored) {
            energyStored = clamped;
            setChanged();
            if (level != null && !level.isClientSide()) {
                energyUpdates.markChanged();
            }
        }
    }

    @Override
    public int getMaxEnergyStorage() {
        return MAX_ENERGY_STORAGE;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var output = new TagWriter(registries, tag);
        super.saveAdditional(tag, registries);
        if (isMain()) {
            output.putInt("energy_stored", energyStored);
            if (connectedNodePos != null) {
                output.putLong("connected_node_pos", connectedNodePos.asLong());
            }
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var input = new TagReader(registries, tag);
        super.loadAdditional(tag, registries);
        if (isMain()) {
            energyStored = Mth.clamp(input.getIntOr("energy_stored", 0), 0, getMaxEnergyStorage());
            connectedNodePos = null;
            input.getLong("connected_node_pos").ifPresent(nodePos -> connectedNodePos = BlockPos.of(nodePos));
        } else {
            connectedNodePos = null;
            if (level != null && mainPos != null && level.isClientSide()) {
                var mainBE = level.getBlockEntity(mainPos);
                if (mainBE instanceof AbilityDeveloperBlockEntity mainDevBE) {
                    energyStored = mainDevBE.getEnergyStored();
                    connectedNodePos = mainDevBE.connectedNodePos;
                }
            }
        }
    }

    public void clientTick() {
        ticks++;

        if (isMain() && level != null) {
            if (closeDelayTicks > 0 && --closeDelayTicks == 0) {
                closeDelayTicks = -1;
                setOpen(false);
            }

            var wasNearby = playerNearby;
            var nearbyPlayers = level.getEntitiesOfClass(Player.class, new AABB(worldPosition).inflate(10.0));
            playerNearby = !nearbyPlayers.isEmpty() && energyStored > 0;

            if (wasNearby != playerNearby) {
                handleStateChangeOnClient(wasNearby, playerNearby);
            }
        }
    }

    public void serverTick(ServerLevel level) {
        energyUpdates.flush(this, energyStored);
        ticks++;
        if (!isMain() || connectedNodePos == null) return;
        // An unloaded or still-loading node remains a valid connection. Never wait for its chunk.
        var chunk = level.getChunkSource().getChunkNow(connectedNodePos.getX() >> 4, connectedNodePos.getZ() >> 4);
        if (chunk != null && !(chunk.getBlockEntity(connectedNodePos) instanceof WirelessNode)) {
            setConnectedNodePosition(null);
        }
    }

    public float getPodStandingTime(float partialTick) {
        var ageInTicks = ticks + partialTick;
        if (standingState.isStarted()) {
            standingState.updateTime(ageInTicks, 1.0f);
            var elapsedSeconds = standingState.getAccumulatedTime() / 1000.0f;
            return Mth.clamp(elapsedSeconds, 0.0f, 1.5f);
        }
        if (lyingDownState.isStarted()) {
            lyingDownState.updateTime(ageInTicks, 1.0f);
            var elapsedSeconds = lyingDownState.getAccumulatedTime() / 1000.0f;
            return Mth.clamp(1.5f - elapsedSeconds, 0.0f, 1.5f);
        }
        return 0.0f;
    }

    public float getPodRotationDegrees(float partialTick) {
        return Math.max(0, getPodStandingTime(partialTick) - 0.5f) * 60.0f;
    }

    public AABB getRenderBoundingBox() {
        var pos = Vec3.atCenterOf(getBlockPos());
        var radius = 5d;
        return new AABB(pos.x - radius, pos.y - radius, pos.z - radius, pos.x + radius, pos.y + radius, pos.z + radius);
    }
}
