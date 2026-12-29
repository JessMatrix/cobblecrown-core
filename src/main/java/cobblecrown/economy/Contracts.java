package cobblecrown.economy;

import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.FarmData;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.abilities.PotentialAbility;
import com.cobblemon.mod.common.api.pokemon.Natures;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.pokemon.stats.Stats;
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.pokemon.Gender;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.network.PacketDistributor;

/** The Contract Board: players hand over a Pokemon for coins, and get more for every wish it meets. */
public final class Contracts {
    /** An extra that adds coins. The label is a name or a translation key. */
    public record Wish(String kind, String value, String label, int atLeast, int percent) {}

    public record Contract(String species, String group, int base, List<Wish> wishes, boolean done) {}

    /** One player's contracts and the round they are for. */
    public record Round(long round, List<Contract> contracts) {}

    public static final Gson GSON = new Gson();
    private static final List<Stats> STATS =
            List.of(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED);
    private static final Map<Stats, String> STAT_NAMES = Map.of(
            Stats.HP,
            "HP",
            Stats.ATTACK,
            "Attack",
            Stats.DEFENCE,
            "Defence",
            Stats.SPECIAL_ATTACK,
            "Sp. Atk",
            Stats.SPECIAL_DEFENCE,
            "Sp. Def",
            Stats.SPEED,
            "Speed");

    private Contracts() {}

    // ---- Making contracts ----
    /** Group to the species whose easiest wild spawn is in it. */
    public static Map<String, List<Species>> wild() {
        List<String> order = new ArrayList<>(Config.ContractOptions.basePay.keySet());
        order.sort(Comparator.comparingInt(g -> Config.ContractOptions.basePay.get(g)));
        Map<Species, Integer> easiest = new LinkedHashMap<>();
        for (var detail : CobblemonSpawnPools.WORLD_SPAWN_POOL.getDetails()) {
            if (!(detail instanceof PokemonSpawnDetail spawn)
                    || spawn.getPokemon().getSpecies() == null) continue;
            Species species = species(spawn.getPokemon().getSpecies());
            int group = order.indexOf(spawn.getBucket());
            if (species == null
                    || !species.getImplemented()
                    || group < 0
                    || Config.ContractOptions.excludedSpecies.contains(id(species))
                    || species.getLabels().stream().anyMatch(Config.ContractOptions.excludedLabels::contains)) continue;
            easiest.merge(species, group, Math::min);
        }
        Map<String, List<Species>> groups = new TreeMap<>();
        easiest.forEach((species, group) ->
                groups.computeIfAbsent(order.get(group), g -> new ArrayList<>()).add(species));
        return groups;
    }

    private static Species species(String name) {
        return name.contains(":")
                ? PokemonSpecies.getByIdentifier(ResourceLocation.parse(name))
                : PokemonSpecies.getByName(name);
    }

    private static String id(Species species) {
        return species.getResourceIdentifier().getPath();
    }

    public static long round(MinecraftServer server) {
        return Math.floorDiv(server.overworld().getDayTime(), 24000L * Config.ContractOptions.days);
    }

    /** This player's contracts, made anew when the last ones have run out. */
    public static Round of(ServerPlayer player) {
        FarmData data = FarmData.get(player.server);
        Round now = data.contracts.get(player.getUUID());
        if (now == null || now.round() != round(player.server)) {
            now = new Round(round(player.server), make(player));
            data.contracts.put(player.getUUID(), now);
            data.setDirty();
        }
        return now;
    }

    private static List<Contract> make(ServerPlayer player) {
        RandomSource random = player.getRandom();
        Map<String, List<Species>> wild = wild();
        Set<Species> used = new HashSet<>();
        List<Contract> contracts = new ArrayList<>();
        int best = 15;
        for (Pokemon pokemon : Cobblemon.INSTANCE.getStorage().getParty(player))
            best = Math.max(best, pokemon.getLevel());
        for (List<String> groups : Config.ContractOptions.slots) {
            List<String> filled = groups.stream()
                    .filter(g -> wild.getOrDefault(g, List.of()).stream().anyMatch(s -> !used.contains(s)))
                    .toList();
            if (filled.isEmpty()) continue;
            String group = filled.get(random.nextInt(filled.size()));
            List<Species> choices =
                    wild.get(group).stream().filter(s -> !used.contains(s)).toList();
            Species species = choices.get(random.nextInt(choices.size()));
            used.add(species);
            contracts.add(new Contract(
                    id(species),
                    group,
                    Config.ContractOptions.basePay.get(group),
                    wishes(species, best, random),
                    false));
        }
        return contracts;
    }

