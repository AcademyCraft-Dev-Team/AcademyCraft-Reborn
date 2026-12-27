package org.academy.internal.common.world.level.block.entity;

import org.academy.api.common.data.TagReader;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.academy.internal.common.world.entity.misaka.MisakaFoodTraits;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.entity.misaka.MisakaSisterRosterSync;
import org.academy.internal.common.world.inventory.MisakaDiningTableMenu;

import java.util.Comparator;

public final class MisakaDiningTableBlockEntity extends BaseContainerBlockEntity implements GeoBlockEntity {
    public static final int SLOT_COUNT = 9;
    private static final String FOOD_VISIBLE = "food_visible";
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private NonNullList<ItemStack> items = NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY);
    private boolean foodVisible;

    public MisakaDiningTableBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntityTypes.MISAKA_DINING_TABLE.get(), pos, state);
    }

    public static void tick(Level level, BlockPos pos, BlockState state, MisakaDiningTableBlockEntity table) {
        if (!(level instanceof ServerLevel server) || (level.getGameTime() + pos.hashCode()) % 20 != 0
                || table.isEmpty()) return;
        var center = new ChunkPos(pos);
        var bounds = new AABB(center.getMinBlockX() - 16, server.getMinBuildHeight(), center.getMinBlockZ() - 16,
                center.getMaxBlockX() + 17, (server.getMaxBuildHeight() - 1) + 1, center.getMaxBlockZ() + 17);

        var sisters = server.getEntitiesOfClass(MisakaSisterEntity.class, bounds,
                sister -> center.getChessboardDistance(sister.chunkPosition()) <= 1
                        && sister.isAlive() && sister.isAwakened() && !sister.isIncapacitated()
                        && sister.getFoodData().needsFood());
        sisters.sort(Comparator.comparingInt(MisakaSisterEntity::getFoodLevel));
        for (var sister : sisters) {
            if (table.isEmpty() || table.isRemoved()) break;
            table.serve(sister, level.getGameTime());
        }
    }

    private void serve(MisakaSisterEntity sister, long gameTime) {
        for (int slot = 0; slot < SLOT_COUNT; ++slot) {
            var stack = getItem(slot);
            if (!MisakaFoodTraits.isTower(stack)) continue;
            var food = stack.get(DataComponents.FOOD);
            if (food == null || !sister.getFoodData().canTakeTableMeal(gameTime, food.nutrition())) continue;
            var serving = removeItem(slot, 1);
            MisakaFoodTraits.applyTo(sister, serving);
            sister.onSelfFed(serving);
            MisakaSisterRosterSync.syncStarvingToRoster(sister);
            return;
        }
    }

    @Override
    protected Component getDefaultName() {
        return Component.translatable("block.academy.misaka_dining_table");
    }

    @Override
    protected MisakaDiningTableMenu createMenu(int id, Inventory inventory) {
        return new MisakaDiningTableMenu(id, inventory, this);
    }

    @Override
    public int getContainerSize() {
        return SLOT_COUNT;
    }

    @Override
    protected NonNullList<ItemStack> getItems() {
        return items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return MisakaFoodTraits.isTower(stack);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (stack.isEmpty() || canPlaceItem(slot, stack)) {
            super.setItem(slot, stack);
        }
    }

    @Override
    public void clearContent() {
        super.clearContent();
        setChanged();
    }

    public boolean hasFood() {
        return level != null && level.isClientSide() ? foodVisible : !isEmpty();
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (level instanceof ServerLevel server && foodVisible != hasFood()) {
            foodVisible = hasFood();
            server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var input = new TagReader(registries, tag);
        super.loadAdditional(tag, registries);
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
        foodVisible = input.getBooleanOr(FOOD_VISIBLE, !isEmpty());
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.putBoolean(FOOD_VISIBLE, hasFood());
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }
}
