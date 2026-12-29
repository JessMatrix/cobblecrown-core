package cobblecrown.altar;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.Content;
import cobblecrown.FarmData;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Legendary Altar summons every legendary in legends.json, and the smaller Pity Altar every other Pokemon in pity.json.
 * The summon item goes on the core and the offerings on the pedestals. Both altars work the same way.
 */
public final class Altar {
    /** A block of the structure, by ID, measured from the middle of the floor. */
    public record Part(int x, int y, int z, String block) {}

    private record Column(int x, int z) {}
    /** A box of the crystal: the height of its middle above the lower tip, and its size. */
    public record Piece(String block, double y, double width, double height) {}
    /** @param first when packing up was first asked for, @param last the latest click, to ignore a held button */
    private record Click(GlobalPos core, long first, long last) {}

    private static final String FLOOR = "minecraft:polished_deepslate",
            BRICK = "minecraft:deepslate_tiles",
            STEP = "minecraft:deepslate_tile_slab",
            TRIM = "minecraft:gold_block",
            PEDESTAL = CobbleCrown.ID + ":altar_pedestal";
    /** One of the two altars: its shape and what it summons. Everything is measured from the middle of the floor. */
    public static final class Kind {
        public final String title;
        /** The core belongs this far above the floor. Players place it at that height themselves. */
        public final int coreUp;

        public final int height;
        final double radius;
        final Column[] pedestals;
        /** Distance of the gem spikes from the middle, and the heights they take turns in. */
        final int spikes, tall, low;
        /** Height of the crystal's lower tip above the core, and the crystal's size. */
        public final double crystalUp, crystalSize;

        final List<Column> columns;
        /** Every block of the altar except the core. */
        public final List<Part> structure;
        /** The structure turned by 0, 90, 180 and 270 degrees: a ship can be put down in another direction than it was built in. */
        final List<List<Part>> turned = new ArrayList<>();

        private final List<Map<BlockPos, String>> bySpot = new ArrayList<>();

        Kind(
                String title,
                int coreUp,
                int height,
                double radius,
                int spikes,
                int tall,
                int low,
                double crystalUp,
                double crystalSize,
                int[][] pedestals) {
            this.title = title;
            this.coreUp = coreUp;
            this.height = height;
            this.radius = radius;
            this.spikes = spikes;
            this.tall = tall;
            this.low = low;
            this.crystalUp = crystalUp;
            this.crystalSize = crystalSize;
            this.pedestals =
                    Arrays.stream(pedestals).map(p -> new Column(p[0], p[1])).toArray(Column[]::new);
            columns = Altar.columns(radius);
            structure = List.copyOf(coreUp == 3 ? legendStructure(this) : pityStructure(this));
            for (int turn = 0; turn < 4; turn++) {
                int by = turn;
                List<Part> parts = structure.stream()
                        .map(p -> {
                            Column at = Altar.turn(new Column(p.x, p.z), by);
                            return new Part(at.x, p.y, at.z, p.block);
                        })
                        .toList();
                turned.add(parts);
                bySpot.add(parts.stream()
                        .collect(Collectors.toUnmodifiableMap(p -> new BlockPos(p.x, p.y, p.z), Part::block)));
            }
        }

        public Block core() {
            return this == LEGEND ? Content.ALTAR.get() : Content.PITY_ALTAR.get();
        }

        public int pedestalCount() {
            return pedestals.length;
        }

        /** Where the item on a pedestal floats, measured from the lower corner of the core. */
        public Vec3 itemSpot(int slot) {
            return new Vec3(pedestals[slot].x + 0.5, 2.45 - coreUp, pedestals[slot].z + 0.5);
        }

        /** The pedestal's block, measured from the core. */
        public BlockPos pedestalSpot(int slot) {
            return new BlockPos(pedestals[slot].x, 1 - coreUp, pedestals[slot].z);
        }

        /** The kind of altar this block is the core of, or null. */
        public static Kind of(BlockState state) {
            return state.is(Content.ALTAR.get()) ? LEGEND : state.is(Content.PITY_ALTAR.get()) ? PITY : null;
        }

        Map<String, Config.Legend> summons() {
            return this == LEGEND ? Config.AltarOptions.legends : Config.PityOptions.pity.legends();
        }

        boolean consumes() {
            return this == LEGEND ? Config.AltarOptions.consumeSummonItem : Config.PityOptions.consume;
        }

        boolean neverDespawn() {
            return this == LEGEND ? Config.AltarOptions.neverDespawn : Config.PityOptions.neverDespawn;
        }

        boolean announce() {
            return this == LEGEND ? Config.AltarOptions.announce : Config.PityOptions.announce;
        }

        boolean lightning() {
            return this == LEGEND ? Config.AltarOptions.lightning : Config.PityOptions.lightning;
        }
    }

