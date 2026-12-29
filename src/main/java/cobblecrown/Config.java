package cobblecrown;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Settings from config/cobblecrown/*.json. The defaults, with their comments, are the files in resources/defaults.
 * A setting missing from the player's file falls back to its default.
 */
public final class Config {
    /** Problems found by the last load, for the reload command. */
    public static final List<String> problems = new ArrayList<>();

    /** Altar spikes, in order around the circle. */
    public static final List<String> TYPES = List.of(
            "fire",
            "ground",
            "rock",
            "electric",
            "bug",
            "grass",
            "ice",
            "water",
            "flying",
            "dragon",
            "poison",
            "ghost",
            "psychic",
            "fairy",
            "normal",
            "steel",
            "dark",
            "fighting");
    /** Conditions a legendary can ask for, and how messages describe them. */
    public static final Map<String, String> WHEN = Map.of(
            "",
            "at any time",
            "day",
            "by day",
            "night",
            "at night",
            "clear_day",
            "on a clear day",
            "clear_night",
            "on a clear night",
            "rain",
            "while it rains",
            "thunder",
            "during a thunderstorm",
            "full_moon",
            "on the night of a full moon",
            "new_moon",
            "on the night of a new moon");

    /** Something the League Shop sells.
     *  @param badges how many badges a player needs for it
     *  @param limit for deals: how often each player can buy it on that day */
    public record Good(String item, int count, int price, String tab, int badges, int limit) {}

    /** What the Smith says.
     *  @param askAfter the number of the story about the clasp. Whoever has heard it can ask the question. */
    public record Smith(
            List<String> greetings,
            List<String> stories,
            String poor,
            String locked,
            String changed,
            int askAfter,
            String question,
            String answer) {}

    public record Drop(String item, int count) {}

    public record Ranch(String item, double seconds) {}
    /** @param pokemon how Cobblemon calls it: the species, and the form if it is not the normal one
     *  @param formOf the entry this is a form of, or its own key
     *  @param form the name of the form, or empty */
    public record Legend(
            String key,
            String name,
            String item,
            List<String> types,
            List<String> offerings,
            List<String> caught,
            String when,
            int level,
            String pokemon,
            @SerializedName("form_of") String formOf,
            String form) {}

    public static final class AltarOptions {
        public static int level, ritualTicks, packUpSeconds;
        public static boolean neverDespawn,
                announce,
                lightning,
                requireCaught,
                requireWhen,
                consumeSummonItem,
                autoBuild,
                autoBuildNeedsBlocks;
        public static Map<String, Legend> legends = Map.of();
    }

    /** Every Pokemon of the Pity Altar, and the items that shape each effigy. */
    public record Pity(Map<String, Legend> legends, Map<String, Map<String, Integer>> shaping) {}

    public static final class PityOptions {
        public static int soulsPerType;
        public static boolean consume, neverDespawn, announce, lightning;
        public static Pity pity = new Pity(Map.of(), Map.of());
        /** The settings as read, for players' screens. */
        public static JsonObject json = new JsonObject();
    }

    public static final class EconomyOptions {
        public static Map<String, Integer> coins = Map.of();
        public static List<Good> shop = List.of(), dealPool = List.of();
        public static int dealsPerDay, discountMin, discountMax;
        public static Smith smith = new Smith(List.of(), List.of(), "", "", "", 0, "", "");
        /** Whether goods get cheaper when a lot of them is sold. */
        public static boolean market;

        public static double percentPerStack, lowestPercent, recoverPerDay;
        public static Map<String, Double> sellValues = Map.of();
    }

    public static final class ContractOptions {
        public static int days, wishes, allWishesBonus, shinyBonus, ivAtLeast, evAtLeast;
        public static List<List<String>> slots = List.of();
        public static Map<String, Integer> basePay = Map.of(), bonuses = Map.of();
        public static Set<String> excludedLabels = Set.of(), excludedSpecies = Set.of();
    }

    public static final class DungeonOptions {
        public static String secretLoot = "";
        public static boolean parkourBridge;
        public static int minutes,
                offlineMinutes,
                roomsMin,
                roomsMax,
                wavesMin,
                wavesMax,
                survivalSeconds,
                survivalAlive,
                survivalEvery,
                mobs,
                mobsPerPlayer,
                lives,
                vaultMinutes;
        public static double bossHealthPerPlayer, creatureHealthAtHundred, creatureDamageAtHundred;
        /** How many rooms of a kind every dungeon has: puzzles, fights, parkour and keepers. */
        public static Map<String, Integer> least = Map.of();

        public static Map<String, Double> creatureHealth = Map.of(), creatureDamage = Map.of();
        public static Map<String, Dungeon> dungeons = Map.of();
    }

    /** Where bosses may be, and what replaces them elsewhere. */
    public static final class BossOptions {
        public static boolean onlyInDungeons;
        public static Set<String> alsoRemoved = Set.of(),
                sealedBlocks = Set.of(),
                sealedItems = Set.of(),
                hoardStructures = Set.of(),
                bosses = Set.of();
        public static String hoardLoot = "", chest = "";
    }

