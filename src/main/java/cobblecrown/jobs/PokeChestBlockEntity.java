package cobblecrown.jobs;

import cobblecrown.Content;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

/** The chest that workers belong to. They take from it and bring everything back to it. */
public final class PokeChestBlockEntity extends BaseContainerBlockEntity {
    private NonNullList<ItemStack> items = NonNullList.withSize(54, ItemStack.EMPTY);
    public final IItemHandlerModifiable inventory = new InvWrapper(this);
    /** What workers are carrying. Hidden from players and pipes, and saved here so a restart loses nothing. */
    public final NonNullList<ItemStack> cargo = NonNullList.withSize(27, ItemStack.EMPTY);
    /** Seconds of food left for each Pokemon. */
    final Map<String, Integer> fed = new HashMap<>();
    /** Seconds of work done towards the next item, for each Pokemon and product. */
    final Map<String, Double> work = new HashMap<>();

    /** What the scan found, layer by layer. Not saved. */
    final Map<Integer, List<Jobs.Target>> layers = new HashMap<>();

    final Map<BlockPos, Jobs.Settling> depots = new HashMap<>();
    int layer;
    private int ticks;

    public PokeChestBlockEntity(BlockPos pos, BlockState state) {
        super(Content.POKE_CHEST_ENTITY.get(), pos, state);
    }

    void tick() {
        if (++ticks % 20 == 0) Jobs.tickChest(this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(54, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
        cargo.clear();
        ContainerHelper.loadAllItems(tag.getCompound("cargo"), cargo, registries);
        fed.clear();
        CompoundTag fedTag = tag.getCompound("fed");
        fedTag.getAllKeys().forEach(key -> fed.put(key, fedTag.getInt(key)));
        work.clear();
        CompoundTag workTag = tag.getCompound("work");
        workTag.getAllKeys().forEach(key -> work.put(key, workTag.getDouble(key)));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        CompoundTag cargoTag = new CompoundTag(), fedTag = new CompoundTag(), workTag = new CompoundTag();
        ContainerHelper.saveAllItems(cargoTag, cargo, registries);
        fed.forEach(fedTag::putInt);
        work.forEach(workTag::putDouble);
        tag.put("cargo", cargoTag);
        tag.put("fed", fedTag);
        tag.put("work", workTag);
    }

    @Override
    protected Component getDefaultName() {
        return Component.translatable("block.cobblecrown.poke_chest");
    }

    @Override
    public NonNullList<ItemStack> getItems() {
        return items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return ChestMenu.sixRows(id, inventory, this);
    }

    @Override
    public int getContainerSize() {
        return items.size();
    }
}
