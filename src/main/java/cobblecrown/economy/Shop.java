package cobblecrown.economy;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.Config.Good;
import cobblecrown.ConfigSync;
import cobblecrown.Content;
import cobblecrown.FarmData;
import cobblecrown.dungeon.Badges;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.network.PacketDistributor;

/** What the League Shop sells, and the Smith who runs it. The settings are in economy.json. */
public final class Shop {
    /** The tab of the daily deals. */
    public static final String DEALS = "Daily deals";

    /** What the stall tells its clients: the Smith swings his hammer, or leaves for this many seconds. */
    static final int SOLD = 1, LEAVES = 2;

    /** What the Smith knows about a player. */
    public static final class Customer {
        /** The day of their last deal, and how many of each they bought on it. */
        long day;

        final Map<String, Integer> bought = new HashMap<>();
        /** How many of his stories they have heard. */
        int stories;
    }

    private Shop() {}

    private static long day(MinecraftServer server) {
        return Math.floorDiv(server.overworld().getDayTime(), 24000L);
    }

    private static Customer customer(ServerPlayer player) {
        Customer customer =
                FarmData.get(player.server).customers.computeIfAbsent(player.getUUID(), id -> new Customer());
        if (customer.day != day(player.server)) {
            customer.day = day(player.server);
            customer.bought.clear();
        }
        return customer;
    }

    // ---- Goods ----
    /** Whether it can be sold. Never for less than the Selling Bin pays for it: that would make coins from nothing. */
    public static boolean sells(Good good) {
        ItemStack stack = Config.stack(good.item(), good.count());
        double back = Economy.value(stack, Config.EconomyOptions.sellValues) * good.count() / 64;
        return !stack.isEmpty() && good.price() > back;
    }

    private static List<Good> goods() {
        return Config.EconomyOptions.shop.stream().filter(Shop::sells).toList();
    }

    /** Today's deals, with their lower prices. They are the same for everyone. */
    public static List<Good> deals(MinecraftServer server) {
        Random random = new Random(server.overworld().getSeed() * 31 + day(server) * 7919);
        List<Good> pool = new ArrayList<>(Config.EconomyOptions.dealPool);
        Collections.shuffle(pool, random);
        List<Good> deals = new ArrayList<>();
        for (Good good : pool) {
            if (deals.size() >= Config.EconomyOptions.dealsPerDay) break;
            int steps = (Config.EconomyOptions.discountMax - Config.EconomyOptions.discountMin) / 5,
                    percent = Config.EconomyOptions.discountMin + 5 * random.nextInt(steps + 1);
            Good deal = new Good(
                    good.item(),
                    good.count(),
                    round(good.price() * (100 - percent) / 100),
                    DEALS,
                    good.badges(),
                    good.limit());
            if (sells(deal)) deals.add(deal);
        }
        return deals;
    }

    /** To a price of one or two kinds of coin, so that it is easy to read and pay. */
    private static int round(int price) {
        int largest = 0;
        for (int coin : Config.EconomyOptions.coins.values()) {
            // The first coin that fits, and then the next smaller one.
            if (largest > 0) return Math.max(1, Math.round((float) price / coin) * coin);
            if (coin <= price) largest = coin;
        }
        return Math.max(1, price);
    }

    /** What a deal costs on other days. */
    private static int usual(Good deal) {
        return Config.EconomyOptions.dealPool.stream()
                .filter(good -> good.item().equals(deal.item()))
                .mapToInt(Good::price)
                .findFirst()
                .orElse(deal.price());
    }

    // ---- The screen ----
    static void open(ServerPlayer player, BlockPos core) {
        if (player.level().getBlockEntity(core) instanceof LeagueShopBlockEntity stall && stall.away()) {
            player.displayClientMessage(Component.literal("The Smith had somewhere to be. He will be back."), true);
            return;
        }
        List<String> greetings = Config.EconomyOptions.smith.greetings();
        show(
                player,
                core,
                greetings.isEmpty() ? "" : greetings.get(player.getRandom().nextInt(greetings.size())));
    }

