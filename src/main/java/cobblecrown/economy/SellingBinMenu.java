package cobblecrown.economy;

import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.Content;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** The slots of the Selling Bin. Its buttons have these numbers. */
public final class SellingBinMenu extends AbstractContainerMenu {
    public static final int SELL = 0, COLLECT = 1;
    /** Where the slots are on the screen. */
    public static final int LEFT = 9, GOODS = 21, INVENTORY = 121, HOTBAR = 179;

    /** What the screen shows besides the slots.
     *  @param below how many percent below the full price goods are now, by their key in sell_values */
    public record View(
            long till,
            long worth,
            double today,
            double total,
            List<SellingBinBlockEntity.Sale> ledger,
            Map<String, Integer> below) {}

    private final Container goods;
    private final Player player;
    private int ticks;
    /** On the client: what the server sent last. */
    public View view = new View(0, 0, 0, 0, List.of(), Map.of());

    /** On the client. */
    public SellingBinMenu(int id, Inventory inventory) {
        this(id, inventory, new SimpleContainer(SellingBinBlockEntity.SLOTS));
    }

    SellingBinMenu(int id, Inventory inventory, Container goods) {
        super(Content.SELLING_BIN_MENU.get(), id);
        this.goods = goods;
        player = inventory.player;
        for (int i = 0; i < SellingBinBlockEntity.SLOTS; i++)
            addSlot(new Slot(goods, i, LEFT + i % 9 * 18, GOODS + i / 9 * 18) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return sellable(stack);
                }
            });
        for (int i = 0; i < 27; i++) addSlot(new Slot(inventory, 9 + i, LEFT + i % 9 * 18, INVENTORY + i / 9 * 18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, LEFT + i * 18, HOTBAR));
    }

    private boolean sellable(ItemStack stack) {
        return Economy.value(
                        stack, player.level().isClientSide() ? ConfigSync.sellValues : Config.EconomyOptions.sellValues)
                > 0;
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        return player instanceof ServerPlayer server
                && goods instanceof SellingBinBlockEntity bin
                && bin.press(server, button);
    }

    /** Runs every tick on the server while the screen is open. */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (ticks++ % 5 != 0 || !(player instanceof ServerPlayer server)) return;
        if (goods instanceof SellingBinBlockEntity bin && server.connection.hasChannel(ConfigSync.BinView.TYPE)) {
            View now = bin.view();
            if (!now.equals(view)) {
                view = now;
                PacketDistributor.sendToPlayer(server, new ConfigSync.BinView(containerId, Contracts.GSON.toJson(now)));
            }
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        int own = SellingBinBlockEntity.SLOTS;
        if (index < own ? !moveItemStackTo(stack, own, slots.size(), true) : !moveItemStackTo(stack, 0, own, false))
            return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }

    @Override
    public boolean stillValid(Player player) {
        return goods.stillValid(player);
    }
}
