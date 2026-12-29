package cobblecrown.dungeon;

import cobblecrown.Config;
import com.cobblemon.mod.common.api.moves.MoveTemplate;
import com.cobblemon.mod.common.api.moves.categories.DamageCategories;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.pokemon.evolution.Evolution;
import com.cobblemon.mod.common.api.pokemon.stats.Stats;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobblemon.mod.common.pokemon.requirements.LevelRequirement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.world.item.ItemStack;

/** Puts the keepers' teams together: Pokemon of a type that fit a level, with moves they can know by then. */
public final class Teams {
    /** The level at which something that evolves without one is taken to do so. */
    private static final int OTHERWISE = 30;
    /** Moves that a computer player only hurts itself with. */
    private static final Set<String> AVOID = Set.of(
            "explosion",
            "selfdestruct",
            "mistyexplosion",
            "memento",
            "finalgambit",
            "healingwish",
            "lunardance",
            "hyperbeam",
            "gigaimpact",
            "blastburn",
            "frenzyplant",
            "hydrocannon",
            "rockwrecker",
            "roaroftime",
            "meteorassault",
            "eternabeam",
            "prismaticlaser",
            "dreameater",
            "lastresort",
            "focuspunch",
            "steelbeam",
            "belch",
            "fling",
            "naturalgift",
            "snore",
            "synchronoise",
            "skyattack",
            "razorwind",
            "skullbash",
            "solarbeam",
            "solarblade",
            "futuresight",
            "doomdesire",
            "beatup",
            "spitup",
            "present",
            "suckerpunch",
            "fakeout",
            "firstimpression",
            "falseswipe",
            "holdback",
            "burnup",
            "doubleshock",
            "poltergeist",
            "shelltrap",
            "beakblast",
            "steelroller",
            "upperhand",
            "chloroblast",
            "mindblown",
            "meteorbeam",
            "electroshot",
            "bounce",
            "fly",
            "dig",
            "dive",
            "phantomforce",
            "shadowforce",
            "freezeshock",
            "iceburn");

    private static final Set<String> HELP = Set.of(
            "swordsdance",
            "nastyplot",
            "calmmind",
            "dragondance",
            "bulkup",
            "quiverdance",
            "toxic",
            "willowisp",
            "thunderwave",
            "recover",
            "roost",
            "synthesis",
            "slackoff",
            "irondefense",
            "agility",
            "leechseed",
            "stealthrock",
            "shellsmash",
            "honeclaws",
            "growth",
            "workup",
            "lightscreen",
            "reflect",
            "sleeppowder",
            "stunspore",
            "confuseray",
            "hypnosis",
            "milkdrink",
            "softboiled",
            "moonlight",
            "morningsun");

    private Teams() {}

    /** @param type one of Config.TYPES, or anything else for all types
     *  @param strong whether the last one, the ace, is one of the best there are */
    public static List<Pokemon> build(
            Config.BadgeRules rules, String type, int level, int size, boolean strong, Random random) {
        boolean mixed = !Config.TYPES.contains(type);
        List<Species> choice = new ArrayList<>(fitting(rules, mixed ? "" : type, level));
        choice.sort(Comparator.comparingInt(Teams::total).thenComparing(Species::getName));
        List<Pokemon> team = new ArrayList<>();
        Set<String> types = new HashSet<>();
        // From the stronger ones first, so the rest of the team is never better than the ace.
        for (int i = 0; i < size && !choice.isEmpty(); i++) {
            boolean ace = strong && i == 0;
            int from = (int) (choice.size() * (ace ? 0.85 : 0.35));
            Species species = choice.get(from + random.nextInt(choice.size() - from));
            for (int tries = 0; mixed && tries < 30 && types.contains(name(species.getPrimaryType())); tries++)
                species = choice.get(from + random.nextInt(choice.size() - from));
            choice.remove(species);
            types.add(name(species.getPrimaryType()));
            team.addFirst(train(species, Math.max(1, ace || !strong ? level : level - 1), ace, random));
        }
        return team;
    }

    /** Every species of this type that could have this shape at this level. */
    public static List<Species> fitting(Config.BadgeRules rules, String type, int level) {
        Collection<Species> all = PokemonSpecies.getImplemented();
        Map<String, Integer> born = born(all);
        List<Species> found = new ArrayList<>();
        for (Species species : all) {
            if (!type.isEmpty() && !is(species, type)) continue;
            if (rules.excludedSpecies().contains(key(species))
                    || species.getLabels().stream().anyMatch(rules.excludedLabels()::contains)) continue;
            // Strong ones that never evolve would be unfair early on.
            if (born.getOrDefault(key(species), 1) > level || total(species) > 340 + level * 6) continue;
            boolean grown = false;
            for (Evolution evolution : species.getEvolutions()) {
                String next = evolution.getResult().getSpecies();
                if (next != null && born.getOrDefault(plain(next), 101) + 6 <= level) grown = true;
            }
            if (!grown && attacks(species, level)) found.add(species);
        }
        return found;
    }

