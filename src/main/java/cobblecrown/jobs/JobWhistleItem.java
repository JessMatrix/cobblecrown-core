package cobblecrown.jobs;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Chooses the blocks of a carrier's route, the way Create's mechanical arm does. The rest is in Jobs. */
public final class JobWhistleItem extends Item {
    public JobWhistleItem(Properties properties) {
        super(properties);
    }

    // Before the block's own click, so chests do not open.
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player == null) return InteractionResult.PASS;
        if (level.isClientSide() || context.getHand() != InteractionHand.MAIN_HAND)
            return InteractionResult.sidedSuccess(level.isClientSide());
        if (player.isShiftKeyDown()) {
            clear(player);
            return InteractionResult.SUCCESS;
        }
        BlockPos pos = context.getClickedPos().immutable();
        String name = level.getBlockState(pos).getBlock().getName().getString();
        if (Jobs.itemHandler(level, pos) == null) {
            player.displayClientMessage(Component.literal("§cPokémon cannot use " + name), true);
        } else {
            Map<BlockPos, Boolean> picks = Jobs.picksFor(player);
            boolean take = picks.containsKey(pos) && !picks.get(pos);
            picks.put(pos, take);
            player.displayClientMessage(Component.literal((take ? "§bTake from " : "§6Deliver to ") + name), true);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown()) return InteractionResultHolder.pass(player.getItemInHand(hand));
        if (!level.isClientSide()) clear(player);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    private static void clear(Player player) {
        Jobs.clearPicks(player);
        player.displayClientMessage(Component.literal("§7Selection cleared"), true);
    }
}
