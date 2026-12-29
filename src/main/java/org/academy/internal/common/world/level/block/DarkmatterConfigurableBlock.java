package org.academy.internal.common.world.level.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.EventHooks;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockProfile;
import org.academy.api.common.ability.darkmatter.DarkmatterBlockBehavior.Trigger;
import org.academy.api.server.ability.darkmatter.DarkmatterBlocks;
import org.academy.api.server.ability.darkmatter.DarkmatterEntanglement;
import org.academy.internal.common.world.item.DarkmatterBlockItem;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
import org.academy.internal.server.ability.DarkmatterEntanglementData;
import org.academy.api.common.structure.StructureBlockData;
import org.jspecify.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;

/**
 * Full-cube dark matter whose physical behavior is supplied by its block entity profile.
 */
public final class DarkmatterConfigurableBlock extends FallingBlock implements EntityBlock, StructureBlockData.MovableBlock {
    public static final BooleanProperty GRAVITY = BooleanProperty.create("gravity");
    public static final BooleanProperty CUSTOM_APPEARANCE = BooleanProperty.create("custom_appearance");
    public static final BooleanProperty WEATHER_COVER = BooleanProperty.create("weather_cover");
    public static final MapCodec<DarkmatterConfigurableBlock> CODEC =
            simpleCodec(DarkmatterConfigurableBlock::new);

    public DarkmatterConfigurableBlock(Properties properties) {
        super(properties);
        // Older chunks have neither this property nor a heightmap entry for this block.
        registerDefaultState(stateDefinition.any().setValue(GRAVITY, false).setValue(CUSTOM_APPEARANCE, false)
                .setValue(WEATHER_COVER, false));
    }

