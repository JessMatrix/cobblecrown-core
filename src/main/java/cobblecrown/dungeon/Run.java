package cobblecrown.dungeon;

import cobblecrown.Config;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.block.state.BlockState;

/** One gate and the copy of the dungeon behind it, from the moment the gate rises until it is gone. */
public final class Run {
    /** RISE and SINK build and remove the gate layer by layer. CLOSE is the doors swinging shut. */
    public enum Phase {
        RISE,
        OPEN,
        CLOSE,
        SINK
    }

    /** Which part of the dungeon dimension it uses. No two runs share one. */
    public final int slot;

    public final GlobalPos core;
    public final Direction facing;
    Phase phase = Phase.RISE;
    /** Ticks in this phase. */
    int age;
    /** Ticks until the dungeon closes. */
    int left;
    /** Ticks without anybody online inside. */
    int empty;
    /** Whether anybody has gone in yet. */
    boolean entered;
    /** Everyone who has gone in and not come out, even if they are offline. */
    final Set<UUID> inside = new HashSet<>();
    /** Grass, flowers and snow that the gate replaced, and the grass blocks below it, to put back later. */
    final Map<BlockPos, BlockState> before = new HashMap<>();
    /** Stones below the gate where the ground is lower. */
    final Set<BlockPos> foundation = new HashSet<>();
    // ---- What happens inside ----
    /** Key in dungeons.json. */
    String dungeon = "";

    long seed;
    int fights, puzzles;
    /** Rooms with waves of monsters in a badge trial. There, fights are the rooms with a keeper. */
    int combats;
    /** Rooms where players have to stay alive for a while, and rooms to jump through. */
    int survivals, parkours;
    /** How many lost letters are hidden here, and the glyphs of those that were found. */
    int letters;

    final Set<Integer> found = new HashSet<>();
    /** Which note each player finds here. */
    final Map<UUID, String> notes = new HashMap<>();
    /** How many parts of the dungeon are built, counting the hall. */
    int built;
    /** The room to finish next. The boss arena is the last. Past it, the vault is open. */
    int stage;
    /** Whether the fight in that room has begun, which wave it is, and what is still alive. */
    boolean fighting;

    int wave;
    /** How many ticks they have survived in this room. */
    int time;

    final Set<UUID> mobs = new HashSet<>();
    /** Whether the boss has had its death. */
    boolean fallen;

    final Map<UUID, Integer> deaths = new HashMap<>();
    // ---- Only in badge trials ----
    /** The level of its keepers. 0 in a boss dungeon. */
    int level;
    /** The only player who may go in, or null if anyone may. */
    UUID owner;
    /** Who has beaten their keeper in this room, and whose chests open at the end. */
    final Set<UUID> beaten = new HashSet<>(), looters = new HashSet<>();
    /** Ticks for the pause between waves, for mobs that cannot be found, and without anybody in the boss fight. Not saved. */
    int pause, missing, alone;
    /** How far the next part is built. Not saved: it is just built again. */
    int part;
    /** Whether the puzzle has been put back to its start since the world was loaded. */
    boolean ready;

    private Layout layout;

    /** The rooms, or null if this dungeon is no longer in the config. */
    public Layout layout() {
        Config.Dungeon of = Config.dungeon(dungeon, level);
        if (layout == null && of != null) {
            layout = new Layout(slot, of, seed, fights, combats, survivals, parkours, puzzles, letters);
            // Working out the caves takes a while, so the game does not wait for it.
            CompletableFuture.runAsync(layout::carve, Util.backgroundExecutor());
        }
        return layout;
    }

    /** The room to finish next, or null if all are done. */
    public Room room() {
        Layout rooms = layout();
        // A loaded world has its blocks already, but the puzzle still has to be worked out.
        return rooms == null || stage >= rooms.stages.size()
                ? null
                : rooms.stages.get(stage).carve();
    }

    /** The clock on the players' screens. Not saved. */
    final ServerBossEvent clock = new ServerBossEvent(
            Component.literal("Dungeon"), BossEvent.BossBarColor.BLUE, BossEvent.BossBarOverlay.PROGRESS);

