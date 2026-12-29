package cobblecrown.client;

import cobblecrown.ConfigSync;
import cobblecrown.economy.Contracts;
import cobblecrown.economy.Contracts.Contract;
import cobblecrown.economy.Contracts.Wish;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.item.PokemonItem;
import com.cobblemon.mod.common.pokemon.Species;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** The Contract Board: a scroll pinned up for each contract, and the player's party below. */
public final class ContractScreen extends Screen {
    private static final int WIDTH = 318, HEIGHT = 212, CARD = 98, CARD_HEIGHT = 138, SLOT = 48;
    private static final int TEXT = Rustic.INK, DIM = Rustic.DIM, GREEN = Rustic.GREEN;

    private record Member(UUID id, String name, int level, ItemStack icon, List<Integer> pays, JsonArray met) {}

    private final BlockPos board;
    private final long round;
    private final int all, shiny;
    private final List<Contract> contracts = new ArrayList<>();
    private final List<ItemStack> icons = new ArrayList<>();
    private final List<Member> party = new ArrayList<>();
    private final List<Button> buttons = new ArrayList<>();
    private int left, top, selected = -1, sure = -1;

    public ContractScreen(BlockPos board, JsonObject view) {
        super(Component.literal("Contract Board"));
        this.board = board;
        round = view.get("round").getAsLong();
        all = view.get("all").getAsInt();
        shiny = view.get("shiny").getAsInt();
        view.getAsJsonArray("contracts").forEach(e -> contracts.add(Contracts.GSON.fromJson(e, Contract.class)));
        contracts.forEach(c -> icons.add(icon(c.species(), List.of())));
        view.getAsJsonArray("party").forEach(e -> {
            JsonObject o = e.getAsJsonObject();
            List<String> aspects = new ArrayList<>();
            o.getAsJsonArray("aspects").forEach(a -> aspects.add(a.getAsString()));
            List<Integer> pays = new ArrayList<>();
            o.getAsJsonArray("pays").forEach(p -> pays.add(p.getAsInt()));
            party.add(new Member(
                    UUID.fromString(o.get("id").getAsString()),
                    o.get("name").getAsString(),
                    o.get("level").getAsInt(),
                    icon(o.get("species").getAsString(), aspects),
                    pays,
                    o.getAsJsonArray("met")));
        });
        // Start on a Pokemon that somebody asked for.
        for (int i = party.size() - 1; i >= 0; i--) if (wanted(party.get(i))) selected = i;
    }

    public static void open(BlockPos board, String view) {
        Minecraft.getInstance().setScreen(new ContractScreen(board, Contracts.GSON.fromJson(view, JsonObject.class)));
    }

    private static ItemStack icon(String species, List<String> aspects) {
        Species found = PokemonSpecies.getByName(species);
        return found == null ? ItemStack.EMPTY : PokemonItem.from(found, new HashSet<>(aspects), 1, null);
    }

    private boolean wanted(Member member) {
        for (int i = 0; i < contracts.size(); i++)
            if (!contracts.get(i).done() && member.pays().get(i) > 0) return true;
        return false;
    }

    private int pay(int contract) {
        return selected < 0 || contracts.get(contract).done()
                ? 0
                : party.get(selected).pays().get(contract);
    }

    private int cardX(int i) {
        return left + 8 + i % 3 * (CARD + 4);
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        buttons.clear();
        for (int i = 0; i < Math.min(3, contracts.size()); i++) {
            int index = i;
            buttons.add(addRenderableWidget(new Rustic.Plank(
                    cardX(i) + 9,
                    top + 20 + CARD_HEIGHT - 27,
                    CARD - 20,
                    16,
                    false,
                    Component.empty(),
                    b -> press(index))));
        }
        refresh();
    }