    @Override
    protected MapCodec<? extends FallingBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(GRAVITY, CUSTOM_APPEARANCE, WEATHER_COVER);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        var profile = DarkmatterBlockItem.profile(context.getItemInHand());
        return DarkmatterBlocks.validProfile(profile) ? stateForProfile(profile, context.getLevel(), context.getClickedPos()) : null;
    }

    public BlockState stateForProfile(DarkmatterBlockProfile profile) {
        return stateForProfile(profile, EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    public BlockState stateForProfile(DarkmatterBlockProfile profile, BlockGetter level, BlockPos pos) {
        var behavior = profile.behavior();
        var cover = !behavior.passage().equals(DarkmatterBlockBehavior.AccessRule.ALL)
                && behavior.template().flatMap(DarkmatterConfigurableBlock::resolveTemplate)
                .map(template -> !template.getCollisionShape(level, pos).isEmpty()).orElse(true);
        return defaultBlockState().setValue(GRAVITY, profile.gravity())
                .setValue(CUSTOM_APPEARANCE, behavior.customAppearance()).setValue(WEATHER_COVER, cover);
    }

    @Override
    public Optional<BlockState> structureModel(BlockState state, CompoundTag data, Optional<UUID> observer) {
        if (!state.getValue(CUSTOM_APPEARANCE)) return Optional.of(state);
        var profile = Optional.ofNullable(data.get("profile"))
                .flatMap(tag -> DarkmatterBlockProfile.CODEC.parse(NbtOps.INSTANCE, tag).result());
        if (profile.isEmpty()) return Optional.empty();
        var behavior = profile.get().behavior();
        var visibility = behavior.visibility();
        if (!visibility.equals(DarkmatterBlockBehavior.AccessRule.ALL) && observer.filter(visibility::permits).isEmpty()) {
            return Optional.empty();
        }
        return behavior.template().flatMap(DarkmatterConfigurableBlock::resolveTemplate)
                .filter(template -> template.getRenderShape() == RenderShape.MODEL && !template.hasBlockEntity())
                .or(() -> Optional.of(state.setValue(CUSTOM_APPEARANCE, false)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(CUSTOM_APPEARANCE) ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos,
                           BlockState oldState, boolean isMoving) {
        if (state.getValue(GRAVITY)) level.scheduleTick(pos, this, getDelayAfterPlace());
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level,
                                     ScheduledTickAccess scheduledTicks, BlockPos pos,
                                     Direction direction, BlockPos neighborPos,
                                     BlockState neighborState, RandomSource random) {
        if (state.getValue(GRAVITY)) scheduledTicks.scheduleTick(pos, this, getDelayAfterPlace());
        return state;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(GRAVITY) || !isFree(level.getBlockState(pos.below()))
                || pos.getY() < level.getMinY()) return;
        var blockEntity = level.getBlockEntity(pos);
        var data = blockEntity == null ? null
                : blockEntity.saveWithoutMetadata(level.registryAccess());
        if (blockEntity instanceof DarkmatterBlockEntity block) block.beginFall();
        var falling = FallingBlockEntity.fall(level, pos, state);
        falling.blockData = data;
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                           BlockEntityType<T> type) {
        if (!(level instanceof ServerLevel server)) return null;
        return (world, pos, current, entity) -> {
            if (!(entity instanceof DarkmatterBlockEntity block)) return;
            var gameTime = level.getGameTime();
            if (block.delayUntil() >= 0 && block.delayUntil() <= gameTime) {
                block.setDelayUntil(-1);
                DarkmatterBlocks.fire(server, pos, block, Trigger.DELAY, null, null);
                if (block.isRemoved()) return;
            }
            if (block.updateSignal(gameTime)) level.updateNeighborsAt(pos, this);
            if (gameTime % DarkmatterEntanglement.PRODUCTION_INTERVAL_TICKS == 0) DarkmatterEntanglement.tick(server, block);
        };
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return level.getBlockEntity(pos) instanceof DarkmatterBlockEntity block && block.emitting() ? 15 : 0;
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor,
                                   @Nullable Orientation orientation, boolean isMoving) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof DarkmatterBlockEntity block) {
            var powered = level.hasNeighborSignal(pos);
            if (block.powerChanged(powered) && powered) DarkmatterBlocks.fire(server, pos, block, Trigger.REDSTONE, null, null);
        }
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                         Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand == InteractionHand.MAIN_HAND) fire(level, pos, Trigger.INTERACT, player);
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected void attack(BlockState state, Level level, BlockPos pos, Player player) {
        fire(level, pos, Trigger.MINE, player);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof DarkmatterBlockEntity block
                && block.profile().behavior().listensTo(Trigger.STEP) && block.acceptStep(level.getGameTime())) {
            DarkmatterBlocks.fire(server, pos, block, Trigger.STEP, entity, entity);
        }
        super.stepOn(level, pos, state, entity);
    }

    @Override
    public void onLand(Level level, BlockPos pos, BlockState state, BlockState replaced, FallingBlockEntity falling) {
        if (level instanceof ServerLevel server && falling.blockData != null) {
            var data = falling.blockData;
            var owner = data.read("owner", UUIDUtil.CODEC).orElse(null);
            var endpoint = data.read("endpoint", UUIDUtil.CODEC).orElse(null);
            var behavior = data.read("profile", DarkmatterBlockProfile.CODEC).orElse(DarkmatterBlockProfile.DEFAULT).behavior();
            level.getEntitiesOfClass(LivingEntity.class,
                            falling.getBoundingBox().inflate(.1), Entity::isAlive).stream()
                    .min(Comparator.comparingInt(Entity::getId))
                    .ifPresent(hit -> DarkmatterBlocks.fire(server, pos, owner, endpoint, behavior, Trigger.IMPACT, null, hit));
        }
    }

    @Override
    public void onBrokenAfterFall(Level level, BlockPos pos, FallingBlockEntity falling) {
        if (level instanceof ServerLevel server && falling.blockData != null) {
            var data = falling.blockData;
            data.read("owner", UUIDUtil.CODEC).ifPresent(owner -> data.read("endpoint", UUIDUtil.CODEC)
                    .ifPresent(endpoint -> DarkmatterEntanglementData
                            .get(server.getServer()).remove(owner, endpoint)));
        }
    }

    private static void fire(Level level, BlockPos pos, Trigger trigger, @Nullable Entity actor) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof DarkmatterBlockEntity block) {
            DarkmatterBlocks.fire(server, pos, block, trigger, actor, null);
        }
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (context instanceof EntityCollisionContext entityContext && entityContext.getEntity() != null
                && profile(level, pos).behavior().passage().permits(entityContext.getEntity().getUUID())) return Shapes.empty();
        return template(level, pos).map(template -> template.getCollisionShape(level, pos, context))
                .orElseGet(() -> super.getCollisionShape(state, level, pos, context));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return template(level, pos).map(template -> template.getShape(level, pos, context))
                .orElseGet(() -> super.getShape(state, level, pos, context));
    }

    public static Optional<BlockState> resolveTemplate(Identifier id) {
        return BuiltInRegistries.BLOCK.getOptional(id)
                .filter(block -> !(block instanceof DarkmatterConfigurableBlock))
                .map(Block::defaultBlockState)
                .filter(state -> !state.isAir() && state.getFluidState().isEmpty());
    }

    private static Optional<BlockState> template(BlockGetter level, BlockPos pos) {
        return profile(level, pos).behavior().template().flatMap(DarkmatterConfigurableBlock::resolveTemplate);
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player,
                                       BlockGetter level, BlockPos pos) {
        var hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0.0f) return 0.0f;
        if (hardness == 0.0f) return 1.0f;
        var divisor = EventHooks.doPlayerHarvestCheck(
                player, state, level, pos) ? 30.0f : 100.0f;
        return player.getDestroySpeed(state, pos) / hardness / divisor;
    }

    @Override
    public float getExplosionResistance(BlockState state, BlockGetter level,
                                        BlockPos pos, Explosion explosion) {
        return profile(level, pos).explosionResistance();
    }

    @Override
    protected void onExplosionHit(BlockState state, ServerLevel level, BlockPos pos,
                                  Explosion explosion,
                                  BiConsumer<ItemStack, BlockPos> onHit) {
        if (state.isAir() || explosion.getBlockInteraction()
                == Explosion.BlockInteraction.TRIGGER_BLOCK) return;
        var blockProfile = profile(level, pos);
        if (state.canDropFromExplosion(level, pos, explosion)) {
            onHit.accept(configuredStack(blockProfile), pos);
        }
        var snapshot = level.getBlockEntity(pos);
        state.onBlockExploded(level, pos, explosion);
        if (snapshot instanceof DarkmatterBlockEntity block) {
            DarkmatterBlocks.fire(level, pos, block, Trigger.BREAK, explosion.getIndirectSourceEntity(), null);
        }
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DarkmatterBlockEntity(pos, state);
    }

    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state,
                              @Nullable BlockEntity blockEntity, ItemStack tool) {
        player.awardStat(Stats.BLOCK_MINED.get(this));
        player.causeFoodExhaustion(0.005f);
        if (level instanceof ServerLevel server) {
            popResource(level, pos, configuredStack(blockEntity instanceof DarkmatterBlockEntity darkmatter
                    ? darkmatter.profile() : DarkmatterBlockProfile.DEFAULT));
            if (blockEntity instanceof DarkmatterBlockEntity block) {
                DarkmatterBlocks.fire(server, pos, block, Trigger.BREAK, player, null);
            }
        }
    }

    @Override
    @Deprecated
    protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state,
                                          boolean includeData) {
        return configuredStack(profile(level, pos));
    }

    public static DarkmatterBlockProfile profile(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof DarkmatterBlockEntity blockEntity
                ? blockEntity.profile() : DarkmatterBlockProfile.DEFAULT;
    }

    private static ItemStack configuredStack(DarkmatterBlockProfile profile) {
        var stack = new ItemStack(Items.DARKMATTER_BLOCK.get());
        DarkmatterBlockItem.setProfile(stack, profile);
        return stack;
    }

    @Override
    public int getDustColor(BlockState state, BlockGetter level, BlockPos pos) {
        return 0x7777AA;
    }
}