    /** Only asks for things this species can have. */
    public static List<Wish> wishes(Species species, int bestLevel, RandomSource random) {
        List<Wish> all = new ArrayList<>();
        wish(all, "level", "", "", random.nextIntBetweenInclusive(10, bestLevel));
        List<Gender> genders = species.getPossibleGenders().stream()
                .filter(g -> g != Gender.GENDERLESS)
                .sorted()
                .toList();
        if (genders.size() > 1) {
            Gender gender = genders.get(random.nextInt(genders.size()));
            wish(all, "gender", gender.name(), gender == Gender.MALE ? "Male" : "Female", 0);
        }
        Map<String, String> abilities = new TreeMap<>();
        for (PotentialAbility ability : species.getAbilities())
            abilities.put(ability.getTemplate().getName(), ability.getTemplate().getDisplayName());
        if (abilities.size() > 1) {
            String ability = List.copyOf(abilities.keySet()).get(random.nextInt(abilities.size()));
            wish(all, "ability", ability, abilities.get(ability), 0);
        }
        var nature = Natures.getRandomNature();
        wish(all, "nature", nature.getName().toString(), nature.getDisplayName(), 0);
        Stats iv = STATS.get(random.nextInt(STATS.size())), ev = STATS.get(random.nextInt(STATS.size()));
        wish(all, "iv", iv.name(), STAT_NAMES.get(iv), Config.ContractOptions.ivAtLeast);
        wish(all, "ev", ev.name(), STAT_NAMES.get(ev), Config.ContractOptions.evAtLeast);
        List<Config.Legend> forms = Config.PityOptions.pity.legends().values().stream()
                .filter(l -> l.formOf().equals(id(species)) && !l.form().isEmpty())
                .toList();
        if (!forms.isEmpty()) {
            Config.Legend form = forms.get(random.nextInt(forms.size()));
            wish(all, "form", form.pokemon(), form.form(), 0);
        }
        List<Wish> chosen = new ArrayList<>();
        while (chosen.size() < Config.ContractOptions.wishes && !all.isEmpty())
            chosen.add(all.remove(random.nextInt(all.size())));
        return chosen;
    }

    private static void wish(List<Wish> to, String kind, String value, String label, int atLeast) {
        int percent = Config.ContractOptions.bonuses.getOrDefault(kind, 0);
        if (percent > 0) to.add(new Wish(kind, value, label, atLeast, percent));
    }

    // ---- Judging a Pokemon ----
    public static boolean fits(Contract contract, Pokemon pokemon) {
        return id(pokemon.getSpecies()).equals(contract.species());
    }

    public static boolean meets(Wish wish, Pokemon pokemon) {
        return switch (wish.kind()) {
            case "level" -> pokemon.getLevel() >= wish.atLeast();
            case "gender" -> pokemon.getGender().name().equals(wish.value());
            case "ability" -> pokemon.getAbility().getName().equals(wish.value());
            // A mint counts.
            case "nature" -> pokemon.getEffectiveNature().getName().toString().equals(wish.value());
            case "iv" -> pokemon.getIvs().getOrDefault(Stats.valueOf(wish.value())) >= wish.atLeast();
            case "ev" -> pokemon.getEvs().getOrDefault(Stats.valueOf(wish.value())) >= wish.atLeast();
            case "form" ->
                pokemon.getAspects()
                        .containsAll(PokemonProperties.Companion.parse(wish.value()).create().getAspects().stream()
                                .filter(a -> !a.equals("male") && !a.equals("female") && !a.equals("shiny"))
                                .toList());
            default -> false;
        };
    }

    /** What this Pokemon earns, in spurs. */
    public static int pay(Contract contract, Pokemon pokemon) {
        int percent = 100, met = 0;
        for (Wish wish : contract.wishes())
            if (meets(wish, pokemon)) {
                percent += wish.percent();
                met++;
            }
        if (met > 0 && met == contract.wishes().size()) percent += Config.ContractOptions.allWishesBonus;
        if (pokemon.getShiny()) percent += Config.ContractOptions.shinyBonus;
        return (int) Math.max(1, (long) contract.base() * percent / 100);
    }

