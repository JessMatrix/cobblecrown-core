package cobblecrown.altar;

import cobblecrown.Content;
import cobblecrown.FarmData;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Holds the offerings on the pedestals, and what is drawn around the core: the preview, the offerings and the crystal. */
public final class AltarCoreBlockEntity extends BlockEntity implements Clearable {
    /** One item ID for each pedestal, "" for none. */
    private String[] offerings = {};
    /** The types of what is being summoned, or empty. Not saved: a ritual ends when its chunk unloads or the altar moves. */
    private List<String> crystal = List.of();

    private long crystalStart;
    private int crystalTicks;
    private List<Altar.Part> missing = List.of();
    private List<BlockPos> blocked = List.of();
    private long checked = -100;

    public AltarCoreBlockEntity(BlockPos pos, BlockState state) {
        super(Content.ALTAR_ENTITY.get(), pos, state);
    }

    public Altar.Kind kind() {
        return Altar.Kind.of(getBlockState());
    }

    /** Client only: looks at the altar again twice a second. */
    public void refresh() {
        long now = level.getGameTime();
        if (now >= checked && now - checked < 10) return;
        checked = now;
        Altar.Kind kind = kind();
        BlockPos floor = worldPosition.below(kind.coreUp);
        missing = Altar.missing(kind, level, floor);
        blocked = missing.isEmpty() ? List.of() : Altar.obstructions(kind, level, floor);
    }

    public List<Altar.Part> missing() {
        return missing;
    }

    public List<BlockPos> blocked() {
        return blocked;
    }

    // ---- Offerings ----
    public String[] offerings() {
        return offerings.clone();
    }

    public void setOfferings(String[] items) {
        offerings = items.clone();
        changed();
    }

    /** Sable empties the old core like this when it moves an altar onto a ship, so that nothing is doubled. */
    @Override
    public void clearContent() {
        offerings = new String[0];
        setChanged();
    }

    // Older versions kept the offerings outside of the core.
    @Override
    public void onLoad() {
        super.onLoad();
        if (!(level instanceof ServerLevel server)) return;
        FarmData data = FarmData.get(server.getServer());
        String[] old = data.pedestals.remove(GlobalPos.of(server.dimension(), worldPosition));
        if (old == null) return;
        data.setDirty();
        setOfferings(old);
    }

    // ---- Crystal ----
    void startCrystal(List<String> types, int ticks) {
        crystal = types;
        crystalStart = level.getGameTime();
        crystalTicks = ticks;
        changed();
    }

    void stopCrystal() {
        crystal = List.of();
        changed();
    }

    public List<String> crystal() {
        return crystal;
    }

    /** From 0, just begun, to 1, fully grown. */
    public float crystalGrown(float partial) {
        return Math.clamp((level.getGameTime() - crystalStart - 3 + partial) / Math.max(1, crystalTicks - 25), 0, 1);
    }

    // ---- Saving and sending ----
    private void changed() {
        setChanged();
        if (level != null && !level.isClientSide())
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        for (String item : offerings) list.add(StringTag.valueOf(item));
        tag.put("offerings", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        offerings = tag.getList("offerings", Tag.TAG_STRING).stream()
                .map(Tag::getAsString)
                .toArray(String[]::new);
        crystal = tag.getList("crystal", Tag.TAG_STRING).stream()
                .map(Tag::getAsString)
                .toList();
        crystalStart = tag.getLong("crystal_start");
        crystalTicks = tag.getInt("crystal_ticks");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        ListTag types = new ListTag();
        for (String type : crystal) types.add(StringTag.valueOf(type));
        tag.put("crystal", types);
        tag.putLong("crystal_start", crystalStart);
        tag.putInt("crystal_ticks", crystalTicks);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
