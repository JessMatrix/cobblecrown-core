package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.economy.Economy;
import cobblecrown.economy.Shop;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** The Smith's stall: tabs on the left, goods in the middle, the chosen one on the right, and what he says below. */
public final class ShopScreen extends Screen {
    private static final ResourceLocation TEXTURE = CobbleCrown.id("textures/gui/stall.png");
    private static final int WIDTH = 316,
            HEIGHT = 222,
            COLUMNS = 4,
            ROWS = 4,
            CELL = 31,
            GRID_X = 82,
            GRID_Y = 33,
            PAGE_X = 223,
            PAGE_WIDTH = 80;
    /** Kept, so that the screen reopens where it was. */
    private static String tab = "";

    /** One of the goods, as the server sent it. The last two are only for deals. */
    private record Offer(String item, int count, int price, String tab, int badges, int limit, int usual, int left) {
        boolean deal() {
            return usual > 0;
        }

        ItemStack stack() {
            return Config.stack(item, count);
        }
    }

    private final BlockPos core;
    private final Smith smith = new Smith();
    private final List<Offer> goods = new ArrayList<>();
    private final List<String> tabs = new ArrayList<>();
    private int earned;
    private String says = "", question = "";
    private long saidAt;

    private Offer chosen;
    private int times = 1, left, top, scroll;
    private boolean dragging;
    private Button buy, less, more;

    private ShopScreen(BlockPos core) {
        super(Component.literal("The Smith's Stall"));
        this.core = core;
    }

