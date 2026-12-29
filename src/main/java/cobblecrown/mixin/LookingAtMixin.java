package cobblecrown.mixin;

import cobblecrown.Config;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Cobblemon walks 10 blocks in steps of 0.01 for every visible Pokemon in every frame. One line test gives the same answer. */
@Mixin(PlayerExtensionsKt.class)
abstract class LookingAtMixin {
    @Inject(
            method = "isLookingAt(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;FF)Z",
            at = @At("HEAD"),
            cancellable = true)
    private static void cobblecrown$lineTest(
            Entity self, Entity other, float range, float step, CallbackInfoReturnable<Boolean> info) {
        if (!Config.Performance.fastLookCheck) return;
        AABB box = other.getBoundingBox();
        // Bosses made of several boxes answer differently, so they keep the original way.
        if (box.getClass() != AABB.class) return;
        Vec3 eye = self.getEyePosition(), look = self.getLookAngle(), from = eye.add(look.scale(step));
        info.setReturnValue(step <= range
                && (box.contains(from)
                        || box.clip(from, eye.add(look.scale(range))).isPresent()));
    }
}