    /** Whether it knows a proper attack by then. A few never do. */
    private static boolean attacks(Species species, int level) {
        return species.getMoves().getLevelUpMovesUpTo(level).stream()
                .anyMatch(m -> m.getPower() >= 20 && !AVOID.contains(m.getName()));
    }

    /** The lowest level at which something evolves into each species. */
    private static Map<String, Integer> born(Collection<Species> all) {
        Map<String, Integer> born = new HashMap<>();
        // Twice, so the last of three stages knows about the first.
        for (int pass = 0; pass < 3; pass++)
            for (Species species : all)
                for (Evolution evolution : species.getEvolutions()) {
                    String next = evolution.getResult().getSpecies();
                    if (next == null || plain(next).equals(key(species))) continue;
                    int level = evolution.getRequirements().stream()
                            .filter(r -> r instanceof LevelRequirement)
                            .mapToInt(r -> ((LevelRequirement) r).getMinLevel())
                            .max()
                            .orElse(OTHERWISE);
                    int before = born.getOrDefault(key(species), 1);
                    int at = Math.max(level, before > 1 ? before + 6 : 1);
                    if (pass == 0) born.merge(plain(next), at, Math::min);
                    else if (before > 1) born.merge(plain(next), at, Math::max);
                }
        return born;
    }

    private static Pokemon train(Species species, int level, boolean ace, Random random) {
        Pokemon pokemon = species.create(level);
        int iv = Math.clamp(8 + level * 23L / 100, 0, 31), ev = level < 50 ? 0 : level < 80 ? 40 : 85;
        for (var stat : List.of(
                Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)) {
            pokemon.setIV(stat, iv);
            pokemon.setEV(stat, ev);
        }
        List<MoveTemplate> moves = moves(species, level, random);
        if (!moves.isEmpty()) {
            pokemon.getMoveSet().clear();
            moves.forEach(move -> pokemon.getMoveSet().add(move.create()));
        }
        ItemStack held = ace && level >= 36
                ? Config.stack(level >= 64 ? "cobblemon:leftovers" : "cobblemon:sitrus_berry", 1)
                : ItemStack.EMPTY;
        if (!held.isEmpty()) pokemon.setHeldItem$common(held);
        pokemon.heal();
        return pokemon;
    }

    /** Up to three attacks of different types, its own type first, and something to help. */
    static List<MoveTemplate> moves(Species species, int level, Random random) {
        Set<MoveTemplate> known = new HashSet<>(species.getMoves().getLevelUpMovesUpTo(level));
        if (level >= 50) known.addAll(species.getMoves().getTmMoves());
        known.removeIf(move -> AVOID.contains(move.getName()));
        List<MoveTemplate> attacks = new ArrayList<>(known.stream()
                .filter(m -> m.getPower() > 1)
                .sorted(Comparator.comparingDouble((MoveTemplate m) -> -worth(species, m))
                        .thenComparing(MoveTemplate::getName))
                .toList());
        List<MoveTemplate> chosen = new ArrayList<>();
        Set<String> types = new HashSet<>();
        for (MoveTemplate move : attacks)
            if (chosen.size() < 3 && types.add(name(move.getElementalType()))) chosen.add(move);
        List<MoveTemplate> help = new ArrayList<>(known.stream()
                .filter(m -> HELP.contains(m.getName()))
                .sorted(Comparator.comparing(MoveTemplate::getName))
                .toList());
        if (!help.isEmpty() && !chosen.isEmpty()) chosen.add(help.get(random.nextInt(help.size())));
        for (MoveTemplate move : attacks) if (chosen.size() < 4 && !chosen.contains(move)) chosen.add(move);
        return chosen;
    }

    private static double worth(Species species, MoveTemplate move) {
        double attack = stat(species, move.getDamageCategory() == DamageCategories.INSTANCE.getPHYSICAL());
        // Moves that never miss have an accuracy below zero.
        double hits = move.getAccuracy() <= 0 ? 1 : move.getAccuracy() / 100;
        return move.getPower() * hits * attack * (is(species, name(move.getElementalType())) ? 1.5 : 1);
    }

    private static int stat(Species species, boolean physical) {
        return species.getBaseStats().getOrDefault(physical ? Stats.ATTACK : Stats.SPECIAL_ATTACK, 50);
    }

    static int total(Species species) {
        return species.getBaseStats().values().stream()
                .mapToInt(Integer::intValue)
                .sum();
    }

    static boolean is(Species species, String type) {
        return name(species.getPrimaryType()).equals(type)
                || species.getSecondaryType() != null
                        && name(species.getSecondaryType()).equals(type);
    }

    private static String name(ElementalType type) {
        return type.getName().toLowerCase(Locale.ROOT);
    }

    private static String key(Species species) {
        return species.getResourceIdentifier().getPath();
    }

    private static String plain(String species) {
        return species.toLowerCase(Locale.ROOT).replaceAll(".*:", "").replaceAll("[^a-z0-9]", "");
    }
}
