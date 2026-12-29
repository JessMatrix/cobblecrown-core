package cobblecrown.economy;

import cobblecrown.Config;
import cobblecrown.Content;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;

/** Sells what is put into it every morning, or when somebody presses the button. It keeps the coins until
 * somebody takes them, and writes everything down. */
public final class SellingBinBlockEntity extends BaseContainerBlockEntity {
    /** A line of the ledger. */
    public record Sale(String item, int count, double paid) {}

    public static final int SLOTS = 27, LINES = 7;

    private NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    /** The coins inside, in spurs. Fractions are kept, so nothing is lost between sales. */
    private double till;

    private UUID owner;
    /** The newest first. */
    private final List<Sale> ledger = new ArrayList<>();

    private double today, total;
    /** The day that today is about, and that the last morning's sale was on. */
    private long day = -1;

    private int ticks;

    public SellingBinBlockEntity(BlockPos pos, BlockState state) {
        super(Content.SELLING_BIN_ENTITY.get(), pos, state);
    }

    // ---- Selling ----
    void tick() {
        ticks++;
        long now = Math.floorDiv(level.getServer().overworld().getDayTime(), 24000L);
        if (day != now) {
            boolean first = day < 0;
            day = now;
            today = 0;
            setChanged();
            if (!first) morning();
        }
        if (ticks % 20 == 0) {
            boolean filled = !isEmpty();
            if (getBlockState().getValue(SellingBinBlock.FILLED) != filled)
                level.setBlock(worldPosition, getBlockState().setValue(SellingBinBlock.FILLED, filled), 2);
            half();
        }
    }

    private BlockPos other() {
        return StandBlock.at(worldPosition, getBlockState().getValue(StandBlock.FACING), SellingBinBlock.OTHER);
    }

    /** Keeps the second half like this one. Bins from before there were two halves get theirs if there is room. */
    private void half() {
        BlockPos at = other();
        if (!level.isLoaded(at)) return;
        BlockState there = level.getBlockState(at), wanted = getBlockState().setValue(SellingBinBlock.SECOND, true);
        boolean ours = there.is(wanted.getBlock())
                && there.getValue(SellingBinBlock.SECOND)
                && there.getValue(StandBlock.FACING) == wanted.getValue(StandBlock.FACING);
        if (ours ? there != wanted : there.isAir()) level.setBlock(at, wanted, ours ? 2 : 3);
    }

    /** Machines at the second half find the bin again when its chunk was loaded later than theirs. */
    @Override
    public void onLoad() {
        super.onLoad();
        level.invalidateCapabilities(other());
    }

    private void morning() {
        double paid = sell();
        ServerPlayer player =
                owner == null ? null : level.getServer().getPlayerList().getPlayer(owner);
        if (player != null && paid >= 1)
            player.displayClientMessage(
                    Component.literal("§6Selling Bin:§r Last night's goods brought ")
                            .append(Economy.text((long) paid))
                            .append("."),
                    false);
    }

