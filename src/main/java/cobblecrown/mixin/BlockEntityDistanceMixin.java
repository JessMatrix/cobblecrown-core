package cobblecrown.mixin;

import cobblecrown.Config;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Small special blocks, such as signs and pots, are not drawn when they are far away. */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockEntityDistanceMixin {
    @Shadow
    public Camera camera;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void cobblecrown$skipFar(
            BlockEntity block, float partialTick, PoseStack pose, MultiBufferSource buffers, CallbackInfo info) {
        if (camera != null
                && Config.Performance.tooFar(
                        block.getType(), block.getBlockPos().distToCenterSqr(camera.getPosition()))) info.cancel();
    }
}
