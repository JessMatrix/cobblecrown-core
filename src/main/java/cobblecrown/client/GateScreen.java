package cobblecrown.client;

import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.dungeon.Dungeons;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** The ancient tome: every dungeon on the left, and what the chosen one holds and asks for on the right. */
public final class GateScreen extends Screen {
    private static final int WIDTH = 304,
            HEIGHT = 218,
            LIST_WIDTH = 124,
            ROW = 20,
            ROWS = 9,
            LIST_HEIGHT = ROWS * ROW - 6;
    /** Kept, so the screen reopens where it was. */
    private static String selected = "", search = "";

    private final BlockPos core;
    private final Rustic.Scroll paper = new Rustic.Scroll();
    private Button open;
    private List<Config.Dungeon> shown = List.of();
    private int left, top, scroll;
    private boolean dragging;

    private GateScreen(BlockPos core) {
        super(Component.literal("Ancient Gate"));
        this.core = core;
    }

    public static void open(BlockPos core) {
        Minecraft.getInstance().setScreen(new GateScreen(core));
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        EditBox box = new EditBox(font, left + 12, top + 23, LIST_WIDTH - 8, 10, Component.literal("Search"));
        box.setBordered(false);
        box.setTextColor(Rustic.CREAM);
        box.setHint(Component.literal("§7Dungeon or boss"));
        box.setValue(search);
        box.setResponder(text -> {
            search = text;
            filter();
        });
        addRenderableWidget(box);
        open = addRenderableWidget(new Rustic.Plank(
                left + LIST_WIDTH + 20,
                top + HEIGHT - 28,
                WIDTH - LIST_WIDTH - 28,
                18,
                true,
                Component.literal("Open the gate"),
                b -> {
                    if (chosen() == null) return;
                    PacketDistributor.sendToServer(new ConfigSync.OpenDungeon(core, chosen().key()));
                    onClose();
                }));
        filter();
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).key().equals(selected)) scrollTo(i - ROWS / 2);
    }

    private void filter() {
        String find = search.trim().toLowerCase(Locale.ROOT);
        // The trials first, because they come first.
        shown = Stream.concat(ConfigSync.badgeRules.trials().values().stream(), ConfigSync.dungeons.values().stream())
                .filter(d -> d.name().toLowerCase(Locale.ROOT).contains(find)
                        || holder(d).toLowerCase(Locale.ROOT).contains(find))
                .toList();
        scrollTo(scroll);
    }

    /** Its boss, or the badge and its type. */
    private static String holder(Config.Dungeon dungeon) {
        return dungeon.trial() == null
                ? "Boss: " + entity(dungeon.boss())
                : Config.stack(dungeon.icon(), 1).getHoverName().getString()
                        + (Config.TYPES.contains(dungeon.trial().type())
                                ? " (" + dungeon.trial().type() + ")"
                                : "");
    }

    private static String locked(Config.Dungeon dungeon) {
        return ConfigSync.badges.locked(ConfigSync.badgeRules, dungeon, ConfigSync.today);
    }

    private static String entity(String id) {
        return BuiltInRegistries.ENTITY_TYPE
                .get(ResourceLocation.parse(id))
                .getDescription()
                .getString();
    }

    private void scrollTo(int row) {
        scroll = Mth.clamp(row, 0, Math.max(0, shown.size() - ROWS));
    }

    private Config.Dungeon chosen() {
        return shown.stream()
                .filter(d -> d.key().equals(selected))
                .findFirst()
                .orElse(shown.isEmpty() ? null : shown.getFirst());
    }

    private int listTop() {
        return top + 38;
    }

    // ---- Drawing ----
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        paper.begin(g, left, top, WIDTH, HEIGHT);
        g.fill(left + 8, top + 19, left + 8 + LIST_WIDTH, top + 35, 0xE0351E0C);
        g.renderOutline(left + 8, top + 19, LIST_WIDTH, 16, Rustic.LINE);
        g.fill(left + 8, listTop(), left + 8 + LIST_WIDTH, listTop() + LIST_HEIGHT, 0x18351E0C);
        for (int y = 10; y < HEIGHT - 10; y++)
            if (y * 7919 % 23 > 5)
                g.fill(left + LIST_WIDTH + 13, top + y, left + LIST_WIDTH + 14, top + y + 1, 0x90553414);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        Config.Dungeon chosen = chosen();
        open.active = chosen != null
                && (minecraft.player.isCreative() || locked(chosen).isEmpty())
                && Dungeons.canPay(minecraft.player, chosen);
        super.render(g, mouseX, mouseY, partial);
        Rustic.text(g, title.getString(), left + 8, top + 7, Rustic.HEAD);
        list(g, mouseX, mouseY, chosen);
        ItemStack hovered = chosen == null ? ItemStack.EMPTY : page(g, mouseX, mouseY, chosen);
        if (chosen == null) Rustic.text(g, "Nothing matches.", left + LIST_WIDTH + 20, top + 24, Rustic.DIM);
        paper.end(g, left, top, HEIGHT);
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
    }

    private void list(GuiGraphics g, int mouseX, int mouseY, Config.Dungeon chosen) {
        g.enableScissor(left + 8, listTop(), left + 8 + LIST_WIDTH, listTop() + LIST_HEIGHT);
        for (int i = 0; i < ROWS && scroll + i < shown.size(); i++) {
            Config.Dungeon dungeon = shown.get(scroll + i);
            int y = listTop() + i * ROW;
            boolean current = dungeon == chosen;
            if (current) g.fill(left + 8, y, left + 4 + LIST_WIDTH, y + ROW, 0xB0452A10);
            else if (rowAt(mouseX, mouseY) == scroll + i)
                g.fill(left + 8, y, left + 4 + LIST_WIDTH, y + ROW, 0x30553414);
            g.renderItem(Config.stack(dungeon.icon(), 1), left + 10, y + 2);
            Rustic.fitted(
                    g,
                    dungeon.name(),
                    left + 30,
                    y + 6,
                    LIST_WIDTH
                            - 28
                            - (dungeon.trial() != null && ConfigSync.badges.earned.contains(dungeon.key()) ? 10 : 0),
                    current ? Rustic.CREAM : locked(dungeon).isEmpty() ? Rustic.INK : 0xFF8A6D48);
            if (dungeon.trial() != null && ConfigSync.badges.earned.contains(dungeon.key()))
                Rustic.text(g, "✔", left + LIST_WIDTH - 7, y + 6, current ? Rustic.CREAM : Rustic.GREEN);
        }
        g.disableScissor();
        if (shown.size() <= ROWS) return;
        int bar = Math.max(10, LIST_HEIGHT * ROWS / shown.size()),
                y = listTop() + (LIST_HEIGHT - bar) * scroll / (shown.size() - ROWS);
        g.fill(left + 5 + LIST_WIDTH, y, left + 8 + LIST_WIDTH, y + bar, Rustic.DIM);
    }

    /** Returns the item under the mouse. */
    private ItemStack page(GuiGraphics g, int mouseX, int mouseY, Config.Dungeon chosen) {
        ItemStack hovered = ItemStack.EMPTY;
        int x = left + LIST_WIDTH + 20, y = top + 8, right = WIDTH - LIST_WIDTH - 28;
        Rustic.slot(g, Config.stack(chosen.icon(), 1), x, y, Rustic.HEAD);
        Rustic.fitted(g, chosen.name(), x + 24, y + 1, right - 24, Rustic.INK);
        Rustic.fitted(g, holder(chosen), x + 24, y + 11, right - 24, Rustic.DIM);
        y = wrapped(g, chosen.about(), x, y + 25, right, Rustic.INK) + 5;
        Config.Trial trial = chosen.trial();
        if (trial != null) {
            boolean again = ConfigSync.badges.earned.contains(chosen.key());
            Rustic.text(g, "Who waits there:", x, y, Rustic.HEAD);
            y = wrapped(
                            g,
                            trial.warden().name() + " and at least "
                                    + cobblecrown.Config.DungeonOptions.least.getOrDefault("keepers", 0)
                                    + " keepers at level "
                                    + ConfigSync.badges.level(ConfigSync.badgeRules, chosen.key())
                                    + (chosen.mobs().isEmpty() ? ". " : ", with monsters in between. ")
                                    + (again ? "Alone or together." : "You have to go alone."),
                            x,
                            y + 10,
                            right,
                            Rustic.INK)
                    + 5;
        } else {
            Rustic.text(g, "What walks there:", x, y, Rustic.HEAD);
            y = wrapped(
                            g,
                            Stream.concat(chosen.mobs().stream(), Stream.of(chosen.elite()))
                                    .distinct()
                                    .map(GateScreen::entity)
                                    .collect(Collectors.joining(", ")),
                            x,
                            y + 10,
                            right,
                            Rustic.INK)
                    + 5;
        }
        Rustic.text(g, "What the gate takes, each time:", x, y, Rustic.HEAD);
        y += 11;
        int i = 0;
        for (var cost : chosen.cost().entrySet()) {
            ItemStack part = Config.stack(cost.getKey(), 1);
            boolean enough = minecraft.player.isCreative()
                    || !part.isEmpty() && minecraft.player.getInventory().countItem(part.getItem()) >= cost.getValue();
            int slotX = x + i++ * 22;
            Rustic.slot(g, part, slotX, y, enough ? Rustic.GREEN : Rustic.RED);
            g.renderItemDecorations(font, part, slotX + 2, y + 2, cost.getValue() == 1 ? null : cost.getValue() + "");
            if (mouseX >= slotX && mouseX < slotX + 20 && mouseY >= y && mouseY < y + 20) hovered = part;
        }
        String locked = locked(chosen);
        if (!locked.isEmpty()) wrapped(g, locked, x, Math.min(y + 25, top + HEIGHT - 48), right, Rustic.RED);
        return hovered;
    }

    private int wrapped(GuiGraphics g, String text, int x, int y, int width, int color) {
        for (var line : font.split(Component.literal(text), width)) {
            g.drawString(font, line, x, y, color, false);
            y += 9;
        }
        return y;
    }

    // ---- Input ----
    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < left + 8
                || mouseX >= left + 4 + LIST_WIDTH
                || mouseY < listTop()
                || mouseY >= listTop() + LIST_HEIGHT) return -1;
        int row = scroll + (int) (mouseY - listTop()) / ROW;
        return row < shown.size() ? row : -1;
    }

    private void drag(double mouseY) {
        scrollTo((int) Math.round((mouseY - listTop()) / LIST_HEIGHT * (shown.size() - ROWS)));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int row = rowAt(mouseX, mouseY);
        if (button == 0 && row >= 0) {
            selected = shown.get(row).key();
            return true;
        }
        if (button == 0
                && mouseX >= left + 4 + LIST_WIDTH
                && mouseX < left + 10 + LIST_WIDTH
                && mouseY >= listTop()
                && mouseY < listTop() + LIST_HEIGHT) {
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
        scrollTo(scroll - (int) Math.signum(dy) * 2);
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
