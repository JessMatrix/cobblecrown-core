package cobblecrown.altar;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Summons one kind of Pokemon on the Pity Altar. client/EffigyRenderer draws that Pokemon. */
public final class EffigyItem extends Item {
    private final String pokemon;

    /** @param pokemon the name to show */
    public EffigyItem(String pokemon, Properties properties) {
        super(properties);
        this.pokemon = pokemon;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.cobblecrown.effigy", pokemon);
    }
}
