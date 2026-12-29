package cobblecrown.dungeon;

import com.cobblemon.mod.common.block.entity.HealingMachineBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The first room of every dungeon: the way out, a PC, a healer, and the way to the rest. */
public final class DungeonHall {
    /** Inside measurements. The hall runs south from the exit. */
    private static final int HALF = 9,
            LENGTH = 26,
            HEIGHT = 17,
            SPACING = 1024,
            SET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private DungeonHall() {}

    /** The middle of the floor at the exit. */
    private static BlockPos origin(int slot) {
        return new BlockPos(slot * SPACING, 150, 0);
    }

    static boolean contains(int slot, BlockPos pos) {
        return Math.abs(pos.getX() - origin(slot).getX()) < SPACING / 2;
    }

    static Vec3 start(int slot) {
        return Vec3.atBottomCenterOf(origin(slot).offset(0, 1, 5));
    }

    /** Where the first corridor begins. */
    static BlockPos end(int slot) {
        return origin(slot).offset(0, 0, LENGTH + 2);
    }

    static BoundingBox box(int slot) {
        BlockPos o = origin(slot);
        return BoundingBox.fromCorners(o.offset(-HALF - 1, 0, 0), o.offset(HALF + 1, HEIGHT + 1, LENGTH + 1));
    }

    private static boolean exit(int x, int row) {
        return row >= 0 && row < 6 && Math.abs(x) <= (row < 5 ? 2 : 1);
    }

    public static void build(ServerLevel level, int slot) {
        BlockPos o = origin(slot);
        for (int x = -HALF - 1; x <= HALF + 1; x++)
            for (int z = 0; z <= LENGTH + 1; z++)
                for (int y = 0; y <= HEIGHT + 1; y++) level.setBlock(o.offset(x, y, z), block(x, y, z), SET);
        // Both face the middle of the hall.
        device(level, o.offset(-6, 1, 6), "cobblemon:pc", Direction.EAST);
        device(level, o.offset(6, 1, 6), "cobblemon:healing_machine", Direction.WEST);
        if (level.getBlockEntity(o.offset(6, 1, 6)) instanceof HealingMachineBlockEntity healer)
            healer.setInfinite(true);
    }

    public static void clear(ServerLevel level, int slot) {
        BlockPos o = origin(slot);
        for (int x = -HALF - 1; x <= HALF + 1; x++)
            for (int z = 0; z <= LENGTH + 1; z++)
                for (int y = HEIGHT + 1; y >= 0; y--)
                    level.setBlock(o.offset(x, y, z), Blocks.AIR.defaultBlockState(), SET);
        level.getEntities(
                        (Entity) null,
                        AABB.encapsulatingFullBlocks(
                                o.offset(-HALF - 1, 0, 0), o.offset(HALF + 1, HEIGHT + 1, LENGTH + 1)),
                        e -> !(e instanceof Player))
                .forEach(Entity::discard);
    }

    private static BlockState block(int x, int y, int z) {
        int side = Math.abs(x);
        boolean pillar = side == 7 && z % 6 == 3;
        if (y == 0)
            return (side <= 1 ? Blocks.POLISHED_DEEPSLATE : side == 2 ? Blocks.DEEPSLATE_TILES : stone(x, y, z))
                    .defaultBlockState();
        // The way out, in a frame of dark stone.
        if (z == 1 && exit(x, y - 1)) return Gate.veil(Direction.SOUTH, -x, y - 1);
        if (z == 1) return (side <= 3 && y <= 7 ? Blocks.POLISHED_DEEPSLATE : stone(x, y, z)).defaultBlockState();
        // A tall niche around the way into the dungeon.
        if (z >= LENGTH && side <= 2 && y <= 5) return Blocks.AIR.defaultBlockState();
        if (z == LENGTH + 1 && Gate.inArch(x, y - 1))
            return (side == 3 && y <= 6 || y == 6 ? Blocks.CHISELED_STONE_BRICKS : Blocks.DEEPSLATE_TILES)
                    .defaultBlockState();
        if (z == LENGTH)
            return Gate.inArch(x, y - 1)
                    ? Blocks.AIR.defaultBlockState()
                    : (side <= 5 && y <= 16 ? Blocks.POLISHED_DEEPSLATE : stone(x, y, z)).defaultBlockState();
        if (z == 0 || z > LENGTH || side > HALF || y > HEIGHT)
            return (y > HEIGHT ? Blocks.DEEPSLATE_TILES : stone(x, y, z)).defaultBlockState();
        if (pillar) return (y == 1 || y == 9 ? Blocks.CHISELED_STONE_BRICKS : stone(x, y, z)).defaultBlockState();
        // A vaulted ceiling, and lanterns on the inside of the pillars.
        if (y >= HEIGHT - 3 && side + y > HALF + HEIGHT - 3) return Blocks.DEEPSLATE_TILES.defaultBlockState();
        if (side == 6 && z % 6 == 3 && y == 6) return Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
        if (side == 6 && z % 6 == 3 && y == 5)
            return Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
        if (side == 0 && z % 6 == 3 && y == HEIGHT) return Blocks.SEA_LANTERN.defaultBlockState();
        return Blocks.AIR.defaultBlockState();
    }

    private static Block stone(int x, int y, int z) {
        int n = Gate.chance(x, y, z);
        return n < 14
                ? Blocks.MOSSY_STONE_BRICKS
                : n < 34 ? Blocks.CRACKED_STONE_BRICKS : n < 42 ? Blocks.ANDESITE : Blocks.STONE_BRICKS;
    }

    private static void device(ServerLevel level, BlockPos pos, String id, Direction facing) {
        BlockState state =
                BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        level.setBlock(pos, with(state, "part", "bottom"), SET);
        if (state.getBlock().getStateDefinition().getProperty("part") != null)
            level.setBlock(pos.above(), with(state, "part", "top"), SET);
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) {
        return property.getValue(value).map(v -> state.setValue(property, v)).orElse(state);
    }

    private static BlockState with(BlockState state, String property, String value) {
        Property<?> found = state.getBlock().getStateDefinition().getProperty(property);
        return found == null ? state : with(state, found, value);
    }
}
