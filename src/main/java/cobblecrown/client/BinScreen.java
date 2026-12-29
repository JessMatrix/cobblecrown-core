package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.economy.Economy;
import cobblecrown.economy.SellingBinBlockEntity;
import cobblecrown.economy.SellingBinMenu;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** The Selling Bin: what lies in it on the left, and the ledger on the right. */
public final class BinScreen extends AbstractContainerScreen<SellingBinMenu> {
    private static final ResourceLocation TEXTURE = CobbleCrown.id("textures/gui/ledger.png");
    /** Where the writing of the ledger starts, and how wide it is. */
    private static final int PAGE = 194, WIDE = 103;

    private Button sell, collect;

    public BinScreen(SellingBinMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 312;
        imageHeight = 204;
    }

    @Override
    protected void init() {
        super.init();
        sell = addRenderableWidget(new Rustic.Plank(
                leftPos + 8,
                topPos + 97,
                54,
                15,
                false,
                Component.literal("Sell now"),
                b -> press(SellingBinMenu.SELL)));
        collect = addRenderableWidget(new Rustic.Plank(
                leftPos + PAGE,
                topPos + 40,
                WIDE,
                15,
                false,
                Component.literal("Take the coins"),
                b -> press(SellingBinMenu.COLLECT)));
    }

    private void press(int button) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    /** How many percent below its full price this sells for now. */
    private int below(ItemStack stack) {
        String key = Economy.key(stack, ConfigSync.sellValues);
        return key == null ? 0 : menu.view.below().getOrDefault(key, 0);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        Rustic.draw(g, TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        sell.active = menu.view.worth() > 0;
        collect.active = menu.view.till() > 0;
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
        SellingBinBlockEntity.Sale sale = saleAt(mouseX, mouseY);
        if (sale == null) return;
        ItemStack stack = Config.stack(sale.item(), 1);
        List<Component> lines = new ArrayList<>();
        lines.add(stack.getHoverName());
        lines.add(Component.literal("§7" + sale.count() + " sold for " + ClientEvents.price(sale.paid())));
        market(stack, lines);
        g.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private void market(ItemStack stack, List<Component> lines) {
        int below = below(stack);
        if (below > 0) lines.add(Component.literal("§cNow " + below + "% below that §7because a lot of it was sold."));
        else lines.add(Component.literal("§aFull price now."));
    }

    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = new ArrayList<>(super.getTooltipFromContainerItem(stack));
        if (Economy.key(stack, ConfigSync.sellValues) != null) market(stack, lines);
        return lines;
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        SellingBinMenu.View view = menu.view;
        g.drawString(font, title, 9, 9, Rustic.CREAM, true);
        // A Minecraft day has 24000 ticks, and 20 of them are a second.
        long left = (24000 - Math.floorMod(minecraft.level.getDayTime(), 24000L)) / 20;
        String morning = "Sells every morning, in " + (left >= 60 ? left / 60 + " min" : left + " s");
        g.fill(9, 80, 171, 93, 0xB0201006);
        Rustic.fitted(g, morning, 13, 83, 154, Rustic.CREAM);
        g.fill(66, 98, 171, 111, 0xB0201006);
        Rustic.fitted(
                g,
                view.worth() > 0 ? "§7Worth " + ClientEvents.price(view.worth()) : "§7Nothing to sell",
                69,
                101,
                99,
                Rustic.CREAM);
        Rustic.text(g, "In the till", PAGE, 17, Rustic.HEAD);
        amount(g, view.till(), PAGE, 27, WIDE);
        line(g, "Today", view.today(), 60);
        line(g, "In all", view.total(), 71);
        Rustic.text(g, "Sold lately", PAGE, 84, Rustic.HEAD);
        if (view.ledger().isEmpty()) Rustic.text(g, "Nothing yet.", PAGE, 97, Rustic.DIM);
        for (int i = 0; i < view.ledger().size(); i++) {
            var sale = view.ledger().get(i);
            int y = 95 + i * 13;
            ItemStack stack = Config.stack(sale.item(), 1);
            g.pose().pushPose();
            g.pose().translate(PAGE, y, 0);
            g.pose().scale(0.7F, 0.7F, 1);
            g.renderItem(stack, 0, 0);
            g.pose().popPose();
            Rustic.fitted(g, "x" + sale.count(), PAGE + 14, y + 2, 26, Rustic.INK);
            // Exactly in the tooltip.
            g.fill(PAGE + 42, y + 1, PAGE + 88, y + 11, 0xC0351E0C);
            Rustic.fitted(g, ClientEvents.about(sale.paid()), PAGE + 44, y + 2, 42, Rustic.CREAM);
            // An arrow shows goods that have become cheaper.
            int below = below(stack);
            if (below > 0) Rustic.text(g, "▼", PAGE + 92, y + 2, below >= 30 ? Rustic.RED : Rustic.DIM);
        }
    }

    private void line(GuiGraphics g, String name, double spurs, int y) {
        Rustic.text(g, name, PAGE, y, Rustic.INK);
        amount(g, spurs, PAGE + 34, y - 1, WIDE - 34);
    }

    /** Icons of coins are white, so they get a dark strip. */
    private void amount(GuiGraphics g, double spurs, int x, int y, int width) {
        g.fill(x, y, x + width, y + 10, 0xC0351E0C);
        Rustic.fitted(g, spurs <= 0 ? "§7nothing" : ClientEvents.price(spurs), x + 2, y + 1, width - 4, Rustic.CREAM);
    }

    private SellingBinBlockEntity.Sale saleAt(double mouseX, double mouseY) {
        double x = mouseX - leftPos - PAGE, y = mouseY - topPos - 95;
        int line = (int) (y / 13);
        return x < 0 || x >= WIDE || y < 0 || line >= menu.view.ledger().size()
                ? null
                : menu.view.ledger().get(line);
    }
}