    /** Opens the shop, or refreshes it if it is already open. */
    public static void open(BlockPos core, String view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ShopScreen screen && screen.core.equals(core)) {
            screen.read(view);
            screen.rebuildWidgets();
            return;
        }
        ShopScreen screen = new ShopScreen(core);
        screen.read(view);
        mc.setScreen(screen);
    }

    private void read(String view) {
        JsonObject json = new Gson().fromJson(view, JsonObject.class);
        goods.clear();
        tabs.clear();
        for (JsonElement one : json.getAsJsonArray("goods")) goods.add(new Gson().fromJson(one, Offer.class));
        goods.stream().map(Offer::tab).distinct().forEach(tabs::add);
        if (!tabs.contains(tab)) tab = tabs.isEmpty() ? "" : tabs.getFirst();
        earned = json.get("badges").getAsInt();
        String text = json.get("says").getAsString();
        if (!text.isEmpty() && !text.equals(says)) {
            says = text;
            saidAt = Util.getMillis();
        }
        question = json.get("ask").getAsString();
        // The same one again, with its new numbers.
        Offer before = chosen;
        chosen = before == null
                ? null
                : goods.stream()
                        .filter(o -> o.item.equals(before.item) && o.tab.equals(before.tab))
                        .findFirst()
                        .orElse(null);
        choose(chosen, times);
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        for (int i = 0; i < tabs.size() && i < 6; i++) {
            String name = tabs.get(i);
            Button button = addRenderableWidget(
                    new Rustic.Plank(left + 8, top + 30 + i * 19, 66, 17, false, Component.literal(name), b -> {
                        tab = name;
                        scroll = 0;
                        choose(null, 1);
                        rebuildWidgets();
                    }));
            button.active = !name.equals(tab);
        }
        less = addRenderableWidget(new Rustic.Plank(
                left + PAGE_X, top + 119, 16, 16, false, Component.literal("-"), b -> choose(chosen, times - step())));
        more = addRenderableWidget(new Rustic.Plank(
                left + PAGE_X + PAGE_WIDTH - 16,
                top + 119,
                16,
                16,
                false,
                Component.literal("+"),
                b ->
                        // From 1 to 8, not to 9.
                        choose(chosen, times == 1 && step() > 1 ? step() : times + step())));
        buy = addRenderableWidget(new Rustic.Plank(
                left + PAGE_X, top + 138, PAGE_WIDTH, 18, false, Component.literal("Buy"), b -> {
                    if (chosen != null)
                        PacketDistributor.sendToServer(
                                new ConfigSync.Buy(core, chosen.item, chosen.deal(), chosen.price, times));
                }));
        if (!question.isEmpty())
            addRenderableWidget(
                    new Rustic.Plank(left + WIDTH - 90, top + 169, 78, 12, false, Component.literal(question), b -> {
                        PacketDistributor.sendToServer(new ConfigSync.AskSmith(core));
                        onClose();
                    }));
    }

    private static int step() {
        return hasShiftDown() ? 8 : 1;
    }

    private List<Offer> shown() {
        return goods.stream().filter(o -> o.tab.equals(tab)).toList();
    }

    private void choose(Offer offer, int number) {
        chosen = offer;
        times = offer == null ? 1 : Mth.clamp(number, 1, offer.deal() ? Math.max(1, offer.left) : 64);
    }

    private long purse() {
        return Economy.purse(minecraft.player, ConfigSync.coins);
    }

    /** Why this cannot be bought now, or "" if it can. */
    private String problem(Offer offer) {
        if (offer.badges > earned) return "Needs " + offer.badges + (offer.badges == 1 ? " badge" : " badges");
        if (offer.deal() && offer.left <= 0) return "Sold out for you today.";
        return (long) offer.price * times > purse() ? "Not enough coins." : "";
    }

    // ---- Drawing ----
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        Rustic.draw(g, TEXTURE, left, top, 0, 0, WIDTH, HEIGHT);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        buy.active = chosen != null && problem(chosen).isEmpty();
        less.visible = more.visible = buy.visible = chosen != null;
        less.active = times > 1;
        more.active = chosen != null && times < (chosen.deal() ? chosen.left : 64);
        super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, left + WIDTH / 2, top + 7, Rustic.CREAM);
        ItemStack hovered = grid(g, mouseX, mouseY);
        if (chosen == null) hint(g);
        else page(g);
        purse(g);
        smith.draw(g, left + 9, top + 168, 44, mouseX, mouseY, partial);
        speech(g);
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
    }

    /** The player's coins in two lines: the three most valuable kinds, and the others. */
    private void purse(GuiGraphics g) {
        long all = purse(), small = all;
        int kinds = 0;
        for (int coin : ConfigSync.coins.values()) if (kinds++ < 3) small %= coin;
        g.fill(left + 9, top + 145, left + 74, top + 165, 0x90201006);
        if (all == 0) Rustic.text(g, "§7No coins", left + 11, top + 151, Rustic.CREAM);
        if (all > small) Rustic.fitted(g, ClientEvents.price(all - small), left + 11, top + 146, 61, Rustic.CREAM);
        if (small > 0) Rustic.fitted(g, ClientEvents.price(small), left + 11, top + 156, 61, Rustic.CREAM);
    }

    /** Returns the item under the mouse. */
    private ItemStack grid(GuiGraphics g, int mouseX, int mouseY) {
        ItemStack hovered = ItemStack.EMPTY;
        List<Offer> shown = shown();
        for (int i = 0; i < COLUMNS * ROWS && scroll * COLUMNS + i < shown.size(); i++) {
            Offer offer = shown.get(scroll * COLUMNS + i);
            int x = left + GRID_X + i % COLUMNS * CELL, y = top + GRID_Y + i / COLUMNS * CELL;
            boolean over = at(mouseX, mouseY) == scroll * COLUMNS + i, locked = offer.badges > earned;
            if (offer == chosen) g.fill(x, y, x + CELL - 1, y + CELL - 1, 0x90452A10);
            else if (over) g.fill(x, y, x + CELL - 1, y + CELL - 1, 0x30553414);
            Rustic.slot(g, offer.stack(), x + 5, y + 1, offer == chosen ? Rustic.HEAD : Rustic.LINE);
            g.renderItemDecorations(font, offer.stack(), x + 7, y + 3);
            g.pose().pushPose();
            // Above the items.
            g.pose().translate(0, 0, 200);
            if (locked || offer.deal() && offer.left <= 0) g.fill(x + 6, y + 2, x + 24, y + 20, 0xA0D0B080);
            if (offer.deal()) {
                String off = "-" + Math.round(100 - 100F * offer.price / offer.usual) + "%";
                g.pose().scale(0.75F, 0.75F, 1);
                int tagX = Math.round((x + 13) / 0.75F), tagY = Math.round(y / 0.75F);
                g.fill(tagX, tagY, tagX + font.width(off) + 3, tagY + 10, 0xFF96100C);
                Rustic.text(g, off, tagX + 2, tagY + 1, Rustic.CREAM);
            }
            g.pose().popPose();
            // Icons of coins are white, so they get a dark strip.
            g.fill(x + 1, y + 21, x + CELL - 2, y + 30, 0xC0351E0C);
            String below = locked
                    ? "§c" + offer.badges + (offer.badges == 1 ? " badge" : " badges")
                    : ClientEvents.price(offer.price);
            int wide = Math.min(CELL - 5, font.width(below));
            Rustic.fitted(g, below, x + (CELL - 1 - wide) / 2, y + 22, CELL - 5, Rustic.CREAM);
            if (over) hovered = offer.stack();
        }
        int rows = rows();
        if (rows > ROWS) {
            int high = ROWS * CELL, bar = Math.max(10, high * ROWS / rows), y = (high - bar) * scroll / (rows - ROWS);
            g.fill(left + 207, top + GRID_Y, left + 210, top + GRID_Y + high, 0x30351E0C);
            g.fill(left + 207, top + GRID_Y + y, left + 210, top + GRID_Y + y + bar, Rustic.DIM);
        }
        return hovered;
    }

    private void hint(GuiGraphics g) {
        int y = top + 40;
        for (String line : new String[] {
            tab.equals(Shop.DEALS) ? "New deals arrive every morning." : "Choose something from the counter.",
            "Badges open more of his chests."
        }) y = wrapped(g, line, left + PAGE_X, y, PAGE_WIDTH, 5, Rustic.DIM) + 6;
    }

    private void page(GuiGraphics g) {
        int x = left + PAGE_X, y = top + 35;
        Rustic.slot(g, chosen.stack(), x, y, Rustic.HEAD);
        g.renderItemDecorations(font, chosen.stack(), x + 2, y + 2);
        wrapped(g, chosen.stack().getHoverName().getString(), x + 23, y, PAGE_WIDTH - 23, 3, Rustic.INK);
        y += 30;
        if (chosen.deal()) {
            Rustic.fitted(g, "Usually:", x, y, PAGE_WIDTH, Rustic.DIM);
            coins(g, chosen.usual, x, y + 9);
            Rustic.fitted(g, "Left for you: " + Math.max(0, chosen.left), x, y + 21, PAGE_WIDTH, Rustic.DIM);
        }
        String problem = problem(chosen);
        if (!problem.isEmpty())
            wrapped(g, problem, x, y + (chosen.deal() ? 30 : 4), PAGE_WIDTH, chosen.deal() ? 1 : 3, Rustic.RED);
        coins(g, (long) chosen.price * times, x, top + 107);
        Rustic.centered(g, "x " + times, x + PAGE_WIDTH / 2, top + 123, Rustic.INK);
    }

    private void coins(GuiGraphics g, long price, int x, int y) {
        g.fill(x, y, x + PAGE_WIDTH, y + 10, 0xC0351E0C);
        Rustic.fitted(g, ClientEvents.price(price), x + 2, y + 1, PAGE_WIDTH - 4, Rustic.CREAM);
    }

    /** He speaks letter by letter. */
    private void speech(GuiGraphics g) {
        int letters = (int) Math.min(says.length(), (Util.getMillis() - saidAt) / 18);
        Rustic.text(g, "The Smith", left + 66, top + 171, Rustic.HEAD);
        int y = top + 181;
        // Split as a whole, so that no word jumps to the next line while it is written.
        for (var line : font.getSplitter().splitLines(says, 236, net.minecraft.network.chat.Style.EMPTY)) {
            String text = line.getString();
            Rustic.text(g, text.substring(0, Mth.clamp(letters, 0, text.length())), left + 66, y, Rustic.INK);
            letters -= text.length() + 1;
            y += 9;
        }
        smith.talks = letters < 0;
    }

    private int wrapped(GuiGraphics g, String text, int x, int y, int width, int most, int color) {
        var lines = font.split(Component.literal(text), width);
        for (int i = 0; i < Math.min(most, lines.size()); i++, y += 9)
            g.drawString(font, lines.get(i), x, y, color, false);
        return y;
    }

    // ---- Input ----
    private int rows() {
        return (shown().size() + COLUMNS - 1) / COLUMNS;
    }

    private void scrollTo(int row) {
        scroll = Mth.clamp(row, 0, Math.max(0, rows() - ROWS));
    }

    private int at(double mouseX, double mouseY) {
        double x = mouseX - left - GRID_X, y = mouseY - top - GRID_Y;
        if (x < 0 || y < 0 || x >= COLUMNS * CELL || y >= ROWS * CELL) return -1;
        int index = (scroll + (int) y / CELL) * COLUMNS + (int) x / CELL;
        return index < shown().size() ? index : -1;
    }

    private void drag(double mouseY) {
        scrollTo((int) Math.round((mouseY - top - GRID_Y) / (ROWS * CELL) * (rows() - ROWS)));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int index = at(mouseX, mouseY);
        if (button == 0 && index >= 0) {
            choose(shown().get(index), 1);
            return true;
        }
        if (button == 0
                && mouseX >= left + 206
                && mouseX < left + 211
                && mouseY >= top + GRID_Y
                && mouseY < top + GRID_Y + ROWS * CELL) {
            dragging = true;
            drag(mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (!dragging) return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        drag(mouseY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        // Over the page, the wheel changes how many.
        if (chosen != null && mouseX >= left + 218) choose(chosen, times + (int) Math.signum(dy) * step());
        else scrollTo(scroll - (int) Math.signum(dy));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** His head and shoulders, looking at the mouse. */
    private static final class Smith {
        private final SmithModel model = new SmithModel(Minecraft.getInstance().getEntityModels());
        boolean talks;

        void draw(GuiGraphics g, int x, int y, int size, int mouseX, int mouseY, float partial) {
            g.enableScissor(x, y, x + size, y + size);
            g.fillGradient(x, y, x + size, y + size, 0xFF3A2416, 0xFF6E3A18);
            float age = Util.getMillis() / 50F,
                    yaw = Mth.clamp((x + size / 2F - mouseX) / 4, -35, 35),
                    pitch = Mth.clamp((mouseY - y - size / 2F) / 5, -20, 20);
            g.pose().pushPose();
            g.pose().translate(x + size / 2F, y + size + 34, 100);
            g.pose().scale(35, 35, -35);
            g.pose().mulPose(Axis.YP.rotationDegrees(-14));
            g.pose().translate(0, -1.5, 0);
            Lighting.setupForEntityInInventory();
            model.draw(
                    g.pose(), g.bufferSource(), 0xF000F0, age, yaw, pitch + (talks ? Mth.sin(age * 0.9F) * 3 : 0), -1);
            g.flush();
            Lighting.setupFor3DItems();
            g.pose().popPose();
            g.disableScissor();
        }
    }
}
