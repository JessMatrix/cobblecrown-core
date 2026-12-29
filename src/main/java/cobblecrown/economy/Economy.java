package cobblecrown.economy;

import cobblecrown.Config;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Prices and coins. Everything is counted in spurs, the smallest coin. */
public final class Economy {
    private Economy() {}

    /** The entry of the price list that this item belongs to, or null if nobody buys it. */
    public static String key(ItemStack stack, Map<String, Double> prices) {
        if (stack.isEmpty()) return null;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (prices.containsKey(id)) return id;
        for (String entry : prices.keySet()) {
            if (!entry.startsWith("#")) continue;
            ResourceLocation tag = ResourceLocation.tryParse(entry.substring(1));
            if (tag != null && stack.is(TagKey.create(Registries.ITEM, tag))) return entry;
        }
        return null;
    }

    /** Spurs per 64 of this item at the full price, or 0. The tooltips have their own copy of the prices. */
    public static double value(ItemStack stack, Map<String, Double> prices) {
        String key = key(stack, prices);
        return key == null ? 0 : prices.get(key);
    }

    /** Splits an amount into coin stacks, largest coins first. */
    public static List<ItemStack> coins(long spurs) {
        List<ItemStack> stacks = new ArrayList<>();
        for (var coin : Config.EconomyOptions.coins.entrySet()) {
            ItemStack one = Config.stack(coin.getKey(), 1);
            if (one.isEmpty()) continue;
            long count = spurs / coin.getValue();
            spurs -= count * coin.getValue();
            for (; count > 0; count -= one.getMaxStackSize())
                stacks.add(one.copyWithCount((int) Math.min(one.getMaxStackSize(), count)));
        }
        return stacks;
    }

    public static int coinValue(ItemStack coin) {
        return Config.EconomyOptions.coins.getOrDefault(
                BuiltInRegistries.ITEM.getKey(coin.getItem()).toString(), 0);
    }

    /** What the coins in this player's inventory are worth. */
    public static long purse(Player player, Map<String, Integer> coins) {
        long all = 0;
        for (ItemStack stack : player.getInventory().items)
            all += (long) stack.getCount()
                    * coins.getOrDefault(
                            BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), 0);
        return all;
    }

    /** Takes this much from the player's coins and gives change. Takes nothing if they have too little. */
    static boolean pay(ServerPlayer player, long price) {
        if (purse(player, Config.EconomyOptions.coins) < price) return false;
        long taken = 0;
        List<ItemStack> coins = new ArrayList<>(player.getInventory().items.stream()
                .filter(stack -> coinValue(stack) > 0)
                .toList());
        // Small coins first, so that purses do not fill up with them.
        coins.sort(Comparator.comparingInt(Economy::coinValue));
        for (ItemStack stack : coins)
            while (taken < price && !stack.isEmpty()) {
                taken += coinValue(stack);
                stack.shrink(1);
            }
        give(player, taken - price);
        return true;
    }

    /** Gives this much in coins. */
    static void give(ServerPlayer player, long spurs) {
        for (ItemStack stack : coins(spurs)) ItemHandlerHelper.giveItemToPlayer(player, stack);
    }

    /** An amount in words, for the chat. */
    static Component text(long spurs) {
        MutableComponent text = Component.empty();
        for (ItemStack stack : coins(spurs)) {
            if (!text.getSiblings().isEmpty()) text.append(", ");
            text.append(stack.getCount() + " ").append(stack.getHoverName());
        }
        return text;
    }
}
