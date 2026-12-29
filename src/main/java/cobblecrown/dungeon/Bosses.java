package cobblecrown.dungeon;

import cobblecrown.Config;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Keeps the bosses in their dungeons, and the dungeons in one piece. */
public final class Bosses {
    private static final String ONLY =
            "This boss can only be fought in its dungeon. Open it with an Ancient Gate Tome.";

    private Bosses() {}

    private static boolean dungeon(Level level) {
        return level.dimension().equals(Dungeons.DIMENSION);
    }

    /** Covers structures, summoning items and everything else, whichever mod does it. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide()) return;
        if (dungeon(event.getLevel())) {
            // Wild Pokemon do not belong in there.
            if (entity instanceof PokemonEntity pokemon && pokemon.getPokemon().isWild() && !pokemon.isBattling())
                event.setCanceled(true);
            return;
        }
        if (!Config.BossOptions.onlyInDungeons) return;
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        if (!Config.BossOptions.bosses.contains(id) && !Config.BossOptions.alsoRemoved.contains(id)) return;
        event.setCanceled(true);
        if (event.loadedFromDisk()) return;
        for (Player player : event.getLevel().players())
            if (player.distanceToSqr(entity) < 32 * 32) player.displayClientMessage(Component.literal(ONLY), true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!Config.BossOptions.onlyInDungeons || dungeon(event.getLevel())) return;
        if (!Config.BossOptions.sealedBlocks.contains(BuiltInRegistries.BLOCK
                .getKey(event.getLevel().getBlockState(event.getPos()).getBlock())
                .toString())) return;
        // The item in the hand still works, so blocks can be placed against it.
        event.setUseBlock(TriState.FALSE);
        event.getEntity().displayClientMessage(Component.literal(ONLY), true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onItem(PlayerInteractEvent.RightClickItem event) {
        if (!Config.BossOptions.onlyInDungeons || dungeon(event.getLevel())) return;
        if (!Config.BossOptions.sealedItems.contains(
                BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem()).toString())) return;
        event.setCanceled(true);
        event.getEntity().displayClientMessage(Component.literal(ONLY), true);
    }

    // ---- Inside ----
    @SubscribeEvent
    public static void onGrief(EntityMobGriefingEvent event) {
        if (dungeon(event.getEntity().level())) event.setCanGrief(false);
    }

    @SubscribeEvent
    public static void onDestroy(LivingDestroyBlockEvent event) {
        if (dungeon(event.getEntity().level())) event.setCanceled(true);
    }

    /** Flying over the puzzles on a Pokemon would be too easy. */
    @SubscribeEvent
    public static void onMount(EntityMountEvent event) {
        if (event.isMounting()
                && event.getEntityMounting() instanceof Player player
                && !player.isCreative()
                && dungeon(event.getLevel())) event.setCanceled(true);
    }
}