    private void press(int contract) {
        // A Pokemon is gone for good, so the first press only asks.
        if (sure == contract)
            PacketDistributor.sendToServer(new ConfigSync.Deliver(
                    board, round, contract, party.get(selected).id()));
        else sure = contract;
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < buttons.size(); i++) {
            buttons.get(i).active = pay(i) > 0;
            buttons.get(i).visible = !contracts.get(i).done();
            buttons.get(i).setMessage(Component.literal(sure == i ? "Give it away?" : "Deliver"));
        }
    }

    // ---- Drawing ----
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        Rustic.draw(g, Rustic.BOARD, left, top, 0, 0, WIDTH, HEIGHT);
        for (int i = 0; i < Math.min(3, contracts.size()); i++)
            Rustic.draw(g, Rustic.BOARD, cardX(i), top + 20, i * CARD, 212, CARD, CARD_HEIGHT);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawString(font, title, left + 8, top + 5, 0xFFF2C75C);
        String extra = "All wishes +" + all + "%  Shiny +" + shiny + "%";
        g.drawString(font, extra, left + WIDTH - 8 - font.width(extra), top + 5, 0xFFD2B47E);
        for (int i = 0; i < Math.min(3, contracts.size()); i++) card(g, i);
        for (int i = 0; i < party.size(); i++) {
            Member member = party.get(i);
            int x = left + 9 + i * (SLOT + 2), y = top + HEIGHT - 46;
            boolean over = over(mouseX, mouseY, i);
            Rustic.draw(g, Rustic.BOARD, x, y, i == selected || over ? 370 : 320, 0, SLOT, 38);
            if (i == selected) g.renderOutline(x, y + 1, SLOT - 2, 35, 0xFFB02A1E);
            big(g, member.icon(), x + 11, y + 1, 1.5F);
            Rustic.centered(g, "Lv. " + member.level(), x + SLOT / 2 - 1, y + 26, wanted(member) ? GREEN : DIM);
            if (over) g.renderTooltip(font, Component.literal(member.name()), mouseX, mouseY);
        }
    }

    private void card(GuiGraphics g, int i) {
        Contract contract = contracts.get(i);
        int x = cardX(i), y = top + 20, pay = pay(i);
        big(g, icons.get(i), x + 6, y + 8, 1.6F);
        Species species = PokemonSpecies.getByName(contract.species());
        Component name = species == null ? Component.literal(contract.species()) : species.getTranslatedName();
        Rustic.fitted(g, name.getString(), x + 35, y + 12, CARD - 44, Rustic.HEAD);
        String group = AltarScreen.capital(contract.group().replace('-', ' '));
        Rustic.fitted(g, group, x + 35, y + 23, CARD - 44, DIM);
        Rustic.fitted(
                g,
                ClientEvents.price(pay > 0 ? pay : contract.base(), pay > 0 ? "§2" : "§0"),
                x + 8,
                y + 39,
                CARD - 17,
                TEXT);
        int line = y + 53;
        for (int w = 0; w < contract.wishes().size() && line < y + CARD_HEIGHT - 30; w++, line += 11) {
            Wish wish = contract.wishes().get(w);
            boolean met = pay > 0
                    && party.get(selected).met().get(i).getAsJsonArray().get(w).getAsBoolean();
            String percent = "+" + wish.percent() + "%";
            Rustic.text(g, percent, x + CARD - 9 - font.width(percent), line, met ? GREEN : DIM);
            Rustic.fitted(g, text(wish), x + 8, line, CARD - 21 - font.width(percent), met ? GREEN : TEXT);
        }
        if (contract.done()) stamp(g, x + CARD / 2 - 1, y + 74);
    }

    /** A red stamp across a finished contract. */
    private static void stamp(GuiGraphics g, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 200);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-16));
        g.pose().scale(2, 2, 1);
        g.fill(-19, -7, 19, 7, 0xC0E2C896);
        g.renderOutline(-19, -7, 38, 14, 0xFFB02A1E);
        Rustic.centered(g, "PAID", 0, -4, 0xFFB02A1E);
        g.pose().popPose();
    }

    static String text(Wish wish) {
        String label = Component.translatable(wish.label()).getString();
        return switch (wish.kind()) {
            case "level" -> "Level " + wish.atLeast() + "+";
            case "iv" -> label + " IV " + wish.atLeast() + "+";
            case "ev" -> label + " EV " + wish.atLeast() + "+";
            default -> label;
        };
    }

    private static void big(GuiGraphics g, ItemStack stack, int x, int y, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    // ---- Input ----
    private boolean over(double mouseX, double mouseY, int i) {
        int x = left + 9 + i * (SLOT + 2), y = top + HEIGHT - 46;
        return mouseX >= x && mouseX < x + SLOT && mouseY >= y && mouseY < y + 38;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (int i = 0; i < party.size(); i++)
            if (button == 0 && over(mouseX, mouseY, i)) {
                selected = i;
                sure = -1;
                refresh();
                return true;
            }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