    Run(int slot, GlobalPos core, Direction facing, int left) {
        this.slot = slot;
        this.core = core;
        this.facing = facing;
        this.left = left;
    }

    /** How often each player may fail before they have to leave. */
    int attempts() {
        return level > 0 ? Config.badgeRules.attempts() : Config.DungeonOptions.lives;
    }

    /** How many waves the fight in this room has. Always the same for the same room. */
    int waves() {
        return Config.DungeonOptions.wavesMin
                + new Random(seed * 31 + stage * 7919L)
                        .nextInt(Config.DungeonOptions.wavesMax - Config.DungeonOptions.wavesMin + 1);
    }

    /** Decides how many rooms of each kind there are: first the ones every dungeon has, then more of any kind. The last room counts too. */
    void rooms(Random random) {
        Config.Dungeon of = Config.dungeon(dungeon);
        boolean trial = of != null && of.trial() != null;
        Map<String, Integer> least = Config.DungeonOptions.least;
        puzzles = least.getOrDefault("puzzles", 0);
        parkours = least.getOrDefault("parkour", 0);
        // Every room with monsters, however the fight goes.
        int monsters = least.getOrDefault("fights", 0);
        // Only trials have keepers, and no more than there are people in the trial.
        int people = trial ? of.trial().keepers().size() : 0;
        int keepers = Math.min(least.getOrDefault("keepers", 0), people);

        int sum = puzzles + parkours + monsters + keepers;
        int min = Math.max(Config.DungeonOptions.roomsMin, sum + 1);
        int max = Math.max(min, Config.DungeonOptions.roomsMax);
        int total = min + random.nextInt(max - min + 1);
        // Minus one for the last room.
        for (int more = total - 1 - sum; more > 0; more--) {
            int kind = random.nextInt(4);
            if (kind == 3 && keepers >= people) kind = random.nextInt(3);
            switch (kind) {
                case 0 -> puzzles++;
                case 1 -> monsters++;
                case 2 -> parkours++;
                default -> keepers++;
            }
        }
        if (of != null && of.mobs().isEmpty()) {
            puzzles += monsters;
            monsters = 0;
        }

        // One of the fights is about surviving. With many of them, there can be a second.
        if (monsters < 2) survivals = 0;
        else survivals = monsters > 3 && random.nextBoolean() ? 2 : 1;
        // Rooms of the kind FIGHT hold a keeper in a trial, and monsters in a boss dungeon.
        fights = trial ? keepers : monsters - survivals;
        combats = trial ? monsters - survivals : 0;
    }

    public int level() {
        return level;
    }

    public int stage() {
        return stage;
    }

    public Phase phase() {
        return phase;
    }

    public Set<UUID> mobs() {
        return mobs;
    }

    public boolean isInside(UUID player) {
        return inside.contains(player);
    }