    public static final Kind LEGEND = new Kind("Legendary Altar", 3, 8, 14.4, 11, 7, 5, 19.2, 1, new int[][] {
        {6, 0}, {4, 4}, {0, 6}, {-4, 4}, {-6, 0}, {-4, -4}, {0, -6}, {4, -4}, {6, 3}, {3, 6}, {-3, 6}, {-6, 3},
        {-6, -3}, {-3, -6}, {3, -6}, {6, -3}
    });
    public static final Kind PITY = new Kind("Pity Altar", 2, 5, 9.4, 7, 4, 2, 7, 0.5, new int[][] {
        {4, 0}, {3, 3}, {0, 4}, {-3, 3}, {-4, 0}, {-3, -3}, {0, -4}, {3, -3}
    });
    private static final List<Kind> KINDS = List.of(LEGEND, PITY);

    private static final Map<String, String> TYPE_GLASS = Map.ofEntries(
            Map.entry("normal", "white"),
            Map.entry("fire", "orange"),
            Map.entry("water", "blue"),
            Map.entry("grass", "green"),
            Map.entry("electric", "yellow"),
            Map.entry("ice", "light_blue"),
            Map.entry("fighting", "red"),
            Map.entry("poison", "purple"),
            Map.entry("ground", "brown"),
            Map.entry("flying", "cyan"),
            Map.entry("psychic", "magenta"),
            Map.entry("bug", "lime"),
            Map.entry("rock", "brown"),
            Map.entry("ghost", "purple"),
            Map.entry("dragon", "blue"),
            Map.entry("dark", "black"),
            Map.entry("steel", "light_gray"),
            Map.entry("fairy", "pink"));
    /** Entities that older versions showed the crystal and the offerings with. */
    private static final Set<String> OLD_TAGS = Set.of("cobblecrown_altar_crystal", "cobblecrown_altar_item");

    private static final class Ritual {
        final Kind kind;
        final Config.Legend legend;
        final ServerLevel level;
        final BlockPos core;
        final UUID player;
        int age;

        Ritual(Kind kind, Config.Legend legend, ServerLevel level, BlockPos core, UUID player) {
            this.kind = kind;
            this.legend = legend;
            this.level = level;
            this.core = core;
            this.player = player;
        }
    }

    private static final List<Ritual> rituals = new ArrayList<>();
    private static final Map<UUID, Click> packUpClicks = new HashMap<>();

    private Altar() {}

    // ---- Structure ----
    private static List<Column> columns(double radius) {
        List<Column> columns = new ArrayList<>();
        int far = (int) radius;
        for (int x = -far; x <= far; x++)
            for (int z = -far; z <= far; z++) if (Math.sqrt(x * x + z * z) <= radius) columns.add(new Column(x, z));
        return List.copyOf(columns);
    }

    // Rounds halves away from zero, so the circle is even on all sides.
    private static int round(double n) {
        return (int) (n < 0 ? -Math.round(-n) : Math.round(n));
    }

    private static Column ringSpot(int index, int radius) {
        double angle = index * Math.PI * 2 / Config.TYPES.size();
        return new Column(round(Math.cos(angle) * radius), round(Math.sin(angle) * radius));
    }

    private static Column turn(Column c, int turn) {
        for (int i = 0; i < turn; i++) c = new Column(-c.z, c.x);
        return c;
    }

    /** Which way round the altar at this place stands, told by the gems of its spikes. */
    private static int turnOf(Kind kind, Level level, BlockPos floor) {
        int best = 0, most = 0;
        for (int turn = 0; turn < 4; turn++) {
            int right = 0;
            for (int i = 0; i < Config.TYPES.size(); i++) {
                Column at = turn(ringSpot(i, kind.spikes), turn);
                if (isPart(level.getBlockState(floor.offset(at.x, 1, at.z)), gem(Config.TYPES.get(i)))) right++;
            }
            if (right > most) {
                best = turn;
                most = right;
            }
        }
        return best;
    }

    private static List<Part> parts(Kind kind, Level level, BlockPos floor) {
        return kind.turned.get(turnOf(kind, level, floor));
    }

    private static String gem(String type) {
        return "cobblemon:" + type + "_gem_block";
    }

