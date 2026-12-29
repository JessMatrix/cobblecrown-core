package cobblecrown.farm;

import cobblecrown.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Waters crops for the day. The durability bar is the water left, so an empty can never breaks. */
public final class WateringCanItem extends Item {
    private final String kind;

    public WateringCanItem(String kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }

    // Before the block's own click, so watering a ripe berry tree does not pick it.
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getPlayer() == null) return InteractionResult.PASS;
        return click(context.getPlayer(), context.getLevel(), stack)
                ? InteractionResult.sidedSuccess(context.getLevel().isClientSide())
                : InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        return click(player, level, stack)
                ? InteractionResultHolder.sidedSuccess(stack, level.isClientSide())
                : InteractionResultHolder.pass(stack);
    }

    private boolean click(Player player, Level level, ItemStack can) {
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        BlockPos spot = Crops.spotFor(level, pos);
        boolean water = state.is(Blocks.WATER_CAULDRON) || state.getFluidState().is(FluidTags.WATER);
        if (spot == null && !water) return false;
        if (!(level instanceof ServerLevel server)) return true;

        int size = can.getMaxDamage();
        int left = size - can.getDamageValue();
        if (water && (spot == null || left <= 0)) {
            can.setDamageValue(0);
            sound(server, pos, SoundEvents.BUCKET_FILL, 1, 1);
            say(player, "§bWatering can filled: " + size + "/" + size);
        } else if (left <= 0) {
            say(player, "§cThe watering can is empty. Right-click water to fill it.");
        } else if (Crops.waterSquare(server, spot, Config.CropOptions.canRadius.getOrDefault(kind, 0), p -> true)
                == 0) {
            say(player, "§7Already watered today");
        } else {
            if (!player.isCreative()) can.setDamageValue(size - --left);
            sound(server, spot, SoundEvents.BUCKET_EMPTY, 0.6f, 1.4f);
            say(player, "§bWater left: " + left + "/" + size);
        }
        return true;
    }

    private static void sound(ServerLevel level, BlockPos pos, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, pos, sound, SoundSource.PLAYERS, volume, pitch);
    }

    private static void say(Player player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }
}