    void enter(Phase next) {
        phase = next;
        age = 0;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("slot", slot);
        tag.putString("dungeon", dungeon);
        tag.putLong("seed", seed);
        tag.putInt("fights", fights);
        tag.putInt("puzzles", puzzles);
        tag.putInt("combats", combats);
        tag.putInt("survivals", survivals);
        tag.putInt("parkours", parkours);
        tag.putInt("time", time);
        tag.putInt("letters", letters);
        tag.putIntArray("found", List.copyOf(found));
        CompoundTag read = new CompoundTag();
        notes.forEach((id, note) -> read.putString(id.toString(), note));
        tag.put("notes", read);
        tag.putInt("built", built);
        tag.putInt("stage", stage);
        tag.putBoolean("fighting", fighting);
        tag.putInt("wave", wave);
        tag.putBoolean("fallen", fallen);
        tag.putInt("level", level);
        if (owner != null) tag.putUUID("owner", owner);
        ListTag won = new ListTag(), loot = new ListTag();
        beaten.forEach(id -> won.add(NbtUtils.createUUID(id)));
        looters.forEach(id -> loot.add(NbtUtils.createUUID(id)));
        tag.put("beaten", won);
        tag.put("looters", loot);
        ListTag alive = new ListTag();
        mobs.forEach(id -> alive.add(NbtUtils.createUUID(id)));
        tag.put("mobs", alive);
        CompoundTag died = new CompoundTag();
        deaths.forEach((id, n) -> died.putInt(id.toString(), n));
        tag.put("deaths", died);
        tag.putString("dimension", core.dimension().location().toString());
        tag.putLong("core", core.pos().asLong());
        tag.putString("facing", facing.getName());
        tag.putString("phase", phase.name());
        tag.putInt("age", age);
        tag.putInt("left", left);
        tag.putInt("empty", empty);
        tag.putBoolean("entered", entered);
        ListTag players = new ListTag();
        inside.forEach(id -> players.add(NbtUtils.createUUID(id)));
        tag.put("inside", players);
        ListTag blocks = new ListTag();
        before.forEach((pos, state) -> {
            CompoundTag one = NbtUtils.writeBlockState(state);
            one.putLong("pos", pos.asLong());
            blocks.add(one);
        });
        tag.put("before", blocks);
        tag.putLongArray(
                "foundation", foundation.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }

    public static Run load(CompoundTag tag, HolderLookup.Provider registries) {
        Run run = new Run(
                tag.getInt("slot"),
                GlobalPos.of(
                        ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("dimension"))),
                        BlockPos.of(tag.getLong("core"))),
                Direction.byName(tag.getString("facing")),
                tag.getInt("left"));
        run.dungeon = tag.getString("dungeon");
        run.seed = tag.getLong("seed");
        run.fights = tag.getInt("fights");
        run.puzzles = tag.getInt("puzzles");
        run.combats = tag.getInt("combats");
        run.survivals = tag.getInt("survivals");
        run.parkours = tag.getInt("parkours");
        run.time = tag.getInt("time");
        run.letters = tag.getInt("letters");
        for (int glyph : tag.getIntArray("found")) run.found.add(glyph);
        CompoundTag read = tag.getCompound("notes");
        for (String id : read.getAllKeys()) run.notes.put(UUID.fromString(id), read.getString(id));
        run.built = tag.getInt("built");
        run.stage = tag.getInt("stage");
        run.fighting = tag.getBoolean("fighting");
        run.wave = tag.getInt("wave");
        run.fallen = tag.getBoolean("fallen");
        run.level = tag.getInt("level");
        if (tag.hasUUID("owner")) run.owner = tag.getUUID("owner");
        for (Tag id : tag.getList("beaten", Tag.TAG_INT_ARRAY)) run.beaten.add(NbtUtils.loadUUID(id));
        for (Tag id : tag.getList("looters", Tag.TAG_INT_ARRAY)) run.looters.add(NbtUtils.loadUUID(id));
        for (Tag id : tag.getList("mobs", Tag.TAG_INT_ARRAY)) run.mobs.add(NbtUtils.loadUUID(id));
        CompoundTag died = tag.getCompound("deaths");
        for (String id : died.getAllKeys()) run.deaths.put(UUID.fromString(id), died.getInt(id));
        run.phase = Phase.valueOf(tag.getString("phase"));
        run.age = tag.getInt("age");
        run.empty = tag.getInt("empty");
        run.entered = tag.getBoolean("entered");
        for (Tag id : tag.getList("inside", Tag.TAG_INT_ARRAY)) run.inside.add(NbtUtils.loadUUID(id));
        var blocks = registries.lookupOrThrow(Registries.BLOCK);
        for (Tag one : tag.getList("before", Tag.TAG_COMPOUND))
            run.before.put(
                    BlockPos.of(((CompoundTag) one).getLong("pos")),
                    NbtUtils.readBlockState(blocks, (CompoundTag) one));
        for (long pos : tag.getLongArray("foundation")) run.foundation.add(BlockPos.of(pos));
        return run;
    }
}
