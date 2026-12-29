package cobblecrown.client;

import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.altar.Altar;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Everything an altar can summon on the left, and what the chosen Pokemon costs on the right. Opened from the altar core. */
public final class AltarScreen extends Screen {
    private static final int WIDTH = 304, HEIGHT = 218, LIST_WIDTH = 124, ROW = 20, ROWS = 9;
    private static final int HEAD = Rustic.HEAD,
            TEXT = Rustic.INK,
            DIM = Rustic.DIM,
            GREEN = Rustic.GREEN,
            RED = Rustic.RED;
    /** Kept, so the screen reopens where it was. */
    private static final Map<Altar.Kind, String> selected = new HashMap<>(), search = new HashMap<>();

    private final Altar.Kind kind;
    private final BlockPos core;
    private final Map<String, Integer> placed;
    private final Rustic.Scroll paper = new Rustic.Scroll();
    private Button shape, previous, next;
    private List<Config.Legend> shown = List.of();
    private int left, top, scroll;
    private boolean dragging;

    /** @param pedestals the items on this altar's pedestals */
    public AltarScreen(Altar.Kind kind, BlockPos core, List<String> pedestals) {
        super(Component.literal(kind.title));
        this.kind = kind;
        this.core = core;
        placed = Altar.count(pedestals);
    }

    public static void open(BlockPos core, List<String> pedestals) {
        Minecraft mc = Minecraft.getInstance();
        Altar.Kind kind = Altar.Kind.of(mc.level.getBlockState(core));
        if (kind != null)
            mc.setScreen(
                    Altar.complete(mc.level, core)
                            ? new AltarScreen(kind, core, pedestals)
                            : new AltarBuildScreen(kind, core, pedestals));
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        EditBox box = new EditBox(font, left + 12, top + 23, LIST_WIDTH - 8, 10, Component.literal("Search"));
        box.setBordered(false);
        box.setTextColor(Rustic.CREAM);
        box.setHint(Component.literal("§7Name or type"));
        box.setValue(search.getOrDefault(kind, ""));
        box.setResponder(text -> {
            search.put(kind, text);
            scroll = 0;
            filter();
        });
        addRenderableWidget(box);
        shape = addRenderableWidget(new Rustic.Plank(
                left + LIST_WIDTH + 20,
                top + HEIGHT - 26,
                WIDTH - LIST_WIDTH - 28,
                18,
                true,
                Component.literal("Shape effigy"),
                b -> {
                    if (chosen() != null)
                        PacketDistributor.sendToServer(new ConfigSync.ShapeEffigy(core, chosen().key()));
                }));
        shape.visible = kind == Altar.PITY;
        int formX = left + LIST_WIDTH + 20, formY = top + 32;
        previous = addRenderableWidget(
                new Rustic.Plank(formX, formY, 14, 14, true, Component.literal("<"), b -> turn(-1)));
        next = addRenderableWidget(new Rustic.Plank(
                formX + WIDTH - LIST_WIDTH - 42, formY, 14, 14, true, Component.literal(">"), b -> turn(1)));
        filter();
        Config.Legend last = all().get(selected.get(kind));
        for (int i = 0; last != null && i < shown.size(); i++)
            if (shown.get(i).key().equals(last.formOf())) scrollTo(i - ROWS / 2);
    }

    private void filter() {
        String find = search.getOrDefault(kind, "").trim().toLowerCase(Locale.ROOT);
        // Forms are not listed by themselves, but searching for one finds its Pokemon.
        Set<String> found = all().values().stream()
                .filter(l -> matches(l, find))
                .map(Config.Legend::formOf)
                .collect(Collectors.toSet());
        shown = all().values().stream()
                .filter(l -> l.formOf().equals(l.key()) && found.contains(l.key()))
                .toList();
        scrollTo(scroll);
    }

    private static boolean matches(Config.Legend l, String find) {
        return l.name().toLowerCase(Locale.ROOT).contains(find)
                || l.types().stream().anyMatch(t -> t.startsWith(find));
    }

    private Map<String, Config.Legend> all() {
        return kind == Altar.PITY ? ConfigSync.pity.legends() : ConfigSync.legends;
    }

    /** The normal form first. */
    private List<Config.Legend> forms(Config.Legend of) {
        return all().values().stream()
                .filter(l -> l.formOf().equals(of.formOf()))
                .sorted(Comparator.comparing(l -> !l.key().equals(l.formOf())))
                .toList();
    }

