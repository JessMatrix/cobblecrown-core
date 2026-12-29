package cobblecrown;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Takes the items in recipes.json's removed_loot out of all loot, except blocks dropping themselves. */
public final class RemoveItemsModifier extends LootModifier {
    public static final MapCodec<RemoveItemsModifier> CODEC =
            RecordCodecBuilder.mapCodec(i -> codecStart(i).apply(i, RemoveItemsModifier::new));

    public RemoveItemsModifier(LootItemCondition[] conditions) {
        super(conditions);
    }

    @Override
    protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
        if (!context.getQueriedLootTableId().getPath().startsWith("blocks/"))
            loot.removeIf(stack -> Config.Recipes.removedLoot.contains(
                    BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
        return loot;
    }

    @Override
    public MapCodec<? extends IGlobalLootModifier> codec() {
        return CODEC;
    }
}