    private static List<Part> legendStructure(Kind kind) {
        List<Part> parts = new ArrayList<>();
        Map<Column, String> floor = new HashMap<>();
        // Coloured tiles pointing from each spike towards the pedestals.
        for (int i = 0; i < Config.TYPES.size(); i++)
            for (int r = 8; r <= 9; r++) floor.put(ringSpot(i, r), gem(Config.TYPES.get(i)));
        for (int i = 0; i < 8; i++) floor.put(kind.pedestals[i], TRIM);
        for (Column c : kind.columns) {
            double r = Math.sqrt(c.x * c.x + c.z * c.z);
            int far = Math.max(Math.abs(c.x), Math.abs(c.z));
            parts.add(new Part(c.x, 0, c.z, r > 13.4 ? STEP : r > 12.4 ? TRIM : floor.getOrDefault(c, FLOOR)));
            if (r <= 3.3) parts.add(new Part(c.x, 1, c.z, BRICK));
            else if (r <= 4.3) parts.add(new Part(c.x, 1, c.z, STEP));
            if (far <= 1) parts.add(new Part(c.x, 2, c.z, BRICK));
            else if (far == 2) parts.add(new Part(c.x, 2, c.z, STEP));
        }
        for (Column p : kind.pedestals) parts.add(new Part(p.x, 1, p.z, PEDESTAL));
        for (int i = 0; i < Config.TYPES.size(); i++) {
            String type = Config.TYPES.get(i);
            Column at = ringSpot(i, kind.spikes);
            boolean tall = i % 2 == 0;
            int height = tall ? kind.tall : kind.low, side = tall ? 3 : 2;
            for (int y = 1; y <= height; y++) parts.add(new Part(at.x, y, at.z, gem(type)));
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
                for (int y = 1; y <= side; y++) parts.add(new Part(at.x + d[0], y, at.z + d[1], gem(type)));
        }
        return parts;
    }

    // The same look in small: one step up to the core, and slim spikes.
    private static List<Part> pityStructure(Kind kind) {
        List<Part> parts = new ArrayList<>();
        Map<Column, String> floor = new HashMap<>();
        for (int i = 0; i < Config.TYPES.size(); i++) floor.put(ringSpot(i, 6), gem(Config.TYPES.get(i)));
        for (Column p : kind.pedestals) floor.put(p, TRIM);
        for (Column c : kind.columns) {
            double r = Math.sqrt(c.x * c.x + c.z * c.z);
            int far = Math.max(Math.abs(c.x), Math.abs(c.z));
            parts.add(new Part(c.x, 0, c.z, r > 8.5 ? STEP : r > 7.7 ? TRIM : floor.getOrDefault(c, FLOOR)));
            if (far <= 1) parts.add(new Part(c.x, 1, c.z, BRICK));
            else if (r <= 2.3) parts.add(new Part(c.x, 1, c.z, STEP));
        }
        for (Column p : kind.pedestals) parts.add(new Part(p.x, 1, p.z, PEDESTAL));
        for (int i = 0; i < Config.TYPES.size(); i++) {
            Column at = ringSpot(i, kind.spikes);
            for (int y = 1; y <= (i % 2 == 0 ? kind.tall : kind.low); y++)
                parts.add(new Part(at.x, y, at.z, gem(Config.TYPES.get(i))));
        }
        return parts;
    }

    /** Parts that are not in place yet, from the floor up. */
    public static List<Part> missing(Kind kind, Level level, BlockPos floor) {
        return parts(kind, level, floor).stream()
                .filter(p -> !isPlaced(level, floor, p))
                .sorted(Comparator.comparingInt(Part::y))
                .toList();
    }

    public static boolean complete(Level level, BlockPos core) {
        Kind kind = Kind.of(level.getBlockState(core));
        if (kind == null) return false;
        BlockPos floor = core.below(kind.coreUp);
        return parts(kind, level, floor).stream().allMatch(p -> isPlaced(level, floor, p));
    }

    private static boolean isPlaced(Level level, BlockPos floor, Part p) {
        return isPart(level.getBlockState(floor.offset(p.x, p.y, p.z)), p.block);
    }

    // Steps are lower slabs. An upper or double slab is a wrong block.
    private static boolean isPart(BlockState state, String block) {
        return state.is(Content.altarBlock(block))
                && (!state.hasProperty(SlabBlock.TYPE) || state.getValue(SlabBlock.TYPE) == SlabType.BOTTOM);
    }

    /** How many of each item these parts take. */
    public static Map<Item, Integer> items(List<Part> parts) {
        Map<Item, Integer> items = new LinkedHashMap<>();
        for (Part p : parts) items.merge(Content.altarBlock(p.block).asItem(), 1, Integer::sum);
        return items;
    }

    /** Everything in the altar's space that is neither air nor a correct part, even grass or water. */
    public static List<BlockPos> obstructions(Kind kind, Level level, BlockPos floor) {
        List<BlockPos> found = new ArrayList<>();
        Map<BlockPos, String> bySpot = kind.bySpot.get(turnOf(kind, level, floor));
        for (Column c : kind.columns) {
            for (int y = 0; y <= kind.height; y++) {
                BlockPos pos = floor.offset(c.x, y, c.z);
                BlockState state = level.getBlockState(pos);
                if (state.isAir() || (c.x == 0 && c.z == 0 && y == kind.coreUp && state.is(kind.core()))) continue;
                String part = bySpot.get(new BlockPos(c.x, y, c.z));
                if (part == null || !isPart(state, part)) found.add(pos);
            }
        }
        return found;
    }

