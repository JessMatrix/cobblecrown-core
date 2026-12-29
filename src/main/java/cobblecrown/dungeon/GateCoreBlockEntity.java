package cobblecrown.dungeon;

import cobblecrown.Content;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Client side only: how far the doors have swung. */
public final class GateCoreBlockEntity extends BlockEntity {
    /** From -1, not known yet, and 0, closed, to SWING, open. */
    private int swing = -1, before = -1;
    /** Ticks since the doors closed. Drawn a little longer, until the door blocks are back. */
    private int closed = 20;

    public GateCoreBlockEntity(BlockPos pos, BlockState state) {
        super(Content.GATE_ENTITY.get(), pos, state);
    }

    void swing(BlockState state) {
        boolean open = state.getValue(GateCoreBlock.OPEN);
        if (swing < 0) swing = open ? Gate.SWING : 0;
        before = swing;
        swing = Mth.clamp(swing + (open ? 1 : -1), 0, Gate.SWING);
        closed = open || swing > 0 ? 0 : closed + 1;
    }

    /** From 0, closed, to 1, open, or -1 while the door blocks themselves are there. */
    public float opened(float partial) {
        if (swing < 0) return getBlockState().getValue(GateCoreBlock.OPEN) ? 1 : -1;
        if (closed > 0
                && (closed >= 20
                        || level.getBlockState(Gate.at(
                                        worldPosition, getBlockState().getValue(GateCoreBlock.FACING), 0, 0, Gate.DOOR))
                                .is(Content.GATE_DOOR.get()))) return -1;
        float at = Mth.lerp(partial, before, swing) / Gate.SWING;
        return at * at * (3 - 2 * at);
    }
}
