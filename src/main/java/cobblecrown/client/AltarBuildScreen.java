package cobblecrown.client;

import cobblecrown.altar.Altar;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Opens on an unfinished altar: the blocks it still needs, and how many of them you carry. */
public final class AltarBuildScreen extends Screen {
    private static final int WIDTH = 304, HEIGHT = 206, COLUMNS = 4, CELL_WIDTH = 72, CELL_HEIGHT = 22;
    private static final int HEAD = Rustic.HEAD,
            TEXT = Rustic.INK,
            DIM = Rustic.DIM,
            GREEN = Rustic.GREEN,
            RED = Rustic.RED;
    private final Rustic.Scroll paper = new Rustic.Scroll();
    private final Altar.Kind kind;
    private final BlockPos core;
    private final List<String> pedestals;
    private int left, top;

    public AltarBuildScreen(Altar.Kind kind, BlockPos core, List<String> pedestals) {
        super(Component.literal("Build the " + kind.title));
        this.kind = kind;
        this.core = core;
        this.pedestals = pedestals;
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        addRenderableWidget(new Rustic.Plank(left + 8, top + HEIGHT - 26, 140, 18, true, previewText(), b -> {
            AltarPreview.shown = !AltarPreview.shown;
            b.setMessage(previewText());
        }));
        addRenderableWidget(new Rustic.Plank(
                left + WIDTH - 148,
                top + HEIGHT - 26,
                140,
                18,
                true,
                Component.literal(kind == Altar.PITY ? "Pokémon costs" : "Legendary costs"),
                b -> minecraft.setScreen(new AltarScreen(kind, core, pedestals))));
    }

    private static Component previewText() {
        return Component.literal("Preview: " + (AltarPreview.shown ? "on" : "off"));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        paper.begin(g, left, top, WIDTH, HEIGHT);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        BlockPos floor = core.below(kind.coreUp);
        List<Altar.Part> missing = Altar.missing(kind, minecraft.level, floor);
        Map<Item, Integer> needed = Altar.items(missing);
        Rustic.text(g, title.getString(), left + 8, top + 7, HEAD);
        String progress = kind.structure.size() - missing.size() + "/" + kind.structure.size() + " placed";
        Rustic.text(g, progress, left + WIDTH - 8 - font.width(progress), top + 7, TEXT);
        ItemStack hovered = ItemStack.EMPTY;
        int i = 0;
        boolean enough = true;
        for (var entry : needed.entrySet()) {
            int x = left + 10 + i % COLUMNS * CELL_WIDTH, y = top + 20 + i / COLUMNS * CELL_HEIGHT;
            i++;
            int have = minecraft.player.getInventory().countItem(entry.getKey());
            boolean ok = have >= entry.getValue();
            enough &= ok;
            ItemStack stack = new ItemStack(entry.getKey());
            Rustic.slot(g, stack, x, y, ok ? GREEN : Rustic.LINE);
            Rustic.text(g, have + "/" + entry.getValue(), x + 23, y + 6, ok ? GREEN : TEXT);
            if (mouseX >= x && mouseX < x + CELL_WIDTH - 2 && mouseY >= y && mouseY < y + 20) hovered = stack;
        }
        int blocked = Altar.obstructions(kind, minecraft.level, floor).size();
        String hint = needed.isEmpty()
                ? "The altar is finished."
                : blocked > 0
                        ? blocked + (blocked == 1 ? " block is" : " blocks are") + " in the way (red boxes)."
                        : enough || minecraft.player.isCreative()
                                ? "Sneak + right-click the core to build it all."
                                : "You carry / still needed. Hover for names.";
        Rustic.text(g, hint, left + 8, top + HEIGHT - 39, blocked > 0 ? RED : enough ? GREEN : DIM);
        paper.end(g, left, top, HEIGHT);
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
