package cobblecrown.dungeon;

import cobblecrown.CobbleCrown;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.gitlab.srcmc.rctapi.api.RCTApi;
import com.gitlab.srcmc.rctapi.api.ai.RCTBattleAI;
import com.gitlab.srcmc.rctapi.api.battle.BattleFormat;
import com.gitlab.srcmc.rctapi.api.battle.BattleFormatProvider;
import com.gitlab.srcmc.rctapi.api.battle.BattleRules;
import com.gitlab.srcmc.rctapi.api.battle.BattleState;
import com.gitlab.srcmc.rctapi.api.events.Events;
import com.gitlab.srcmc.rctapi.api.trainer.TrainerBag;
import com.gitlab.srcmc.rctapi.api.trainer.TrainerNPC;
import com.gitlab.srcmc.rctapi.api.trainer.TrainerPlayer;
import com.gitlab.srcmc.rctapi.api.util.Text;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** Battles against keepers, with the library of Radical Cobblemon Trainers. Only load this class if that is installed. */
final class Battles {
    private record Fight(UUID player, UUID keeper, String trainer) {}

    private static final RCTApi API = RCTApi.initInstance(CobbleCrown.ID);
    private static final Map<UUID, Fight> FIGHTS = new HashMap<>();

    static {
        API.getEventContext().register(Events.BATTLE_ENDED, event -> ended(event.getValue()));
    }

    private Battles() {}

    static boolean start(ServerPlayer player, Keeper keeper, String name, List<Pokemon> team, int potions) {
        String id = "keeper_" + keeper.getUUID();
        API.getTrainerRegistry().unregisterById(id);
        TrainerBag bag = new TrainerBag();
        if (potions > 0) bag.add("cobblemon:hyper_potion", potions);
        TrainerNPC trainer = API.getTrainerRegistry()
                .registerNPC(
                        id,
                        new TrainerNPC(
                                Text.literal(name), team.toArray(Pokemon[]::new), bag, new RCTBattleAI(), keeper));
        BattleRules rules = new BattleRules.Builder()
                .withMaxItemUses(potions)
                .withHealPlayers(false)
                .withAdjustPlayerLevels(false)
                .withAdjustNPCLevels(false)
                .build();
        UUID battle = API.getBattleManager()
                .startBattle(
                        List.of(new TrainerPlayer(player)),
                        List.of(trainer),
                        (BattleFormatProvider) BattleFormat.GEN_9_SINGLES,
                        rules);
        if (battle == null) {
            API.getTrainerRegistry().unregisterById(id);
            return false;
        }
        FIGHTS.put(battle, new Fight(player.getUUID(), keeper.getUUID(), id));
        return true;
    }

    private static void ended(BattleState state) {
        Fight fight = FIGHTS.remove(state.getBattle().getBattleId());
        if (fight == null) return;
        API.getTrainerRegistry().unregisterById(fight.trainer);
        boolean won = false;
        for (BattleActor actor : state.getBattle().getWinners())
            won |= actor.getUuid().equals(fight.player);
        Trials.decided(fight.player, fight.keeper, won);
    }

    /** Ends this player's battle without a winner. */
    static void cancel(UUID player) {
        for (var entry : List.copyOf(FIGHTS.entrySet())) {
            if (!entry.getValue().player.equals(player)) continue;
            FIGHTS.remove(entry.getKey());
            API.getBattleManager().end(entry.getKey(), true);
            API.getTrainerRegistry().unregisterById(entry.getValue().trainer);
        }
    }
}