    /** Places every missing part from the player's inventory. All or nothing, and never over another block. */
    private static void autoBuild(Kind kind, ServerLevel level, BlockPos core, Player player) {
        BlockPos floor = core.below(kind.coreUp);
        List<Part> missing = missing(kind, level, floor);
        if (!Config.AltarOptions.autoBuild) {
            say(player, "Building it all at once is turned off. " + missing.size() + " blocks are still missing.");
            return;
        }
        if (!player.mayBuild()) return;
        List<BlockPos> blocked = obstructions(kind, level, floor);
        if (!blocked.isEmpty()) {
            blocked.stream()
                    .limit(200)
                    .forEach(pos -> level.sendParticles(
                            ParticleTypes.FLAME,
                            pos.getX() + 0.5,
                            pos.getY() + 0.5,
                            pos.getZ() + 0.5,
                            4,
                            0.2,
                            0.2,
                            0.2,
                            0));
            say(
                    player,
                    "Nothing was built. " + blocked.size() + (blocked.size() == 1 ? " block is" : " blocks are")
                            + " in the way (marked with flames). Grass, flowers and snow count too.");
            return;
        }
        if (Config.AltarOptions.autoBuildNeedsBlocks && !player.isCreative()) {
            Map<Item, Integer> needed = items(missing);
            Map<String, Integer> lacking = new LinkedHashMap<>();
            needed.forEach((item, n) -> {
                int have = player.getInventory().countItem(item);
                if (have < n) lacking.put(id(new ItemStack(item)), n - have);
            });
            if (!lacking.isEmpty()) {
                say(player, "Nothing was built. You still need " + list(lacking) + ".");
                return;
            }
            needed.forEach((item, n) -> player.getInventory()
                    .clearOrCountMatchingItems(s -> s.is(item), n, player.inventoryMenu.getCraftSlots()));
            player.containerMenu.broadcastChanges();
        }
        List<LivingEntity> inside = level.getEntitiesOfClass(
                LivingEntity.class,
                new AABB(floor).inflate((int) kind.radius, 0, (int) kind.radius).expandTowards(0, kind.height, 0));
        // A small ship only gets more room when something is placed at its edge, so the first tries can fail there.
        List<Part> failed = missing;
        for (int left = Integer.MAX_VALUE; !failed.isEmpty() && failed.size() < left; ) {
            left = failed.size();
            for (Part p : failed)
                level.setBlock(
                        floor.offset(p.x, p.y, p.z), Content.altarBlock(p.block).defaultBlockState(), Block.UPDATE_ALL);
            failed = failed.stream().filter(p -> !isPlaced(level, floor, p)).toList();
        }
        // Whatever still could not be placed is given back.
        if (!failed.isEmpty() && Config.AltarOptions.autoBuildNeedsBlocks && !player.isCreative())
            give(player, items(failed));
        // Everyone stays where they are. Only those now stuck in a block are lifted on top of it.
        for (LivingEntity entity : inside) {
            double up = 0;
            while (up <= kind.height + 1
                    && !level.noCollision(entity, entity.getBoundingBox().move(0, up, 0))) up += 0.5;
            if (up > 0) entity.teleportTo(entity.getX(), Math.floor((entity.getY() + up) * 2) / 2, entity.getZ());
        }
        level.sendParticles(
                ParticleTypes.END_ROD, floor.getX() + 0.5, floor.getY() + 4, floor.getZ() + 0.5, 300, 6, 2, 6, 0.05);
        say(player, failed.isEmpty() ? "The altar is finished." : failed.size() + " blocks could not be placed here.");
    }

    /** The core is about to go: its offerings drop. The other blocks stay where the players put them. */
    static void coreRemoved(ServerLevel level, BlockPos core) {
        if (!(level.getBlockEntity(core) instanceof AltarCoreBlockEntity entity)) return;
        for (String item : entity.offerings())
            if (!item.isEmpty()) Block.popResource(level, core, Config.stack(item, 1));
        entity.clearContent();
    }

    static void pedestalRemoved(ServerLevel level, BlockPos pos) {
        for (Kind kind : KINDS)
            for (int slot = 0; slot < kind.pedestals.length; slot++) {
                BlockPos core = pos.offset(-kind.pedestals[slot].x, kind.coreUp - 1, -kind.pedestals[slot].z);
                if (!level.isLoaded(core) || !level.getBlockState(core).is(kind.core())) continue;
                String[] contents = contents(kind, level, core);
                if (contents[slot].isEmpty()) continue;
                Block.popResource(level, pos, Config.stack(contents[slot], 1));
                contents[slot] = "";
                write(level, core, contents);
            }
    }