    /** The form to show first for a Pokemon in the list: the one that was searched for. */
    private Config.Legend firstForm(Config.Legend of) {
        String find = search.getOrDefault(kind, "").trim().toLowerCase(Locale.ROOT);
        return forms(of).stream().filter(l -> matches(l, find)).findFirst().orElse(of);
    }

    private void turn(int by) {
        Config.Legend chosen = chosen();
        if (chosen == null) return;
        List<Config.Legend> forms = forms(chosen);
        selected.put(
                kind,
                forms.get(Math.floorMod(forms.indexOf(chosen) + by, forms.size()))
                        .key());
    }

    private void scrollTo(int row) {
        scroll = Mth.clamp(row, 0, Math.max(0, shown.size() - ROWS));
    }

    private Config.Legend chosen() {
        Config.Legend last = all().get(selected.get(kind));
        if (last != null) for (Config.Legend legend : shown) if (legend.key().equals(last.formOf())) return last;
        return shown.isEmpty() ? null : firstForm(shown.getFirst());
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
        g.fill(left + 8, listTop(), left + 8 + LIST_WIDTH, listTop() + listHeight(), 0x18351E0C);
        // A ruled line between the list and the ritual, worn away in places.
        for (int y = 10; y < HEIGHT - 10; y++)
            if (y * 7919 % 23 > 5)
                g.fill(left + LIST_WIDTH + 13, top + y, left + LIST_WIDTH + 14, top + y + 1, 0x90553414);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        Config.Legend chosen = chosen();
        List<Config.Legend> forms = chosen == null ? List.of() : forms(chosen);
        previous.visible = next.visible = forms.size() > 1;
        super.render(g, mouseX, mouseY, partial);
        ItemStack hovered = page(g, mouseX, mouseY, chosen, forms);
        paper.end(g, left, top, HEIGHT);
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
    }

