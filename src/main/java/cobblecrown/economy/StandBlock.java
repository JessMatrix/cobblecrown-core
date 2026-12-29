package cobblecrown.economy;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Furniture that is one item but several blocks: the League Shop, the Selling Bin and the Contract Board. It is only
 * placed where all of it fits, and its parts stand and fall together. A part is known by where it is, seen from the
 * core: x along the front (clockwise of where it faces), y up, and z to the back.
 */
public abstract class StandBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    protected StandBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    /** Where all parts are, with the core first. */
    protected abstract List<Vec3i> parts();

    /** Which part this is. */
    protected abstract Vec3i part(BlockState state);

    /** The same block, as another part. */
    protected abstract BlockState as(BlockState state, Vec3i part);

    /** Shown when it does not fit. */
    protected abstract String size();

    // ---- Where the parts are ----
    static BlockPos at(BlockPos core, Direction facing, Vec3i part) {
        return core.above(part.getY())
                .relative(facing.getClockWise(), part.getX())
                .relative(facing.getOpposite(), part.getZ());
    }

    /** Where the core is that this part belongs to. */
    final BlockPos core(BlockPos pos, BlockState state) {
        return at(pos, state.getValue(FACING), part(state).multiply(-1));
    }

    final boolean isCore(BlockState state) {
        return part(state).equals(Vec3i.ZERO);
    }

    // ---- Placing and breaking ----
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
        // With the core here if possible, otherwise shifted along the ground until it fits.
        for (Vec3i here : parts()) {
            if (here.getY() != 0 || here.getZ() != 0) continue;
            BlockState part = as(state, here);
            if (fits(context.getLevel(), core(context.getClickedPos(), part), state)) return part;
        }
        if (context.getPlayer() instanceof ServerPlayer player)
            player.displayClientMessage(Component.literal("It needs free space: " + size() + "."), true);
        return null;
    }

    private boolean fits(Level level, BlockPos core, BlockState state) {
        for (Vec3i part : parts()) {
            BlockPos at = at(core, state.getValue(FACING), part);
            if (level.isOutsideBuildHeight(at)
                    || !level.getBlockState(at).canBeReplaced()
                    || !level.isUnobstructed(as(state, part), at, CollisionContext.empty())) return false;
        }
        return true;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide()) return;
        BlockPos core = core(pos, state);
        for (Vec3i part : parts()) {
            BlockPos at = at(core, state.getValue(FACING), part);
            if (!at.equals(pos)) level.setBlock(at, as(state, part), UPDATE_ALL);
        }
    }

    /** Only the part that was broken drops the item. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        super.onRemove(state, level, pos, next, moved);
        if (moved || next.is(this) || level.isClientSide()) return;
        BlockPos core = core(pos, state);
        for (Vec3i part : parts()) {
            BlockPos at = at(core, state.getValue(FACING), part);
            BlockState there = level.getBlockState(at);
            if (there.is(this)
                    && there.getValue(FACING) == state.getValue(FACING)
                    && part(there).equals(part))
                level.setBlock(at, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_SUPPRESS_DROPS);
        }
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation by) {
        return state.setValue(FACING, by.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    /** A box of a part that faces north, turned to where this one faces. */
    static VoxelShape turned(Direction facing, double x0, double y0, double z0, double x1, double y1, double z1) {
        return switch (facing) {
            case EAST -> box(16 - z1, y0, x0, 16 - z0, y1, x1);
            case SOUTH -> box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0);
            case WEST -> box(z0, y0, 16 - x1, z1, y1, 16 - x0);
            default -> box(x0, y0, z0, x1, y1, z1);
        };
    }
}
