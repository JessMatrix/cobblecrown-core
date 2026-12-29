package cobblecrown.altar;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** An altar block with a centred box. */
public class AltarBlock extends Block {
    private final VoxelShape shape;

    public AltarBlock(double width, double height, Properties properties) {
        super(properties);
        shape = box(8 - width / 2, 0, 8 - width / 2, 8 + width / 2, height, 8 + width / 2);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape;
    }
}
