package cobblecrown.economy;

import cobblecrown.Content;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.items.IItemHandler;

/** A crate, 2 blocks wide, that sells farmed goods for coins. Both halves do the same. */
public final class SellingBinBlock extends StandBlock implements EntityBlock {
    /** Whether goods can be seen in it. */
    public static final BooleanProperty FILLED = BooleanProperty.create("filled");
    /** The half without the block entity. */
    public static final BooleanProperty SECOND = BooleanProperty.create("second");

    static final Vec3i OTHER = new Vec3i(1, 0, 0);
    private static final List<Vec3i> PARTS = List.of(Vec3i.ZERO, OTHER);
    private static final VoxelShape SHAPE = box(0, 0, 0, 16, 14, 16);

    public SellingBinBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FILLED, false).setValue(SECOND, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FILLED, SECOND);
    }

    @Override
    protected List<Vec3i> parts() {
        return PARTS;
    }

    @Override
    protected Vec3i part(BlockState state) {
        return state.getValue(SECOND) ? OTHER : Vec3i.ZERO;
    }

    @Override
    protected BlockState as(BlockState state, Vec3i part) {
        return state.setValue(SECOND, part.equals(OTHER));
    }

    @Override
    protected String size() {
        return "2 wide";
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    // ---- The bin behind both halves ----
    private SellingBinBlockEntity bin(Level level, BlockPos pos, BlockState state) {
        BlockPos core = core(pos, state);
        return level.isLoaded(core) && level.getBlockEntity(core) instanceof SellingBinBlockEntity bin ? bin : null;
    }

    /** What hoppers and funnels get from either half. */
    public static IItemHandler machines(Level level, BlockPos pos, BlockState state) {
        SellingBinBlockEntity bin = ((SellingBinBlock) state.getBlock()).bin(level, pos, state);
        return bin == null ? null : bin.machines;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return isCore(state) ? new SellingBinBlockEntity(pos, state) : null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != Content.SELLING_BIN_ENTITY.get()) return null;
        BlockEntityTicker<SellingBinBlockEntity> ticker = (l, p, s, bin) -> bin.tick();
        return (BlockEntityTicker<T>) ticker;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        SellingBinBlockEntity bin = level.isClientSide() ? null : bin(level, pos, state);
        if (bin != null && placer instanceof ServerPlayer player) bin.owner(player.getUUID());
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        SellingBinBlockEntity bin = level.isClientSide() ? null : bin(level, pos, state);
        if (bin != null) player.openMenu(bin);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    /** Machines next to the second half have to notice when it comes and goes. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState before, boolean moved) {
        super.onPlace(state, level, pos, before, moved);
        if (!before.is(this)) level.invalidateCapabilities(pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!next.is(this)) {
            // Nobody loses the money that was still inside.
            if (level.getBlockEntity(pos) instanceof SellingBinBlockEntity bin) {
                for (ItemStack coins : bin.takeAll()) Block.popResource(level, pos, coins);
                Containers.dropContents(level, pos, bin);
            }
            level.invalidateCapabilities(pos);
        }
        super.onRemove(state, level, pos, next, moved);
    }
}
