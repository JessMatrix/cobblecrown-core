package cobblecrown.economy;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A board on two posts, 3 wide and 2 high. Opens the player's own contracts. */
public final class ContractBoardBlock extends StandBlock {
    public static final IntegerProperty COL = IntegerProperty.create("col", 0, 2),
            ROW = IntegerProperty.create("row", 0, 1);
    private static final List<Vec3i> PARTS = new ArrayList<>();

    static {
        for (int row = 0; row < 2; row++) for (int col : new int[] {0, -1, 1}) PARTS.add(new Vec3i(col, row, 0));
    }

    public ContractBoardBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(COL, 1).setValue(ROW, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, COL, ROW);
    }

    @Override
    protected List<Vec3i> parts() {
        return PARTS;
    }

    @Override
    protected Vec3i part(BlockState state) {
        return new Vec3i(state.getValue(COL) - 1, state.getValue(ROW), 0);
    }

    @Override
    protected BlockState as(BlockState state, Vec3i part) {
        return state.setValue(COL, part.getX() + 1).setValue(ROW, part.getY());
    }

    @Override
    protected String size() {
        return "3 wide and 2 high";
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var facing = state.getValue(FACING);
        int col = state.getValue(COL);
        if (state.getValue(ROW) == 1) return turned(facing, 0, 0, 5, 16, 16, 11);
        VoxelShape board = turned(facing, 0, 6, 5, 16, 16, 11);
        return col == 1
                ? board
                : Shapes.or(board, turned(facing, col == 0 ? 1 : 11, 0, 5.5, col == 0 ? 5 : 15, 6, 10.5));
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        // The clicked part, because that one is surely within reach.
        if (player instanceof ServerPlayer server) Contracts.open(server, pos.immutable());
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