    /** Sells everything that somebody buys. Returns what it brought, in spurs. */
    public double sell() {
        // Without coins to pay with (Numismatics is missing), take nothing.
        if (Economy.coins(Integer.MAX_VALUE).isEmpty()) return 0;
        double all = 0;
        for (int i = 0; i < items.size(); i++) {
            ItemStack stack = items.get(i);
            if (stack.isEmpty()) continue;
            // Older versions put the coins between the goods.
            int coin = Economy.coinValue(stack);
            if (coin > 0) till += (double) coin * stack.getCount();
            else {
                double paid = Market.sell(level.getServer(), stack);
                if (paid <= 0) continue;
                write(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), paid);
                all += paid;
            }
            items.set(i, ItemStack.EMPTY);
            setChanged();
        }
        till += all;
        today += all;
        total += all;
        if (all > 0) level.playSound(null, worldPosition, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 0.4F, 1.6F);
        return all;
    }

    private void write(String item, int count, double paid) {
        for (int i = 0; i < ledger.size(); i++) {
            Sale old = ledger.get(i);
            if (!old.item.equals(item)) continue;
            // The same goods go on in one line.
            ledger.remove(i);
            count += old.count;
            paid += old.paid;
            break;
        }
        ledger.addFirst(new Sale(item, count, paid));
        while (ledger.size() > LINES) ledger.removeLast();
    }

    /** What everything in here would bring now. */
    double worth() {
        Map<String, Double> below = new HashMap<>();
        double all = 0;
        for (ItemStack stack : items) all += Market.worth(level.getServer(), stack, below);
        return all;
    }

    // ---- The till ----
    /** Whole spurs. The tiny extra covers rounding when many small sales add up to one. */
    private long spurs() {
        return (long) Math.floor(till + 1e-6);
    }

    /** Empties the till. */
    List<ItemStack> takeAll() {
        return Economy.coins(takeSpurs());
    }

    /** For hoppers, funnels and workers: goods go in, and coins come out. */
    public final IItemHandler machines = new IItemHandler() {
        /** The last slot is the till. */
        @Override
        public int getSlots() {
            return SLOTS + 1;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            if (slot < SLOTS) return items.get(slot);
            List<ItemStack> coins = Economy.coins(spurs());
            return coins.isEmpty() ? ItemStack.EMPTY : coins.getFirst();
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!isItemValid(slot, stack)) return stack;
            ItemStack there = items.get(slot);
            if (!there.isEmpty() && !ItemStack.isSameItemSameComponents(there, stack)) return stack;
            int fits = Math.min(stack.getCount(), stack.getMaxStackSize() - there.getCount());
            if (fits <= 0) return stack;
            if (!simulate) setItem(slot, stack.copyWithCount(there.getCount() + fits));
            return stack.copyWithCount(stack.getCount() - fits);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (slot != SLOTS) return ItemStack.EMPTY;
            ItemStack coins = getStackInSlot(slot);
            ItemStack out = coins.copyWithCount(Math.min(amount, coins.getCount()));
            if (!simulate && !out.isEmpty()) {
                till = Math.max(0, till - (double) out.getCount() * Economy.coinValue(out));
                setChanged();
            }
            return out;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < SLOTS && canPlaceItem(slot, stack);
        }
    };

    // ---- The screen ----
    void owner(UUID player) {
        owner = player;
        setChanged();
    }

    /** The buttons of the screen. */
    boolean press(ServerPlayer player, int button) {
        switch (button) {
            case SellingBinMenu.SELL -> sell();
            case SellingBinMenu.COLLECT -> Economy.give(player, takeSpurs());
            default -> {
                return false;
            }
        }
        return true;
    }

    private long takeSpurs() {
        long spurs = spurs();
        till = Math.max(0, till - spurs);
        setChanged();
        return spurs;
    }

    SellingBinMenu.View view() {
        Map<String, Integer> below = new HashMap<>();
        for (String key : Config.EconomyOptions.sellValues.keySet()) {
            int percent = (int) Math.round(Market.below(level.getServer(), key));
            if (percent > 0) below.put(key, percent);
        }
        return new SellingBinMenu.View(spurs(), (long) worth(), today, total, List.copyOf(ledger), below);
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return new SellingBinMenu(id, inventory, this);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return Economy.value(stack, Config.EconomyOptions.sellValues) > 0;
    }

    // ---- Saving ----
    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
        till = tag.getDouble("credit");
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        today = tag.getDouble("today");
        total = tag.getDouble("total");
        day = tag.contains("day") ? tag.getLong("day") : -1;
        ledger.clear();
        for (Tag one : tag.getList("ledger", Tag.TAG_COMPOUND)) {
            CompoundTag line = (CompoundTag) one;
            ledger.add(new Sale(line.getString("item"), line.getInt("count"), line.getDouble("paid")));
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        tag.putDouble("credit", till);
        if (owner != null) tag.putUUID("owner", owner);
        tag.putDouble("today", today);
        tag.putDouble("total", total);
        tag.putLong("day", day);
        var lines = new ListTag();
        for (Sale sale : ledger) {
            CompoundTag line = new CompoundTag();
            line.putString("item", sale.item);
            line.putInt("count", sale.count);
            line.putDouble("paid", sale.paid);
            lines.add(line);
        }
        tag.put("ledger", lines);
    }

    @Override
    protected Component getDefaultName() {
        return Component.translatable("block.cobblecrown.selling_bin");
    }

    @Override
    protected NonNullList<ItemStack> getItems() {
        return items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    public int getContainerSize() {
        return items.size();
    }
}
