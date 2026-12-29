package cobblecrown.mixin;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Voxy makes Java clean up all memory whenever its far view starts, which freezes the game. Java also cleans up by itself. */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.VoxyRenderSystem", remap = false)
abstract class VoxyStartMixin {
    // Not required, so that a Voxy without this call still works.
    @Redirect(
            method = "<init>",
            at = @At(value = "INVOKE", target = "Ljava/lang/System;gc()V"),
            require = 0,
            remap = false)
    private void cobblecrown$skipCleanUp() {
        if (Config.Performance.voxyCleanUp) System.gc();
        else CobbleCrown.LOG.info("Skipped the memory clean-up that Voxy asks for when it starts");
    }
}
