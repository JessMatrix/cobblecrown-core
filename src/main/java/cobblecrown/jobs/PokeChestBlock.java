package cobblecrown.jobs;

import cobblecrown.Content;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Gives jobs to pastured Pokemon nearby. */
public final class PokeChestBlock extends BaseEntityBlock {
    private static final MapCodec<PokeChestBlock> CODEC = simpleCodec(PokeChestBlock::new);

    public PokeChestBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<PokeChestBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PokeChestBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide()
                ? null
                : createTickerHelper(type, Content.POKE_CHEST_ENTITY.get(), (l, p, s, chest) -> chest.tick());
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PokeChestBlockEntity chest) {
            if (player.isShiftKeyDown()) Jobs.report(player, chest);
            else player.openMenu(chest);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!next.is(this) && level.getBlockEntity(pos) instanceof PokeChestBlockEntity chest)
            Containers.dropContents(level, pos, chest.cargo);
        Containers.dropContentsOnDestroy(state, next, level, pos);
        super.onRemove(state, level, pos, next, moved);
    }
}
