package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.altar.Altar;
import cobblecrown.economy.Economy;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Item tooltips: this mod's descriptions, the altar's offerings and selling prices. */
@EventBusSubscriber(modid = CobbleCrown.ID, value = Dist.CLIENT)
public final class ClientEvents {
    // Numismatics adds its coin icons to the font.
    private static final Map<String, String> ICONS = Map.of(
            "numismatics:sun",
            "\uf016",
            "numismatics:crown",
            "\uf015",
            "numismatics:cog",
            "\uf014",
            "numismatics:sprocket",
            "\uf013",
            "numismatics:bevel",
            "\uf012",
            "numismatics:spur",
            "\uf011");

    private ClientEvents() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        List<Component> lines = event.getToolTip();
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (id.startsWith(CobbleCrown.ID + ":")) {
            // Lines from the language file: <item>.tooltip.0, .1, .2...
            for (int i = 0; I18n.exists(stack.getDescriptionId() + ".tooltip." + i); i++)
                lines.add(Component.translatable(stack.getDescriptionId() + ".tooltip." + i, numbers(id, stack)));
        }
        Config.Legend legend = ConfigSync.byItem.get(id);
        if (legend != null) {
            boolean effigy = legend == ConfigSync.pity.legends().get(legend.key());
            if (effigy)
                lines.add(Component.literal(
                        "§7Summons " + legend.name() + " at level " + legend.level() + " on the Pity Altar."));
            lines.add(Component.literal(
                    (effigy ? ConfigSync.consumeEffigy : ConfigSync.consumeSummonItem)
                            ? "§8Used up when the Pokémon appears."
                            : "§8Reusable: the ritual only uses up the offerings."));
            offerings(lines, legend);
        }
        double value = Economy.value(stack, ConfigSync.sellValues);
        if (value <= 0) return;
        lines.add(Component.literal("§6Sells for " + price(value) + " §8per 64"));
        if (Screen.hasShiftDown())
            lines.add(Component.literal("§7This stack: " + price(value * stack.getCount() / 64)));
        else lines.add(Component.literal("§8Hold Shift for this stack"));
    }

    /** Settings that a description mentions. */
    private static Object[] numbers(String id, ItemStack stack) {
        if (id.endsWith("_watering_can")) {
            int radius = Config.CropOptions.canRadius.getOrDefault(
                    id.substring(id.indexOf(':') + 1).replace("_watering_can", ""), 0);
            return new Object[] {
                radius == 0 ? "one block" : "a " + (radius * 2 + 1) + "x" + (radius * 2 + 1) + " area",
                stack.getMaxDamage()
            };
        }
        if (id.endsWith(":poke_chest"))
            return new Object[] {
                Config.JobOptions.range, Config.stack(Config.JobOptions.food, 1).getHoverName()
            };
        return new Object[0];
    }

    private static void offerings(List<Component> lines, Config.Legend legend) {
        if (!Screen.hasShiftDown()) {
            lines.add(Component.literal("§8Hold Shift for its offerings"));
            return;
        }
        lines.add(Component.literal("§6Pedestal offerings:"));
        Altar.count(legend.offerings())
                .forEach((item, n) -> lines.add(Component.literal("§7 " + n + "x §f")
                        .append(Config.stack(item, 1).getHoverName())));
        if (!legend.caught().isEmpty())
            lines.add(Component.literal("§7Must have caught: §f"
                    + legend.caught().stream()
                            .map(s -> Config.speciesName(ConfigSync.legends, s))
                            .collect(Collectors.joining(", "))));
        if (!legend.when().isEmpty()) lines.add(Component.literal("§7Only §f" + Config.WHEN.get(legend.when())));
    }

    static String price(double value) {
        return price(value, "§e");
    }

    /** The two largest coins only, for places with little room. */
    static String about(double value) {
        long spurs = (long) Math.floor(value), left = spurs;
        int kinds = 0;
        for (int coin : ConfigSync.coins.values()) {
            if (left < coin) continue;
            left %= coin;
            if (++kinds == 2) break;
        }
        return price(spurs - (kinds == 2 ? left : 0));
    }

    /** @param number the color code of the amounts */
    static String price(double value, String number) {
        long spurs = (long) Math.floor(value);
        StringBuilder text = new StringBuilder();
        for (var coin : ConfigSync.coins.entrySet()) {
            long n = spurs / coin.getValue();
            spurs -= n * coin.getValue();
            if (n > 0)
                text.append("§f")
                        .append(ICONS.getOrDefault(coin.getKey(), coin.getKey()))
                        .append(" ")
                        .append(number)
                        .append(n)
                        .append(' ');
        }
        return text.isEmpty() ? "§8less than 1 spur" : text.toString().trim();
    }
}
