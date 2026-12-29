package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.Content;
import cobblecrown.altar.Altar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Shows what each legendary costs, and hides the items listed in recipes.json. */
@mezz.jei.api.JeiPlugin
public final class JeiPlugin implements IModPlugin {
    private final Map<RecipeType<AltarCategory.Cost>, List<AltarCategory.Cost>> shown = new HashMap<>();

    @Override
    public ResourceLocation getPluginUid() {
        return CobbleCrown.id("main");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        var helper = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new AltarCategory(Altar.LEGEND, helper), new AltarCategory(Altar.PITY, helper));
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(Content.ALTAR_ITEM.get(), AltarCategory.LEGEND);
        registration.addRecipeCatalyst(Content.PITY_ALTAR_ITEM.get(), AltarCategory.PITY);
    }

    @Override
    public void onRuntimeUnavailable() {
        ConfigSync.onChange = () -> {};
        shown.clear();
    }

    // The server's rules can arrive after JEI has started, and change again on a config reload.
    private void showCosts(IRecipeManager recipes) {
        showCosts(recipes, AltarCategory.LEGEND, ConfigSync.legends);
        showCosts(recipes, AltarCategory.PITY, ConfigSync.pity.legends());
    }

    private void showCosts(
            IRecipeManager recipes, RecipeType<AltarCategory.Cost> type, Map<String, Config.Legend> all) {
        List<AltarCategory.Cost> before = shown.getOrDefault(type, List.of()),
                now = all.values().stream().map(AltarCategory.Cost::new).toList();
        if (!before.isEmpty()) recipes.hideRecipes(type, before);
        shown.put(type, now);
        if (!now.isEmpty()) recipes.addRecipes(type, now);
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        showCosts(runtime.getRecipeManager());
        ConfigSync.onChange = () -> showCosts(runtime.getRecipeManager());
        IIngredientManager ingredients = runtime.getIngredientManager();
        List<ItemStack> hidden = ingredients.getAllItemStacks().stream()
                .filter(stack -> Config.Recipes.hiddenInJei.contains(
                        BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()))
                .toList();
        if (!hidden.isEmpty()) ingredients.removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hidden);
    }
}