    /** What the rooms are built from. */
    public record Theme(
            List<String> walls,
            List<String> floor,
            String trim,
            String light,
            String pit,
            List<String> plants,
            List<String> hanging,
            String runes,
            String crystal,
            String stream) {}
    /** @param arena "", "water" or "tall"
     *  @param data what the boss starts with, as SNBT
     *  @param leaving whether the boss is beaten when it goes away by itself */
    public record Dungeon(
            String key,
            String name,
            String boss,
            String icon,
            String about,
            Map<String, Integer> cost,
            List<String> mobs,
            String elite,
            String arena,
            List<String> chests,
            Theme theme,
            String data,
            boolean leaving,
            Trial trial) {
        Dungeon withChests(List<String> chests) {
            return new Dungeon(
                    key, name, boss, icon, about, cost, mobs, elite, arena, chests, theme, data, leaving, trial);
        }
    }

    /** Someone to battle. beaten: what they say when the player wins. */
    public record Person(String name, String greeting, String beaten, String wins) {}
    /** What makes a dungeon a badge trial. A boss dungeon has none. */
    public record Trial(String type, List<Person> keepers, Person warden) {}
    /** How big a trial is from a level on. */
    public record Stage(int from, int keeperTeam, int wardenTeam, int mobs, List<String> chests) {}

    public record BadgeRules(
            boolean levelCap,
            int firstCap,
            int capPerBadge,
            int lastCap,
            int rematchLevel,
            boolean bossesNeedMasters,
            int daysBetweenRuns,
            int daysBetweenChests,
            int attempts,
            int keeperLevelsBelow,
            List<Stage> stages,
            Set<String> excludedLabels,
            Set<String> excludedSpecies,
            Map<String, Dungeon> trials) {
        public Stage stage(int level) {
            return stages.stream()
                    .filter(s -> s.from() <= level)
                    .reduce((a, b) -> b)
                    .orElse(stages.getFirst());
        }
    }

    public static BadgeRules badgeRules =
            new BadgeRules(false, 16, 4, 100, 100, false, 1, 7, 3, 2, List.of(), Set.of(), Set.of(), Map.of());
    /** As it is in the file, for the clients. */
    public static JsonObject badgeJson = new JsonObject();

    /** A trial or a boss dungeon, or null. */
    public static Dungeon dungeon(String key) {
        Dungeon trial = badgeRules.trials().get(key);
        return trial != null ? trial : DungeonOptions.dungeons.get(key);
    }

    /** The same dungeon with the rewards for this level. */
    public static Dungeon dungeon(String key, int level) {
        Dungeon dungeon = dungeon(key);
        return dungeon == null || dungeon.trial() == null
                ? dungeon
                : dungeon.withChests(badgeRules.stage(level).chests());
    }

    public static final class CropOptions {
        public static boolean enabled, blockBoneMeal, neverTrample, rainWaters;
        public static Set<String> crops = Set.of(), soils = Set.of();
        public static Map<String, Integer> lastAge = Map.of(), canRadius = Map.of(), canUses = Map.of();
    }

    public static final class JobOptions {
        public static int range,
                rangeVertical,
                foodSeconds,
                waterRadiusMin,
                waterRadiusMax,
                fePerTick,
                carryMin,
                carryMax,
                depotSettle,
                walkTimeout,
                guardRange,
                guardRangeVertical,
                guardLootStacks;
        public static double speedMin,
                speedMax,
                fieldSeconds,
                superheatScore,
                heatSeconds,
                guardMaxHealth,
                guardDamageBase,
                guardDamagePerAttack,
                oreSecondsDefault;
        public static boolean guardsInvulnerable;
        public static String food = "";
        public static Map<String, String> typeJobs = Map.of(), jobStats = Map.of();
        public static List<String> jobOrder = List.of();
        public static Map<String, Ranch> ranchGoods = Map.of();
        public static Map<String, Double> oreSeconds = Map.of();
        public static Set<String> attackAnimated = Set.of();
    }

    public static final class Flight {
        public static boolean enabled;
        public static List<String> blockedEffects = List.of();
        public static Set<String> blockedBlocks = Set.of();
    }

    public static final class Performance {
        /** Nothing is drawn this far away, so a block that seems to be is on a ship: Sable keeps those at a hidden place. */
        private static final double SHIP = 512 * 512;

        public static boolean fastLookCheck = true, f3TerrainNumbers, voxyCleanUp;
        private static Map<String, Integer> drawDistance = Map.of();
        // Settings are read before blocks exist, so each kind is looked up when it is first drawn.
        private static final Map<BlockEntityType<?>, Integer> LIMITS = new ConcurrentHashMap<>();

