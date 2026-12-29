package cobblecrown.dungeon;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.FarmData;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.pokemon.ExperienceGainedEvent;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.pokemon.Pokemon;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** The badge dungeons: keepers to battle instead of monsters, badges at the end, and the level cap they raise. */
public final class Trials {
    private Trials() {}

    public static void register() {
        // Radical Cobblemon Trainers also stops at the cap, see LevelCapMixin. This is for when it is missing.
        CobblemonEvents.EXPERIENCE_GAINED_EVENT_PRE.subscribe(Priority.LOW, (Consumer<ExperienceGainedEvent.Pre>)
                event -> {
                    ServerPlayer player = event.getPokemon().getOwnerPlayer();
                    if (player == null || !Config.badgeRules.levelCap()) return;
                    event.setExperience(Math.min(
                            event.getExperience(),
                            Math.max(0, event.getPokemon().getExperienceToLevel(Badges.cap(player)))));
                });
    }

    /** Whether battles against keepers are possible. */
    public static boolean ready() {
        return ModList.get().isLoaded("rctapi");
    }

    static Random random(Run run, int more) {
        return new Random(run.seed * 31 + run.stage * 1009L + more);
    }

    // ---- In a room ----
    /** Every player has to beat a keeper of their own here. */
    static void tick(ServerLevel level, Run run, Room room, List<ServerPlayer> players, List<ServerPlayer> here) {
        if (here.isEmpty() || level.getGameTime() % 10 != 0) return;
        if (!players.isEmpty() && players.stream().allMatch(p -> run.beaten.contains(p.getUUID()))) {
            run.beaten.clear();
            Progress.finish(level, run, players);
            return;
        }
        List<Keeper> keepers =
                level.getEntitiesOfClass(Keeper.class, AABB.of(room.box()).inflate(4));
        boolean warden = room.kind == Room.Kind.ARENA;
        for (int i = 0; i < players.size(); i++) {
            UUID id = players.get(i).getUUID();
            List<Keeper> own = keepers.stream().filter(k -> id.equals(k.owner)).toList();
            for (int j = run.beaten.contains(id) ? 0 : 1; j < own.size(); j++)
                own.get(j).discard();
            if (run.beaten.contains(id) || !own.isEmpty()) continue;
            // Wardens are large, so they get the free middle of their hall.
            if (!(Progress.spawn(
                            level,
                            room,
                            CobbleCrown.ID + ":keeper",
                            "{}",
                            warden ? room.pos((i + 1) / 2 * (i % 2 == 0 ? 5 : -5), 1, room.length * 3 / 5) : null)
                    instanceof Keeper keeper)) continue;
            Config.Trial trial = room.dungeon.trial();
            int before = (int) run.layout().stages.subList(0, run.stage).stream()
                    .filter(r -> r.kind == Room.Kind.FIGHT)
                    .count();
            int index = Math.floorMod(
                    new Random(run.seed).nextInt(100) + before + i,
                    trial.keepers().size());
            keeper.become(trial.type(), warden, index, id);
            keeper.setCustomName(Component.literal(person(room.dungeon, keeper).name()));
            level.sendParticles(
                    ParticleTypes.END_ROD, keeper.getX(), keeper.getY() + 1, keeper.getZ(), 30, 0.4, 0.9, 0.4, 0.03);
            level.playSound(
                    null, keeper.blockPosition(), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.NEUTRAL, 1, 0.8F);
        }
        // Those of players who have left.
        keepers.stream()
                .filter(k -> players.stream().noneMatch(p -> p.getUUID().equals(k.owner)))
                .forEach(Keeper::discard);
    }

    private static Config.Person person(Config.Dungeon dungeon, Keeper keeper) {
        return keeper.warden()
                ? dungeon.trial().warden()
                : dungeon.trial()
                        .keepers()
                        .get(Math.floorMod(
                                keeper.index(), dungeon.trial().keepers().size()));
    }

    private static void speak(ServerPlayer player, Config.Person person, String text) {
        if (!text.isEmpty())
            player.displayClientMessage(Component.literal("§6" + person.name() + ":§r " + text), false);
    }