    /** What is written on the scroll. Returns the item under the mouse. */
    private ItemStack page(GuiGraphics g, int mouseX, int mouseY, Config.Legend chosen, List<Config.Legend> forms) {
        Rustic.text(g, title.getString(), left + 8, top + 7, HEAD);
        ItemStack hovered = ItemStack.EMPTY;

        g.enableScissor(left + 8, listTop(), left + 8 + LIST_WIDTH, listTop() + listHeight());
        for (int i = 0; i < ROWS && scroll + i < shown.size(); i++) {
            Config.Legend legend = shown.get(scroll + i);
            int y = listTop() + i * ROW;
            boolean current = chosen != null && legend.key().equals(chosen.formOf());
            if (current) g.fill(left + 8, y, left + 4 + LIST_WIDTH, y + ROW, 0xB0452A10);
            else if (rowAt(mouseX, mouseY) == scroll + i)
                g.fill(left + 8, y, left + 4 + LIST_WIDTH, y + ROW, 0x30553414);
            g.renderItem(Config.stack(legend.item(), 1), left + 10, y + 2);
            g.drawString(
                    font,
                    font.plainSubstrByWidth(legend.name(), LIST_WIDTH - 28),
                    left + 30,
                    y + 6,
                    current ? Rustic.CREAM : TEXT,
                    current);
        }
        g.disableScissor();
        if (shown.size() > ROWS) {
            int bar = Math.max(10, listHeight() * ROWS / shown.size());
            int y = listTop() + (listHeight() - bar) * scroll / (shown.size() - ROWS);
            g.fill(left + 5 + LIST_WIDTH, y, left + 8 + LIST_WIDTH, y + bar, DIM);
        }
        if (chosen == null) {
            shape.active = false;
            Rustic.text(g, "Nothing matches.", left + LIST_WIDTH + 20, top + 24, DIM);
            return hovered;
        }

        int x = left + LIST_WIDTH + 20, y = top + 8, right = WIDTH - LIST_WIDTH - 28;
        ItemStack summon = Config.stack(chosen.item(), 1);
        Rustic.slot(g, summon, x, y, HEAD);
        if (over(mouseX, mouseY, x, y)) hovered = summon;
        Rustic.fitted(g, chosen.name(), x + 24, y + 1, right - 24, TEXT);
        Rustic.text(
                g,
                chosen.types().stream().map(AltarScreen::capital).collect(Collectors.joining(" / ")),
                x + 24,
                y + 11,
                DIM);
        y += 24;
        if (forms.size() > 1) {
            String form = (chosen.form().isEmpty() ? "Normal" : chosen.form()) + " " + (forms.indexOf(chosen) + 1) + "/"
                    + forms.size();
            Rustic.centered(g, font.plainSubstrByWidth(form, right - 32), x + right / 2, y + 3, TEXT);
            y += 18;
        }
        Rustic.text(g, "On the core:", x, y, HEAD);
        y = wrapped(g, summon.getHoverName().getString(), x, y + 10, right, TEXT) + 4;

        // Each item placed on the altar ticks off one offering.
        Map<String, Integer> have = new HashMap<>(placed);
        List<Boolean> done = new ArrayList<>();
        for (String id : chosen.offerings()) done.add(have.merge(id, -1, Integer::sum) >= 0);
        long count = done.stream().filter(d -> d).count();
        Rustic.text(g, "On the pedestals: " + count + "/" + done.size(), x, y, count == done.size() ? GREEN : HEAD);
        y += 11;
        for (int i = 0; i < done.size(); i++) {
            ItemStack offering = Config.stack(chosen.offerings().get(i), 1);
            int slotX = x + i % 6 * 24, slotY = y + i / 6 * 22;
            Rustic.slot(g, offering, slotX, slotY, done.get(i) ? GREEN : Rustic.LINE);
            if (over(mouseX, mouseY, slotX, slotY)) hovered = offering;
        }
        y += (done.size() + 5) / 6 * 22 + 4;

        boolean extra = have.values().stream().anyMatch(n -> n > 0);
        if (extra) y = wrapped(g, "Other items must come off the pedestals first.", x, y, right, RED) + 3;
        if (kind == Altar.PITY) {
            Rustic.text(g, "To shape the effigy:", x, y, HEAD);
            y += 11;
            int i = 0;
            boolean enough = true;
            for (var cost : ConfigSync.pity
                    .shaping()
                    .getOrDefault(chosen.key(), Map.of())
                    .entrySet()) {
                ItemStack part = Config.stack(cost.getKey(), 1);
                boolean ok = minecraft.player.isCreative()
                        || minecraft.player.getInventory().countItem(part.getItem()) >= cost.getValue();
                enough &= ok;
                int slotX = x + i++ * 24;
                Rustic.slot(g, part, slotX, y, ok ? GREEN : Rustic.LINE);
                g.renderItemDecorations(font, part, slotX + 2, y + 2, cost.getValue() + "");
                if (over(mouseX, mouseY, slotX, y)) hovered = part;
            }
            shape.active = enough;
        }
        if (!chosen.caught().isEmpty())
            y = wrapped(
                            g,
                            "Must have caught: "
                                    + chosen.caught().stream()
                                            .map(s -> Config.speciesName(ConfigSync.legends, s))
                                            .collect(Collectors.joining(", ")),
                            x,
                            y,
                            right,
                            TEXT)
                    + 3;
        if (!chosen.when().isEmpty()) wrapped(g, "Only " + Config.WHEN.get(chosen.when()), x, y, right, TEXT);
        return hovered;
    }

    private static int listHeight() {
        return ROWS * ROW - 6;
    }

    private int wrapped(GuiGraphics g, String text, int x, int y, int width, int color) {
        g.drawWordWrap(font, Component.literal(text), x, y, width, color);
        return y + font.wordWrapHeight(text, width);
    }

    private static boolean over(int mouseX, int mouseY, int x, int y) {
        return mouseX >= x && mouseX < x + 20 && mouseY >= y && mouseY < y + 20;
    }

    static String capital(String word) {
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }

    // ---- Input ----
    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < left + 8
                || mouseX >= left + 4 + LIST_WIDTH
                || mouseY < listTop()
                || mouseY >= listTop() + listHeight()) return -1;
        int row = scroll + (int) (mouseY - listTop()) / ROW;
        return row < shown.size() ? row : -1;
    }

    private void drag(double mouseY) {
        scrollTo((int) Math.round((mouseY - listTop()) / listHeight() * (shown.size() - ROWS)));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int row = rowAt(mouseX, mouseY);
        if (button == 0 && row >= 0) {
            selected.put(kind, firstForm(shown.get(row)).key());
            return true;
        }
        if (button == 0
                && mouseX >= left + 4 + LIST_WIDTH
                && mouseX < left + 10 + LIST_WIDTH
                && mouseY >= listTop()
                && mouseY < listTop() + listHeight()) {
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
