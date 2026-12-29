package cobblecrown.mixin;

import cobblecrown.Config;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The F3 screen works out these terrain numbers again in every frame, which is very slow with big terrain mods. */
@Mixin(MultiNoiseBiomeSource.class)
abstract class MultiNoiseBiomeSourceMixin {
    @Inject(method = "addDebugInfo", at = @At("HEAD"), cancellable = true)
    private void cobblecrown$skipTerrainNumbers(
            List<String> lines, BlockPos pos, Climate.Sampler sampler, CallbackInfo info) {
        if (!Config.Performance.f3TerrainNumbers) info.cancel();
    }
}