    static void greet(ServerPlayer player, Keeper keeper) {
        Run run = Dungeons.of(player);
        Config.Dungeon dungeon = run == null ? null : Config.dungeon(run.dungeon);
        if (dungeon == null || dungeon.trial() == null) return;
        Config.Person person = person(dungeon, keeper);
        speak(player, person, person.greeting());
        player.displayClientMessage(Component.literal("§7Right-click " + person.name() + " to battle."), true);
    }

    /** The team this keeper has against its player. Always the same in one run. */
    public static List<Pokemon> team(Run run, Keeper keeper) {
        Config.BadgeRules rules = Config.badgeRules;
        Config.Stage stage = rules.stage(run.level);
        return Teams.build(
                rules,
                keeper.look(),
                keeper.warden() ? run.level : Math.max(1, run.level - rules.keeperLevelsBelow()),
                keeper.warden() ? stage.wardenTeam() : stage.keeperTeam(),
                keeper.warden(),
                random(run, keeper.owner == null ? 0 : keeper.owner.hashCode()));
    }

    static void challenge(ServerPlayer player, Keeper keeper) {
        Run run = Dungeons.of(player);
        Config.Dungeon dungeon = run == null ? null : Config.dungeon(run.dungeon);
        if (dungeon == null || dungeon.trial() == null || BattleRegistry.getBattleByParticipatingPlayer(player) != null)
            return;
        if (!player.getUUID().equals(keeper.owner)) {
            Dungeons.say(player, "This one waits for somebody else.");
            return;
        }
        List<String> high = new ArrayList<>();
        boolean able = false;
        for (Pokemon pokemon : Cobblemon.INSTANCE.getStorage().getParty(player)) {
            if (pokemon.getLevel() > run.level)
                high.add(pokemon.getDisplayName(false).getString());
            able |= !pokemon.isFainted();
        }
        if (!high.isEmpty()) {
            Dungeons.say(
                    player,
                    "This trial is for Pokémon up to level " + run.level + ". Leave these at the PC by the entrance: "
                            + String.join(", ", high) + ".");
            return;
        }
        if (!able) {
            Dungeons.say(player, "None of your Pokémon can battle. There is a healer by the entrance.");
            return;
        }
        if (!Battles.start(
                player,
                keeper,
                person(dungeon, keeper).name(),
                team(run, keeper),
                keeper.warden() && run.level >= 36 ? run.level >= 64 ? 2 : 1 : 0))
            Dungeons.say(player, "The battle could not start. Try again.");
    }

