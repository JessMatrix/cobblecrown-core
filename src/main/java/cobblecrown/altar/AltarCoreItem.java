package cobblecrown.altar;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Places the core exactly where the player puts it, and tells them how high it has to be. */
public final class AltarCoreItem extends BlockItem {
    public AltarCoreItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        Altar.Kind kind = Altar.Kind.of(getBlock().defaultBlockState());
        BlockPos floor = context.getClickedPos().below(kind.coreUp);
        if (floor.getY() < level.getMinBuildHeight() || floor.getY() + kind.height >= level.getMaxBuildHeight()) {
            if (player != null && !level.isClientSide())
                Altar.say(player, "The altar does not fit in the world at this height.");
            return InteractionResult.FAIL;
        }
        InteractionResult result = super.place(context);
        if (result.consumesAction() && player != null && !level.isClientSide())
            Altar.say(
                    player,
                    "The altar's floor goes " + kind.coreUp
                            + " blocks below the core, as the preview shows. Right-click the core for the list of"
                            + " blocks, or sneak + right-click it to build everything from your inventory.");
        return result;
    }
}
