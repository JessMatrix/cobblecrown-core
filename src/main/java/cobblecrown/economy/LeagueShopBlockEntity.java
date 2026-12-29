package cobblecrown.economy;

import cobblecrown.Config;
import cobblecrown.Content;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** The middle of the stall. Players see the Smith and today's deals here, which the client draws. */
public final class LeagueShopBlockEntity extends BlockEntity {
    /** How long the Smith swings his hammer after a sale, in ticks. */
    private static final int SWING = 24;

    private List<String> deals = List.of();
    private int ticks, swing, away;
    /** On the client: where he looks, which follows the player slowly. */
    private float yaw, pitch, wantedYaw, wantedPitch;

    public LeagueShopBlockEntity(BlockPos pos, BlockState state) {
        super(Content.LEAGUE_SHOP_ENTITY.get(), pos, state);
    }

    void tick() {
        ticks++;
        if (swing > 0) swing--;
        if (away > 0) away--;
        yaw += (wantedYaw - yaw) * 0.25F;
        pitch += (wantedPitch - pitch) * 0.25F;
        if (level.isClientSide() || ticks % 40 != 1) return;
        List<String> now =
                Shop.deals(level.getServer()).stream().map(Config.Good::item).toList();
        if (now.equals(deals)) return;
        deals = now;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    public boolean triggerEvent(int id, int data) {
        if (id == Shop.SOLD) swing = SWING;
        else if (id == Shop.LEAVES) away = data * 20;
        else return super.triggerEvent(id, data);
        return true;
    }

    /** Whether he remembered somewhere he had to be. He comes back. */
    public boolean away() {
        return away > 0;
    }

    // ---- For the client ----
    public void look(float yaw, float pitch) {
        wantedYaw = yaw;
        wantedPitch = pitch;
    }

    public float headYaw() {
        return yaw;
    }

    public float headPitch() {
        return pitch;
    }

    /** What lies on the counter. */
    public List<ItemStack> wares() {
        return deals.stream().map(id -> Config.stack(id, 1)).toList();
    }

    /** From 0 to 1 and back for each of two blows, for the arm. */
    public float swing(float partial) {
        return swing <= 0 ? 0 : (SWING - swing + partial) % (SWING / 2F) / (SWING / 2F);
    }

    public float age(float partial) {
        return ticks + partial;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        ListTag list = new ListTag();
        deals.forEach(id -> list.add(StringTag.valueOf(id)));
        tag.put("deals", list);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        List<String> list = new ArrayList<>();
        for (Tag one : tag.getList("deals", Tag.TAG_STRING)) list.add(one.getAsString());
        deals = list;
    }
}
