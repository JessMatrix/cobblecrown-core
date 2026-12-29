package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.altar.Altar;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** The JEI pages with what a Pokemon costs on an altar. */
final class AltarCategory implements IRecipeCategory<AltarCategory.Cost> {
    /** Not a record: JEI must tell a changed legendary from its old version. */
    static final class Cost {
        final Config.Legend legend;

        Cost(Config.Legend legend) {
            this.legend = legend;
        }
    }

    static final RecipeType<Cost> LEGEND = new RecipeType<>(CobbleCrown.id("altar"), Cost.class),
            PITY = new RecipeType<>(CobbleCrown.id("pity_altar"), Cost.class);
    private final Altar.Kind kind;
    private final IDrawable icon;

    AltarCategory(Altar.Kind kind, IGuiHelper helper) {
        this.kind = kind;
        icon = helper.createDrawableItemStack(new ItemStack(kind.core()));
    }

    @Override
    public RecipeType<Cost> getRecipeType() {
        return kind == Altar.PITY ? PITY : LEGEND;
    }

    @Override
    public Component getTitle() {
        return Component.literal(kind.title);
    }

    @Override
    public int getWidth() {
        return 160;
    }

    @Override
    public int getHeight() {
        return 112;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public ResourceLocation getRegistryName(Cost cost) {
        return CobbleCrown.id((kind == Altar.PITY ? "pity_altar/" : "altar/") + cost.legend.key());
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Cost cost, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.INPUT, 3, 15)
                .setStandardSlotBackground()
                .addItemStack(Config.stack(cost.legend.item(), 1));
        for (int i = 0; i < cost.legend.offerings().size(); i++)
            builder.addSlot(RecipeIngredientRole.INPUT, 3 + i % 8 * 19, 36 + i / 8 * 19)
                    .setStandardSlotBackground()
                    .addItemStack(Config.stack(cost.legend.offerings().get(i), 1));
        if (kind != Altar.PITY) return;
        int x = 3;
        for (var part : ConfigSync.pity
                .shaping()
                .getOrDefault(cost.legend.key(), Map.of())
                .entrySet()) {
            ItemStack stack = Config.stack(part.getKey(), 1);
            // Set apart from the constructor: a recipe can ask for more than a stack.
            stack.setCount(part.getValue());
            builder.addSlot(RecipeIngredientRole.INPUT, x, 78)
                    .setStandardSlotBackground()
                    .addItemStack(stack);
            x += 19;
        }
        builder.addSlot(RecipeIngredientRole.OUTPUT, 136, 78)
                .setOutputSlotBackground()
                .addItemStack(Config.stack(cost.legend.item(), 1));
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder builder, Cost cost, IFocusGroup focuses) {
        if (kind == Altar.PITY) builder.addRecipeArrow().setPosition(105, 78);
        List<FormattedText> rules = new ArrayList<>();
        if (!cost.legend.caught().isEmpty())
            rules.add(Component.literal("Must have caught: "
                    + cost.legend.caught().stream()
                            .map(s -> Config.speciesName(ConfigSync.legends, s))
                            .collect(Collectors.joining(", "))));
        if (!cost.legend.when().isEmpty()) rules.add(Component.literal("Only " + Config.WHEN.get(cost.legend.when())));
        if (!rules.isEmpty()) builder.addText(rules, 156, 34).setPosition(2, 77).setColor(0xFF505050);
    }

    @Override
    public void draw(Cost cost, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        var font = Minecraft.getInstance().font;
        g.drawString(font, cost.legend.name(), 2, 2, 0xFF303030, false);
        String types = cost.legend.types().stream().map(AltarScreen::capital).collect(Collectors.joining(" / "));
        // Long names leave no room for the types.
        if (font.width(cost.legend.name()) + font.width(types) < 150)
            g.drawString(font, types, 158 - font.width(types), 2, 0xFF707070, false);
        g.drawString(font, "on the core. Pedestals:", 23, 20, 0xFF707070, false);
        if (kind == Altar.PITY) g.drawString(font, "Shape it at the altar:", 2, 65, 0xFF707070, false);
    }
}
