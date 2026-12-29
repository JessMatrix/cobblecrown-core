package cobblecrown.farm;

import cobblecrown.Config;
import cobblecrown.FarmData;
import com.cobblemon.mod.common.block.BerryBlock;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Crops grow one stage per watered day and never on their own.
 * Watered by cans, rain, sprinklers (they make local rain), Create spouts on farmland and Water Pokemon.
 * A new day starts at sunrise: wet farmland dries, and every crop on a watered spot grows once. Dry crops wait; they never die.
 * A spot is the lowest block of a crop, or the air above bare farmland.
 */
public final class Crops {
    private static final int TALLEST = 4;
    private static final int SPOTS_PER_STEP = 50;

    /** Lets this class's own growth ticks through the block on natural growth. */
    private static boolean growing;

    private static long checkedDay = Long.MIN_VALUE;

    private Crops() {}

    static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    public static boolean isCrop(BlockState state) {
        return Config.CropOptions.enabled && Config.CropOptions.crops.contains(id(state));
    }

    private static boolean isSoil(BlockState state) {
        return Config.CropOptions.soils.contains(id(state));
    }

    public static int day(Level level) {
        return (int) (level.getDayTime() / 24000);
    }

    /** A property's value as text, or "" if the block does not have it. */
    public static String property(BlockState state, String name) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty(name);
        return property == null ? "" : valueName(state, property);
    }

    private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) {
        return property.getValue(value).map(v -> state.setValue(property, v)).orElse(state);
    }

    /** The state with this property changed, or unchanged if it does not fit. */
    public static BlockState with(BlockState state, String name, String value) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty(name);
        return property == null ? state : with(state, property, value);
    }

    // ---- What a crop is doing ----
    public static int age(BlockState state) {
        String age = property(state, "age");
        return age.isEmpty() ? 0 : Integer.parseInt(age);
    }

    /** -1: always has more to do. */
    public static int lastAge(BlockState state) {
        Integer known = Config.CropOptions.lastAge.get(id(state));
        if (known != null) return known;
        if (state.getBlock() instanceof BerryBlock) return BerryBlock.FRUIT_AGE;
        if (state.getBlock() instanceof CropBlock crop) return crop.getMaxAge();
        return state.getBlock().getStateDefinition().getProperty("age") instanceof IntegerProperty age
                ? Collections.max(age.getPossibleValues())
                : 0;
    }

    /** The lowest block of a tall crop. Water always goes there. */
    private static BlockPos base(Level level, BlockPos pos) {
        while (isCrop(level.getBlockState(pos.below()))) pos = pos.below();
        return pos.immutable();
    }

    /** The spot that gets wet when this block is watered, or null. */
    static BlockPos spotFor(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (isCrop(state)) return base(level, pos);
        return Config.CropOptions.enabled && isSoil(state) ? pos.above() : null;
    }

    private static boolean done(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (property(state, "half").equals("upper")
                || property(state, "is_rooted").equals("true")) return true;
        int last = lastAge(state);
        if (last < 0 || age(state) < last) return false;
        String id = id(state);
        // Full-grown rice still has to send up its panicle.
        if (id.equals("farmersdelight:rice")) return isCrop(level.getBlockState(pos.above()));
        // Ripe tomatoes can still climb a rope, up to three blocks high.
        if (id.endsWith("tomatoes") && id(level.getBlockState(pos.above())).equals("farmersdelight:rope"))
            return isCrop(level.getBlockState(pos.below(2)));
        return true;
    }

    private static List<BlockPos> unfinished(Level level, BlockPos spot) {
        List<BlockPos> found = new ArrayList<>();
        for (int i = 0; i < TALLEST && isCrop(level.getBlockState(spot.above(i))); i++)
            if (!done(level, spot.above(i))) found.add(spot.above(i));
        return found;
    }

    public static boolean wateredToday(ServerLevel level, BlockPos spot) {
        Integer day = FarmData.get(level.getServer()).wet.get(GlobalPos.of(level.dimension(), spot));
        return day != null && day == day(level);
    }

    /** True if a day's water would make this crop grow. 'spot' must be its lowest block. */
    public static boolean thirsty(ServerLevel level, BlockPos spot) {
        return !isCrop(level.getBlockState(spot.below()))
                && !wateredToday(level, spot)
                && !unfinished(level, spot).isEmpty();
    }

    // ---- Watering and growing ----
    private static void setSoil(ServerLevel level, BlockPos spot, String moisture) {
        BlockPos pos = spot.below();
        BlockState soil = level.getBlockState(pos);
        if (isSoil(soil) && !property(soil, "moisture").equals(moisture))
            level.setBlock(pos, with(soil, "moisture", moisture), Block.UPDATE_CLIENTS);
    }

    private static void grow(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof BerryBlock berry) {
            // Berry trees run on timers, so ask for the next stage directly.
            berry.growHelper(level, level.random, pos, state, false);
            return;
        }
        // Every crop's own growth tick does the right thing (tall crops, fruit, vines, light checks), but only by
        // chance.
        // Repeat it until it changes something.
        BlockState above = level.getBlockState(pos.above());
        growing = true;
        try {
            for (int i = 0;
                    i < 400 && level.getBlockState(pos) == state && level.getBlockState(pos.above()) == above;
                    i++) state.randomTick(level, pos, level.random);
        } finally {
            growing = false;
        }
    }

    /** Ends the day a spot was watered: the soil dries and the crop grows once. */
    private static void settle(ServerLevel level, BlockPos spot) {
        FarmData data = FarmData.get(level.getServer());
        data.wet.remove(GlobalPos.of(level.dimension(), spot));
        data.setDirty();
        setSoil(level, spot, "0");
        unfinished(level, spot).forEach(pos -> grow(level, pos));
    }

    /** Returns true if the spot was still dry today. */
    private static boolean water(ServerLevel level, BlockPos spot) {
        if (wateredToday(level, spot)) return false;
        FarmData data = FarmData.get(level.getServer());
        GlobalPos key = GlobalPos.of(level.dimension(), spot.immutable());
        // Yesterday's water counts first.
        if (data.wet.containsKey(key)) settle(level, spot);
        data.wet.put(key, day(level));
        data.setDirty();
        setSoil(level, spot, "7");
        return true;
    }

    /** Waters a square of crops and farmland on one level. 'allowed' can leave out positions. Returns how many were dry. */
    public static int waterSquare(ServerLevel level, BlockPos center, int radius, Predicate<BlockPos> allowed) {
        int count = 0;
        for (BlockPos pos :
                BlockPos.betweenClosed(center.offset(-radius, 0, -radius), center.offset(radius, 0, radius))) {
            if (!allowed.test(pos)) continue;
            BlockPos spot = spotFor(level, pos);
            if (spot == null) spot = spotFor(level, pos.below());
            if (spot == null || !water(level, spot)) continue;
            count++;
            level.sendParticles(
                    ParticleTypes.SPLASH,
                    spot.getX() + 0.5,
                    spot.getY() + 0.3,
                    spot.getZ() + 0.5,
                    8,
                    0.3,
                    0.1,
                    0.3,
                    0.1);
        }
        return count;
    }

    // ---- Events ----
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!Config.CropOptions.enabled || server.getTickCount() % 5 != 0) return;
        int day = day(server.overworld());
        // Spots in unloaded chunks stay in the list, so look again every 5 seconds.
        if (day == checkedDay && server.getTickCount() % 100 != 0) return;
        int budget = SPOTS_PER_STEP;
        for (var entry : List.copyOf(FarmData.get(server).wet.entrySet())) {
            if (entry.getValue() == day) continue;
            ServerLevel level = server.getLevel(entry.getKey().dimension());
            if (level == null || !level.isLoaded(entry.getKey().pos())) continue;
            settle(level, entry.getKey().pos());
            if (--budget == 0) return;
        }
        checkedDay = day;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        checkedDay = Long.MIN_VALUE;
    }

    /** Called for every random tick. Rain and spouts are noticed here instead of the block's own behaviour. */
    public static boolean replacesRandomTick(BlockState state, ServerLevel level, BlockPos pos) {
        if (growing || !Config.CropOptions.enabled || !(isCrop(state) || isSoil(state))) return false;
        BlockPos spot = spotFor(level, pos);
        if (spot != null && !wateredToday(level, spot)) {
            boolean rain =
                    Config.CropOptions.rainWaters && (level.isRainingAt(spot.above()) || level.isRainingAt(spot));
            BlockState soil = level.getBlockState(spot.below());
            if (rain || (isSoil(soil) && property(soil, "moisture").equals("7"))) water(level, spot);
        }
        return true;
    }

    @SubscribeEvent
    public static void onBoneMeal(BonemealEvent event) {
        if (Config.CropOptions.blockBoneMeal && isCrop(event.getState())) event.setSuccessful(false);
    }

    @SubscribeEvent
    public static void onTrample(BlockEvent.FarmlandTrampleEvent event) {
        if (Config.CropOptions.neverTrample && event.getEntity() instanceof PokemonEntity) event.setCanceled(true);
    }
}