    // ---- The board ----
    /** Shows the board, with what each party Pokemon would earn. Everything is worked out here, so the screen only draws. */
    public static void open(ServerPlayer player, BlockPos board) {
        if (player.connection.hasChannel(ConfigSync.OpenContracts.TYPE))
            PacketDistributor.sendToPlayer(player, new ConfigSync.OpenContracts(board, GSON.toJson(view(player))));
    }

    public static JsonObject view(ServerPlayer player) {
        Round round = of(player);
        JsonObject view = new JsonObject();
        view.addProperty("round", round.round());
        view.addProperty("all", Config.ContractOptions.allWishesBonus);
        view.addProperty("shiny", Config.ContractOptions.shinyBonus);
        view.add("contracts", GSON.toJsonTree(round.contracts()));
        JsonArray party = new JsonArray();
        for (Pokemon pokemon : Cobblemon.INSTANCE.getStorage().getParty(player)) {
            JsonObject one = new JsonObject();
            one.addProperty("id", pokemon.getUuid().toString());
            one.addProperty("name", pokemon.getDisplayName(false).getString());
            one.addProperty("level", pokemon.getLevel());
            one.addProperty("species", id(pokemon.getSpecies()));
            one.add("aspects", GSON.toJsonTree(pokemon.getAspects()));
            JsonArray pays = new JsonArray(), met = new JsonArray();
            for (Contract contract : round.contracts()) {
                boolean fits = fits(contract, pokemon);
                pays.add(fits ? pay(contract, pokemon) : 0);
                met.add(GSON.toJsonTree(contract.wishes().stream()
                        .map(w -> fits && meets(w, pokemon))
                        .toList()));
            }
            one.add("pays", pays);
            one.add("met", met);
            party.add(one);
        }
        view.add("party", party);
        return view;
    }

    /** Hands over the Pokemon and pays. Returns why not, or null when it worked. */
    public static String deliver(ServerPlayer player, BlockPos board, long round, int index, UUID id) {
        if (!(player.level().getBlockState(board).getBlock() instanceof ContractBoardBlock)
                || !player.canInteractWithBlock(board, 4)) return "You are too far from the board.";
        Round now = of(player);
        if (now.round() != round) return "Those contracts have run out. Here are the new ones.";
        if (index < 0
                || index >= now.contracts().size()
                || now.contracts().get(index).done()) return "That contract is already done.";
        Contract contract = now.contracts().get(index);
        if (BattleRegistry.getBattleByParticipatingPlayer(player) != null) return "You cannot do that during a battle.";
        var party = Cobblemon.INSTANCE.getStorage().getParty(player);
        Pokemon pokemon = null;
        for (Pokemon one : party) if (one.getUuid().equals(id)) pokemon = one;
        if (pokemon == null || !fits(contract, pokemon)) return "That Pokémon is not the one asked for.";
        if (!pokemon.getTradeable()) return "That Pokémon cannot be given away.";
        if (party.occupied() <= 1) return "You cannot give away your only Pokémon.";
        int pay = pay(contract, pokemon);
        List<ItemStack> coins = Economy.coins(pay);
        if (coins.isEmpty()) return "The board has no coins to pay with.";
        pokemon.recall();
        if (!party.remove(pokemon)) return "That Pokémon could not be handed over.";
        for (ItemStack kept : List.of(pokemon.removeHeldItem(), pokemon.removeCosmeticItem()))
            if (!kept.isEmpty()) ItemHandlerHelper.giveItemToPlayer(player, kept);
        coins.forEach(stack -> ItemHandlerHelper.giveItemToPlayer(player, stack));
        List<Contract> contracts = new ArrayList<>(now.contracts());
        contracts.set(
                index, new Contract(contract.species(), contract.group(), contract.base(), contract.wishes(), true));
        FarmData data = FarmData.get(player.server);
        data.contracts.put(player.getUUID(), new Round(now.round(), contracts));
        data.setDirty();
        player.level().playSound(null, board, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.6F, 1.4F);
        return null;
    }

    public static void request(ServerPlayer player, ConfigSync.Deliver request) {
        String problem = deliver(player, request.board(), request.round(), request.index(), request.pokemon());
        if (problem != null) player.displayClientMessage(Component.literal("§c" + problem), true);
        open(player, request.board());
    }
}