    // ---- Pedestals ----
    // One item ID for each pedestal, kept in the core. So they move along when the altar becomes part of a ship.
    public static String[] contents(Kind kind, Level level, BlockPos core) {
        String[] items =
                level.getBlockEntity(core) instanceof AltarCoreBlockEntity entity ? entity.offerings() : new String[0];
        String[] all = new String[kind.pedestals.length];
        for (int slot = 0; slot < all.length; slot++) all[slot] = slot < items.length ? items[slot] : "";
        return all;
    }

    public static void write(Level level, BlockPos core, String[] items) {
        if (level.getBlockEntity(core) instanceof AltarCoreBlockEntity entity) entity.setOfferings(items);
    }

    static void usePedestal(ServerLevel level, BlockPos pos, Player player, ItemStack held) {
        for (Kind kind : KINDS)
            for (int slot = 0; slot < kind.pedestals.length; slot++) {
                BlockPos core = pos.offset(-kind.pedestals[slot].x, kind.coreUp - 1, -kind.pedestals[slot].z);
                if (!level.getBlockState(core).is(kind.core())) continue;
                if (ritualAt(level, core)) {
                    say(player, "The offerings are bound to the ritual.");
                    return;
                }
                String[] contents = contents(kind, level, core);
                if (!contents[slot].isEmpty()) {
                    ItemStack back = Config.stack(contents[slot], 1);
                    contents[slot] = "";
                    write(level, core, contents);
                    ItemHandlerHelper.giveItemToPlayer(player, back);
                } else {
                    if (held.isEmpty()) return;
                    String id = id(held);
                    if (kind.summons().values().stream()
                            .noneMatch(l -> l.offerings().contains(id))) {
                        say(
                                player,
                                (kind == LEGEND ? "No legendary asks for " : "No Pokémon asks for ")
                                        + held.getHoverName().getString() + ".");
                        return;
                    }
                    // Only the item ID is saved, so renamed or modified items are refused rather than changed.
                    if (!held.getComponentsPatch().isEmpty()) {
                        say(player, "Only plain, unmodified items can be offered.");
                        return;
                    }
                    contents[slot] = id;
                    write(level, core, contents);
                    held.consume(1, player);
                }
                return;
            }
    }

    // ---- Using the core ----
    static void useCore(ServerLevel level, BlockPos core, Player user, ItemStack held) {
        // Rituals are paid back to their player, so machines cannot start one.
        if (!(user instanceof ServerPlayer player) || user instanceof FakePlayer) return;
        Kind kind = Kind.of(level.getBlockState(core));
        if (kind == null) return;
        if (ritualAt(level, core)) {
            say(player, "The ritual is already under way.");
            return;
        }
        boolean complete = complete(level, core);
        if (player.isShiftKeyDown() && (held.isEmpty() || !complete)) {
            // A held button clicks every few ticks. That must not build and then pack up again.
            GlobalPos key = GlobalPos.of(level.dimension(), core.immutable());
            long now = level.getGameTime();
            Click before = packUpClicks.get(player.getUUID());
            if (before != null && before.core.equals(key) && now - before.last < 8) {
                packUpClicks.put(player.getUUID(), new Click(key, before.first, now));
            } else if (complete) {
                packUp(kind, level, core, player);
            } else {
                packUpClicks.put(player.getUUID(), new Click(key, -1, now));
                autoBuild(kind, level, core, player);
            }
            return;
        }
        Map<String, Integer> placed = count(List.of(contents(kind, level, core)));
        Config.Legend legend = kind.summons().values().stream()
                .filter(l -> l.item().equals(id(held)))
                .findFirst()
                .orElse(null);
        if (legend == null) {
            if (player.connection.hasChannel(ConfigSync.OpenAltar.TYPE))
                PacketDistributor.sendToPlayer(
                        player, new ConfigSync.OpenAltar(core.immutable(), List.of(contents(kind, level, core))));
            return;
        }
        if (!complete) {
            say(
                    player,
                    "The altar is not finished: "
                            + missing(kind, level, core.below(kind.coreUp)).size() + " blocks are missing.");
            return;
        }
        Map<String, Integer> needed = count(legend.offerings());
        Map<String, Integer> missing = minus(needed, placed), extra = minus(placed, needed);
        if (!missing.isEmpty() || !extra.isEmpty()) {
            say(
                    player,
                    (missing.isEmpty() ? "" : legend.name() + " still needs " + list(missing) + " on the pedestals. ")
                            + (extra.isEmpty() ? "" : "Take away " + list(extra) + "."));
            return;
        }
        if (Config.AltarOptions.requireCaught) {
            var dex = Cobblemon.playerDataManager.getPokedexData(player);
            String uncaught = legend.caught().stream()
                    .filter(s ->
                            dex.getHighestKnowledgeForSpecies(ResourceLocation.fromNamespaceAndPath("cobblemon", s))
                                    != PokedexEntryProgress.OWNED)
                    .map(s -> Config.speciesName(Config.AltarOptions.legends, s))
                    .collect(Collectors.joining(", "));
            if (!uncaught.isEmpty()) {
                say(player, "You must first have caught " + uncaught + ".");
                return;
            }
        }
        if (Config.AltarOptions.requireWhen && !isTime(level, legend.when())) {
            say(player, legend.name() + " answers only " + Config.WHEN.get(legend.when()) + ".");
            return;
        }
        FarmData data = FarmData.get(level.getServer());
        if (data.rituals.containsKey(player.getUUID())
                || rituals.stream().anyMatch(r -> r.player.equals(player.getUUID()))) {
            say(player, "Finish your other ritual first.");
            return;
        }
        if (kind.consumes() && !player.isCreative()) {
            data.rituals.put(player.getUUID(), id(held));
            data.setDirty();
            held.shrink(1);
        }
        Ritual ritual = new Ritual(kind, legend, level, core.immutable(), player.getUUID());
        rituals.add(ritual);
        if (level.getBlockEntity(core) instanceof AltarCoreBlockEntity entity)
            entity.startCrystal(legend.types(), Config.AltarOptions.ritualTicks);
    }

