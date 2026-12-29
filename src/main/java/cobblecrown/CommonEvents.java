package cobblecrown;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Boss essences, the flight rules, removed recipes and the reload command. */
public final class CommonEvents {
    private static final String DROPPED = "cobblecrownEssenceDropped";

    private CommonEvents() {}

    // ---- Bosses ----
    // Uses the death event because Obsidilith, Gauntlet and the Wilden Chimera have no loot table.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        var boss = event.getEntity();
        if (boss.level().isClientSide()) return;
        Config.Drop drop = Config.bossDrops.get(
                BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType()).toString());
        // Some bosses fire more than one death event.
        if (drop == null || boss.getPersistentData().getBoolean(DROPPED)) return;
        boss.getPersistentData().putBoolean(DROPPED, true);
        ItemStack stack = Config.stack(drop.item(), drop.count());
        if (stack.isEmpty()) return;
        ItemEntity item = new ItemEntity(boss.level(), boss.getX(), boss.getY() + 0.5, boss.getZ(), stack);
        item.setDefaultPickUpDelay();
        boss.level().addFreshEntity(item);
    }

    // ---- Flight ----
    // Aeronautics contraptions and ridden Pokemon carry the player as a passenger, so they are not affected.
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!Config.Flight.enabled || player.level().isClientSide() || player.isCreative() || player.isSpectator())
            return;
        for (String effect : Config.Flight.blockedEffects)
            BuiltInRegistries.MOB_EFFECT
                    .getHolder(ResourceLocation.parse(effect))
                    .filter(player::hasEffect)
                    .ifPresent(player::removeEffect);
        if (player.isPassenger()) return;
        if (player.isFallFlying()) player.stopFallFlying();
        Abilities abilities = player.getAbilities();
        if (abilities.mayfly || abilities.flying) {
            abilities.mayfly = false;
            abilities.flying = false;
            player.onUpdateAbilities();
        }
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (Config.Flight.enabled
                && event.getEntity() instanceof Player player
                && !player.isCreative()
                && Config.Flight.blockedBlocks.contains(BuiltInRegistries.BLOCK
                        .getKey(event.getPlacedBlock().getBlock())
                        .toString())) event.setCanceled(true);
    }

    // ---- Recipes ----
    // Runs after the recipe manager has loaded, and before recipes are sent to players.
    @SubscribeEvent
    public static void onReload(AddReloadListenerEvent event) {
        RecipeManager recipes = event.getServerResources().getRecipeManager();
        HolderLookup.Provider registries = event.getRegistryAccess();
        event.addListener((ResourceManagerReloadListener) manager -> removeRecipes(recipes, registries));
    }

    private static void removeRecipes(RecipeManager manager, HolderLookup.Provider registries) {
        Set<String> outputs = Config.Recipes.removedOutputs;
        List<RecipeHolder<?>> kept = new ArrayList<>();
        int before = 0;
        for (RecipeHolder<?> recipe : manager.getRecipes()) {
            before++;
            if (recipe.id().getNamespace().equals(CobbleCrown.ID) || !outputs.contains(outputOf(recipe, registries)))
                kept.add(recipe);
        }
        if (kept.size() < before) manager.replaceRecipes(kept);
        CobbleCrown.LOG.info("Removed {} recipes by output", before - kept.size());
    }

    private static String outputOf(RecipeHolder<?> recipe, HolderLookup.Provider registries) {
        try {
            ItemStack result = recipe.value().getResultItem(registries);
            return result == null
                    ? ""
                    : BuiltInRegistries.ITEM.getKey(result.getItem()).toString();
        } catch (RuntimeException e) {
            // Some special recipes only know their result while crafting.
            return "";
        }
    }

    // ---- Configs ----
    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        Set<String> unknown = Config.unknownIds();
        if (!unknown.isEmpty())
            CobbleCrown.LOG.warn("The configs name things no installed mod has: {}", String.join(", ", unknown));
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher()
                .register(Commands.literal(CobbleCrown.ID)
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("reload").executes(context -> reload(context.getSource()))));
    }

    private static int reload(CommandSourceStack source) {
        Config.load();
        for (ServerPlayer player : source.getServer().getPlayerList().getPlayers())
            if (player.connection.hasChannel(ConfigSync.Tooltips.TYPE))
                PacketDistributor.sendToPlayer(player, ConfigSync.pack());
        Config.problems.forEach(problem -> source.sendFailure(Component.literal(problem)));
        Set<String> unknown = Config.unknownIds();
        if (!unknown.isEmpty()) source.sendFailure(Component.literal("Unknown names: " + String.join(", ", unknown)));
        source.sendSuccess(
                () -> Component.literal(
                                "Cobble & Crown configs reloaded. Run /reload too if you changed removed recipes.")
                        .withStyle(ChatFormatting.GREEN),
                true);
        return Config.problems.isEmpty() ? 1 : 0;
    }
}