        public static boolean tooFar(BlockEntityType<?> type, double distanceSqr) {
            int limit = LIMITS.computeIfAbsent(
                    type,
                    t -> drawDistance.getOrDefault(String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(t)), -1));
            return limit >= 0 && distanceSqr > (double) limit * limit && distanceSqr < SHIP;
        }
    }

    public static final class Recipes {
        public static Set<String> removedOutputs = Set.of(), removedLoot = Set.of(), hiddenInJei = Set.of();
    }

    public static Map<String, Drop> bossDrops = Map.of();

    private Config() {}

    public static synchronized void load() {
        problems.clear();
        read("altar", j -> {
            AltarOptions.level = integer(j, "level", 1, 100);
            AltarOptions.ritualTicks = integer(j, "ritual_ticks", 10, 12000);
            AltarOptions.packUpSeconds = integer(j, "pack_up_seconds", 1, 600);
            AltarOptions.neverDespawn = bool(j, "legendaries_never_despawn");
            AltarOptions.announce = bool(j, "announce");
            AltarOptions.lightning = bool(j, "lightning");
            AltarOptions.requireCaught = bool(j, "require_caught");
            AltarOptions.requireWhen = bool(j, "require_when");
            AltarOptions.consumeSummonItem = bool(j, "consume_summon_item");
            AltarOptions.autoBuild = bool(j, "auto_build");
            AltarOptions.autoBuildNeedsBlocks = bool(j, "auto_build_needs_blocks");
        });
        read("performance", j -> {
            Performance.fastLookCheck = bool(j, "fast_look_check");
            Performance.f3TerrainNumbers = bool(j, "f3_terrain_numbers");
            Performance.voxyCleanUp = bool(j, "voxy_clean_up");
            Performance.drawDistance = map(j, "draw_distance", JsonElement::getAsInt);
            Performance.LIMITS.clear();
        });
        read("legends", j -> AltarOptions.legends = legends(j.getAsJsonObject("legends")));
        read("pity", j -> {
            Pity pity = pity(j);
            PityOptions.soulsPerType = integer(j, "souls_per_type", 0, 64);
            PityOptions.consume = bool(j, "consume_effigy");
            PityOptions.neverDespawn = bool(j, "never_despawn");
            PityOptions.announce = bool(j, "announce");
            PityOptions.lightning = bool(j, "lightning");
            PityOptions.pity = pity;
            PityOptions.json = j;
        });
        read("economy", j -> {
            Map<String, Integer> coins = map(j, "coins", JsonElement::getAsInt);
            if (coins.isEmpty() || coins.values().stream().anyMatch(v -> v <= 0))
                throw new IllegalArgumentException("coins must be worth at least 1 spur");
            // Largest first, whatever order the file has.
            EconomyOptions.coins = new LinkedHashMap<>();
            coins.entrySet().stream()
                    .sorted((a, b) -> b.getValue() - a.getValue())
                    .forEach(e -> EconomyOptions.coins.put(e.getKey(), e.getValue()));
            JsonObject deals = j.getAsJsonObject("deals"),
                    market = j.getAsJsonObject("market"),
                    smith = j.getAsJsonObject("smith");
            List<Good> shop = goods(j.getAsJsonArray("shop")), pool = goods(deals.getAsJsonArray("pool"));
            int discount = integer(deals, "discount_min", 0, 90);
            EconomyOptions.discountMax = integer(deals, "discount_max", discount, 90);
            EconomyOptions.discountMin = discount;
            EconomyOptions.dealsPerDay = integer(deals, "per_day", 0, 21);
            EconomyOptions.shop = shop;
            EconomyOptions.dealPool = pool;
            EconomyOptions.market = bool(market, "enabled");
            EconomyOptions.percentPerStack = number(market, "percent_per_stack", 0);
            EconomyOptions.lowestPercent = integer(market, "lowest_percent", 1, 100);
            EconomyOptions.recoverPerDay = number(market, "recovers_percent_per_day", 0);
            EconomyOptions.smith = new Smith(
                    strings(smith.getAsJsonArray("greetings")),
                    strings(smith.getAsJsonArray("stories")),
                    text(smith, "poor", ""),
                    text(smith, "locked", ""),
                    text(smith, "changed", ""),
                    integer(smith, "clasp_story", 0, 1000),
                    text(smith, "question", ""),
                    text(smith, "answer", ""));
            EconomyOptions.sellValues = map(j, "sell_values", JsonElement::getAsDouble);
        });
        read("contracts", j -> {
            List<List<String>> slots = new ArrayList<>();
            j.getAsJsonArray("slots").forEach(e -> slots.add(strings(e.getAsJsonArray())));
            Map<String, Integer> pay = map(j, "base_pay", JsonElement::getAsInt);
            // The board has room for three cards.
            if (slots.isEmpty() || slots.size() > 3)
                throw new IllegalArgumentException("slots needs one to three entries");
            if (!slots.stream().allMatch(s -> !s.isEmpty() && pay.keySet().containsAll(s)))
                throw new IllegalArgumentException("every group in slots needs a base_pay");
            if (pay.values().stream().anyMatch(p -> p < 1))
                throw new IllegalArgumentException("base_pay must be at least 1");
            ContractOptions.days = integer(j, "days", 1, 1000);
            ContractOptions.wishes = integer(j, "wishes", 0, 5);
            ContractOptions.allWishesBonus = integer(j, "all_wishes_bonus", 0, 10000);
            ContractOptions.shinyBonus = integer(j, "shiny_bonus", 0, 10000);
            ContractOptions.ivAtLeast = integer(j, "iv_at_least", 0, 31);
            ContractOptions.evAtLeast = integer(j, "ev_at_least", 0, 252);
            ContractOptions.slots = slots;
            ContractOptions.basePay = pay;
            ContractOptions.bonuses = map(j, "bonuses", JsonElement::getAsInt);
            ContractOptions.excludedLabels = set(j, "excluded_labels");
            ContractOptions.excludedSpecies = set(j, "excluded_species");
        });
        read("dungeon", j -> {
            DungeonOptions.minutes = integer(j, "minutes", 1, 600);
            DungeonOptions.offlineMinutes = integer(j, "offline_minutes", 0, 600);
        });
        read("dungeons", j -> {
            Map<String, Dungeon> dungeons = dungeons(j.getAsJsonObject("dungeons"));
            DungeonOptions.roomsMin = integer(j, "rooms_min", 2, 20);
            DungeonOptions.roomsMax = integer(j, "rooms_max", DungeonOptions.roomsMin, 20);
            Map<String, Integer> least = map(j, "rooms_of_each_kind", JsonElement::getAsInt);
            if (!Set.of("puzzles", "fights", "parkour", "keepers").containsAll(least.keySet())
                    || least.values().stream().anyMatch(n -> n < 0 || n > 5))
                throw new IllegalArgumentException(
                        "rooms_of_each_kind has puzzles, fights, parkour and keepers, each from 0 to 5");
            DungeonOptions.least = least;
            DungeonOptions.survivalSeconds = integer(j, "survival_seconds", 5, 3600);
            DungeonOptions.survivalAlive = integer(j, "survival_mobs_alive", 1, 40);
            DungeonOptions.survivalEvery = integer(j, "survival_seconds_between_groups", 1, 600);
            DungeonOptions.parkourBridge = bool(j, "parkour_bridge");
            DungeonOptions.creatureHealth = map(j, "creature_health", JsonElement::getAsDouble);
            DungeonOptions.creatureDamage = map(j, "creature_damage", JsonElement::getAsDouble);
            DungeonOptions.creatureHealthAtHundred = number(j, "creature_health_at_level_100", 0);
            DungeonOptions.creatureDamageAtHundred = number(j, "creature_damage_at_level_100", 0);
            DungeonOptions.wavesMin = integer(j, "waves_min", 1, 20);
            DungeonOptions.wavesMax = integer(j, "waves_max", DungeonOptions.wavesMin, 20);
            DungeonOptions.mobs = integer(j, "mobs", 1, 30);
            DungeonOptions.mobsPerPlayer = integer(j, "mobs_per_extra_player", 0, 30);
            DungeonOptions.bossHealthPerPlayer = number(j, "boss_health_per_extra_player", 0);
            DungeonOptions.lives = integer(j, "lives", 1, 100);
            DungeonOptions.vaultMinutes = integer(j, "vault_minutes", 1, 60);
            DungeonOptions.dungeons = dungeons;
            BossOptions.onlyInDungeons = bool(j, "bosses_only_in_dungeons");
            BossOptions.alsoRemoved = set(j, "also_removed");
            BossOptions.sealedBlocks = set(j, "sealed_blocks");
            BossOptions.sealedItems = set(j, "sealed_items");
            BossOptions.hoardStructures = set(j, "hoard_structures");
            BossOptions.hoardLoot = j.get("hoard_loot").getAsString();
            DungeonOptions.secretLoot = text(j, "secret_loot", "cobblecrown:chests/secret");
            BossOptions.chest = j.get("chest").getAsString();
            BossOptions.bosses = dungeons.values().stream().map(Dungeon::boss).collect(Collectors.toSet());
        });
        read("badges", j -> {
            badgeRules = badges(j);
            badgeJson = j;
        });
        read("lore", j -> {
            List<Note> notes = new ArrayList<>();
            j.getAsJsonArray("notes").forEach(e -> {
                JsonObject o = e.getAsJsonObject();
                notes.add(new Note(
                        o.get("key").getAsString(),
                        text(o, "title", ""),
                        text(o, "by", "Unknown"),
                        o.get("text").getAsString()));
            });
            LoreOptions.letters = integer(j, "letters", 0, 8);
            LoreOptions.letterLoot = j.get("letter_loot").getAsString();
            LoreOptions.notes = notes;
        });
        read(
                "bosses",
                j -> bossDrops = map(
                        j,
                        "drops",
                        e -> e.isJsonPrimitive()
                                ? new Drop(e.getAsString(), 1)
                                : new Drop(
                                        e.getAsJsonObject().get("item").getAsString(),
                                        e.getAsJsonObject().get("count").getAsInt())));
        read("crops", j -> {
            CropOptions.enabled = bool(j, "enabled");
            CropOptions.blockBoneMeal = bool(j, "block_bone_meal");
            CropOptions.neverTrample = bool(j, "pokemon_never_trample");
            CropOptions.rainWaters = bool(j, "rain_waters");
            CropOptions.crops = set(j, "crops");
            CropOptions.soils = set(j, "soils");
            CropOptions.lastAge = map(j, "last_age", JsonElement::getAsInt);
            CropOptions.canRadius = map(j, "can_radius", JsonElement::getAsInt);
            CropOptions.canUses = map(j, "can_uses", JsonElement::getAsInt);
        });
        read("jobs", j -> {
            JobOptions.range = integer(j, "range", 1, 32);
            JobOptions.rangeVertical = integer(j, "range_vertical", 0, 32);
            JobOptions.food = j.get("food").getAsString();
            JobOptions.foodSeconds = integer(j, "food_seconds", 1, 1000000);
            JobOptions.speedMin = number(j, "speed_min", 0.01);
            JobOptions.speedMax = number(j, "speed_max", 0.01);
            JobOptions.typeJobs = map(j, "type_jobs", JsonElement::getAsString);
            JobOptions.jobOrder = List.copyOf(set(j, "job_order"));
            JobOptions.jobStats = map(j, "job_stats", JsonElement::getAsString);
            JobOptions.waterRadiusMin = integer(j, "water_radius_min", 0, 32);
            JobOptions.waterRadiusMax = integer(j, "water_radius_max", 0, 32);
            JobOptions.fieldSeconds = number(j, "field_seconds", 0);
            JobOptions.fePerTick = integer(j, "fe_per_tick", 0, 10000000);
            JobOptions.superheatScore = number(j, "superheat_score", 0);
            JobOptions.heatSeconds = number(j, "heat_seconds", 0);
            JobOptions.carryMin = integer(j, "carry_min", 1, 64);
            JobOptions.carryMax = integer(j, "carry_max", 1, 64);
            JobOptions.depotSettle = integer(j, "depot_settle_seconds", 0, 3600);
            JobOptions.walkTimeout = integer(j, "walk_timeout_seconds", 5, 3600);
            JobOptions.guardRange = integer(j, "guard_range", 1, 48);
            JobOptions.guardRangeVertical = integer(j, "guard_range_vertical", 1, 48);
            JobOptions.guardMaxHealth = number(j, "guard_max_health", 0);
            JobOptions.guardLootStacks = integer(j, "guard_loot_stacks", 1, 27);
            JobOptions.guardDamageBase = number(j, "guard_damage_base", 0);
            JobOptions.guardDamagePerAttack = number(j, "guard_damage_per_attack", 0);
            JobOptions.guardsInvulnerable = bool(j, "guards_invulnerable");
            JobOptions.ranchGoods = map(
                    j,
                    "ranch_goods",
                    e -> new Ranch(
                            e.getAsJsonObject().get("item").getAsString(),
                            Math.max(1, e.getAsJsonObject().get("seconds").getAsDouble())));
            JobOptions.oreSeconds = map(j, "ore_seconds", e -> Math.max(1, e.getAsDouble()));
            JobOptions.oreSecondsDefault = number(j, "ore_seconds_default", 1);
            JobOptions.attackAnimated = set(j, "attack_animated");
        });
        read("flight", j -> {
            Flight.enabled = bool(j, "enabled");
            Flight.blockedEffects = List.copyOf(set(j, "blocked_effects"));
            Flight.blockedBlocks = set(j, "blocked_blocks");
        });
        read("recipes", j -> {
            Recipes.removedOutputs = set(j, "removed_outputs");
            Recipes.removedLoot = set(j, "removed_loot");
            Recipes.hiddenInJei = set(j, "hidden_in_jei");
        });
    }

    /** Names of items, blocks and entities in the configs that no installed mod provides. */
    public static Set<String> unknownIds() {
        Set<String> items = new HashSet<>();
        AltarOptions.legends.values().forEach(l -> {
            items.add(l.item());
            items.addAll(l.offerings());
        });
        PityOptions.pity.legends().values().forEach(l -> {
            items.add(l.item());
            items.addAll(l.offerings());
        });
        PityOptions.pity.shaping().values().forEach(cost -> items.addAll(cost.keySet()));
        items.addAll(EconomyOptions.coins.keySet());
        EconomyOptions.shop.forEach(g -> items.add(g.item()));
        EconomyOptions.dealPool.forEach(g -> items.add(g.item()));
        EconomyOptions.sellValues.keySet().stream()
                .filter(k -> !k.startsWith("#"))
                .forEach(items::add);
        bossDrops.values().forEach(d -> items.add(d.item()));
        JobOptions.ranchGoods.values().forEach(r -> items.add(r.item()));
        items.add(JobOptions.food);
        Stream.concat(DungeonOptions.dungeons.values().stream(), badgeRules.trials().values().stream())
                .forEach(d -> {
                    items.addAll(d.cost().keySet());
                    items.add(d.icon());
                });
        items.addAll(BossOptions.sealedItems);
        items.addAll(Recipes.removedOutputs);
        Set<String> unknown = new TreeSet<>();
        items.stream().filter(i -> item(i) == null).forEach(unknown::add);
        CropOptions.crops.stream()
                .filter(b -> !BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(b)))
                .forEach(unknown::add);
        Set<String> blocks = new HashSet<>(BossOptions.sealedBlocks), mobs = new HashSet<>(BossOptions.alsoRemoved);
        Stream.concat(DungeonOptions.dungeons.values().stream(), badgeRules.trials().values().stream())
                .forEach(d -> {
                    blocks.addAll(d.theme().walls());
                    blocks.addAll(d.theme().floor());
                    blocks.addAll(d.theme().plants());
                    blocks.addAll(d.theme().hanging());
                    blocks.add(d.theme().crystal());
                    if (!d.theme().stream().isEmpty()) blocks.add(d.theme().stream());
                    blocks.addAll(List.of(
                            d.theme().trim(), d.theme().light(), d.theme().pit()));
                    mobs.addAll(d.mobs());
                    if (d.trial() == null) mobs.add(d.boss());
                    if (!d.elite().isEmpty()) mobs.add(d.elite());
                });
        blocks.stream()
                .filter(b -> !BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(b)))
                .forEach(unknown::add);
        mobs.stream()
                .filter(b -> !BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(b)))
                .forEach(unknown::add);
        bossDrops.keySet().stream()
                .filter(b -> !BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(b)))
                .forEach(unknown::add);
        Flight.blockedEffects.stream()
                .filter(b -> !BuiltInRegistries.MOB_EFFECT.containsKey(ResourceLocation.parse(b)))
                .forEach(unknown::add);
        return unknown;
    }

    /** The item with this ID, or null if it does not exist. */
    public static Item item(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key == null ? null : BuiltInRegistries.ITEM.getOptional(key).orElse(null);
    }

    /** A stack of this item, or an empty stack if it does not exist. */
    public static ItemStack stack(String id, int count) {
        Item item = item(id);
        return item == null ? ItemStack.EMPTY : new ItemStack(item, count);
    }

    /** A page of the story. A key that is also a dungeon is only found there. */
    public record Note(String key, String title, String by, String text) {}

    public static final class LoreOptions {
        /** Lost letters in each dungeon, at most one for every fight after the first. */
        public static int letters;

        public static String letterLoot = "";
        public static List<Note> notes = List.of();
    }

    private static List<Good> goods(JsonArray list) {
        List<Good> goods = new ArrayList<>();
        list.forEach(e -> {
            JsonObject o = e.getAsJsonObject();
            goods.add(new Good(
                    o.get("item").getAsString(),
                    o.has("count") ? integer(o, "count", 1, 64) : 1,
                    integer(o, "price", 1, 100000000),
                    text(o, "tab", "Goods"),
                    o.has("badges") ? integer(o, "badges", 0, 19) : 0,
                    o.has("limit") ? integer(o, "limit", 1, 64) : 1));
        });
        return goods;
    }

    private static String text(JsonObject o, String name, String otherwise) {
        return o.has(name) ? o.get(name).getAsString() : otherwise;
    }

    private static void checkForms(Map<String, Legend> legends) {
        for (Legend l : legends.values()) {
            Legend of = legends.get(l.formOf());
            if (of == null || !of.formOf().equals(of.key()))
                throw new IllegalArgumentException(l.key() + " has an unknown form_of");
        }
    }

    public static Map<String, Legend> legends(JsonObject all) {
        Map<String, Legend> legends = new LinkedHashMap<>();
        all.entrySet().forEach(e -> {
            JsonObject o = e.getValue().getAsJsonObject();
            List<String> types = strings(o.getAsJsonArray("types"));
            List<String> offerings = strings(o.getAsJsonArray("offerings"));
            String when = o.has("when") ? o.get("when").getAsString() : "";
            if (types.isEmpty() || types.size() > 2)
                throw new IllegalArgumentException(e.getKey() + " needs one or two types");
            if (offerings.isEmpty() || offerings.size() > 16)
                throw new IllegalArgumentException(e.getKey() + " needs one to sixteen offerings");
            if (!TYPES.containsAll(types)) throw new IllegalArgumentException(e.getKey() + " has an unknown type");
            if (!WHEN.containsKey(when)) throw new IllegalArgumentException(e.getKey() + " has an unknown \"when\"");
            legends.put(
                    e.getKey(),
                    new Legend(
                            e.getKey(),
                            o.get("name").getAsString(),
                            o.get("item").getAsString(),
                            types,
                            offerings,
                            o.has("caught") ? strings(o.getAsJsonArray("caught")) : List.of(),
                            when,
                            o.has("level") ? o.get("level").getAsInt() : 0,
                            text(o, "pokemon", e.getKey()),
                            text(o, "form_of", e.getKey()),
                            text(o, "form", "")));
        });
        checkForms(legends);
        return legends;
    }

    public static Map<String, Dungeon> dungeons(JsonObject all) {
        Map<String, Dungeon> dungeons = new LinkedHashMap<>();
        all.entrySet().forEach(e -> {
            JsonObject o = e.getValue().getAsJsonObject(), t = o.getAsJsonObject("theme");
            Theme theme = new Theme(
                    strings(t.getAsJsonArray("walls")),
                    strings(t.getAsJsonArray("floor")),
                    t.get("trim").getAsString(),
                    t.get("light").getAsString(),
                    t.get("pit").getAsString(),
                    t.has("plants") ? strings(t.getAsJsonArray("plants")) : List.of(),
                    t.has("hanging") ? strings(t.getAsJsonArray("hanging")) : List.of(),
                    text(t, "runes", "deep"),
                    text(t, "crystal", "minecraft:amethyst_block"),
                    text(t, "stream", ""));
            Trial trial = o.has("trial") ? trial(e.getKey(), o.getAsJsonObject("trial")) : null;
            Dungeon d = new Dungeon(
                    e.getKey(),
                    o.get("name").getAsString(),
                    trial != null ? "" : o.get("boss").getAsString(),
                    o.get("icon").getAsString(),
                    o.get("about").getAsString(),
                    map(o, "cost", JsonElement::getAsInt),
                    trial != null && !o.has("mobs") ? List.of() : strings(o.getAsJsonArray("mobs")),
                    trial != null ? text(o, "elite", "") : o.get("elite").getAsString(),
                    text(o, "arena", ""),
                    trial != null ? List.of() : strings(o.getAsJsonArray("chests")),
                    theme,
                    o.has("boss_data") ? o.get("boss_data").toString() : "{}",
                    o.has("leaving_counts") && bool(o, "leaving_counts"),
                    trial);
            if (trial == null && d.mobs().isEmpty()
                    || theme.walls().isEmpty()
                    || theme.floor().isEmpty())
                throw new IllegalArgumentException(e.getKey() + " needs mobs, walls and a floor");
            if (d.cost().size() > 7 || d.cost().values().stream().anyMatch(n -> n < 1))
                throw new IllegalArgumentException(
                        e.getKey() + " needs at most seven items as its cost, each at least 1");
            if (!Set.of("", "water", "tall").contains(d.arena()))
                throw new IllegalArgumentException(e.getKey() + " has an unknown arena");
            if (d.chests().size() > 5) throw new IllegalArgumentException(e.getKey() + " has more than five chests");
            if (trial == null)
                Stream.concat(d.mobs().stream(), Stream.of(d.boss(), d.elite())).forEach(ResourceLocation::parse);
            dungeons.put(e.getKey(), d);
        });
        return dungeons;
    }

    private static Trial trial(String key, JsonObject o) {
        List<Person> keepers = new ArrayList<>();
        o.getAsJsonArray("keepers").forEach(k -> keepers.add(person(k.getAsJsonObject())));
        String type = o.get("type").getAsString();
        if (keepers.isEmpty()) throw new IllegalArgumentException(key + " needs at least one keeper");
        if (!TYPES.contains(type) && !type.equals("masters"))
            throw new IllegalArgumentException(key + " has an unknown type");
        return new Trial(type, keepers, person(o.getAsJsonObject("warden")));
    }

    private static Person person(JsonObject o) {
        return new Person(
                o.get("name").getAsString(), text(o, "greeting", ""), text(o, "beaten", ""), text(o, "wins", ""));
    }

    public static BadgeRules badges(JsonObject j) {
        List<Stage> stages = new ArrayList<>();
        j.getAsJsonArray("stages").forEach(e -> {
            JsonObject o = e.getAsJsonObject();
            stages.add(new Stage(
                    integer(o, "from", 1, 100),
                    integer(o, "keeper_team", 1, 6),
                    integer(o, "warden_team", 1, 6),
                    o.has("mobs") ? integer(o, "mobs", 1, 30) : 4,
                    strings(o.getAsJsonArray("chests"))));
        });
        stages.sort(Comparator.comparingInt(Stage::from));
        if (stages.isEmpty() || stages.stream().anyMatch(s -> s.chests().size() > 5))
            throw new IllegalArgumentException("stages needs at least one, each with at most five chests");
        return new BadgeRules(
                bool(j, "level_cap"),
                integer(j, "first_cap", 1, 100),
                integer(j, "cap_per_badge", 0, 100),
                integer(j, "last_cap", 1, 100),
                integer(j, "rematch_level", 1, 100),
                bool(j, "bosses_need_masters_badge"),
                integer(j, "days_between_runs", 0, 365),
                integer(j, "days_between_chests", 0, 365),
                integer(j, "attempts", 1, 100),
                integer(j, "keeper_levels_below", 0, 99),
                List.copyOf(stages),
                set(j, "excluded_labels"),
                set(j, "excluded_species"),
                dungeons(j.getAsJsonObject("trials")));
    }

    /** The name to show for a species that a legendary asks for. */
    public static String speciesName(Map<String, Legend> legends, String species) {
        return legends.containsKey(species)
                ? legends.get(species).name()
                : Character.toUpperCase(species.charAt(0)) + species.substring(1);
    }

    /** Works out what every Pokemon costs from its group and types. */
    public static Pity pity(JsonObject j) {
        int level = integer(j, "level", 1, 100);
        JsonObject tiers = j.getAsJsonObject("tiers");
        Map<String, Legend> legends = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> shaping = new LinkedHashMap<>();
        j.getAsJsonObject("pokemon").entrySet().forEach(e -> {
            JsonObject o = e.getValue().getAsJsonObject();
            String key = e.getKey(), group = o.get("tier").getAsString();
            List<String> types = strings(o.getAsJsonArray("types"));
            if (types.isEmpty() || types.size() > 2 || !TYPES.containsAll(types))
                throw new IllegalArgumentException(key + " needs one or two known types");
            if (!tiers.has(group)) throw new IllegalArgumentException(key + " has an unknown tier");
            JsonObject tier = tiers.getAsJsonObject(group);
            int stones = 0, gems = 0;
            List<String> offerings = new ArrayList<>();
            for (String item : strings(tier.getAsJsonArray("offerings")))
                offerings.add(
                        switch (item) {
                            case "@stone" ->
                                CobbleCrown.ID + ":" + types.get(stones++ % types.size()) + "_spirit_stone";
                            case "@gem" -> "cobblemon:" + types.get(gems++ % types.size()) + "_gem";
                            default -> item;
                        });
            if (offerings.isEmpty() || offerings.size() > 8)
                throw new IllegalArgumentException("tier " + group + " needs one to eight offerings");
            legends.put(
                    key,
                    new Legend(
                            key,
                            o.get("name").getAsString(),
                            CobbleCrown.ID + ":" + key + "_effigy",
                            types,
                            List.copyOf(offerings),
                            List.of(),
                            "",
                            o.has("level") ? o.get("level").getAsInt() : level,
                            text(o, "pokemon", key),
                            text(o, "form_of", key),
                            text(o, "form", "")));
            int souls = tier.get("souls").getAsInt();
            Map<String, Integer> cost = new LinkedHashMap<>();
            cost.put(CobbleCrown.ID + ":blank_effigy", 1);
            // The first type takes the odd soul.
            for (int i = 0; i < types.size(); i++)
                cost.put(CobbleCrown.ID + ":" + types.get(i) + "_soul", (souls + types.size() - 1 - i) / types.size());
            tier.getAsJsonObject("extra")
                    .entrySet()
                    .forEach(x -> cost.merge(x.getKey(), x.getValue().getAsInt(), Integer::sum));
            cost.values().removeIf(n -> n <= 0);
            shaping.put(key, cost);
        });
        checkForms(legends);
        return new Pity(legends, shaping);
    }

    /** The mod's own list. Items are registered from this one, so that a changed config never adds or removes items. */
    public static Pity defaultPity() {
        return pity(parse(defaults("pity")));
    }

    // ---- Reading ----
    private interface Reader {
        void accept(JsonObject json);
    }

    private static Path folder() {
        return FMLPaths.CONFIGDIR.get().resolve(CobbleCrown.ID);
    }

    private static String defaults(String name) {
        try (InputStream in = Config.class.getResourceAsStream("/defaults/" + name + ".json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing default config " + name, e);
        }
    }

    private static void read(String name, Reader reader) {
        String text = defaults(name);
        JsonObject defaults = parse(text);
        Path file = folder().resolve(name + ".json");
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(folder());
                Files.writeString(file, text);
                reader.accept(defaults);
                return;
            }
            JsonObject merged = defaults.deepCopy();
            JsonObject mine = parse(Files.readString(file));
            mine.entrySet().forEach(e -> {
                if (merged.has(e.getKey())) merged.add(e.getKey(), e.getValue());
                else problem(name + ".json: there is no setting called \"" + e.getKey() + "\"");
            });
            reader.accept(merged);
        } catch (IOException | RuntimeException e) {
            // The player's file is left as it is, so nothing they wrote is lost.
            problem(name + ".json has a mistake, so its defaults are used: " + e.getMessage());
            reader.accept(defaults);
        }
    }

    private static void problem(String text) {
        problems.add(text);
        CobbleCrown.LOG.error("Config: {}", text);
    }

    // JsonParser is lenient, so it accepts the // comments.
    private static JsonObject parse(String text) {
        return JsonParser.parseReader(new StringReader(text)).getAsJsonObject();
    }

    private static boolean bool(JsonObject j, String key) {
        String text = j.get(key).getAsString();
        if (!text.equals("true") && !text.equals("false"))
            throw new IllegalArgumentException(key + " must be true or false");
        return text.equals("true");
    }

    private static int integer(JsonObject j, String key, int min, int max) {
        int value = j.get(key).getAsInt();
        if (value < min || value > max) throw new IllegalArgumentException(key + " must be from " + min + " to " + max);
        return value;
    }

    private static double number(JsonObject j, String key, double min) {
        double value = j.get(key).getAsDouble();
        if (!(value >= min)) throw new IllegalArgumentException(key + " must be at least " + min);
        return value;
    }

    private static List<String> strings(JsonArray array) {
        List<String> list = new ArrayList<>();
        array.forEach(e -> list.add(e.getAsString()));
        return list;
    }

    private static Set<String> set(JsonObject j, String key) {
        return new LinkedHashSet<>(strings(j.getAsJsonArray(key)));
    }

    private static <T> Map<String, T> map(JsonObject j, String key, Function<JsonElement, T> read) {
        Map<String, T> map = new LinkedHashMap<>();
        j.getAsJsonObject(key).entrySet().forEach(e -> map.put(e.getKey(), read.apply(e.getValue())));
        return map;
    }
}