    private static void packUp(Kind kind, ServerLevel level, BlockPos core, Player player) {
        GlobalPos key = GlobalPos.of(level.dimension(), core.immutable());
        long now = level.getGameTime();
        Click before = packUpClicks.remove(player.getUUID());
        if (before == null
                || !before.core.equals(key)
                || before.first < 0
                || now - before.first > Config.AltarOptions.packUpSeconds * 20L) {
            packUpClicks.put(player.getUUID(), new Click(key, now, now));
            say(
                    player,
                    "Sneak + right-click again within " + Config.AltarOptions.packUpSeconds
                            + " seconds to pack up the whole altar.");
            return;
        }
        if (!player.mayBuild()) return;
        List<Part> parts = parts(kind, level, core.below(kind.coreUp));
        // The core goes first, so its offerings drop only once.
        level.setBlock(core, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        // From the top down.
        for (Part p : parts.stream()
                .sorted(Comparator.comparingInt(Part::y).reversed())
                .toList())
            level.setBlock(core.offset(p.x, p.y - kind.coreUp, p.z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        if (!player.isCreative()) {
            ItemHandlerHelper.giveItemToPlayer(player, new ItemStack(kind.core()));
            give(player, items(kind.structure));
        }
        say(player, "The altar has been packed up.");
    }

    private static void give(Player player, Map<Item, Integer> items) {
        items.forEach((item, n) -> {
            for (int left = n; left > 0; left -= item.getDefaultMaxStackSize())
                ItemHandlerHelper.giveItemToPlayer(
                        player, new ItemStack(item, Math.min(left, item.getDefaultMaxStackSize())));
        });
    }

    private static boolean isTime(Level level, String when) {
        return switch (when) {
            case "day" -> level.isDay();
            case "night" -> level.isNight();
            case "clear_day" -> level.isDay() && !level.isRaining();
            case "clear_night" -> level.isNight() && !level.isRaining();
            case "rain" -> level.isRaining();
            case "thunder" -> level.isThundering();
            case "full_moon" -> level.isNight() && level.getMoonPhase() == 0;
            case "new_moon" -> level.isNight() && level.getMoonPhase() == 4;
            default -> true;
        };
    }

    // ---- Effigies ----
    /** Asked for on the altar's screen: turns a blank effigy and souls from the player's inventory into this Pokemon's effigy. */
    public static void shape(ServerPlayer player, BlockPos core, String key) {
        ServerLevel level = player.serverLevel();
        if (!player.canInteractWithBlock(core, 4) || Kind.of(level.getBlockState(core)) != PITY) return;
        Config.Legend pokemon = PITY.summons().get(key);
        ItemStack effigy = pokemon == null ? ItemStack.EMPTY : Config.stack(pokemon.item(), 1);
        if (effigy.isEmpty()) return;
        if (!complete(level, core)) {
            say(player, "Finish the altar first.");
            return;
        }
        if (!player.isCreative()) {
            Map<String, Integer> cost = Config.PityOptions.pity.shaping().get(key), lacking = new LinkedHashMap<>();
            cost.forEach((id, n) -> {
                int have = player.getInventory().countItem(Config.item(id));
                if (have < n) lacking.put(id, n - have);
            });
            if (!lacking.isEmpty()) {
                say(player, "You still need " + list(lacking) + ".");
                return;
            }
            cost.forEach((id, n) -> player.getInventory()
                    .clearOrCountMatchingItems(s -> s.is(Config.item(id)), n, player.inventoryMenu.getCraftSlots()));
            player.containerMenu.broadcastChanges();
        }
        ItemHandlerHelper.giveItemToPlayer(player, effigy);
        level.sendParticles(
                ParticleTypes.SOUL, core.getX() + 0.5, core.getY() + 1.2, core.getZ() + 0.5, 30, 0.3, 0.3, 0.3, 0.03);
    }

    // ---- Rituals ----
    public static boolean ritualAt(Level level, BlockPos core) {
        return rituals.stream().anyMatch(r -> r.level == level && r.core.equals(core));
    }

    /** Height of a full-size crystal's middle above its lower tip. */
    public static final double CRYSTAL_MIDDLE = 3.8;
    /** The crystal's tiers from bottom to top: height, width of the glass, width of the gem inside (0 for none). */
    private static final double[][] CRYSTAL_TIERS = {
        {0.70, 0.32, 0}, {0.70, 0.80, 0.36}, {0.70, 1.36, 0.76}, {0.70, 1.96, 1.20}, {1.40, 2.50, 1.60},
        {0.90, 2.04, 1.24}, {0.90, 1.56, 0.92}, {0.90, 1.12, 0.60}, {0.90, 0.72, 0.32}, {1.10, 0.36, 0}
    };

    // The first type's gem inside glass in the second type's colour, pointed at both ends.
    public static List<Piece> crystal(Kind kind, List<String> types) {
        String gem = gem(types.getFirst());
        String glass = "minecraft:" + TYPE_GLASS.get(types.getLast()) + "_stained_glass";
        List<Piece> pieces = new ArrayList<>();
        double y = 0, size = kind.crystalSize;
        for (double[] tier : CRYSTAL_TIERS) {
            double middle = (y + tier[0] / 2) * size;
            pieces.add(new Piece(glass, middle, tier[1] * size, tier[0] * size));
            if (tier[2] > 0) pieces.add(new Piece(gem, middle, tier[2] * size, tier[0] * size));
            y += tier[0];
        }
        return pieces;
    }

    private static void tick(Ritual ritual) {
        double t = (ritual.age % 20) / 20.0;
        int turn = turnOf(ritual.kind, ritual.level, ritual.core.below(ritual.kind.coreUp));
        for (Column p : ritual.kind.pedestals) spark(ritual, p.x, -0.5, p.z, t);
        // The spikes of the legendary's own types feed the crystal.
        for (String type : ritual.legend.types()) {
            int i = Config.TYPES.indexOf(type);
            Column at = turn(ringSpot(i, ritual.kind.spikes), turn);
            spark(ritual, at.x, (i % 2 == 0 ? ritual.kind.tall : ritual.kind.low) + 1 - ritual.kind.coreUp, at.z, t);
        }
    }

    // A line of sparks moving from a point near the altar into the crystal.
    private static void spark(Ritual r, double dx, double dy, double dz, double t) {
        sparks(
                r.level,
                r.core.getX() + 0.5 + dx * (1 - t),
                r.core.getY() + dy + (r.kind.crystalUp + CRYSTAL_MIDDLE * r.kind.crystalSize - dy) * t,
                r.core.getZ() + 0.5 + dz * (1 - t),
                2,
                0.05,
                0.05,
                0.05,
                0);
    }

    // Sent as long-distance particles: the crystal is so high that normal ones would vanish 32 blocks from the viewer.
    private static void sparks(
            ServerLevel level, double x, double y, double z, int count, double dx, double dy, double dz, double speed) {
        for (ServerPlayer player : level.players())
            level.sendParticles(player, ParticleTypes.END_ROD, true, x, y, z, count, dx, dy, dz, speed);
    }

    private static void finish(Ritual ritual) {
        if (ritual.level.isLoaded(ritual.core)
                && ritual.level.getBlockEntity(ritual.core) instanceof AltarCoreBlockEntity entity)
            entity.stopCrystal();
        MinecraftServer server = ritual.level.getServer();
        // Looked up again because the player may have died or left. If they left, they are refunded at their next
        // login.
        ServerPlayer player = server.getPlayerList().getPlayer(ritual.player);
        if (player == null) return;
        ServerLevel level = ritual.level;
        BlockPos core = ritual.core;
        Kind kind = ritual.kind;
        // Blocks and pedestals can be broken during the ritual, so everything must still be there.
        boolean whole = level.getBlockState(core).is(kind.core())
                && complete(level, core)
                && count(List.of(contents(kind, level, core))).equals(count(ritual.legend.offerings()));
        if (!whole || !summon(ritual)) {
            if (FarmData.get(server).rituals.containsKey(ritual.player)) refund(player);
            else say(player, "The ritual was interrupted.");
            return;
        }
        FarmData data = FarmData.get(server);
        data.rituals.remove(ritual.player);
        data.setDirty();
        write(level, core, new String[0]);
        sparks(
                level,
                core.getX() + 0.5,
                core.getY() + kind.crystalUp + CRYSTAL_MIDDLE * kind.crystalSize,
                core.getZ() + 0.5,
                240,
                1.2 * kind.crystalSize,
                2.8 * kind.crystalSize,
                1.2 * kind.crystalSize,
                0.25);
        if (kind.lightning()) {
            LightningBolt bolt = new LightningBolt(EntityType.LIGHTNING_BOLT, level);
            bolt.moveTo(core.getX() + 0.5, core.getY() + 1, core.getZ() + 0.5);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        if (kind.announce())
            server.getPlayerList()
                    .broadcastSystemMessage(
                            Component.literal("§6" + player.getGameProfile().getName() + " has awakened "
                                    + ritual.legend.name() + "!"),
                            false);
    }

    private static boolean summon(Ritual ritual) {
        try {
            int level = ritual.legend.level() > 0 ? ritual.legend.level() : Config.AltarOptions.level;
            PokemonProperties properties =
                    PokemonProperties.Companion.parse(ritual.legend.pokemon() + " level=" + level);
            // Cobblemon picks a random Pokemon when it does not know the species.
            if (properties.getSpecies() == null) throw new IllegalArgumentException("no such species");
            PokemonEntity pokemon = properties.createEntity(ritual.level);
            pokemon.moveTo(ritual.core.getX() + 0.5, ritual.core.getY() + 1.5, ritual.core.getZ() + 0.5, 0, 0);
            pokemon.finalizeSpawn(
                    ritual.level, ritual.level.getCurrentDifficultyAt(ritual.core), MobSpawnType.EVENT, null);
            if (ritual.kind.neverDespawn()) pokemon.setPersistenceRequired();
            return ritual.level.addFreshEntity(pokemon);
        } catch (RuntimeException e) {
            CobbleCrown.LOG.error("The altar could not summon {}", ritual.legend.key(), e);
            return false;
        }
    }

    private static void refund(ServerPlayer player) {
        FarmData data = FarmData.get(player.server);
        String item = data.rituals.remove(player.getUUID());
        if (item == null) return;
        data.setDirty();
        ItemHandlerHelper.giveItemToPlayer(player, Config.stack(item, 1));
        player.sendSystemMessage(
                Component.literal("§7The ritual was interrupted. Your summon item has been returned."));
    }

    // ---- Events ----
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        for (Ritual ritual : List.copyOf(rituals)) {
            // Also ends when the core is broken, or moved because it became part of a ship.
            boolean gone = ritual.level.isLoaded(ritual.core)
                    && !ritual.level.getBlockState(ritual.core).is(ritual.kind.core());
            if (++ritual.age < Config.AltarOptions.ritualTicks && !gone) {
                tick(ritual);
            } else {
                rituals.remove(ritual);
                finish(ritual);
            }
        }
    }

    // Sneaking with something in the hand normally skips the block. An unfinished altar still gets the click.
    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity().isShiftKeyDown()
                && Kind.of(event.getLevel().getBlockState(event.getPos())) != null
                && !complete(event.getLevel(), event.getPos())) event.setUseBlock(TriState.TRUE);
    }

    // Covers a server stop, a crash or a logout in the middle of a ritual.
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && rituals.stream().noneMatch(r -> r.player.equals(player.getUUID()))) refund(player);
    }

    // The core draws these itself now.
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getEntity().getTags().stream().anyMatch(OLD_TAGS::contains))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        rituals.clear();
        packUpClicks.clear();
    }

    // ---- Small helpers ----
    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static Map<String, Integer> count(List<String> ids) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        ids.stream().filter(id -> !id.isEmpty()).forEach(id -> counts.merge(id, 1, Integer::sum));
        return counts;
    }

    private static Map<String, Integer> minus(Map<String, Integer> a, Map<String, Integer> b) {
        Map<String, Integer> rest = new LinkedHashMap<>();
        a.forEach((id, n) -> {
            if (n > b.getOrDefault(id, 0)) rest.put(id, n - b.getOrDefault(id, 0));
        });
        return rest;
    }

    private static String list(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .map(e -> "§e" + e.getValue() + "x "
                        + Config.stack(e.getKey(), 1).getHoverName().getString() + "§7")
                .collect(Collectors.joining(", "));
    }

    static void say(Player player, String text) {
        player.sendSystemMessage(Component.literal("§e[Altar] §7" + text));
    }
}
