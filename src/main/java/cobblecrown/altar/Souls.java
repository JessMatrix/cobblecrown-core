package cobblecrown.altar;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.battles.model.actor.ActorType;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.battles.BattleFaintedEvent;
import com.cobblemon.mod.common.api.types.ElementalType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Defeating a wild Pokemon in a battle leaves a soul of each of its types. Catching it does not. */
public final class Souls {
    private Souls() {}

    public static void register() {
        CobblemonEvents.BATTLE_FAINTED.subscribe(Priority.NORMAL, (Consumer<BattleFaintedEvent>) event -> {
            if (event.getKilled().getActor().getType() != ActorType.WILD) return;
            List<String> types = new ArrayList<>();
            for (ElementalType type : event.getKilled().getEffectedPokemon().getTypes())
                types.add(type.getName().toLowerCase(Locale.ROOT));
            event.getBattle().getPlayers().forEach(player -> give(player, types));
        });
    }

    /** Gives this player the souls for defeating a Pokemon of these types. */
    public static void give(ServerPlayer player, List<String> types) {
        if (Config.PityOptions.soulsPerType <= 0) return;
        List<String> got = new ArrayList<>();
        for (String type : types) {
            ItemStack soul = Config.stack(CobbleCrown.ID + ":" + type + "_soul", Config.PityOptions.soulsPerType);
            if (soul.isEmpty()) continue;
            got.add("+" + soul.getCount() + " " + soul.getHoverName().getString());
            ItemHandlerHelper.giveItemToPlayer(player, soul);
        }
        if (!got.isEmpty()) player.displayClientMessage(Component.literal("§d" + String.join("  ", got)), true);
    }
}
