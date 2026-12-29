package cobblecrown.economy;

import cobblecrown.Content;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One part of the Smith's stall, which is 3 wide, 3 high and 2 deep. The middle of the counter is the core: it has the
 * block entity, and it is where the item is placed.
 */
public final class LeagueShopBlock extends StandBlock implements EntityBlock {
    /** The column counts from the left, as the Smith sees it, and the row from the ground. */
    public static final IntegerProperty COL = IntegerProperty.create("col", 0, 2),
            ROW = IntegerProperty.create("row", 0, 2);
    /** The half behind the counter. */
    public static final BooleanProperty BACK = BooleanProperty.create("back");

    private static final List<Vec3i> PARTS = new ArrayList<>();

    static {
        for (int row = 0; row < 3; row++)
            for (int back = 0; back < 2; back++)
                for (int col : new int[] {0, -1, 1}) PARTS.add(new Vec3i(col, row, back));
    }

    public LeagueShopBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                defaultBlockState().setValue(COL, 1).setValue(ROW, 0).setValue(BACK, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, COL, ROW, BACK);
    }

    // ---- The parts ----
    @Override
    protected List<Vec3i> parts() {
        return PARTS;
    }

    @Override
    protected Vec3i part(BlockState state) {
        return new Vec3i(state.getValue(COL) - 1, state.getValue(ROW), state.getValue(BACK) ? 1 : 0);
    }

    @Override
    protected BlockState as(BlockState state, Vec3i part) {
        return state.setValue(COL, part.getX() + 1).setValue(ROW, part.getY()).setValue(BACK, part.getZ() == 1);
    }

    @Override
    protected String size() {
        return "3 wide, 3 high and 2 deep";
    }

    // ---- Shape ----
    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        int col = state.getValue(COL), row = state.getValue(ROW);
        boolean back = state.getValue(BACK), side = col != 1;
        Direction facing = state.getValue(FACING);
        if (row == 2) return turned(facing, 0, 4, 0, 16, 15, 16);
        // Room to see the Smith, and to click on him.
        if (!side) {
            if (!back) return row == 0 ? turned(facing, 0, 0, 1, 16, 16, 15) : Shapes.empty();
            return turned(facing, 4, 0, 3, 12, row == 0 ? 16 : 14, 11);
        }
        if (row == 0) return turned(facing, 0, 0, back ? 0 : 1, 16, 16, back ? 16 : 15);
        double post = col == 0 ? 1 : 12;
        return back ? turned(facing, post, 0, 12, post + 3, 16, 15) : turned(facing, post, 0, 2, post + 3, 16, 5);
    }

    // ---- Use ----
    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server) Shop.open(server, core(pos, state));
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return isCore(state) ? new LeagueShopBlockEntity(pos, state) : null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (type != Content.LEAGUE_SHOP_ENTITY.get()) return null;
        BlockEntityTicker<LeagueShopBlockEntity> ticker = (l, p, s, shop) -> shop.tick();
        return (BlockEntityTicker<T>) ticker;
    }

    @Override
    protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int data) {
        BlockEntity shop = level.getBlockEntity(pos);
        return shop != null && shop.triggerEvent(id, data);
    }
}
