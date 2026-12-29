package cobblecrown;

import cobblecrown.dungeon.Badges;
import cobblecrown.dungeon.Run;
import cobblecrown.economy.Contracts;
import cobblecrown.economy.Market;
import cobblecrown.economy.Shop;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Everything the mod remembers about a world, saved with the overworld. */
public final class FarmData extends SavedData {
    /** One block of a carrier's route. */
    public record Stop(BlockPos pos, boolean take) {}

    /** Watered spots and the day they were watered. */
    public final Map<GlobalPos, Integer> wet = new HashMap<>();
    /** Pokemon UUID to its route. */
    public final Map<UUID, List<Stop>> routes = new HashMap<>();
    /** Altar core to the item IDs on its pedestals ("" for none). */
    public final Map<GlobalPos, String[]> pedestals = new HashMap<>();
    /** Player UUID to the summon item a running ritual has taken. */
    public final Map<UUID, String> rituals = new HashMap<>();
    /** Player UUID to the contracts they have now. */
    public final Map<UUID, Contracts.Round> contracts = new HashMap<>();

    /** Every dungeon gate that stands now. */
    public final List<Run> runs = new ArrayList<>();
    /** Where players in a dungeon go when they leave it. */
    public final Map<UUID, Home> homes = new HashMap<>();

    /** Player UUID to the badges they have. */
    public final Map<UUID, Badges> badges = new HashMap<>();

    /** Goods that were sold a lot, by their key in sell_values. */
    public final Map<String, Market.Glut> market = new HashMap<>();
    /** Player UUID to what the Smith knows about them. */
    public final Map<UUID, Shop.Customer> customers = new HashMap<>();

    public record Home(GlobalPos at, float yaw) {}

    public static FarmData get(MinecraftServer server) {
        return server.overworld()
                .getDataStorage()
                .computeIfAbsent(new Factory<>(FarmData::new, FarmData::read), CobbleCrown.ID);
    }

    private static CompoundTag write(GlobalPos at) {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", at.dimension().location().toString());
        tag.putLong("pos", at.pos().asLong());
        return tag;
    }

    private static GlobalPos readPos(CompoundTag tag) {
        return GlobalPos.of(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("dimension"))),
                BlockPos.of(tag.getLong("pos")));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag wetList = new ListTag();
        wet.forEach((at, day) -> {
            CompoundTag t = write(at);
            t.putInt("day", day);
            wetList.add(t);
        });
        tag.put("wet", wetList);
        ListTag routeList = new ListTag();
        routes.forEach((id, stops) -> {
            CompoundTag t = new CompoundTag();
            t.putUUID("pokemon", id);
            ListTag list = new ListTag();
            stops.forEach(s -> {
                CompoundTag stop = new CompoundTag();
                stop.putLong("pos", s.pos().asLong());
                stop.putBoolean("take", s.take());
                list.add(stop);
            });
            t.put("stops", list);
            routeList.add(t);
        });
        tag.put("routes", routeList);
        ListTag altarList = new ListTag();
        pedestals.forEach((at, items) -> {
            CompoundTag t = write(at);
            ListTag list = new ListTag();
            for (String item : items) list.add(StringTag.valueOf(item));
            t.put("items", list);
            altarList.add(t);
        });
        tag.put("pedestals", altarList);
        CompoundTag ritualTag = new CompoundTag();
        rituals.forEach((id, item) -> ritualTag.putString(id.toString(), item));
        tag.put("rituals", ritualTag);
        CompoundTag contractTag = new CompoundTag();
        contracts.forEach((id, round) -> contractTag.putString(id.toString(), Contracts.GSON.toJson(round)));
        tag.put("contracts", contractTag);
        CompoundTag badgeTag = new CompoundTag();
        badges.forEach((id, one) -> badgeTag.putString(id.toString(), Contracts.GSON.toJson(one)));
        tag.put("badges", badgeTag);
        CompoundTag marketTag = new CompoundTag();
        market.forEach((key, glut) -> marketTag.putString(key, Contracts.GSON.toJson(glut)));
        tag.put("market", marketTag);
        CompoundTag customerTag = new CompoundTag();
        customers.forEach((id, one) -> customerTag.putString(id.toString(), Contracts.GSON.toJson(one)));
        tag.put("customers", customerTag);
        ListTag runList = new ListTag();
        runs.forEach(run -> runList.add(run.save()));
        tag.put("runs", runList);
        CompoundTag homeTag = new CompoundTag();
        homes.forEach((id, home) -> {
            CompoundTag t = write(home.at());
            t.putFloat("yaw", home.yaw());
            homeTag.put(id.toString(), t);
        });
        tag.put("homes", homeTag);
        return tag;
    }

    private static FarmData read(CompoundTag tag, HolderLookup.Provider registries) {
        FarmData data = new FarmData();
        for (Tag t : tag.getList("wet", Tag.TAG_COMPOUND))
            data.wet.put(readPos((CompoundTag) t), ((CompoundTag) t).getInt("day"));
        for (Tag t : tag.getList("routes", Tag.TAG_COMPOUND)) {
            List<Stop> stops = new ArrayList<>();
            for (Tag s : ((CompoundTag) t).getList("stops", Tag.TAG_COMPOUND))
                stops.add(
                        new Stop(BlockPos.of(((CompoundTag) s).getLong("pos")), ((CompoundTag) s).getBoolean("take")));
            data.routes.put(((CompoundTag) t).getUUID("pokemon"), stops);
        }
        for (Tag t : tag.getList("pedestals", Tag.TAG_COMPOUND)) {
            ListTag list = ((CompoundTag) t).getList("items", Tag.TAG_STRING);
            String[] items = new String[list.size()];
            for (int i = 0; i < items.length; i++) items[i] = list.getString(i);
            data.pedestals.put(readPos((CompoundTag) t), items);
        }
        CompoundTag ritualTag = tag.getCompound("rituals");
        for (String id : ritualTag.getAllKeys()) data.rituals.put(UUID.fromString(id), ritualTag.getString(id));
        CompoundTag contractTag = tag.getCompound("contracts");
        for (String id : contractTag.getAllKeys())
            data.contracts.put(
                    UUID.fromString(id), Contracts.GSON.fromJson(contractTag.getString(id), Contracts.Round.class));
        CompoundTag badgeTag = tag.getCompound("badges");
        for (String id : badgeTag.getAllKeys())
            data.badges.put(UUID.fromString(id), Contracts.GSON.fromJson(badgeTag.getString(id), Badges.class));
        CompoundTag marketTag = tag.getCompound("market");
        for (String key : marketTag.getAllKeys())
            data.market.put(key, Contracts.GSON.fromJson(marketTag.getString(key), Market.Glut.class));
        CompoundTag customerTag = tag.getCompound("customers");
        for (String id : customerTag.getAllKeys())
            data.customers.put(
                    UUID.fromString(id), Contracts.GSON.fromJson(customerTag.getString(id), Shop.Customer.class));
        for (Tag t : tag.getList("runs", Tag.TAG_COMPOUND)) data.runs.add(Run.load((CompoundTag) t, registries));
        CompoundTag homeTag = tag.getCompound("homes");
        for (String id : homeTag.getAllKeys())
            data.homes.put(
                    UUID.fromString(id),
                    new Home(
                            readPos(homeTag.getCompound(id)),
                            homeTag.getCompound(id).getFloat("yaw")));
        return data;
    }
}
