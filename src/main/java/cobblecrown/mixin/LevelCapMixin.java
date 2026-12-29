package cobblecrown.mixin;

import cobblecrown.Config;
import cobblecrown.dungeon.Badges;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Radical Cobblemon Trainers has a level cap of its own. The badges decide it instead. */
@Pseudo
@Mixin(targets = "com.gitlab.srcmc.rctmod.api.utils.LevelUtils", remap = false)
abstract class LevelCapMixin {
    @Inject(
            method = "levelCap(Lnet/minecraft/world/entity/player/Player;)I",
            at = @At("HEAD"),
            cancellable = true,
            require = 0,
            remap = false)
    private static void cobblecrown$badges(Player player, CallbackInfoReturnable<Integer> result) {
        if (Config.badgeRules.levelCap()) result.setReturnValue(Badges.cap(player));
    }
}
