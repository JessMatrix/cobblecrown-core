package cobblecrown.economy;

import cobblecrown.Config;
import cobblecrown.FarmData;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

/** Supply and demand: what is sold a lot gets cheaper for a while, for everyone in this world. */
public final class Market {
    /** How many percent something is below its full price, and the time (in days) when that was true. */
    public record Glut(double percent, double day) {}

    private Market() {}

    private static double now(MinecraftServer server) {
        return server.overworld().getDayTime() / 24000.0;
    }

    /** How many percent below the full price this sells for now. The key is one of sell_values. */
    static double below(MinecraftServer server, String key) {
        Glut glut = FarmData.get(server).market.get(key);
        if (glut == null || !Config.EconomyOptions.market) return 0;
        double days = now(server) - glut.day();
        // A command has turned the clock back: count from now on.
        if (days < 0) {
            FarmData.get(server).market.put(key, new Glut(glut.percent(), now(server)));
            days = 0;
        }
        return Math.clamp(glut.percent() - days * Config.EconomyOptions.recoverPerDay, 0, most());
    }

    private static double most() {
        return 100 - Config.EconomyOptions.lowestPercent;
    }

    /** What this stack brings now, in spurs. Every item lowers the price of the next one a little. */
    static double worth(MinecraftServer server, ItemStack stack) {
        return worth(server, stack, new HashMap<>());
    }

    /** @param below the percentages to count on from, which this raises, so that several stacks can be added up */
    static double worth(MinecraftServer server, ItemStack stack, Map<String, Double> below) {
        String key = Economy.key(stack, Config.EconomyOptions.sellValues);
        if (key == null) return 0;
        double stacks = stack.getCount() / 64.0, full = Config.EconomyOptions.sellValues.get(key) * stacks;
        if (!Config.EconomyOptions.market) return full;
        double from = below.computeIfAbsent(key, k -> below(server, k)),
                falls = stacks * Config.EconomyOptions.percentPerStack,
                to = Math.min(most(), from + falls);
        below.put(key, to);
        // The part that is sold while the price falls brings the average, and the rest the lowest price.
        double falling = falls <= 0 ? 1 : (to - from) / falls, average = (from + to) / 2;
        return full * (falling * (100 - average) + (1 - falling) * (100 - (falls <= 0 ? from : most()))) / 100;
    }

    /** Sells this stack, and lowers its price. */
    static double sell(MinecraftServer server, ItemStack stack) {
        Map<String, Double> below = new HashMap<>();
        double paid = worth(server, stack, below);
        FarmData data = FarmData.get(server);
        below.forEach((key, percent) -> data.market.put(key, new Glut(percent, now(server))));
        data.setDirty();
        return paid;
    }
}