    /** A battle is over. The player may have gone offline. */
    static void decided(UUID id, UUID keeperId, boolean won) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerLevel level = server == null ? null : server.getLevel(Dungeons.DIMENSION);
        Run run = server == null
                ? null
                : FarmData.get(server).runs.stream()
                        .filter(r -> r.phase == Run.Phase.OPEN && r.isInside(id))
                        .findFirst()
                        .orElse(null);
        Config.Dungeon dungeon = run == null ? null : Config.dungeon(run.dungeon);
        if (level == null || dungeon == null || dungeon.trial() == null) return;
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        Config.Person person = level.getEntity(keeperId) instanceof Keeper keeper ? person(dungeon, keeper) : null;
        if (won) {
            run.beaten.add(id);
            if (level.getEntity(keeperId) instanceof Keeper keeper) {
                if (player != null) speak(player, person, person.beaten());
                level.sendParticles(
                        ParticleTypes.END_ROD,
                        keeper.getX(),
                        keeper.getY() + 1,
                        keeper.getZ(),
                        50,
                        0.4,
                        0.9,
                        0.4,
                        0.08);
                level.playSound(
                        null,
                        keeper.blockPosition(),
                        SoundEvents.AMETHYST_BLOCK_RESONATE,
                        SoundSource.NEUTRAL,
                        2,
                        0.8F);
                keeper.discard();
            }
        } else {
            if (player != null && person != null) speak(player, person, person.wins());
            lost(server, level, run, id, player);
        }
        FarmData.get(server).setDirty();
    }

    /** A lost battle takes an attempt, and everyone starts over from the entrance. The clock keeps running. */
    static void lost(MinecraftServer server, ServerLevel level, Run run, UUID id, ServerPlayer player) {
        int left = run.attempts() - run.deaths.merge(id, 1, Integer::sum);
        if (left <= 0) {
            if (player == null) run.inside.remove(id);
            else Dungeons.expel(player, run);
        } else if (player != null)
            Dungeons.say(
                    player,
                    "The book writes you back at the entrance, and the trial begins again. " + left
                            + (left == 1 ? " attempt" : " attempts") + " left. Heal here first.");
        restart(server, level, run);
    }

    private static void restart(MinecraftServer server, ServerLevel level, Run run) {
        Layout rooms = run.layout();
        if (rooms == null) return;
        for (int i = 0; i < Math.min(run.stage, rooms.stages.size()); i++)
            rooms.stages.get(i).shut(level);
        for (Room room : rooms.stages)
            level.getEntitiesOfClass(Keeper.class, AABB.of(room.box()).inflate(4))
                    .forEach(Keeper::discard);
        run.stage = 0;
        run.mobs.clear();
        run.beaten.clear();
        run.fighting = run.ready = run.fallen = false;
        run.wave = run.time = run.pause = run.missing = run.alone = 0;
        for (UUID id : List.copyOf(run.inside)) {
            if (ready()) Battles.cancel(id);
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null && player.level() == level) Dungeons.toStart(player, level, run);
        }
    }

    // ---- At the end ----
    static void finished(ServerLevel level, Run run, List<ServerPlayer> players) {
        Config.BadgeRules rules = Config.badgeRules;
        long today = Badges.today();
        for (ServerPlayer player : players) {
            Badges badges = Badges.of(player.server, player.getUUID());
            int before = badges.cap(rules);
            boolean first = badges.earned.add(run.dungeon);
            badges.runs.put(run.dungeon, today);
            long wait = Badges.wait(badges.chests, run.dungeon, rules.daysBetweenChests(), today);
            if (wait <= 0) {
                run.looters.add(player.getUUID());
                badges.chests.put(run.dungeon, today);
            } else
                Dungeons.say(
                        player,
                        "You emptied these chests not long ago. They open for you again in " + wait
                                + (wait == 1 ? " day." : " days."));
            if (first) {
                ItemHandlerHelper.giveItemToPlayer(
                        player, Config.stack(CobbleCrown.ID + ":" + run.dungeon + "_badge", 1));
                String name = Config.stack(CobbleCrown.ID + ":" + run.dungeon + "_badge", 1)
                        .getHoverName()
                        .getString();
                Dungeons.say(
                        player,
                        "§6You earned the " + name + "!§r"
                                + (rules.levelCap() && badges.cap(rules) > before
                                        ? " Your Pokémon can now reach level " + badges.cap(rules) + "."
                                        : ""));
                if (run.dungeon.equals(Badges.MASTERS))
                    Dungeons.say(
                            player,
                            "The tome falls open. All nineteen of its pages can be read now, and the trials can be"
                                    + " taken again at level "
                                    + rules.rematchLevel() + ", alone or together.");
                else if (badges.missing(rules) == 0)
                    Dungeons.say(
                            player, "That was the last of them. The Trial of the Untouched Heart is waiting for you.");
            }
            sync(player);
        }
        FarmData.get(level.getServer()).setDirty();
    }

    /** The chests at the end open once a week for each player. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onChest(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || player.isCreative()
                || !player.level().dimension().equals(Dungeons.DIMENSION)) return;
        Run run = Dungeons.of(player);
        Config.Dungeon dungeon = run == null ? null : Config.dungeon(run.dungeon);
        if (dungeon == null || dungeon.trial() == null || run.looters.contains(player.getUUID())) return;
        Layout rooms = run.layout();
        if (rooms == null
                || !rooms.vault.box().isInside(event.getPos())
                || player.level().getBlockEntity(event.getPos()) == null) return;
        event.setCanceled(true);
        Dungeons.say(player, "This chest does not open for you yet.");
    }

    // ---- For the client ----
    public static void sync(ServerPlayer player) {
        if (player.connection.hasChannel(ConfigSync.BadgeNews.TYPE))
            PacketDistributor.sendToPlayer(player, ConfigSync.news(Badges.of(player.server, player.getUUID())));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }
}
