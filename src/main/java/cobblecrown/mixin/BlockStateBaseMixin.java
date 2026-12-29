package cobblecrown.mixin;

import cobblecrown.farm.Crops;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops watered crops from growing, and farmland from drying or getting wet, on their own. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void cobblecrown$replaceGrowth(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo info) {
        if (Crops.replacesRandomTick((BlockState) (Object) this, level, pos)) info.cancel();
    }
}
