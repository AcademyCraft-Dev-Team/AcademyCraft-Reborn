package org.academy.internal.common.world.level.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.academy.AcademyCraft;
import org.academy.api.common.wireless.WirelessNode;
import org.academy.api.common.wireless.WirelessUser;
import org.academy.internal.common.util.EnergyChargeHelper;
import org.academy.internal.server.misaka.MisakaNetworkCoverage;
import org.academy.internal.server.wireless.WirelessManager;
import org.academy.internal.server.world.level.storage.WirelessNetworkData;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.*;

import static net.minecraft.world.level.block.Block.UPDATE_CLIENTS;
import static net.minecraft.world.level.block.Block.UPDATE_NEIGHBORS;

public final class WirelessNodeBlockEntity extends BlockEntity
        implements WirelessNode, WirelessUser, Container, OwnedDevice {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final int MAX_ENERGY = 2_400_000;
    private static final int TRANSFER_RATE = 20000;
    private static final long MISSING_CONFIG_RETRY_INTERVAL = 600L;
    private static final Direction[] SIDES = Direction.values();
    public final AnimationState coreState = new AnimationState();
    public final EnergyRate inputRate = new EnergyRate();
    public final EnergyRate outputRate = new EnergyRate();
    private final EnergyUpdateThrottle energyUpdates = new EnergyUpdateThrottle();
    private final WirelessNodeEnergy wired = new WirelessNodeEnergy(this);
    public WirelessNetworkData.@Nullable NodeConfig cachedConfig = null;
    public NonNullList<ItemStack> items = NonNullList.withSize(2, ItemStack.EMPTY);
    public int connectedUsersCount;
    public int maxConnectedUsers;
    public int radius;
    public int ticks;
    private int energyStored = 5000;
    private int faceModes;
    private @Nullable List<BlockCapabilityCache<EnergyHandler, @Nullable Direction>> feNeighbors;
    private long nextMissingConfigRetryTick = Long.MIN_VALUE;
    @Nullable
    private BlockPos connectedNodePos = null;
    @Nullable
    private UUID ownerUuid;

    public WirelessNodeBlockEntity(BlockPos pos, BlockState blockState) {
        super(BlockEntityTypes.WIRELESS_NODE.get(), pos, blockState);
        coreState.start(ticks);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (level instanceof ServerLevel serverLevel) {
            WirelessNetworkData.get(serverLevel).unregisterNode(pos, serverLevel);
        }
    }

    @Override
    public void setRemoved() {
        feNeighbors = null;
        super.setRemoved();
    }

    public void serverTick(ServerLevel serverLevel, BlockPos pos) {
        energyUpdates.flush(this, energyStored);
        var networkData = WirelessNetworkData.get(serverLevel);
        if (cachedConfig == null) {
            cachedConfig = networkData.getNodeConfig(pos);
            if (cachedConfig == null && serverLevel.getGameTime() >= nextMissingConfigRetryTick) {
                nextMissingConfigRetryTick = serverLevel.getGameTime() + MISSING_CONFIG_RETRY_INTERVAL;
                cachedConfig = networkData.ensureNodeRegistered(pos);
                if (cachedConfig != null) {
                    LOGGER.info("Wireless Node BE at {} was missing from SavedData and has been re-registered as '{}'.",
                            pos, cachedConfig.name);
                } else if (serverLevel.getGameTime() > 1) {
                    LOGGER.warn("Wireless Node BE at {} ticking but not registered in SavedData; "
                                    + "automatic registration failed, retrying in {} ticks.",
                            pos, MISSING_CONFIG_RETRY_INTERVAL);
                }
            }
            if (cachedConfig == null) return;
        }

        Map<WirelessUser, WirelessNetworkData.UserConfig> userMap = new LinkedHashMap<>();
        List<BlockPos> toRemove = new ArrayList<>();

        var connectedUsers = new ArrayList<>(cachedConfig.connectedUsers.entrySet());
        connectedUsers.sort(Comparator.comparingLong(entry -> entry.getKey().asLong()));
        for (var entry : connectedUsers) {
            var userPos = entry.getKey();
            var chunk = serverLevel.getChunkSource().getChunkNow(userPos.getX() >> 4, userPos.getZ() >> 4);
            if (chunk == null) {
                continue;
            }
            var userBE = chunk.getBlockEntity(userPos);
            if (userPos.equals(pos) || !(userBE instanceof WirelessUser user)
                    || !Objects.equals(user.getConnectedNodePosition(), pos)
                    || userPos.distSqr(pos) > (double) cachedConfig.radius * cachedConfig.radius) {
                toRemove.add(userPos);
            } else {
                userMap.put(user, entry.getValue());
            }
        }

        for (var blockPos : toRemove) {
            handleUserDisconnect(serverLevel, blockPos);
        }

        var newConnectedUsersCount = cachedConfig.connectedUsers.size();
        var radiusChanged = radius != cachedConfig.radius;
        var networkInfoChanged = connectedUsersCount != newConnectedUsersCount
                || maxConnectedUsers != cachedConfig.maxConnections
                || radiusChanged;
        connectedUsersCount = newConnectedUsersCount;
        maxConnectedUsers = cachedConfig.maxConnections;
        radius = cachedConfig.radius;
        if (radiusChanged) {
            MisakaNetworkCoverage.invalidate();
        }

        WirelessManager.balanceEnergy(this, userMap);
        for (int slot = 0; slot < getContainerSize(); slot++) {
            EnergyChargeHelper.transferToItem(this, this, slot, 1_000);
        }
        pushFeToNeighbors(serverLevel);

        if (networkInfoChanged) {
            setChanged();
            serverLevel.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    public FaceMode faceMode(@Nullable Direction side) {
        if (side == null) return faceModes == 0 ? FaceMode.OUTPUT : FaceMode.DISABLED;
        return switch ((faceModes >>> (side.ordinal() * 2)) & 3) {
            case 0 -> FaceMode.OUTPUT;
            case 1 -> FaceMode.INPUT;
            default -> FaceMode.DISABLED;
        };
    }

    public void setFaceMode(Direction side, FaceMode mode) {
        if (!(level instanceof ServerLevel server) || isRemoved() || faceMode(side) == mode) return;
        int shift = side.ordinal() * 2;
        faceModes = (faceModes & ~(3 << shift)) | (mode.ordinal() << shift);
        setChanged();
        invalidateCapabilities();
        server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
    }

    public @Nullable EnergyHandler fePort(@Nullable Direction side) {
        return wired.port(side);
    }

    void recordTransfer(int received, int sent) {
        if (level instanceof ServerLevel server) {
            long tick = server.getGameTime();
            inputRate.record(tick, received);
            outputRate.record(tick, sent);
        }
    }

    private void pushFeToNeighbors(ServerLevel level) {
        if (wired.available() == 0) return;
        if (feNeighbors == null) {
            feNeighbors = new ArrayList<>(SIDES.length);
            for (var side : SIDES) {
                feNeighbors.add(BlockCapabilityCache.create(
                        Capabilities.Energy.BLOCK, level, worldPosition.relative(side), side.getOpposite(),
                        () -> !isRemoved(), () -> {
                        }));
            }
        }
        int start = Math.floorMod(level.getServer().getTickCount(), feNeighbors.size());
        for (int index = 0; index < feNeighbors.size(); index++) {
            int available = wired.available();
            if (available <= 0) return;
            int face = (start + index) % feNeighbors.size();
            if (faceMode(SIDES[face]) != FaceMode.OUTPUT) continue;
            var target = feNeighbors.get(face).getCapability();
            if (target == null) continue;
            try (var transaction = Transaction.openRoot()) {
                int inserted = target.insert(available, transaction);
                if (inserted > 0 && wired.extract(inserted, transaction) == inserted) {
                    transaction.commit();
                }
            }
        }
    }

    private void handleUserDisconnect(ServerLevel level, BlockPos userPos) {
        LOGGER.warn("Node at {} detected invalid or missing user at {}. Requesting disconnect from SavedData.", worldPosition, userPos);
        var networkData = WirelessNetworkData.get(level);
        var removed = networkData.disconnectUserFromNode(worldPosition, userPos);
        if (removed) {
            cachedConfig = networkData.getNodeConfig(worldPosition);
            LOGGER.debug("Successfully disconnected user {} from node {} in SavedData.", userPos, worldPosition);
        } else {
            LOGGER.warn("Failed request to disconnect user {} from node {} in SavedData.", userPos, worldPosition);
        }
        var chunk = level.getChunkSource().getChunkNow(userPos.getX() >> 4, userPos.getZ() >> 4);
        var userBE = chunk == null ? null : chunk.getBlockEntity(userPos);
        if (userBE instanceof WirelessUser user
                && Objects.equals(user.getConnectedNodePosition(), worldPosition)) {
            try {
                user.setConnectedNodePosition(null);
            } catch (Exception e) {
                LOGGER.error("Error notifying potentially invalid user BE at {} about disconnect: {}", userPos, e.getMessage());
            }
        }
    }

    @Override
    public int getEnergyStored() {
        return energyStored;
    }

    @Override
    public void setEnergyStored(int energy) {
        var oldEnergy = energyStored;
        energyStored = Mth.clamp(energy, 0, getMaxEnergyStorage());
        if (oldEnergy != energyStored) {
            markEnergyChanged();
        }
    }

    void setEnergyDuringTransaction(int energy) {
        energyStored = energy;
    }

    void markEnergyChanged() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            energyUpdates.markChanged();
        }
    }

    @Override
    public int extractFromUser(WirelessUser user, int maxAmount, boolean simulate) {
        try {
            int received = Mth.clamp(user.extractEnergy(maxAmount, simulate), 0, maxAmount);
            if (!simulate) recordTransfer(received, 0);
            return received;
        } catch (Exception e) {
            LOGGER.error("Error extracting energyCost from user at {}: {}", user, e.getMessage());
            return 0;
        }
    }

    @Override
    public int insertIntoUser(WirelessUser user, int maxAmount, boolean simulate) {
        try {
            int sent = Mth.clamp(user.receiveEnergy(maxAmount, simulate), 0, maxAmount);
            if (!simulate) recordTransfer(0, sent);
            return sent;
        } catch (Exception e) {
            LOGGER.error("Error inserting energyCost into user at {}: {}", user, e.getMessage());
            return 0;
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
        return connectedNodePos;
    }

    @Override
    public void setConnectedNodePosition(@Nullable BlockPos nodePos) {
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
        return wired.extractForItem(maxExtract, simulate);
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        var maxEnergyCanStore = getMaxEnergyStorage();
        var energyStoredDouble = getEnergyStored();
        var maxCanReceive = Math.max(0, maxEnergyCanStore - energyStoredDouble);
        var energyToReceive = Math.min(maxReceive, maxCanReceive);
        if (energyToReceive <= 0) return 0;
        if (!simulate) {
            setEnergyStored(getEnergyStored() + energyToReceive);
            recordTransfer(energyToReceive, 0);
        }
        return energyToReceive;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        ContainerHelper.saveAllItems(output, items);
        output.putInt("energy_stored", energyStored);
        output.putInt("fe_faces", faceModes);
        output.putInt("connected_users_count", connectedUsersCount);
        output.putInt("max_connected_users", maxConnectedUsers);
        output.putInt("radius", radius);
        if (connectedNodePos != null) {
            output.putLong("connected_node_pos", connectedNodePos.asLong());
        }
        saveOwner(output);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        items = NonNullList.withSize(getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(input, items);
        energyStored = Mth.clamp(input.getIntOr("energy_stored", 0), 0, getMaxEnergyStorage());
        faceModes = input.getIntOr("fe_faces", 0) & 0xFFF;
        connectedUsersCount = Math.max(0, input.getIntOr("connected_users_count", 0));
        maxConnectedUsers = Math.max(0, input.getIntOr("max_connected_users", 0));
        radius = Math.max(0, input.getIntOr("radius", 0));
        connectedNodePos = null;
        input.getLong("connected_node_pos").ifPresent(nodePos -> connectedNodePos = BlockPos.of(nodePos));
        cachedConfig = null;
        loadOwner(input);
    }

    @Override
    public @Nullable UUID getOwnerUuid() {
        return ownerUuid;
    }

    @Override
    public void setOwnerUuid(@Nullable UUID ownerUuid) {
        this.ownerUuid = ownerUuid;
        setChanged();
    }

    @Override
    public int getContainerSize() {
        return 2;
    }

    @Override
    public boolean isEmpty() {
        return items.stream().allMatch(ItemStack::isEmpty);
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        var itemstack = ContainerHelper.removeItem(items, slot, amount);
        if (!itemstack.isEmpty()) setChanged();
        return itemstack;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) stack.setCount(getMaxStackSize());
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), UPDATE_NEIGHBORS | UPDATE_CLIENTS);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    public void clearContent() {
        items.clear();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public int getMaxEnergyStorage() {
        return MAX_ENERGY;
    }

    @Override
    public int getEnergyTransferRate() {
        return TRANSFER_RATE;
    }

    public enum FaceMode {
        OUTPUT, INPUT, DISABLED;

        public FaceMode next() {
            return switch (this) {
                case OUTPUT -> INPUT;
                case INPUT -> DISABLED;
                case DISABLED -> OUTPUT;
            };
        }
    }
}