    /** Sends everything the screen shows. */
    private static void show(ServerPlayer player, BlockPos core, String says) {
        if (!player.connection.hasChannel(ConfigSync.OpenShop.TYPE)) return;
        Customer customer = customer(player);
        JsonObject view = new JsonObject();
        JsonArray list = new JsonArray();
        for (Good deal : deals(player.server)) {
            JsonObject one = Contracts.GSON.toJsonTree(deal).getAsJsonObject();
            one.addProperty("usual", usual(deal));
            one.addProperty("left", deal.limit() - customer.bought.getOrDefault(deal.item(), 0));
            list.add(one);
        }
        goods().forEach(good -> list.add(Contracts.GSON.toJsonTree(good)));
        view.add("goods", list);
        view.addProperty(
                "badges", Badges.of(player.server, player.getUUID()).earned.size());
        view.addProperty("says", says);
        view.addProperty("ask", customer.stories > Config.EconomyOptions.smith.askAfter() ? question() : "");
        PacketDistributor.sendToPlayer(player, new ConfigSync.OpenShop(core, view.toString()));
    }

    private static String question() {
        return Config.EconomyOptions.smith.question();
    }

    private static boolean near(ServerPlayer player, BlockPos core) {
        return player.canInteractWithBlock(core, 4)
                && player.level().getBlockState(core).is(Content.LEAGUE_SHOP.get());
    }

    /** The player wants to buy this many times. */
    public static void buy(ServerPlayer player, ConfigSync.Buy order) {
        if (!near(player, order.core())) return;
        Config.Smith smith = Config.EconomyOptions.smith;
        Good good = (order.deal() ? deals(player.server) : goods())
                .stream()
                        .filter(g -> g.item().equals(order.item()) && g.price() == order.price())
                        .findFirst()
                        .orElse(null);
        // The day has changed, or the settings have.
        if (good == null) {
            show(player, order.core(), smith.changed());
            return;
        }
        Customer customer = customer(player);
        int times = Math.clamp(order.times(), 1, 64);
        if (order.deal()) times = Math.min(times, good.limit() - customer.bought.getOrDefault(good.item(), 0));
        if (times <= 0) {
            show(player, order.core(), smith.changed());
            return;
        }
        if (Badges.of(player.server, player.getUUID()).earned.size() < good.badges()) {
            show(player, order.core(), smith.locked());
            return;
        }
        if (!Economy.pay(player, (long) good.price() * times)) {
            show(player, order.core(), smith.poor());
            return;
        }
        ItemStack all = Config.stack(good.item(), 1);
        for (int left = good.count() * times; left > 0; left -= all.getMaxStackSize())
            ItemHandlerHelper.giveItemToPlayer(player, all.copyWithCount(Math.min(left, all.getMaxStackSize())));
        if (order.deal()) customer.bought.merge(good.item(), times, Integer::sum);
        // He talks about the war if you buy something.
        String story = "";
        if (!smith.stories().isEmpty())
            story = smith.stories().get(customer.stories++ % smith.stories().size());
        FarmData.get(player.server).setDirty();
        CobbleCrown.LOG.debug("{} bought {}x {}", player.getGameProfile().getName(), times, good.item());
        player.level().blockEvent(order.core(), Content.LEAGUE_SHOP.get(), SOLD, 0);
        player.level().playSound(null, order.core(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.35F, 1.3F);
        show(player, order.core(), story);
    }

    /** Somebody counted the pages. Whatever he remembers, it is somewhere else. */
    public static void ask(ServerPlayer player, BlockPos core) {
        if (!near(player, core) || customer(player).stories <= Config.EconomyOptions.smith.askAfter()) return;
        player.displayClientMessage(Component.literal("§6The Smith:§r " + Config.EconomyOptions.smith.answer()), false);
        player.level().blockEvent(core, Content.LEAGUE_SHOP.get(), LEAVES, 12);
    }
}
