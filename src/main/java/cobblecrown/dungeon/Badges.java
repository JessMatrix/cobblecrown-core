package cobblecrown.dungeon;

import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.FarmData;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;

/** What a player has earned in the trials. */
public final class Badges {
    public static final String MASTERS = "masters";

    /** Trials that were completed, by their key in badges.json. */
    public final Set<String> earned = new LinkedHashSet<>();
    /** Trial to the day it was last completed, and to the day its chests were last opened. */
    public final Map<String, Long> runs = new HashMap<>(), chests = new HashMap<>();

    /** Pages of the story that this player has read, by their key in lore.json. */
    public final Set<String> notes = new LinkedHashSet<>();

    /** Real days, because a trial can last for a few Minecraft days. */
    public static long today() {
        return LocalDate.now().toEpochDay();
    }

    public static Badges of(MinecraftServer server, UUID player) {
        return FarmData.get(server).badges.computeIfAbsent(player, id -> new Badges());
    }

    public boolean master() {
        return earned.contains(MASTERS);
    }

    /** Type badges that are still missing. */
    public int missing(Config.BadgeRules rules) {
        return (int) rules.trials().keySet().stream()
                .filter(key -> !key.equals(MASTERS) && !earned.contains(key))
                .count();
    }

    public int cap(Config.BadgeRules rules) {
        if (master()) return rules.lastCap();
        int types = (int) earned.stream().filter(key -> !key.equals(MASTERS)).count();
        return Math.min(rules.lastCap(), rules.firstCap() + types * rules.capPerBadge());
    }

    /** The level up to which this player's Pokemon gain experience. */
    public static int cap(Player player) {
        if (player.level().isClientSide()) return ConfigSync.badges.cap(ConfigSync.badgeRules);
        return player.getServer() == null
                ? Config.badgeRules.firstCap()
                : of(player.getServer(), player.getUUID()).cap(Config.badgeRules);
    }

    /** The level a trial has for this player. */
    public int level(Config.BadgeRules rules, String trial) {
        return earned.contains(trial) ? rules.rematchLevel() : cap(rules);
    }

    /** Why this player cannot go there now, or "" if they can. */
    public String locked(Config.BadgeRules rules, Config.Dungeon dungeon, long today) {
        if (dungeon.trial() == null)
            return rules.bossesNeedMasters() && !master() ? "Sealed until you hold the Masters Badge." : "";
        String key = dungeon.key();
        if (!earned.contains(key)) {
            int missing = missing(rules);
            return key.equals(MASTERS) && missing > 0
                    ? "It asks for " + missing + (missing == 1 ? " more badge." : " more badges.")
                    : "";
        }
        if (!master()) return "You hold this badge. A harder trial opens with the Masters Badge.";
        long wait = wait(runs, key, rules.daysBetweenRuns(), today);
        return wait <= 0
                ? ""
                : wait == 1 ? "You were here today. Come back tomorrow." : "Come back in " + wait + " days.";
    }

    /** Days until it can be done again. */
    static long wait(Map<String, Long> last, String key, int days, long today) {
        return last.containsKey(key) ? last.get(key) + days - today : 0;
    }
}
